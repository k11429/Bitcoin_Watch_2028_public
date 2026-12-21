package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.analysis.timing.RangeReboundEngine;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Describes the trades already chosen by the simulator; never influences an order. */
public final class BacktestDiagnostics {
    public static final String VERSION = "btc-backtest-diagnostics-v1";
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ONE = BigDecimal.ONE, HUNDRED = new BigDecimal("100");

    public record Reason(String label, Integer entryPoints, Integer exitPoints, String detail) {}
    public record Metric(String label, BigDecimal value, String unit) {}
    public record Decision(String rule, String state, Instant candleThrough, Integer trendScore,
            Integer entryScore, Integer exitScore, List<Reason> reasons, List<Metric> metrics, List<String> blockers) {}
    public record TradeAnalysis(Instant valuedAt, long holdingSeconds, double rawEntryPrice, double rawEndPrice,
            double grossReturnPercent, double slippageImpactPp, double feeImpactPp, double costImpactPp,
            double startingEquity, double endingEquity, double contributionPp, Decision entry, Decision exit, RangeTrade range) {
        public TradeAnalysis(Instant valuedAt, long holdingSeconds, double rawEntryPrice, double rawEndPrice,
                double grossReturnPercent, double slippageImpactPp, double feeImpactPp, double costImpactPp,
                double startingEquity, double endingEquity, double contributionPp, Decision entry, Decision exit) {
            this(valuedAt,holdingSeconds,rawEntryPrice,rawEndPrice,grossReturnPercent,slippageImpactPp,feeImpactPp,costImpactPp,
                    startingEquity,endingEquity,contributionPp,entry,exit,null);
        }
    }
    /** Frozen at entry; neither subsequent bands nor current price can move the target/stop. */
    public record RangeTrade(String ruleVersion, BigDecimal target, BigDecimal stop, int holdingBars, int maxHoldingBars) {}
    public record CashInterval(Instant from, Instant through, double fromPrice, double throughPrice,
            double priceChangePercent, String ending) {}
    public record Analysis(String version, double grossReturnPercent, double slippageImpactPp,
            double feeImpactPp, double costImpactPp, List<CashInterval> cashIntervals) {}

    private BacktestDiagnostics() {}

