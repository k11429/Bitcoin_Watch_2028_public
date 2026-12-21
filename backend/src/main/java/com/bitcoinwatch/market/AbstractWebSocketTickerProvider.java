package com.bitcoinwatch.market;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

abstract class AbstractWebSocketTickerProvider implements MarketDataProvider, SmartLifecycle, WebSocket.Listener {

    private final Logger logger = LoggerFactory.getLogger(getClass());
    private final HttpClient httpClient;
    private final ScheduledExecutorService scheduler;
    private final MarketDataProperties properties;
    private final MarketDataProperties.ProviderSettings settings;
    private final ProviderHealthTracker health;
    private final ExponentialBackoff backoff;
    private final AtomicReference<MarketTicker> latestTicker = new AtomicReference<>();
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean();
    private final AtomicInteger reconnectAttempts = new AtomicInteger();
    private final StringBuilder textBuffer = new StringBuilder();
    private final ByteArrayOutputStream binaryBuffer = new ByteArrayOutputStream();

    protected final Clock clock;
    private volatile WebSocket webSocket;
    private volatile ScheduledFuture<?> heartbeatTask;
    private volatile ScheduledFuture<?> reconnectTask;

    protected AbstractWebSocketTickerProvider(
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            MarketDataProperties properties,
            MarketDataProperties.ProviderSettings settings,
            Clock clock
    ) {
        this.httpClient = httpClient;
        this.scheduler = scheduler;
        this.properties = properties;
        this.settings = settings;
        this.clock = clock;
        this.health = new ProviderHealthTracker(
                id(),
                settings.symbol(),
                properties.enabled(),
                properties.staleAfter(),
                clock
        );
        this.backoff = new ExponentialBackoff(
                properties.initialRetryDelay(),
                properties.maxRetryDelay()
        );
    }

    @Override
    public final String symbol() {
        return settings.symbol();
    }

    @Override
    public final Optional<MarketTicker> latestTicker() {
        return Optional.ofNullable(latestTicker.get());
    }

    @Override
    public final ProviderStatus status() {
        return health.snapshot();
    }

    @Override
    public final void start() {
        if (!properties.enabled() || !running.compareAndSet(false, true)) {
            return;
        }
        health.connecting();
        fetchRestSeed();
        connectWebSocket();
        long heartbeatMillis = properties.heartbeatInterval().toMillis();
        heartbeatTask = scheduler.scheduleAtFixedRate(
                this::sendHeartbeat,
                heartbeatMillis,
                heartbeatMillis,
                TimeUnit.MILLISECONDS
        );
    }

