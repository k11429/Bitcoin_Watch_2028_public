package com.bitcoinwatch.market.derivatives;

import com.bitcoinwatch.market.history.MarketHistoryStore;
import com.bitcoinwatch.market.history.MarketHistoryStore.ObservationVersion;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/** Endpoint comparisons for exploration, deliberately excluded from immutable analysis publications. */
@Service
public class DerivativesWindowsService {
    public static final List<String> WINDOWS = List.of("5m", "15m", "1h", "4h", "24h", "7d");
    private static final List<Duration> DURATIONS = List.of(Duration.ofMinutes(5), Duration.ofMinutes(15),
            Duration.ofHours(1), Duration.ofHours(4), Duration.ofDays(1), Duration.ofDays(7));
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private final DerivativesService derivatives;
    private final FundingQuoteService quotes;
    private final FundingQuoteStore quoteStore;
    private final MarketHistoryStore history;
    private final DerivativesProperties properties;
    private final Clock clock;

    public DerivativesWindowsService(DerivativesService derivatives, FundingQuoteService quotes, FundingQuoteStore quoteStore,
            MarketHistoryStore history, DerivativesProperties properties, Clock marketDataClock) {
        this.derivatives = derivatives; this.quotes = quotes; this.quoteStore = quoteStore;
        this.history = history; this.properties = properties; this.clock = marketDataClock;
    }
    public record Window(String window, String status, BigDecimal change, String unit, Instant currentAt, Instant baselineAt) { }
    public record Oi(String status, Instant currentAt, BigDecimal quantityBtc, BigDecimal notionalUsdt, String basis, List<Window> windows) { }
    public record Live(String status, Instant currentAt, BigDecimal ratePercent, Instant nextFundingAt,
            Integer intervalMinutes, String source, List<Window> windows) { }
    public record Settlement(Instant at, BigDecimal ratePercent) { }
    public record Settled(String status, String intervalQuality, BigDecimal previousChangePp, boolean truncated,
            int observed24h, List<Settlement> history7d) { }
    public record Provider(String provider, String symbol, String source, Oi oi, Live live, Settled settled) { }
    public record Report(String version, Instant asOf, boolean appliedToRegime, List<Provider> providers) { }