    static Decision decision(String id, BacktestEngine.Signal signal, Instant at) {
        var reasons = new ArrayList<Reason>();
        var metrics = new ArrayList<Metric>();
        if (id.equals("hold")) {
            reasons.add(new Reason("동일 기간 보유 기준", null, null, "평가 시작 시가에 한 번 매수하고 종료 종가까지 보유해요."));
            return new Decision(id, "HOLD", at, null, null, null, List.copyOf(reasons), List.of(), List.of());
        }
        TimingEngine.Result timing = signal.timingEvidence();
        TrendStateResult.TimeframeEvidence trend = signal.trendEvidence();
        if (id.equals("range")) {
            var range=signal.rangeEvidence();
            if(range==null)return new Decision(id,"HELD",at,null,null,null,List.of(),List.of(),List.of("횡보장 반등의 판단 근거가 없어요."));
            reasons.add(new Reason("횡보장 반등 계산 버전",null,null,range.ruleVersion()));
            range.checks().forEach(check->reasons.add(new Reason(check.label(),null,null,(check.passed()?"충족":"미충족")+" · "+check.detail())));
            var m=range.metrics();
            if(m!=null){
                metric(metrics,"판단 종가",m.price(),"PRICE");metric(metrics,"직전 종가",m.previousClose(),"PRICE");
                metric(metrics,"관측 중심선",m.center(),"PRICE");metric(metrics,"관측 밴드 하단",m.lower(),"PRICE");
                metric(metrics,"관측 밴드 상단",m.upper(),"PRICE");metric(metrics,"기준 ATR14",m.atr(),"PRICE");
                metric(metrics,"변동폭 대비 기울기",m.normalizedSlope(),"MULTIPLE");metric(metrics,"방향 효율",m.efficiencyRatio(),"MULTIPLE");
                metric(metrics,"박스 저점",m.boxLow(),"PRICE");metric(metrics,"박스 고점",m.boxHigh(),"PRICE");
                metric(metrics,"ATR 대비 박스 폭",m.boxWidthAtr(),"MULTIPLE");metric(metrics,"무효화 참고선",m.invalidation(),"PRICE");
                metric(metrics,"중심선 거리 / 무효화 거리",m.roomRiskRatio(),"MULTIPLE");
                metric(metrics,"평균선 왕복 횟수",BigDecimal.valueOf(m.rangeCrossings()),"COUNT");
            }
            return new Decision(id,range.state(),at,null,null,null,List.copyOf(reasons),List.copyOf(metrics),range.blockers());
        }
        if (id.equals("trend")) {
            if (trend != null) {
                trend.contributions().forEach(p -> reasons.add(new Reason(p.label(), p.points(), null, p.explanation())));
                metric(metrics, "판단 종가", trend.close(), "PRICE");
            }
            return new Decision(id, "TREND", at, signal.trendScore(), null, null, List.copyOf(reasons),
                    List.copyOf(metrics), trend == null ? List.of() : trend.warnings());
        }
        if (timing != null) {
            timing.parts().forEach(p -> reasons.add(new Reason(p.label(), p.entry(), p.exit(), p.detail())));
            var m = timing.metrics();
            if (m != null) {
                metric(metrics, "판단 종가", m.price(), "PRICE");
                metric(metrics, "EMA20", m.ema20(), "PRICE");
                metric(metrics, "직전 20봉 저점", m.priorLow(), "PRICE");
                metric(metrics, "직전 20봉 고점", m.priorHigh(), "PRICE");
                metric(metrics, "이전 RSI", m.previousRsi(), "POINT");
                metric(metrics, "현재 RSI", m.rsi(), "POINT");
                metric(metrics, "이전 MACD 히스토그램", m.previousMacdHistogram(), "PRICE");
                metric(metrics, "현재 MACD 히스토그램", m.macdHistogram(), "PRICE");
                metric(metrics, "평균 대비 거래량", m.volumeRatio(), "MULTIPLE");
            }
            if (timing.context() != null && timing.context().score() != null)
                metric(metrics, timing.context().timeframe() + " 확인 방향 점수", BigDecimal.valueOf(timing.context().score()), "POINT");
        }
        return new Decision(id, signal.state(), at, null, timing == null ? null : timing.entryScore(),
                timing == null ? null : timing.exitScore(), List.copyOf(reasons), List.copyOf(metrics),
                timing == null ? List.of() : timing.blockers());
    }

    private static void metric(List<Metric> metrics, String label, BigDecimal value, String unit) {
        if (value != null) metrics.add(new Metric(label, value, unit));
    }

    static Decision rangeExit(BacktestEngine.Signal signal, Instant at, String reason, BigDecimal close,
            BigDecimal target, BigDecimal stop, int holdingBars) {
        var observed=decision("range",signal,at);
        var reasons=new ArrayList<>(observed.reasons());
        reasons.add(new Reason("관측 상태",null,null,observed.state()));
        reasons.add(new Reason("실제 청산 결정",null,null,switch(reason){
            case "RANGE_STOP"->"마감 종가가 진입 때 고정한 무효화선 이하라 다음 봉 시가에 청산해요. 무효화선 가격 체결을 보장하지 않아요.";
            case "RANGE_TARGET"->"마감 종가가 진입 때 고정한 중심선 이상이라 다음 봉 시가에 청산해요. 이후 중심선으로 목표를 옮기지 않아요.";
            case "RANGE_INVALIDATED"->"새 마감 관측의 박스 조건이 사라지거나 범위를 이탈해 다음 봉 시가에 청산해요.";
            case "RANGE_TIMEOUT"->"진입 봉부터 10개 봉이 마감돼 다음 봉 시가에 청산해요. 자료 보류 중에도 고정 시간 제한을 유지해요.";
            default->throw new IllegalArgumentException("Unknown range exit reason");
        }));
        var metrics=new ArrayList<>(observed.metrics());
        metric(metrics,"청산 판단 종가",close,"PRICE");metric(metrics,"진입 때 고정한 목표 중심선",target,"PRICE");
        metric(metrics,"진입 때 고정한 무효화선",stop,"PRICE");metric(metrics,"마감된 보유 봉 수",BigDecimal.valueOf(holdingBars),"COUNT");
        return new Decision("range",reason,at,null,null,null,List.copyOf(reasons),List.copyOf(metrics),observed.blockers());
    }

