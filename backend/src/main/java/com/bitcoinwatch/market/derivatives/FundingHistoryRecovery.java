package com.bitcoinwatch.market.derivatives;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;

/** Fetch missing settlements independently of price/OI; never manufacture historical schedule evidence. */
@Component
public class FundingHistoryRecovery {
    private static final Logger log = LoggerFactory.getLogger(FundingHistoryRecovery.class);
    public static final Duration LOOKBACK = Duration.ofDays(8);
    private static final Duration RECHECK = Duration.ofMinutes(15);
    private static final int MIN_HISTORY = 21;
    private final DerivativesClient client;
    private final Clock clock;
    private final FundingIntervalPolicy policy = new FundingIntervalPolicy();
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();
    private final Map<String, Recovered> recoveredHistory = new ConcurrentHashMap<>();

    public FundingHistoryRecovery(DerivativesClient client, Clock marketDataClock) {
        this.client = client; this.clock = marketDataClock;
    }

    private record Attempt(String state, Instant from, Instant to, Instant attemptedAt, Instant successAt,
            Instant nextAttemptAt, int failures, int fetchedCount) { }
    private record Recovered(String source, Instant receivedAt, List<Point> points) { }
    public record Status(String provider, String state, String message, Instant lastAttemptAt, Instant lastSuccessAt,
            Instant nextRetryAt, Instant from, Instant to, int fetchedCount, int availableSettlements,
            Instant previousSettlementAt, Instant latestSettlementAt, Instant observedFrom, Instant observedThrough,
            Integer intervalMinutes, String fundingQuality, String fundingReason) { }

    /** Read-only merge on the live collector: only evidence already received at the live snapshot time is eligible. */
    public DerivativesSnapshot mergeKnown(DerivativesSnapshot fresh, DerivativesSnapshot previous) {
        Instant cutoff = fresh.receivedAt().minus(LOOKBACK);
        var retained = new TreeMap<Instant, Point>();
        var recovered = recoveredHistory.get(fresh.provider());
        if (recovered != null && java.util.Objects.equals(recovered.source(), fresh.source())
                && !recovered.receivedAt().isAfter(fresh.receivedAt()))
            for (var point : recovered.points()) if (!point.at().isBefore(cutoff)
                    && !point.at().isAfter(recovered.receivedAt())) retained.put(point.at(), point);
        if (previous != null && previous.provider().equals(fresh.provider())
                && java.util.Objects.equals(previous.source(), fresh.source()) && !previous.receivedAt().isAfter(fresh.receivedAt())) {
            for (var point : previous.funding()) if (!point.at().isBefore(cutoff)
                    && !point.at().isAfter(previous.receivedAt())) {
                if (recovered == null || !java.util.Objects.equals(recovered.source(), fresh.source())
                        || recovered.receivedAt().isAfter(fresh.receivedAt())
                        || !previous.receivedAt().isBefore(recovered.receivedAt())) retained.put(point.at(), point);
                else retained.putIfAbsent(point.at(), point);
            }
        }
        // The current live response is at least as recent as every eligible cache response and wins corrections.
        for (var point : fresh.funding()) if (!point.at().isAfter(fresh.receivedAt())) retained.put(point.at(), point);
        return withFunding(fresh, List.copyOf(retained.values()));
    }

    /** Blocking network work; called only by the provider's dedicated recovery worker, never the live collector. */
    public void recover(DerivativesSnapshot snapshot) throws InterruptedException {
        Instant now = clock.instant();
        var priorAttempt = attempts.get(snapshot.provider());
        boolean due = priorAttempt == null || !now.isBefore(priorAttempt.nextAttemptAt());
        boolean needed = priorAttempt == null || "RETRY_WAIT".equals(priorAttempt.state()) || needsHistory(snapshot, now);
        if (!due || !needed) return;

        Instant to = now.truncatedTo(ChronoUnit.MILLIS), from = to.minus(LOOKBACK);
        Instant lastSuccess = priorAttempt == null ? null : priorAttempt.successAt();
        int failures = priorAttempt == null ? 0 : priorAttempt.failures();
        attempts.put(snapshot.provider(), new Attempt("FETCHING", from, to, now, lastSuccess, now.plus(RECHECK), failures, 0));
        try {
            var recovered = client.fetchFundingHistory(snapshot.provider(), from, to);
            // Reject malformed/partial data without promoting it to a successful recovery.
            var ordered = FundingIntervalPolicy.ordered(recovered, to);
            if (ordered == null || ordered.size() != recovered.size()
                    || recovered.stream().anyMatch(p -> p.at().isBefore(from) || !p.at().isBefore(to)))
                throw new IOException("Invalid Funding recovery response");
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Funding recovery interrupted");
            Instant completed = clock.instant();
            // Publish only raw Funding to this private cache. A later successful live commit makes it visible.
            recoveredHistory.put(snapshot.provider(), new Recovered(snapshot.source(), completed, List.copyOf(ordered)));
            attempts.put(snapshot.provider(), new Attempt("FETCHED", from, to, now, completed,
                    completed.plus(RECHECK), 0, ordered.size()));
            log.info("Funding history FETCHED (raw cache only; not a database commit): provider={}, fetchedCount={}, from={}, to={}",
                    snapshot.provider(), ordered.size(), from, to);
        } catch (InterruptedException interrupted) {
            attempts.put(snapshot.provider(), new Attempt("RETRY_WAIT", from, to, now, lastSuccess,
                    clock.instant().plusSeconds(120), failures, 0));
            log.warn("Funding history interrupted: provider={}, fetchedCount=0, from={}, to={}", snapshot.provider(), from, to);
            throw interrupted;
        } catch (IOException | RuntimeException unavailable) {
            int count = Math.min(failures + 1, 16);
            long seconds = Math.min(21_600, 120L << Math.min(count - 1, 8));
            attempts.put(snapshot.provider(), new Attempt("RETRY_WAIT", from, to, now, lastSuccess,
                    clock.instant().plusSeconds(seconds), count, 0));
            log.warn("Funding history fetch failed: provider={}, fetchedCount=0, from={}, to={}", snapshot.provider(), from, to);
            // Live collection still succeeded. Keep raw Funding and independently valid price/OI.
        }
    }

