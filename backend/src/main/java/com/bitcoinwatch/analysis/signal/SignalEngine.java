package com.bitcoinwatch.analysis.signal;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Isolated research preview; no change to Regime, publication records, alerts, orders or probability. */
@Component
public class SignalEngine {
    public static final String VERSION = "btc-signal-preview-v0.1";
    public static final String SPOT_VERSION = "spot-signal-preview-v0.2";
    public static final String MARKET = "BINANCE_SPOT:BTCUSDT";
    private final TechnicalIndicatorEngine indicators;
    private final SupportResistanceEngine zones;
    public SignalEngine(TechnicalIndicatorEngine indicators, SupportResistanceEngine zones) { this.indicators = indicators; this.zones = zones; }
    public record Bar(PriceBar prices, Instant closeTime, Instant receivedAt, boolean closed) { }
    public record Evidence(String id, String label, int points, int maximum, String detail) { }
    public record Result(String ruleVersion, String mode, String market, String timeframe, Instant asOf,
            String inputHash, String regimeSnapshotId, String state, Integer score, Integer technicalSubtotal,
            String quality, int regimeCoveragePercent, String regimeRisk, Instant candleThrough, int candleCount,
            List<Evidence> evidence, List<String> limitations, List<String> notes, SignalExplanation explanation) {
        /** Stored fixtures/older producers remain readable without invented explanation details. */
        public Result(String ruleVersion, String mode, String market, String timeframe, Instant asOf,
                String inputHash, String regimeSnapshotId, String state, Integer score, Integer technicalSubtotal,
                String quality, int regimeCoveragePercent, String regimeRisk, Instant candleThrough, int candleCount,
                List<Evidence> evidence, List<String> limitations, List<String> notes) {
            this(ruleVersion, mode, market, timeframe, asOf, inputHash, regimeSnapshotId, state, score, technicalSubtotal,
                    quality, regimeCoveragePercent, regimeRisk, candleThrough, candleCount, evidence, limitations, notes, null);
        }
    }