    static RangeTrade rangeTrade(BigDecimal target,BigDecimal stop,int holdingBars){
        return new RangeTrade(RangeReboundEngine.VERSION,target,stop,holdingBars,10);
    }

    static TradeAnalysis trade(Instant entryAt, Instant valuedAt, BigDecimal rawEntry, BigDecimal rawEnd,
            BigDecimal slip, BigDecimal basis, BigDecimal ending, Decision entry, Decision exit) {
        return trade(entryAt,valuedAt,rawEntry,rawEnd,slip,basis,ending,entry,exit,null);
    }
    static TradeAnalysis trade(Instant entryAt, Instant valuedAt, BigDecimal rawEntry, BigDecimal rawEnd,
            BigDecimal slip, BigDecimal basis, BigDecimal ending, Decision entry, Decision exit, RangeTrade range) {
        BigDecimal gross = rawEnd.divide(rawEntry, MC);
        BigDecimal slipped = slipped(gross, slip);
        BigDecimal net = ending.divide(basis, MC);
        return new TradeAnalysis(valuedAt, Duration.between(entryAt, valuedAt).getSeconds(),
                rawEntry.doubleValue(), rawEnd.doubleValue(), pct(gross.subtract(ONE)),
                pct(gross.subtract(slipped)), pct(slipped.subtract(net)), pct(gross.subtract(net)),
                basis.doubleValue(), ending.doubleValue(), pct(ending.subtract(basis)), entry, exit,range);
    }

    static BigDecimal slipped(BigDecimal gross, BigDecimal slip) {
        return gross.multiply(ONE.subtract(slip), MC).divide(ONE.add(slip), MC);
    }

    /** Multiplicative returns on exactly the same entry/exit timestamps as the paid simulation. */
    static final class Tracker {
        private BigDecimal gross = ONE, slipped = ONE;
        private Instant cashFrom;
        private BigDecimal cashPrice;
        private final List<CashInterval> intervals = new ArrayList<>();

        Tracker(Instant from, BigDecimal price) { cashFrom = from; cashPrice = price; }

        void enter(Instant at, BigDecimal price) { closeCash(at, price, "ENTRY"); cashFrom = null; }

        void trade(BigDecimal rawEntry, BigDecimal rawEnd, BigDecimal slip) {
            BigDecimal factor = rawEnd.divide(rawEntry, MC);
            gross = gross.multiply(factor, MC);
            slipped = slipped.multiply(BacktestDiagnostics.slipped(factor, slip), MC);
        }

        void exit(Instant at, BigDecimal price) { cashFrom = at; cashPrice = price; }

        Analysis finish(Instant at, BigDecimal price, double netReturn) {
            closeCash(at, price, "EVALUATION_END");
            double beforeCosts = pct(gross.subtract(ONE)), afterSlippage = pct(slipped.subtract(ONE));
            return new Analysis(VERSION, beforeCosts, beforeCosts - afterSlippage, afterSlippage - netReturn,
                    beforeCosts - netReturn, List.copyOf(intervals));
        }

        private void closeCash(Instant at, BigDecimal price, String ending) {
            if (cashFrom != null && at.isAfter(cashFrom)) intervals.add(new CashInterval(cashFrom, at,
                    cashPrice.doubleValue(), price.doubleValue(), pct(price.divide(cashPrice, MC).subtract(ONE)), ending));
        }
    }

    private static double pct(BigDecimal ratio) {
        return ratio.multiply(HUNDRED, MC).setScale(12, RoundingMode.HALF_EVEN).doubleValue();
    }
}
