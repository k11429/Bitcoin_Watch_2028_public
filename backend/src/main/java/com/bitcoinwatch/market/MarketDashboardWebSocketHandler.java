package com.bitcoinwatch.market;

import java.io.IOException;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Component
public class MarketDashboardWebSocketHandler extends TextWebSocketHandler implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(MarketDashboardWebSocketHandler.class);
    private static final int SEND_TIME_LIMIT_MILLIS = 5_000;
    private static final int BUFFER_SIZE_LIMIT_BYTES = 64 * 1024;

    private final MarketDataRegistry registry;
    private final Clock clock;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService scheduler;
    private final Map<String, WebSocketSession> sessions = new ConcurrentHashMap<>();
    private volatile boolean running;
    private volatile ScheduledFuture<?> broadcastTask;

    public MarketDashboardWebSocketHandler(
            MarketDataRegistry registry,
            Clock marketDataClock,
            ObjectMapper objectMapper,
            ScheduledExecutorService marketDataScheduler
    ) {
        this.registry = registry;
        this.clock = marketDataClock;
        this.objectMapper = objectMapper;
        this.scheduler = marketDataScheduler;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        WebSocketSession safeSession = new ConcurrentWebSocketSessionDecorator(
                session,
                SEND_TIME_LIMIT_MILLIS,
                BUFFER_SIZE_LIMIT_BYTES
        );
        sessions.put(session.getId(), safeSession);
        sendSnapshot(safeSession);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session.getId());
        closeQuietly(session, CloseStatus.SERVER_ERROR);
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        broadcastTask = scheduler.scheduleAtFixedRate(this::broadcastSnapshot, 1, 1, TimeUnit.SECONDS);
    }

    @Override
    public synchronized void stop() {
        running = false;
        ScheduledFuture<?> task = broadcastTask;
        broadcastTask = null;
        if (task != null) {
            task.cancel(false);
        }
        sessions.values().forEach(session -> closeQuietly(session, CloseStatus.GOING_AWAY));
        sessions.clear();
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    String createSnapshotPayload() throws JacksonException {
        return objectMapper.writeValueAsString(new MarketOverviewResponse(
                clock.instant(),
                registry.latestTickers(),
                registry.providerStatuses()
        ));
    }

    private void broadcastSnapshot() {
        if (sessions.isEmpty()) {
            return;
        }
        final TextMessage message;
        try {
            message = new TextMessage(createSnapshotPayload());
        } catch (JacksonException error) {
            log.warn("Failed to serialize market dashboard snapshot", error);
            return;
        }

        sessions.forEach((id, session) -> {
            try {
                if (session.isOpen()) {
                    session.sendMessage(message);
                } else {
                    sessions.remove(id);
                }
            } catch (IOException | RuntimeException error) {
                sessions.remove(id);
                closeQuietly(session, CloseStatus.SERVER_ERROR);
                log.debug("Closed failed dashboard WebSocket session {}", id, error);
            }
        });
    }

    private void sendSnapshot(WebSocketSession session) throws IOException {
        session.sendMessage(new TextMessage(createSnapshotPayload()));
    }

    private void closeQuietly(WebSocketSession session, CloseStatus status) {
        try {
            if (session.isOpen()) {
                session.close(status);
            }
        } catch (IOException ignored) {
            // The connection is already unusable.
        }
    }
}
