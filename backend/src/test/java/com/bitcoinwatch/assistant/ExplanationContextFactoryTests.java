package com.bitcoinwatch.assistant;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.analysis.timing.TimingService;
import com.bitcoinwatch.analysis.timing.RangeReboundEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ExplanationContextFactoryTests {
    private static final Instant AT = Instant.parse("2026-09-12T04:10:00Z");
    private final ObjectMapper json = new ObjectMapper();
    private final ExplanationContextFactory factory = new ExplanationContextFactory(json);

    private static TimingService.Feed feed(boolean empty) {
        Map<String, List<TrendStateEngine.Candle>> input = new LinkedHashMap<>();
        var frames = List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1);
        for (var tf : frames) {
            var bars = new ArrayList<TrendStateEngine.Candle>();
            Instant through = tf.floorOpenTime(AT);
            Duration period = Duration.between(through, tf.nextOpenTime(through));
            for (int i = 0; !empty && i < 250; i++) {
                Instant open = through.minus(period.multipliedBy(250L - i));
                BigDecimal close = BigDecimal.valueOf(100 + i * .1 + Math.sin(i / 2.0) * 2);
                var price = new PriceBar(open, close, close.add(BigDecimal.valueOf(2)), close.subtract(BigDecimal.valueOf(2)), close, BigDecimal.valueOf(100 + i % 7));
                bars.add(new TrendStateEngine.Candle(price, tf.nextOpenTime(open), true, tf.nextOpenTime(open)));
            }
            input.put(tf.code(), bars);
        }
        var trend = new TrendStateEngine().analyze(input, AT);
        var engine = new TimingEngine(new TechnicalIndicatorEngine());
        var periods = frames.stream().map(tf -> {
            String higher = tf == CandleTimeframe.HOUR_4 ? "1d" : "1w";
            var h = trend.timeframes().stream().filter(p -> higher.equals(p.timeframe())).findFirst().orElseThrow();
            var context = new TimingEngine.Context(higher, h.status(), h.score(), h.asOf());
            var bars = input.get(tf.code()).stream().map(b -> new TimingEngine.Bar(b.bar(), b.closeTime(), b.receivedAt(), b.closed())).toList();
            return engine.evaluate("UPBIT:KRW-BTC", tf, bars, context, AT);
        }).toList();
        return new TimingService.Feed(TimingEngine.VERSION, "RESEARCH_NOT_PROVEN", AT, "UPBIT", "KRW-BTC", trend, periods);
    }

    private static String fact(ExplanationContext context, String label) {
        return context.facts().stream().filter(f -> label.equals(f.label())).findFirst().orElseThrow().text();
    }

    private static TimingService.Feed withRange(boolean empty) {
        var original = feed(empty);
        var engine = new RangeReboundEngine();
        var ranges = List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1).stream().map(tf -> {
            var bars = new ArrayList<TimingEngine.Bar>();
            Instant through = tf.floorOpenTime(AT);
            Duration period = Duration.between(through, tf.nextOpenTime(through));
            for (int i = 0; !empty && i < 62; i++) {
                Instant open = through.minus(period.multipliedBy(62L-i));
                BigDecimal price = BigDecimal.valueOf(100 + Math.sin(i*Math.PI/5)*4);
                bars.add(new TimingEngine.Bar(new PriceBar(open,price,price.add(BigDecimal.ONE),price.subtract(BigDecimal.ONE),price,BigDecimal.TEN),
                        tf.nextOpenTime(open),tf.nextOpenTime(open),true));
            }
            return engine.evaluate("UPBIT:KRW-BTC",tf,bars,AT);
        }).toList();
        return new TimingService.Feed(original.ruleVersion(),original.validationStatus(),AT,original.provider(),original.symbol(),
                original.trendState(),original.periods(),null,null,null,ranges);
    }

    @Test void rangeContextContainsActualChecksAndValuesWithoutInventingScoreOrChangingLegacyContext() {
        var source=withRange(false);
        var context=factory.from(source);
        assertThat(context).isNotNull();
        assertThat(context.title()).isEqualTo("세 규칙 비교 해설");
        assertThat(context.ruleVersion()).endsWith(" + range-rebound-v1");
        assertThat(fact(context,"횡보장 반등 규칙의 고정 기준")).contains("60개 봉", "62개", "10봉", "독립된 투표가 아니", "실제 보유 포지션").doesNotContain("수익성 검증 완료");
        for (var period:source.rangePeriods()) {
            assertThat(period.quality()).isEqualTo("READY");
            assertThat(fact(context,period.timeframe()+" 횡보장 반등의 실제 판단")).contains("실제 state "+period.state(),period.inputHash(),"별도 0~100 점수 없음");
            assertThat(fact(context,period.timeframe()+" 횡보장 반등 계산값")).contains(json.writeValueAsString(period.metrics()));
            assertThat(fact(context,period.timeframe()+" 횡보장 반등 조건과 대기 사유")).contains(json.writeValueAsString(period.checks()));
            assertThat(fact(context,period.timeframe()+" 세 규칙의 비교 시각")).contains("같은 기준 마감 true");
        }
        assertThat(context.facts()).hasSizeLessThanOrEqualTo(80);
        assertThat(json.writeValueAsString(context).length()).isLessThan(40_000);
        var store=new AssistantStore(Clock.fixed(AT,ZoneOffset.UTC),new AssistantProperties(false,"",""),(c,h,q)->"사용하지 않음");
        assertThat(store.capture(41,context)).isNotNull();
        var old=factory.from(feed(false));
        assertThat(old.title()).isEqualTo("두 규칙 비교 해설");
        assertThat(old.ruleVersion()).doesNotContain("range-rebound");
        assertThat(old.guides()).anyMatch(s->s.contains("횡보장 반등이 없어요"));
    }

    @Test void heldRangeRetainsReasonAndOversizedRangeDoesNotSilentlyDropEvidence() {
        var source=withRange(true);
        var context=factory.from(source);
        for(var period:source.rangePeriods()) {
            assertThat(fact(context,period.timeframe()+" 횡보장 반등의 실제 판단")).contains("state HELD");
            assertThat(fact(context,period.timeframe()+" 횡보장 반등 계산값")).contains("계산값 미제공");
            assertThat(fact(context,period.timeframe()+" 세 규칙의 비교 시각")).contains("같은 기준 마감 false");
        }
        var first=source.rangePeriods().getFirst();
        var oversized=new RangeReboundEngine.Result(first.ruleVersion(),first.timeframe(),first.asOf(),first.candleThrough(),first.inputHash(),first.quality(),first.state(),first.title(),first.metrics(),first.checks(),first.blockers(),List.of("x".repeat(40_001)));
        var ranges=new ArrayList<>(source.rangePeriods()); ranges.set(0,oversized);
        assertThat(factory.from(new TimingService.Feed(source.ruleVersion(),source.validationStatus(),AT,source.provider(),source.symbol(),source.trendState(),source.periods(),null,null,null,ranges))).isNull();
        var model=new OpenAiExplanationModel(new AssistantProperties(false,"",""),json);
        var payload=model.payload(context,List.of(),"횡보장 반등도 설명해줘");
        assertThat(payload).containsEntry("store",false).containsEntry("tools",List.of());
        assertThat((String)payload.get("instructions")).contains("별도 0~100 점수가 없다", "고정 근거에 없으면", "다수결·확률 합산도 하지 않는다");
    }

    @Test void capturesAllTimeframesFromOneActualAnalysisWithinExistingLimits() {
        var source = feed(false);
        var context = factory.from(source);
        assertThat(context.kind()).isEqualTo("RULE_COMPARISON");
        assertThat(context.market()).isEqualTo("UPBIT:KRW-BTC");
        assertThat(context.timeframe()).isEqualTo("4h / 1d / 1w");
        assertThat(context.asOf()).isEqualTo(source.asOf());
        assertThat(context.ruleVersion()).isEqualTo("trend-v2.1 + btc-timing-v1");
        for (var period : source.periods()) {
            var trend = source.trendState().timeframes().stream().filter(h -> h.timeframe().equals(period.timeframe())).findFirst().orElseThrow();
            String prefix = period.timeframe();
            assertThat(fact(context, prefix + " 전체 추세 방향 결과")).contains("전체 추세 점수 " + trend.score(), "방향 상태 " + trend.state(), "자료 상태 " + trend.status(), "기준 마감 " + trend.asOf());
            for (var part : trend.contributions()) assertThat(fact(context, prefix + " 추세 방향 기여분")).contains(part.id(), part.label(), part.explanation());
            assertThat(fact(context, prefix + " 매매 시점의 실제 판단")).contains("실제 state " + period.state(), "표시 판단 " + period.title(), "시점 균형 " + period.score(), "진입 근거 " + period.entryScore(), "축소 근거 " + period.exitScore(), "제한 전 진입 " + period.rawEntryScore(), period.inputHash());
            assertThat(fact(context, prefix + " 매매 시점 규칙이 확인한 방향 자료")).contains(period.context().timeframe(), period.context().status(), period.context().candleThrough().toString());
            for (var part : period.parts()) assertThat(fact(context, prefix + " 매매 시점 구성 근거")).contains(part.id(), part.detail());
            assertThat(fact(context, prefix + " 매매 시점 계산에 사용한 지표")).contains(json.writeValueAsString(period.metrics()));
            assertThat(fact(context, prefix + " 매매 시점 규칙의 한계")).contains(period.notes().toArray(String[]::new));
            assertThat(fact(context, prefix + " 두 규칙의 비교 시각")).contains("같은 기준 마감 true");
        }
        assertThat(context.facts()).hasSizeLessThanOrEqualTo(80);
        assertThat(context.facts().stream().mapToInt(f -> f.text().length()).sum()).isLessThanOrEqualTo(40_000);
        assertThat(json.writeValueAsString(context).length()).isLessThan(40_000);
        for (int i = 0; i < context.facts().size(); i++) assertThat(context.facts().get(i).id()).isEqualTo("E" + (i + 1));
        var store = new AssistantStore(Clock.fixed(AT, ZoneOffset.UTC), new AssistantProperties(false, "", ""), (c, h, q) -> "未使用");
        assertThat(store.capture(41, context)).isNotNull();
    }

    @Test void preservesWaitDespiteHighBalanceAndDoesNotInferASelectedTimeframe() {
        var source = feed(false);
        var old = source.periods().get(1);
        var constrained = new TimingEngine.Result(old.ruleVersion(), old.timeframe(), old.asOf(), old.candleThrough(), old.inputHash(),
                "READY", "WAIT", "시점 확인 대기", 70, 49, 10, 60, old.context(), old.metrics(), old.parts(), List.of("회복 마감을 기다려요."), old.notes());
        var periods = new ArrayList<>(source.periods()); periods.set(1, constrained);
        var context = factory.from(new TimingService.Feed(source.ruleVersion(), source.validationStatus(), source.asOf(), source.provider(), source.symbol(), source.trendState(), periods));
        assertThat(fact(context, "1d 매매 시점의 실제 판단")).contains("실제 state WAIT", "시점 균형 70", "진입 근거 49", "축소 근거 10", "제한 전 진입 60");
        assertThat(fact(context, "1d 매매 시점 진입 제한·대기 사유")).isEqualTo("회복 마감을 기다려요.");
        assertThat(fact(context, "두 규칙의 고정 분석 범위")).contains("현재 선택 봉은 별도로 전달되지", "질문에 지정한 주기");
        assertThat(fact(context, "추세 방향 규칙을 매매 조건으로 읽는 기준")).contains("60 이상", "40 미만", "40~59", "이전 보유·현금 상태 유지", "합산 점수와 구분");
        assertThat(fact(context, "매매 시점 규칙과 두 규칙 비교 기준")).contains("실제 state가 판단", "독립된 투표가 아니", "숫자를 합산하거나 크기로 우열을 정하지");
        assertThat(fact(context, "전달하지 않은 개인 판단·과거 성과")).contains("백테스트 결과·승률·거래 내역", "평균단가", "없어요", "미래 수익 확률이 아니");
    }

    @Test void retainsHeldReasonsWithoutInventingZeroOrNeutralAndKeepsNoDataCapturable() {
        var source = feed(true);
        var context = factory.from(source);
        for (var period : source.periods()) {
            assertThat(fact(context, period.timeframe() + " 매매 시점의 실제 판단")).contains("실제 state HELD", "자료 상태 HELD", "시점 균형 미제공").doesNotContain("시점 균형 0");
            assertThat(fact(context, period.timeframe() + " 매매 시점 진입 제한·대기 사유")).contains(period.blockers().toArray(String[]::new));
            assertThat(fact(context, period.timeframe() + " 전체 추세 방향 결과")).contains("전체 추세 점수 미제공", "INSUFFICIENT_DATA");
            assertThat(fact(context, period.timeframe() + " 두 규칙의 비교 시각")).contains("같은 기준 마감 false");
        }
        assertThat(context.facts().size()).isLessThanOrEqualTo(80);
    }

    @Test void preservesPartialAndDifferentCloseRatherThanClaimingSameBasis() {
        var source = feed(false);
        var old = source.trendState().timeframes().get(1);
        var partial = new TrendStateResult.TimeframeEvidence(old.timeframe(), old.weight(), old.asOf().minusSeconds(86400), old.receivedAt(), old.close(), old.candleCount(), old.excludedOpenCandles(),
                "PARTIAL", old.state(), old.score(), 80, old.contributions(), List.of("고점·저점 근거 일부 부족"), old.movement());
        var horizons = new ArrayList<>(source.trendState().timeframes()); horizons.set(1, partial);
        var trend = source.trendState();
        var changed = new TrendStateResult(trend.asOf(), trend.ruleVersion(), trend.candlePolicy(), trend.state(), trend.score(), "PARTIAL", 80, trend.summary(), horizons);
        var context = factory.from(new TimingService.Feed(source.ruleVersion(), source.validationStatus(), source.asOf(), source.provider(), source.symbol(), changed, source.periods()));
        assertThat(fact(context, "1d 전체 추세 방향 결과")).contains("자료 상태 PARTIAL", "고점·저점 근거 일부 부족");
        assertThat(fact(context, "1d 두 규칙의 비교 시각")).contains("같은 기준 마감 false", "직접 비교를 보류");
    }

    @Test void doesNotSilentlyTruncateOversizedEvidenceOrCaptureUnknownBodies() {
        var source = feed(false);
        var old = source.periods().getFirst();
        var oversized = new TimingEngine.Result(old.ruleVersion(), old.timeframe(), old.asOf(), old.candleThrough(), old.inputHash(), old.quality(), old.state(), old.title(), old.score(), old.entryScore(), old.exitScore(), old.rawEntryScore(),
                old.context(), old.metrics(), old.parts(), old.blockers(), List.of("x".repeat(40_001)));
        var periods = new ArrayList<>(source.periods()); periods.set(0, oversized);
        assertThat(factory.from(new TimingService.Feed(source.ruleVersion(), source.validationStatus(), source.asOf(), source.provider(), source.symbol(), source.trendState(), periods))).isNull();
        assertThat(factory.from(Map.of("kind", "RULE_COMPARISON", "score", 100))).isNull();
    }

    @Test void modelKeepsToolFreeConsentBoundaryAndRuleSpecificInstructions() {
        var context = factory.from(feed(false));
        var model = new OpenAiExplanationModel(new AssistantProperties(false, "", ""), json);
        var payload = model.payload(context, List.of(), "일간 기준으로 두 규칙을 비교해 줘");
        assertThat(payload).containsEntry("store", false).containsEntry("tools", List.of());
        assertThat((String) payload.get("instructions")).contains("실제 판단은 제공된 state", "선택을 추정하지", "백테스트 성과·승률·거래 내역", "상승 확률·성공률이 아니다");
    }
    @Test void altContextKeepsExactMarketSourceAndApplicabilityInsteadOfImportingBtcEnvironment() {
        var btc=feed(true);
        var application=new TimingService.Application("WATCHLIST_ALT","alt-price-rules-v1",List.of(
                "같은 종목의 상위 방향만 사용해요.","BTC 종합 Regime은 이 두 가격 규칙에 포함하지 않아요.","알트별 성과는 아직 검증하지 않았어요."));
        var source=new com.bitcoinwatch.analysis.timing.AltRuleHistoryService.Source("LOADING",true,null,AT,Map.of("4h",0,"1d",0,"1w",0));
        var context=factory.from(new TimingService.Feed(btc.ruleVersion(),btc.validationStatus(),AT,"UPBIT","KRW-ETH",btc.trendState(),btc.periods(),41L,application,source));
        assertThat(context.market()).isEqualTo("UPBIT:KRW-ETH");
        assertThat(context.title()).isEqualTo("두 규칙 비교 해설");
        assertThat(fact(context,"알트 두 규칙 적용 범위와 한계")).contains("WATCHLIST_ALT","alt-price-rules-v1","같은 종목","포함하지 않아요","검증하지 않았어요");
        assertThat(fact(context,"알트 규칙 원자료 수집 상태")).contains("LOADING","READY는 수집 상태","다른 종목을 대신 사용하지");
        assertThat(fact(context,"두 규칙의 고정 분석 범위")).contains("UPBIT:KRW-ETH").doesNotContain("UPBIT:KRW-BTC");
        assertThat(factory.from(btc).market()).isEqualTo("UPBIT:KRW-BTC");
    }
}