    @Override
    public final void stop() {
        if (!running.compareAndSet(true, false)) {
            health.stopped();
            return;
        }
        cancel(heartbeatTask);
        cancel(reconnectTask);
        WebSocket socket = webSocket;
        webSocket = null;
        if (socket != null) {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "application shutdown")
                    .exceptionally(error -> null);
        }
        health.stopped();
    }

    @Override
    public final boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }

    @Override
    public void onOpen(WebSocket socket) {
        webSocket = socket;
        health.connected();
        socket.request(1);
        subscriptionMessage().ifPresent(message -> socket.sendText(message, true)
                .exceptionally(error -> {
                    connectionFailed(error);
                    return null;
                }));
        logger.info("{} WebSocket connected for {}", id(), symbol());
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        String completeMessage = null;
        synchronized (textBuffer) {
            textBuffer.append(data);
            if (last) {
                completeMessage = textBuffer.toString();
                textBuffer.setLength(0);
            }
        }
        if (completeMessage != null) {
            acceptWebSocketPayload(completeMessage);
        }
        socket.request(1);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<?> onBinary(WebSocket socket, ByteBuffer data, boolean last) {
        String completeMessage = null;
        synchronized (binaryBuffer) {
            byte[] bytes = new byte[data.remaining()];
            data.get(bytes);
            binaryBuffer.writeBytes(bytes);
            if (last) {
                completeMessage = binaryBuffer.toString(StandardCharsets.UTF_8);
                binaryBuffer.reset();
            }
        }
        if (completeMessage != null) {
            acceptWebSocketPayload(completeMessage);
        }
        socket.request(1);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<?> onPing(WebSocket socket, ByteBuffer message) {
        socket.request(1);
        return socket.sendPong(message);
    }

    @Override
    public CompletionStage<?> onPong(WebSocket socket, ByteBuffer message) {
        socket.request(1);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int statusCode, String reason) {
        if (webSocket == socket) {
            webSocket = null;
        }
        if (running.get()) {
            scheduleReconnect(new IOException("WebSocket closed with status " + statusCode));
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
        if (webSocket == socket) {
            webSocket = null;
        }
        connectionFailed(error);
    }

    protected abstract MarketTicker parseRestTicker(String payload) throws IOException;

    protected abstract MarketTicker parseWebSocketTicker(String payload) throws IOException;

    protected boolean handleNonTickerWebSocketPayload(String payload) throws IOException {
        return false;
    }

    protected Optional<String> subscriptionMessage() {
        return Optional.empty();
    }

    private void fetchRestSeed() {
        HttpRequest request = HttpRequest.newBuilder(settings.restUri())
                .timeout(properties.connectTimeout())
                .header("Accept", "application/json")
                .header("User-Agent", "BTC-Watch-2028/0.1")
                .GET()
                .build();
        httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("REST request returned HTTP " + response.statusCode());
                    }
                    return response.body();
                })
                .thenApply(payload -> {
                    try {
                        return parseRestTicker(payload);
                    } catch (IOException error) {
                        throw new IllegalArgumentException("Invalid REST ticker payload", error);
                    }
                })
                .thenAccept(this::acceptTicker)
                .exceptionally(error -> {
                    health.initializationFailed(error);
                    logger.warn("{} REST seed failed: {}", id(), rootMessage(error));
                    return null;
                });
    }

    private void connectWebSocket() {
        if (!running.get()) {
            return;
        }
        health.connecting();
        httpClient.newWebSocketBuilder()
                .connectTimeout(properties.connectTimeout())
                .buildAsync(settings.websocketUri(), this)
                .whenComplete((socket, error) -> {
                    if (error != null) {
                        scheduleReconnect(error);
                    } else if (!running.get()) {
                        socket.sendClose(WebSocket.NORMAL_CLOSURE, "provider stopped");
                    } else {
                        webSocket = socket;
                    }
                });
    }

    private void acceptWebSocketPayload(String payload) {
        try {
            if (handleNonTickerWebSocketPayload(payload)) {
                return;
            }
            acceptTicker(parseWebSocketTicker(payload));
            reconnectAttempts.set(0);
        } catch (RuntimeException | IOException error) {
            logger.warn("{} rejected a ticker payload: {}", id(), rootMessage(error));
        }
    }

    private void acceptTicker(MarketTicker ticker) {
        latestTicker.accumulateAndGet(ticker, (current, candidate) ->
                current == null || !candidate.eventTime().isBefore(current.eventTime()) ? candidate : current);
        health.received(ticker.eventTime(), ticker.transport());
    }

    private void sendHeartbeat() {
        WebSocket socket = webSocket;
        if (!running.get() || socket == null) {
            return;
        }
        socket.sendPing(ByteBuffer.wrap(new byte[]{0x42, 0x54, 0x43}))
                .exceptionally(error -> {
                    socket.abort();
                    connectionFailed(error);
                    return null;
                });
    }

    private void connectionFailed(Throwable error) {
        WebSocket socket = webSocket;
        webSocket = null;
        if (socket != null) {
            socket.abort();
        }
        if (running.get()) {
            scheduleReconnect(error);
        }
    }

    private void scheduleReconnect(Throwable error) {
        if (!running.get() || !reconnectScheduled.compareAndSet(false, true)) {
            return;
        }
        int attempt = reconnectAttempts.incrementAndGet();
        Duration delay = backoff.delayForAttempt(attempt);
        Instant retryAt = clock.instant().plus(delay);
        health.reconnectScheduled(attempt, retryAt, error);
        logger.warn("{} WebSocket unavailable; reconnect attempt {} in {} ms: {}",
                id(), attempt, delay.toMillis(), rootMessage(error));
        reconnectTask = scheduler.schedule(() -> {
            reconnectScheduled.set(false);
            connectWebSocket();
        }, delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private static void cancel(ScheduledFuture<?> task) {
        if (task != null) {
            task.cancel(false);
        }
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + String.valueOf(root.getMessage());
    }
}