    private boolean needsHistory(DerivativesSnapshot snapshot, Instant now) {
        var points = FundingIntervalPolicy.ordered(snapshot.funding(), snapshot.receivedAt());
        if (points == null || points.size() < MIN_HISTORY) return true;
        if (List.of("INSUFFICIENT_HISTORY", "GAPPED_SETTLEMENTS", "STALE_SETTLEMENT")
                .contains(policy.evaluate(snapshot, now).status())) return true;
        for (int i = 1; i < points.size(); i++) {
            if (policy.evaluatePair(snapshot.provider(), points.get(i - 1), points.get(i),
                    snapshot.fundingSchedules(), now).status().equals("GAPPED_SETTLEMENTS")) return true;
        }
        return false;
    }

    private static DerivativesSnapshot withFunding(DerivativesSnapshot snapshot, List<Point> points) {
        return new DerivativesSnapshot(snapshot.provider(), snapshot.receivedAt(), snapshot.source(), points, snapshot.openInterestBtc(),
                snapshot.pricesUsdt(), snapshot.openInterestBasis(), snapshot.fundingSchedules(), snapshot.fundingMetadataStatus());
    }

    public Status status(String provider, DerivativesEngine.Observation observation, Instant at) {
        return status(provider, observation, at, null);
    }

    public Status status(String provider, DerivativesEngine.Observation observation, Instant at,
            DerivativesContext.ProviderContext evaluated) {
        var attempt = attempts.get(provider);
        var snapshot = observation == null ? null : observation.snapshot();
        boolean enabled = observation != null && observation.enabled();
        var check = policy.evaluate(snapshot, at);
        boolean known = snapshot != null && !snapshot.receivedAt().isAfter(at);
        var points = known ? FundingIntervalPolicy.ordered(snapshot.funding(), snapshot.receivedAt()) : List.<Point>of();
        if (points == null) points = List.of();
        var latest = known ? snapshot.fundingSchedules().stream()
                .filter(s -> s.provider().equals(provider) && s.symbol().equals("BTCUSDT") && !s.receivedAt().isAfter(at))
                .max(Comparator.comparing(FundingSchedule::receivedAt)).orElse(null) : null;
        String state = !enabled ? "DISABLED" : attempt == null ? "PENDING" : attempt.state();
        String message = switch (state) {
            case "DISABLED" -> "해당 거래소의 자동 수집이 꺼져 있어요.";
            case "FETCHING" -> "최근 8일의 정산 이력을 거래소에서 조회하고 있어요.";
            case "FETCHED" -> "과거 정산 이력 조회를 마쳤어요. 주기 검증 결과는 아래에서 따로 확인해요.";
            case "RETRY_WAIT" -> "과거 정산 이력 조회에 실패해 자동 재시도를 기다려요. 수신된 현재 자료는 유지해요.";
            default -> "현재 자료 수집 후 과거 정산 이력을 자동 조회해요.";
        };
        String quality = evaluated != null ? evaluated.fundingQuality()
                : !enabled ? "DISABLED" : observation.error() != null ? "ERROR" : check.status();
        String reason = !enabled ? message : observation.error() != null ? "현재 수집·저장 상태를 확인해야 해요." : check.reason();
        if ("STALE".equals(quality)) reason = "현재 수집 자료의 신선도 기준을 넘어서 Funding 판단을 보류해요.";
        if ("ERROR".equals(quality)) reason = "현재 수집·저장 상태를 확인해야 해요.";
        if ("UNVERIFIED_INTERVAL".equals(quality)) reason = "정산값은 " + points.size()
                + "개 있지만, 해당 정산 구간의 주기 적용 기록이 부족해요. 과거 정산값 재조회만으로 주기 기록을 복원할 수는 없어요.";
        return new Status(provider, state, message, attempt == null ? null : attempt.attemptedAt(),
                attempt == null ? null : attempt.successAt(), "RETRY_WAIT".equals(state) ? attempt.nextAttemptAt() : null,
                attempt == null ? null : attempt.from(), attempt == null ? null : attempt.to(),
                attempt == null ? 0 : attempt.fetchedCount(), points.size(),
                points.size() < 2 ? null : points.get(points.size() - 2).at(), points.isEmpty() ? null : points.getLast().at(),
                latest == null ? null : latest.observedFrom(), latest == null ? null : latest.receivedAt(),
                latest == null ? null : latest.intervalMinutes(), quality, reason);
    }
}
