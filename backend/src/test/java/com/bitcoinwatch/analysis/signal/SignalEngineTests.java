package com.bitcoinwatch.analysis.signal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class SignalEngineTests {
    static final Instant AT = Instant.parse("2026-09-09T12:10:00Z");
    final SignalEngine engine = new SignalEngine(new TechnicalIndicatorEngine(), new SupportResistanceEngine());
    CompositeRegimeContext regime(String quality, String risk) {
        return new CompositeRegimeContext(AT, "same-snapshot", "composite-regime-v1.2", SignalEngine.MARKET,
                "UPTREND", risk, "UNKNOWN", quality, quality.equals("READY") ? 100 : 70, "fixture", "fixture", List.of(), List.of(), List.of(), null);
    }
    List<SignalEngine.Bar> bars() {
        var list = new ArrayList<SignalEngine.Bar>();
        Instant end = Instant.parse("2026-09-09T12:00:00Z");
        for (int i = 200; i > 0; i--) {
            var open = end.minusSeconds(i * 14400L);
            var price = BigDecimal.valueOf(1000 + (200 - i) * 2 + (i % 4 == 0 ? 5 : -3));
            list.add(new SignalEngine.Bar(new PriceBar(open, price, price.add(BigDecimal.TEN), price.subtract(BigDecimal.TEN), price, BigDecimal.valueOf(100)),
                    open.plusSeconds(14400), AT.minusSeconds(1), true));
        }
        return list;
    }
    @Test void deterministicBoundedScoreAndEvidenceSum() {
        var input = bars(); var context = regime("READY", "NO_ELEVATED_FLAG");
        var result = engine.evaluate(input, context);
        assertThat(result).isEqualTo(engine.evaluate(input, context));
        assertThat(result.score()).isBetween(0, 100);
        assertThat(result.technicalSubtotal()).isEqualTo(result.evidence().stream().mapToInt(SignalEngine.Evidence::points).sum());
        assertThat(result.mode()).isEqualTo("RESEARCH_PREVIEW");
        assertThat(result.evidence().stream().map(SignalEngine.Evidence::id).distinct()).hasSize(5);
    }
    @Test void missingOrGappedCandlesAreHeld() {
        var input = bars(); input.remove(100);
        var result = engine.evaluate(input, regime("READY", "NO_ELEVATED_FLAG"));
        assertThat(result.state()).isEqualTo("HELD"); assertThat(result.score()).isNull();
    }
    @Test void duplicateCandleCannotReplaceMissingInterval() {
        var input = bars(); input.set(100, input.get(99));
        assertThat(engine.evaluate(input, regime("READY", "NO_ELEVATED_FLAG")).state()).isEqualTo("HELD");
    }
    @Test void futureReceivedOrUnclosedInputsAreExcluded() {
        for (boolean closed : List.of(true, false)) {
            var input = bars(); var old = input.getLast();
            input.set(199, new SignalEngine.Bar(old.prices(), old.closeTime(), closed ? AT.plusSeconds(1) : old.receivedAt(), closed));
            assertThat(engine.evaluate(input, regime("READY", "NO_ELEVATED_FLAG")).score()).isNull();
        }
    }
    @Test void staleLatestCandleCannotProduceCurrentSignal() {
        var result = engine.evaluate(bars().subList(0, 199), regime("READY", "NO_ELEVATED_FLAG"));
        assertThat(result.quality()).isEqualTo("INSUFFICIENT_DATA");
    }
    @Test void incompleteUnknownRiskHoldsFinalScoreButKeepsTechnicalSubtotal() {
        var result = engine.evaluate(bars(), regime("PARTIAL", "PARTIAL_UNKNOWN"));
        assertThat(result.score()).isNull(); assertThat(result.technicalSubtotal()).isNotNull(); assertThat(result.state()).isEqualTo("HELD");
    }
    @Test void highRiskCapsScoreAndDoesNotChangeTechnicalPoints() {
        var input = bars();
        var normal = engine.evaluate(input, regime("READY", "NO_ELEVATED_FLAG"));
        var risky = engine.evaluate(input, regime("READY", "HIGH"));
        assertThat(risky.score()).isLessThanOrEqualTo(29); assertThat(risky.state()).isEqualTo("RISK");
        assertThat(risky.technicalSubtotal()).isEqualTo(normal.technicalSubtotal());
    }
    @Test void partialEvidenceCannotBecomeInterest() {
        var result = engine.evaluate(bars(), regime("PARTIAL", "CAUTION"));
        assertThat(result.score()).isLessThanOrEqualTo(59); assertThat(result.state()).isNotEqualTo("INTEREST");
    }
    @Test void unavailableRegimeHoldsEvenWithCompleteCandles() {
        assertThat(engine.evaluate(bars(), regime("INSUFFICIENT_DATA", "HIGH")).state()).isEqualTo("HELD");
    }
}
