package com.bitcoinwatch.analysis.timing;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Detects fixed-decimal precision changing an alt rule's decision; never substitutes scaled prices in the output. */
public final class AltRulePrecisionGuard {
    private final TrendStateEngine trend;
    private final TimingEngine timing;
    public AltRulePrecisionGuard(TrendStateEngine trend, TimingEngine timing) { this.trend = trend; this.timing = timing; }
    public record Review(Map<String, List<TrendStateEngine.Candle>> series, Set<String> heldTimeframes, Map<String, String> reasons) { }

    public Review inspect(String market, Map<String, List<TrendStateEngine.Candle>> input, Instant at) {
        var kept = new LinkedHashMap<>(input);
        var reference = new LinkedHashMap<String, List<TrendStateEngine.Candle>>();
        input.forEach((tf, bars) -> reference.put(tf, scaled(bars)));
        var held = new LinkedHashSet<String>();
        var reasons = new LinkedHashMap<String, String>();
        for (var tf : AltRuleHistoryService.FRAMES) {
            if (input.getOrDefault(tf.code(), List.of()).stream().anyMatch(c -> invalid(c, tf))) {
                held.add(tf.code()); kept.remove(tf.code()); reference.remove(tf.code());
                reasons.put(tf.code(), "원자료 검증 실패: 가격·거래량 또는 UTC 마감봉 경계가 유효하지 않아 수집 자료를 분석에서 제외했어요.");
            }
        }
        // A held higher timeframe must also disappear from lower-timeframe entry context.
        for (int pass = 0; pass < 4; pass++) {
            var actualTrend = trend.analyze(kept, at);
            var referenceTrend = trend.analyze(reference, at);
            var newlyHeld = new LinkedHashSet<String>();
            for (var tf : AltRuleHistoryService.FRAMES) {
                if (held.contains(tf.code())) continue;
                var actual = evidence(actualTrend, tf.code());
                var expected = evidence(referenceTrend, tf.code());
                boolean sameTrend = Objects.equals(actual.score(), expected.score()) && actual.status().equals(expected.status())
                        && actual.contributions().stream().map(c -> List.of(c.id(), c.points() == null ? "missing" : c.points().toString())).toList()
                        .equals(expected.contributions().stream().map(c -> List.of(c.id(), c.points() == null ? "missing" : c.points().toString())).toList());
                if (!sameTrend || !sameTiming(evaluate(market, tf, kept, actualTrend, at), evaluate(market, tf, reference, referenceTrend, at)))
                    newlyHeld.add(tf.code());
            }
            if (newlyHeld.isEmpty()) break;
            newlyHeld.forEach(tf -> { kept.remove(tf); reference.remove(tf); });
            newlyHeld.forEach(tf -> reasons.put(tf, "가격 계산 정밀도 검증 실패: 가격 단위를 확대한 참조 계산과 판단이 달라 수집 자료를 분석에서 제외했어요."));
            held.addAll(newlyHeld);
        }
        return new Review(Map.copyOf(kept), Set.copyOf(held), Map.copyOf(reasons));
    }

    private boolean invalid(TrendStateEngine.Candle c, CandleTimeframe tf) {
        var p = c.bar();
        return p.open().signum() <= 0 || p.high().signum() <= 0 || p.low().signum() <= 0 || p.close().signum() <= 0 || p.volume().signum() < 0
                || p.high().compareTo(p.low()) < 0 || p.high().compareTo(p.open()) < 0 || p.high().compareTo(p.close()) < 0
                || p.low().compareTo(p.open()) > 0 || p.low().compareTo(p.close()) > 0
                || !tf.floorOpenTime(p.openTime()).equals(p.openTime()) || !tf.nextOpenTime(p.openTime()).equals(c.closeTime());
    }

    private List<TrendStateEngine.Candle> scaled(List<TrendStateEngine.Candle> bars) {
        BigDecimal price = bars.stream().map(c -> c.bar().close().abs()).filter(p -> p.signum() > 0).min(BigDecimal::compareTo).orElse(BigDecimal.ONE);
        int shift = Math.max(0, 4 - (price.precision() - price.scale() - 1));
        // Candle decimal values are bounded at ingress in normal operation; avoid arithmetic amplification of corrupt caches.
        shift = Math.min(shift, 100);
        final int power = shift;
        return bars.stream().map(c -> new TrendStateEngine.Candle(new PriceBar(c.bar().openTime(),
                c.bar().open().scaleByPowerOfTen(power), c.bar().high().scaleByPowerOfTen(power), c.bar().low().scaleByPowerOfTen(power),
                c.bar().close().scaleByPowerOfTen(power), c.bar().volume()), c.closeTime(), c.closed(), c.receivedAt())).toList();
    }

    private TimingEngine.Result evaluate(String market, CandleTimeframe tf, Map<String, List<TrendStateEngine.Candle>> input,
            TrendStateResult state, Instant at) {
        var higher = evidence(state, tf == CandleTimeframe.HOUR_4 ? "1d" : "1w");
        var context = new TimingEngine.Context(higher.timeframe(), higher.status(), higher.score(), higher.asOf());
        var bars = input.getOrDefault(tf.code(), List.of()).stream()
                .map(c -> new TimingEngine.Bar(c.bar(), c.closeTime(), c.receivedAt(), c.closed())).toList();
        return timing.evaluate(market, tf, bars, context, at);
    }
    private TrendStateResult.TimeframeEvidence evidence(TrendStateResult state, String timeframe) {
        return state.timeframes().stream().filter(e -> timeframe.equals(e.timeframe())).findFirst().orElseThrow();
    }
    private boolean sameTiming(TimingEngine.Result a, TimingEngine.Result b) {
        return a.quality().equals(b.quality()) && a.state().equals(b.state()) && Objects.equals(a.score(), b.score())
                && Objects.equals(a.entryScore(), b.entryScore()) && Objects.equals(a.exitScore(), b.exitScore())
                && Objects.equals(a.rawEntryScore(), b.rawEntryScore()) && a.parts().equals(b.parts()) && a.blockers().equals(b.blockers());
    }
}