    public Report report() {
        var asOf = clock.instant();
        var captured = derivatives.captureAt(asOf);
        var live = quotes.capture();
        return new Report("derivatives-windows-v1", asOf, false, captured.context().providers().stream().map(p -> {
            var snapshot = captured.snapshots().get(p.provider());
            Oi oi; Settled settled;
            try { oi = oi(p, snapshot, asOf); }
            catch (RuntimeException failed) { oi = emptyOi("STORAGE_ERROR"); }
            try { settled = settled(p, snapshot, asOf); }
            catch (RuntimeException failed) { settled = new Settled("STORAGE_ERROR", p.fundingQuality(), null, false, 0, List.of()); }
            Live quote;
            try { quote = live(p.provider(), live.get(p.provider()), asOf); }
            catch (RuntimeException failed) { quote = emptyLive("STORAGE_ERROR"); }
            return new Provider(p.provider(), "BTCUSDT", snapshot == null ? null : snapshot.source(), oi, quote, settled);
        }).toList());
    }
    private Oi oi(DerivativesContext.ProviderContext context, DerivativesSnapshot snapshot, Instant asOf) {
        if (snapshot == null) return emptyOi(context.status());
        var points = FundingIntervalPolicy.ordered(snapshot.openInterestBtc(), asOf);
        if (points == null || points.isEmpty()) return emptyOi("INSUFFICIENT_DATA");
        var current = points.getLast();
        String status = sourceStatus(context, snapshot, asOf);
        if ("READY".equals(status) && current.at().plus(Duration.ofMinutes(15)).isBefore(asOf)) status = "STALE";
        if (current.value().signum() <= 0) status = "INVALID_VALUE";
        var price = snapshot.pricesUsdt().stream().filter(p -> p.at().equals(current.at()) && p.value().signum() > 0).findFirst();
        var notional = price.map(p -> p.value().multiply(current.value(), MathContext.DECIMAL128)).orElse(null);
        if (!status.equals("READY")) return new Oi(status, current.at(), current.value(), notional,
                snapshot.openInterestBasis(), unavailable(status, "%", current.at()));
        // Each baseline is fetched at its own exact time. Never take the newest 500 OI points for a seven-day comparison.
        var anchorRows = history.observations("OPEN_INTEREST_BTC", snapshot.provider(), "BTCUSDT", current.at(), current.at(), asOf, 500);
        var anchors = anchorRows.stream().filter(r -> series(r, snapshot, "BTC", snapshot.openInterestBasis())
                && r.value().compareTo(current.value()) == 0).toList();
        if (anchors.size() != 1 || anchorRows.size() >= 500) return new Oi("SERIES_CHANGED", current.at(), current.value(), notional,
                snapshot.openInterestBasis(), unavailable("SERIES_CHANGED", "%", current.at()));
        var windows = new java.util.ArrayList<Window>();
        for (int i = 0; i < WINDOWS.size(); i++) {
            var target = current.at().minus(DURATIONS.get(i));
            var rows = history.observations("OPEN_INTEREST_BTC", snapshot.provider(), "BTCUSDT", target, target, asOf, 500);
            var same = rows.stream().filter(r -> series(r, snapshot, "BTC", snapshot.openInterestBasis())).toList();
            String quality = rows.isEmpty() ? "INSUFFICIENT_HISTORY" : same.size() != 1 || rows.size() >= 500 ? "SERIES_CHANGED" : "READY";
            var baseline = same.size() == 1 ? same.getFirst() : null;
            if (baseline != null && baseline.value().signum() <= 0) quality = "INVALID_VALUE";
            BigDecimal change = quality.equals("READY") ? percentChange(current.value(), baseline.value()) : null;
            windows.add(new Window(WINDOWS.get(i), quality, change, "%", current.at(), baseline == null ? null : baseline.end()));
        }
        return new Oi("READY", current.at(), current.value(), notional, snapshot.openInterestBasis(), List.copyOf(windows));
    }
    private static boolean series(ObservationVersion row, DerivativesSnapshot snapshot, String unit, String basis) {
        return row.unit().equals(unit) && row.definitionVersion().equals("derivatives-observation-v1")
                && Objects.equals(row.basis(), basis) && Objects.equals(row.source(), snapshot.source());
    }
    static BigDecimal percentChange(BigDecimal current, BigDecimal baseline) {
        return current.subtract(baseline).multiply(HUNDRED).divide(baseline, MathContext.DECIMAL128);
    }
    private String sourceStatus(DerivativesContext.ProviderContext context, DerivativesSnapshot snapshot, Instant asOf) {
        if (context.status().equals("DISABLED") || context.status().equals("ERROR")) return context.status();
        if (snapshot.receivedAt().isAfter(asOf)) return "WAITING";
        return snapshot.receivedAt().plus(properties.staleAfter()).isBefore(asOf) ? "STALE" : "READY";
    }
    private Live live(String provider, FundingQuoteStore.State state, Instant asOf) {
        if (state == null) return emptyLive(quotes.enabled(provider) ? "WAITING" : "DISABLED");
        if ("DISABLED".equals(state.status())) return emptyLive("DISABLED");
        var current = state.quote();
        if (current == null) return emptyLive(state.status() == null ? "WAITING" : state.status());
        if (current.receivedAt().isAfter(asOf) || current.observedAt().isAfter(asOf)) return emptyLive("WAITING");
        String status = state.status() == null ? "WAITING" : state.status().equals("SUCCESS") ? "READY" : state.status();
        if (status.equals("READY") && (current.receivedAt().plus(properties.staleAfter()).isBefore(asOf)
                || current.observedAt().plus(properties.staleAfter()).isBefore(asOf) || !current.nextFundingAt().isAfter(asOf))) status = "STALE";
        List<Window> windows;
        if (!status.equals("READY")) windows = unavailable(status, "%p", current.observedAt());
        else {
            var result = new java.util.ArrayList<Window>();
            for (int i = 0; i < WINDOWS.size(); i++) {
                var target = current.observedAt().minus(DURATIONS.get(i));
                var baseline = quoteStore.before(provider, target, asOf).orElse(null);
                result.add(quoteWindow(WINDOWS.get(i), current, baseline, target));
            }
            windows = List.copyOf(result);
        }
        return new Live(status, current.observedAt(), current.rate().multiply(HUNDRED), current.nextFundingAt(),
                current.intervalMinutes(), current.source(), windows);
    }
    static Window quoteWindow(String window, FundingQuote current, FundingQuote baseline, Instant target) {
        String status = "READY";
        if (baseline == null || baseline.observedAt().isAfter(target)
                || baseline.observedAt().isBefore(target.minusSeconds(120))) status = "INSUFFICIENT_HISTORY";
        else if (!baseline.source().equals(current.source()) || !baseline.provider().equals(current.provider())) status = "SERIES_CHANGED";
        else if (!baseline.nextFundingAt().isAfter(baseline.observedAt())
                || baseline.receivedAt().isAfter(baseline.observedAt().plusSeconds(180))) status = "STALE_BASELINE";
        else if (current.intervalMinutes() != null && baseline.intervalMinutes() != null
                && !current.intervalMinutes().equals(baseline.intervalMinutes())) status = "INTERVAL_CHANGED";
        else if (!current.nextFundingAt().equals(baseline.nextFundingAt())) {
            status = current.intervalMinutes() == null || baseline.intervalMinutes() == null ? "INTERVAL_UNKNOWN" : "ROUND_CHANGED";
        } else if (current.intervalMinutes() == null || baseline.intervalMinutes() == null) status = "SAME_ROUND_UNVERIFIED";
        boolean usable = List.of("READY", "ROUND_CHANGED", "SAME_ROUND_UNVERIFIED").contains(status);
        return new Window(window, status, usable ? current.rate().subtract(baseline.rate()).multiply(HUNDRED) : null,
                "%p", current.observedAt(), baseline == null ? null : baseline.observedAt());
    }
    private Settled settled(DerivativesContext.ProviderContext context, DerivativesSnapshot snapshot, Instant asOf) {
        if (snapshot == null) return new Settled(context.status(), context.fundingQuality(), null, false, 0, List.of());
        var rows = history.observations("FUNDING_RATE", snapshot.provider(), "BTCUSDT", asOf.minus(Duration.ofDays(7)), asOf, asOf, 500);
        var selected = rows.stream().filter(r -> series(r, snapshot, "ratio", "settled-rate")).toList();
        var points = FundingIntervalPolicy.ordered(selected.stream().map(r -> new DerivativesSnapshot.Point(r.end(), r.value())).toList(), asOf);
        if (points == null) return new Settled("SERIES_CHANGED", context.fundingQuality(), null, false, 0, List.of());
        BigDecimal change = null;
        if (points.size() >= 2 && context.fundingQuality().equals("READY")) {
            var latest = points.getLast(); var previous = points.get(points.size() - 2);
            if (new FundingIntervalPolicy().evaluatePair(snapshot.provider(), previous, latest, snapshot.fundingSchedules(), asOf).ready())
                change = latest.value().subtract(previous.value()).multiply(HUNDRED);
        }
        int count = (int) points.stream().filter(p -> p.at().isAfter(asOf.minus(Duration.ofDays(1)))).count();
        var display = points.reversed().stream().map(p -> new Settlement(p.at(), p.value().multiply(HUNDRED))).toList();
        return new Settled(sourceStatus(context, snapshot, asOf), context.fundingQuality(), change, rows.size() >= 500, count, display);
    }
    private static List<Window> unavailable(String status, String unit, Instant currentAt) {
        return WINDOWS.stream().map(w -> new Window(w, status, null, unit, currentAt, null)).toList();
    }
    private static Oi emptyOi(String status) { return new Oi(status, null, null, null, null, unavailable(status, "%", null)); }
    private static Live emptyLive(String status) { return new Live(status, null, null, null, null, null, unavailable(status, "%p", null)); }
}