    public Result evaluate(List<Bar> input, CompositeRegimeContext regime) {
        return evaluate(input, regime, MARKET);
    }
    public Result evaluate(List<Bar> input, CompositeRegimeContext regime, String market) {
        String version = MARKET.equals(market) ? VERSION : SPOT_VERSION;
        Instant at = regime.asOf();
        var notes = List.of("검증 전 연구용 규칙 점수예요. 상승 확률·예상 수익·매매 권고가 아니에요.",
                market + " 4시간 마감 캔들 200개 기준이며 차트 주기 선택과 독립적이에요.",
                "가격 근거들은 서로 연관될 수 있어요. 독립 증거 개수나 통계적 신뢰도로 해석하지 마세요.",
                "Regime의 방향 점수를 다시 더하지 않고, 위험과 자료 품질은 점수 상한·보류에만 사용해요.",
                "과거 Signal 장부·자동 주문·Push는 이 연구용 화면에 포함되지 않아요.");
        String hash = hash(version + (MARKET.equals(market) ? "" : market) + regime.snapshotId() + input);
        var selected = input.stream().filter(b -> b.closed() && !b.closeTime().isAfter(at) && !b.receivedAt().isAfter(at))
                .sorted(Comparator.comparing(b -> b.prices().openTime())).toList();
        var bars = selected.subList(Math.max(0, selected.size() - 200), selected.size());
        var evidence = new ArrayList<Evidence>();
        var limits = new ArrayList<String>();
        var explainedLimits = new ArrayList<SignalExplanation.ScoreLimit>();
        Instant through = bars.isEmpty() ? null : bars.getLast().closeTime();
        boolean valid = bars.size() == 200;
        for (int i = 0; i < bars.size(); i++) {
            var b = bars.get(i); var p = b.prices();
            if (!CandleTimeframe.HOUR_4.floorOpenTime(p.openTime()).equals(p.openTime())
                    || !CandleTimeframe.HOUR_4.nextOpenTime(p.openTime()).equals(b.closeTime())
                    || p.open().signum() <= 0 || p.close().signum() <= 0 || p.low().signum() <= 0
                    || p.high().compareTo(p.low()) < 0 || p.high().compareTo(p.open()) < 0 || p.high().compareTo(p.close()) < 0
                    || p.low().compareTo(p.open()) > 0 || p.low().compareTo(p.close()) > 0 || p.volume().signum() < 0
                    || (i > 0 && !bars.get(i - 1).closeTime().equals(p.openTime()))) valid = false;
        }
        // Three-minute close ingestion allowance. Older inputs are not silently treated as the current signal.
        Instant expected = CandleTimeframe.HOUR_4.floorOpenTime(at.minusSeconds(180));
        if (through == null || through.isBefore(expected)) valid = false;
        if (!valid) {
            limits.add("연속된 4시간 마감 캔들 200개 또는 최신 마감 자료가 부족해 Signal 계산을 보류해요.");
            explainedLimits.add(SignalExplanation.limit("CANDLES_UNAVAILABLE", "가격 자료 확인 대기", null,
                    "선택된 마감봉 " + bars.size() + "개 · 마지막 마감 " + through + " · 필요한 최신 마감 " + expected,
                    "연속된 4시간 마감봉 200개·유효 OHLC/거래량·수신 시각·최신 마감 필요 (수집 허용 3분)", limits.getLast()));
            return result(market, regime, hash, "HELD", null, null, "INSUFFICIENT_DATA", through, bars.size(), evidence, limits, notes, explainedLimits, 100);
        }
        var prices = bars.stream().map(Bar::prices).toList();
        var ta = indicators.calculate(prices);
        if (ta.atr14() == null || ta.atr14().signum() <= 0 || ta.rsi14() == null || ta.macdHistogram() == null
                || ta.ma200() == null || ta.volumeMa20() == null || ta.volumeMa20().signum() <= 0) {
            limits.add("가격 변동폭·모멘텀·거래량의 필수 값이 유효하지 않아 계산을 보류해요.");
            explainedLimits.add(SignalExplanation.limit("TECHNICAL_UNAVAILABLE", "기술 계산값 확인 대기", null,
                    "ATR " + SignalExplanationFactory.number(ta.atr14()) + " · RSI " + SignalExplanationFactory.number(ta.rsi14())
                            + " · MACD " + SignalExplanationFactory.number(ta.macdHistogram()) + " · MA200 " + SignalExplanationFactory.number(ta.ma200())
                            + " · 거래량 MA20 " + SignalExplanationFactory.number(ta.volumeMa20()),
                    "ATR·평균 거래량 양수, RSI·MACD·MA200 값 필요", limits.getLast()));
            return result(market, regime, hash, "HELD", null, null, "INSUFFICIENT_DATA", through, bars.size(), evidence, limits, notes, explainedLimits, 100);
        }
        var last = prices.getLast();
        boolean alignment = last.close().compareTo(ta.ma20()) > 0 && ta.ma20().compareTo(ta.ma60()) > 0 && ta.ma60().compareTo(ta.ma200()) > 0;
        evidence.add(new Evidence("PRICE:MA_ALIGNMENT", "가격·이동평균 배열", alignment ? 30 : 0, 30,
                "종가 > MA20 > MA60 > MA200일 때 30점. 여러 평균선을 하나의 조건으로 묶어요."));
        evidence.add(new Evidence("MOMENTUM:MACD", "MACD 모멘텀", ta.macdHistogram().signum() > 0 ? 20 : 0, 20,
                "MACD 히스토그램이 0보다 클 때 20점."));
        boolean rsi = ta.rsi14().compareTo(BigDecimal.valueOf(45)) >= 0 && ta.rsi14().compareTo(BigDecimal.valueOf(65)) < 0;
        evidence.add(new Evidence("MOMENTUM:RSI", "RSI 조건", rsi ? 15 : 0, 15,
                "45 이상 65 미만일 때 15점. 현재 RSI " + ta.rsi14().setScale(2, java.math.RoundingMode.HALF_UP)));
        boolean participation = last.volume().compareTo(ta.volumeMa20()) >= 0 && last.close().compareTo(prices.get(prices.size() - 2).close()) > 0;
        evidence.add(new Evidence("PARTICIPATION:VOLUME", "상승 캔들의 거래 참여", participation ? 15 : 0, 15,
                "직전 종가보다 높고 거래량이 최근 20개 평균 이상일 때 15점."));
        var structure = zones.analyze(prices, ta, CandleTimeframe.HOUR_4::nextOpenTime);
        BigDecimal supportDistance = structure.supports().stream().filter(z -> z.upper().compareTo(last.close()) <= 0)
                .map(z -> last.close().subtract(z.upper())).min(BigDecimal::compareTo).orElse(null);
        int zonePoints = supportDistance == null ? 0 : supportDistance.compareTo(ta.atr14()) <= 0 ? 20
                : supportDistance.compareTo(ta.atr14().multiply(BigDecimal.TWO)) <= 0 ? 10 : 0;
        evidence.add(new Evidence("STRUCTURE:SUPPORT_DISTANCE", "아래쪽 지지 Zone과 거리", zonePoints, 20,
                "지지 상단이 종가 아래 1 ATR 이내면 20점, 2 ATR 이내면 10점. 후보 없음은 0점이며 반등 확정이 아니에요."));
        int raw = evidence.stream().mapToInt(Evidence::points).sum();
        boolean gateReady = MARKET.equals(regime.market()) && Set.of("READY", "PARTIAL").contains(regime.quality())
                && Set.of("HIGH", "CAUTION", "NO_ELEVATED_FLAG").contains(regime.risk());
        if (!gateReady) {
            limits.add("종합 시장 판단 또는 위험 자료가 부족해 최종 Signal은 보류해요. 기술 조건 소계와 구분하세요.");
            explainedLimits.add(SignalExplanation.limit("REGIME_UNAVAILABLE", "종합 시장 근거 확인 대기", null,
                    "BTC 종합 품질 " + regime.quality() + " · 위험 " + regime.risk() + " · 시장 " + regime.market(),
                    "BTC 종합 품질 READY/PARTIAL, 위험 HIGH/CAUTION/NO_ELEVATED_FLAG만 허용", limits.getLast()));
            return result(market, regime, hash, "HELD", null, raw, "INSUFFICIENT_DATA", through, bars.size(), evidence, limits, notes, explainedLimits, 100);
        }
        int cap = 100;
        if (!regime.quality().equals("READY")) {
            cap = 59; limits.add("종합 근거 일부 부족: 관심 상태를 허용하지 않고 최대 59점으로 제한해요.");
            explainedLimits.add(SignalExplanation.limit("REGIME_PARTIAL", "종합 근거 일부 미확보", 59,
                    "종합 품질 " + regime.quality() + " · 근거 확보율 " + regime.coveragePercent() + "%", "5개 영역이 모두 READY가 아니면 최대 59점",
                    "누락 항목은 근거 확보율 상세에서 확인해요. 확보율을 점수에 곱하거나 부족한 비율만큼 점수를 빼는 방식이 아니에요."));
        }
        if (regime.risk().equals("HIGH")) {
            cap = Math.min(cap, 29); limits.add("관측 위험 높음: 최대 29점·위험 경고로 제한해요.");
            explainedLimits.add(SignalExplanation.limit("REGIME_HIGH", "관측 위험 높음", 29, "BTC 종합 위험 HIGH", "검증된 거시·파생 경고 최대 수준이 HIGH이면 최대 29점",
                    "기술 점수와 무관하게 위험 경고 상태를 표시해요. 실제 경고값과 기준은 위험 상세에서 확인해요."));
        }
        if (regime.risk().equals("CAUTION")) {
            cap = Math.min(cap, 59); limits.add("관측 위험 주의: 최대 59점·위험 경고로 제한해요.");
            explainedLimits.add(SignalExplanation.limit("REGIME_CAUTION", "관측 위험 주의", 59, "BTC 종합 위험 CAUTION", "검증된 거시·파생 경고 최대 수준이 CAUTION이면 최대 59점",
                    "기술 점수와 무관하게 위험 경고 상태를 표시해요. 실제 경고값과 기준은 위험 상세에서 확인해요."));
        }
        if (ta.rsi14().compareTo(BigDecimal.valueOf(75)) >= 0) {
            cap = Math.min(cap, 59); limits.add("RSI 75 이상: 과열 조건으로 최대 59점 제한.");
            explainedLimits.add(SignalExplanation.limit("RSI_OVERHEAT", "RSI 과열 조건", 59, "RSI14 " + SignalExplanationFactory.number(ta.rsi14()), "RSI14 ≥ 75이면 최대 59점",
                    "현재 4시간 200개 마감봉에서 계산한 RSI예요. 하락 확정이나 손실 확률을 의미하지 않아요."));
        }
        boolean resistanceNear = structure.resistances().stream().anyMatch(z -> z.lower().compareTo(last.close()) >= 0
                && z.lower().subtract(last.close()).compareTo(ta.atr14()) <= 0);
        if (resistanceNear) {
            cap = Math.min(cap, 69); limits.add("위쪽 저항이 1 ATR 이내: 최대 69점으로 관심 상태를 제한해요.");
            var nearest = structure.resistances().stream().filter(z -> z.lower().compareTo(last.close()) >= 0)
                    .min(Comparator.comparing(z -> z.lower())).orElseThrow();
            var distance = nearest.lower().subtract(last.close());
            explainedLimits.add(SignalExplanation.limit("RESISTANCE_NEAR", "위쪽 저항이 가까움", 69,
                    "종가 " + SignalExplanationFactory.number(last.close()) + " · 저항 Zone " + SignalExplanationFactory.number(nearest.lower()) + " ~ " + SignalExplanationFactory.number(nearest.upper())
                            + " · ATR14 " + SignalExplanationFactory.number(ta.atr14()) + " · 거리 " + SignalExplanationFactory.number(distance)
                            + " (" + SignalExplanationFactory.number(distance.divide(ta.atr14(), java.math.MathContext.DECIMAL128)) + " ATR)",
                    "종가 이상에 있는 가장 가까운 저항 하단까지 거리 ≤ ATR14이면 최대 69점",
                    "가격 단위는 선택 시장의 기준 통화예요. (저항 하단 − 종가) ÷ ATR14로 계산하며 돌파 불가를 확정하지 않아요."));
        }
        int score = Math.min(raw, cap);
        String state = Set.of("HIGH", "CAUTION").contains(regime.risk()) ? "RISK" : score >= 70 ? "INTEREST" : "WATCH";
        return result(market, regime, hash, state, score, raw, regime.quality(), through, bars.size(), evidence, limits, notes, explainedLimits, cap);
    }
    private Result result(String market, CompositeRegimeContext regime, String hash, String state, Integer score, Integer raw, String quality,
            Instant through, int count, List<Evidence> evidence, List<String> limits, List<String> notes,
            List<SignalExplanation.ScoreLimit> explainedLimits, int cap) {
        return new Result(MARKET.equals(market) ? VERSION : SPOT_VERSION, "RESEARCH_PREVIEW", market, "4h", regime.asOf(), hash, regime.snapshotId(), state, score, raw,
                quality, regime.coveragePercent(), regime.risk(), through, count, List.copyOf(evidence), List.copyOf(limits), notes,
                SignalExplanationFactory.snapshot(regime).withLimits(explainedLimits, raw, score, cap));
    }
    static String hash(String input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
