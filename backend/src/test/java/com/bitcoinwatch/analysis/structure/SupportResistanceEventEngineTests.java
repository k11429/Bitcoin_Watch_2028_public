package com.bitcoinwatch.analysis.structure;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SupportResistanceEventEngineTests {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private final SupportResistanceEngine zones = new SupportResistanceEngine();
    private final TechnicalIndicatorEngine indicators = new TechnicalIndicatorEngine();
    private final SupportResistanceEventEngine engine = new SupportResistanceEventEngine(zones, indicators);

    @Test void supportReviewCounterexampleSurvivesCandidateRemovalAndKeepsFirstCrossingBoundary() {
        var bars = support();
        var initial = zones.analyze(bars.stream().map(SupportResistanceEventEngine.Candle::bar).toList(),
                indicators.calculate(bars.stream().map(SupportResistanceEventEngine.Candle::bar).toList()), t -> t.plusSeconds(3600));
        assertThat(initial.supports().getFirst().lower()).isEqualByComparingTo("95.65");
        assertThat(initial.supports().getFirst().upper()).isEqualByComparingTo("96.35");
        bars.add(candle(5, 94, 94.5, 93.5));
        var one = analyze(bars, List.of());
        assertThat(one).hasSize(1);
        assertThat(one.getFirst().state()).isEqualTo("BREAK");
        assertThat(one.getFirst().pivotConfirmedAt()).isEqualTo(START.plusSeconds(5 * 3600));
        assertThat(one.getFirst().occurredAt()).isEqualTo(START.plusSeconds(6 * 3600));
        bars.add(candle(6, 93, 93.5, 92.5));
        var two = analyze(bars, one);
        assertThat(two).hasSize(1);
        assertThat(two.getFirst().state()).isEqualTo("CONFIRMED");
        assertThat(two.getFirst().confirmedAt()).isEqualTo(START.plusSeconds(7 * 3600));
        assertThat(two.getFirst().id()).isEqualTo(one.getFirst().id());
        assertThat(two.getFirst().lower()).isEqualByComparingTo("95.65");
        var latest = bars.stream().map(SupportResistanceEventEngine.Candle::bar).toList();
        assertThat(zones.analyze(latest, indicators.calculate(latest), t -> t.plusSeconds(3600)).supports()).isEmpty();
        assertThat(analyze(bars, two)).isEqualTo(two);
    }

    @Test void symmetricResistanceBreakoutIsKeptSeparately() {
        var bars = support().stream().map(c -> new SupportResistanceEventEngine.Candle(
                new PriceBar(c.bar().openTime(), mirror(c.bar().open()), mirror(c.bar().low()),
                        mirror(c.bar().high()), mirror(c.bar().close()), BigDecimal.TEN), c.closeTime(), true, c.receivedAt())).toList();
        var rising = new ArrayList<>(bars);
        rising.add(candle(5, 106, 106.5, 105.5)); rising.add(candle(6, 107, 107.5, 106.5));
        var result = analyze(rising, List.of());
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().type()).isEqualTo(ZoneType.RESISTANCE);
        assertThat(result.getFirst().state()).isEqualTo("CONFIRMED");
        assertThat(result.getFirst().lower()).isEqualByComparingTo("103.65");
        assertThat(result.getFirst().upper()).isEqualByComparingTo("104.35");
    }

    @Test void openOrFutureReceivedCandlesCannotCreateOrConfirmAnEvent() {
        var bars = support();
        var open = candle(5, 94, 94.5, 93.5);
        bars.add(new SupportResistanceEventEngine.Candle(open.bar(), open.closeTime(), false, open.receivedAt()));
        assertThat(analyze(bars, List.of())).isEmpty();
        bars.set(5, open);
        var future = candle(6, 93, 93.5, 92.5);
        bars.add(new SupportResistanceEventEngine.Candle(future.bar(), future.closeTime(), true, START.plusSeconds(999999)));
        assertThat(analyze(bars, List.of()).getFirst().state()).isEqualTo("BREAK");
    }

    @Test void gapCannotCreateAFirstCrossingOrConfirmAcrossMissingCandle() {
        var bars = support(); bars.add(candle(6, 94, 94.5, 93.5));
        assertThat(analyze(bars, List.of())).isEmpty();
        bars = support(); bars.add(candle(5, 94, 94.5, 93.5)); bars.add(candle(7, 93, 93.5, 92.5));
        var result = analyze(bars, List.of());
        assertThat(result.getFirst().state()).isEqualTo("BREAK");
        assertThat(result.getFirst().confirmedAt()).isNull();
        assertThat(result.getFirst().quality()).isEqualTo("MISSING_CANDLES");
    }

    @Test void reentryInvalidatesAndOnlyFreshCrossingRearms() {
        var bars = support(); bars.add(candle(5, 94, 94.5, 93.5)); bars.add(candle(6, 93, 93.5, 92.5));
        var confirmed = analyze(bars, List.of());
        bars.add(candle(7, 97, 97.5, 96.5));
        var reset = analyze(bars, confirmed);
        assertThat(reset.getFirst().state()).isEqualTo("INVALIDATED");
        assertThat(reset.getFirst().invalidatedAt()).isEqualTo(START.plusSeconds(8 * 3600));
        bars.add(candle(8, 92, 92.5, 91.5));
        var crossedAgain = analyze(bars, reset);
        assertThat(crossedAgain.stream().filter(e -> e.zoneId().equals(confirmed.getFirst().zoneId())).toList()).hasSize(2);
        assertThat(crossedAgain.stream().map(SupportResistanceEvent::id).distinct().count()).isEqualTo(crossedAgain.size());
    }

    @Test void trackedWindowExpiryDoesNotErasePriorConfirmationOrPretendMarketInvalidation() {
        var bars = support(); bars.add(candle(5, 94, 94.5, 93.5)); bars.add(candle(6, 93, 93.5, 92.5));
        var confirmed = analyze(bars, List.of());
        var expired = analyze(bars.subList(3, bars.size()), confirmed).getFirst();
        assertThat(expired.state()).isEqualTo("EXPIRED");
        assertThat(expired.confirmedAt()).isEqualTo(confirmed.getFirst().confirmedAt());
        assertThat(expired.invalidatedAt()).isNull();
        assertThat(expired.explanation()).contains("시장", "뜻은 아닙니다");
    }

    @Test void reentryBetweenLowerBoundaryAndMidpointStillRearmsTheFrozenSupport() {
        var bars = support(); bars.add(candle(5, 94, 94.5, 93.5));
        var first = analyze(bars, List.of());
        bars.add(candle(6, 95.8, 96, 95.7));
        var reset = analyze(bars, first);
        assertThat(reset.getFirst().state()).isEqualTo("INVALIDATED");
        bars.add(candle(7, 95, 95.2, 94.8));
        var repeated = analyze(bars, reset).stream().filter(e -> e.zoneId().equals(first.getFirst().zoneId())).toList();
        assertThat(repeated).hasSize(2);
        assertThat(repeated.getFirst().state()).isEqualTo("BREAK");
        assertThat(repeated.getFirst().lower()).isEqualByComparingTo("95.65");
        assertThat(repeated.getFirst().zoneVersion()).isEqualTo(first.getFirst().zoneVersion());
    }

    @Test void rollingFirstPivotOutOfAMultiPivotClusterCannotRenameAnOldCrossingIntoANewEvent() {
        var bars = support(); bars.add(candle(5, 97, 97.5, 96.5)); bars.add(candle(6, 96.6, 97.1, 96.1));
        bars.add(candle(7, 97, 97.5, 96.5)); bars.add(candle(8, 97, 97.5, 96.5));
        bars.add(candle(9, 94, 94.5, 93.5)); bars.add(candle(10, 93, 93.5, 92.5));
        var first = analyze(bars, List.of());
        assertThat(first).hasSize(1);
        assertThat(first.getFirst().zonePivotTimes()).contains(START.plusSeconds(2 * 3600), START.plusSeconds(6 * 3600));
        var rolled = analyze(bars.subList(3, bars.size()), first);
        assertThat(rolled).hasSize(1);
        assertThat(rolled.getFirst().id()).isEqualTo(first.getFirst().id());
        assertThat(rolled.getFirst().lower()).isEqualByComparingTo(first.getFirst().lower());
        assertThat(rolled.getFirst().state()).isEqualTo("EXPIRED");
    }

    @Test void replayAndLateReceiptNeverPretendTheServerDetectedAnEventAtItsMarketTime() {
        var bars = support(); bars.add(candle(5, 94, 94.5, 93.5)); bars.add(candle(6, 93, 93.5, 92.5));
        var result = analyze(bars, List.of()).getFirst();
        assertThat(result.historicalReconstruction()).isTrue();
        assertThat(result.firstDetectedAt()).isAfter(result.occurredAt());
        assertThat(result.evidenceAvailableAt()).isEqualTo(result.occurredAt());
        assertThat(analyze(bars, List.of(result)).getFirst().firstDetectedAt()).isEqualTo(result.firstDetectedAt());
    }

    @Test void revisedTriggerPreservesOriginalEvidenceAndPausesConfirmation() {
        var bars = support(); bars.add(candle(5, 94, 94.5, 93.5));
        var first = analyze(bars, List.of()); bars.set(5, candle(5, 97, 97.5, 96.5));
        var revised = analyze(bars, first).getFirst();
        assertThat(revised.quality()).isEqualTo("REVISED_CANDLE");
        assertThat(revised.crossingClose()).isEqualByComparingTo("94");
        assertThat(revised.lower()).isEqualByComparingTo("95.65");
    }

    private List<SupportResistanceEvent> analyze(List<SupportResistanceEventEngine.Candle> bars, List<SupportResistanceEvent> prior) {
        return engine.analyze("BINANCE_SPOT", "BTCUSDT", "1h", bars, prior, t -> t.plusSeconds(3600), START.plusSeconds(20 * 3600));
    }
    private BigDecimal mirror(BigDecimal value) { return BigDecimal.valueOf(200).subtract(value); }
    private ArrayList<SupportResistanceEventEngine.Candle> support() {
        return new ArrayList<>(List.of(candle(0, 97, 97.5, 96.5), candle(1, 97, 97.5, 96.5),
                candle(2, 96.5, 97, 96), candle(3, 97, 97.5, 96.5), candle(4, 97, 97.5, 96.5)));
    }
    private SupportResistanceEventEngine.Candle candle(int index, double close, double high, double low) {
        Instant open = START.plusSeconds(index * 3600L), end = open.plusSeconds(3600);
        return new SupportResistanceEventEngine.Candle(new PriceBar(open, BigDecimal.valueOf(close), BigDecimal.valueOf(high),
                BigDecimal.valueOf(low), BigDecimal.valueOf(close), BigDecimal.TEN), end, true, end);
    }
}
