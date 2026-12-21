package com.bitcoinwatch.analysis.timing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.analysis.structure.TrendStateResult.Contribution;
import com.bitcoinwatch.market.candle.CandleData;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleSource;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

/** Unit/denomination portability, not evidence that a BTC strategy is profitable on an altcoin. */
class AltRulePortabilityTests {
    private static final Instant AT = Instant.parse("2026-09-14T04:31:00Z");
    private static final BigDecimal BTC_SCALE = new BigDecimal("50");
    private static final BigDecimal TINY_ALT_SCALE = new BigDecimal("0.0000000000000001");
    private static final BigDecimal RATIO_TOLERANCE = new BigDecimal("0.000000001");
    private static final List<CandleTimeframe> TIMEFRAMES = List.of(
            CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1);
    private final TrendStateEngine trend = new TrendStateEngine();
    private final TimingEngine timing = new TimingEngine(new TechnicalIndicatorEngine());

    @ParameterizedTest
    @CsvSource({"1,0.1", "-1,0.1", "0,0.1", "1,0.001", "-1,0.001", "0,0.001"})
    void representablePriceDenominationDoesNotChangeEitherRulesScoresOrNormalizedEvidence(int direction, String altScale) {
        var btcInput = fixture(BTC_SCALE, BigDecimal.ONE, direction);
        // A large count of cheap coins is not intrinsically stronger volume evidence.
        var altInput = fixture(new BigDecimal(altScale), new BigDecimal("10000000"), direction);
        var btcTrend = trend.analyze(btcInput, AT);
        var altTrend = trend.analyze(altInput, AT);
        assertComparableTrend(btcTrend, altTrend);
        assertThat(altTrend.score()).isNotNull();
        for (var tf : TIMEFRAMES) {
            var btc = evaluate(btcInput, btcTrend, tf, "BINANCE_SPOT:BTCUSDT", AT);
            var alt = evaluate(altInput, altTrend, tf, "BINANCE_SPOT:SMALLUSDT", AT);
            assertThat(btc.quality()).isEqualTo("READY");
            assertComparableTiming(btc, alt);
            assertThat(alt.metrics().atr()).isPositive();
            assertThat(alt.metrics().rsi()).isCloseTo(btc.metrics().rsi(), within(RATIO_TOLERANCE));
            assertThat(alt.metrics().volumeRatio()).isCloseTo(btc.metrics().volumeRatio(), within(RATIO_TOLERANCE));
            assertThat(alt.metrics().extensionAtr()).isCloseTo(btc.metrics().extensionAtr(), within(RATIO_TOLERANCE));
            assertThat(alt.inputHash()).isNotEqualTo(btc.inputHash());
        }
    }

    @Test
    void smallNonzeroPriceEvidenceIsNotDisplayedAsZero() {
        var result = trend.analyze(fixture(new BigDecimal("0.00000001"), BigDecimal.ONE, 1), AT);
        result.timeframes().forEach(frame -> {
            for (var id : List.of("price-ma200", "price-ma120", "ma120-ma200", "ma20-ma60")) {
                var part = part(frame, id);
                assertThat(part.value()).as("%s %s retains its nonzero reference price", frame.timeframe(), id).isPositive();
                assertThat(part.explanation()).doesNotContain("비교값 0.00 /", "기준값 0.00 ·");
            }
        });
    }

    @Test
    void altGuardDoesNotRewriteTheEstablishedRulesWhenTheirDecisionsAreScaleStable() {
        var input = fixture(BTC_SCALE, BigDecimal.ONE, 1);
        var expected = trend.analyze(input, AT);
        var feed = guarded(input);
        assertThat(feed.trendState()).isEqualTo(expected);
        for (var tf : TIMEFRAMES) {
            var raw = evaluate(input, expected, tf, "BINANCE_SPOT:SMALLUSDT", AT);
            var guarded = period(feed, tf);
            assertComparableTiming(raw, guarded);
            assertThat(guarded.metrics()).isEqualTo(raw.metrics());
            assertThat(guarded.inputHash()).isEqualTo(raw.inputHash());
        }
    }

    @Test
    void extremePricePrecisionLossIsHeldRatherThanSilentlyPublishingAChangedDecision() {
        var input = fixture(TINY_ALT_SCALE, BigDecimal.ONE, 1);
        var originalTrend = trend.analyze(input, AT);
        var feed = guarded(input);
        // Fixed indicator rounding is retained for BTC compatibility. Alt publication must fail closed.
        assertThat(feed.trendState().score()).isNull();
        feed.trendState().timeframes().forEach(frame -> {
            assertThat(frame.score()).isNull();
            assertThat(frame.status()).isNotIn("READY", "PARTIAL");
            assertThat(frame.candleCount()).isEqualTo(250);
            assertThat(frame.asOf()).isEqualTo(frame(originalTrend, frame.timeframe()).asOf());
            assertThat(frame.receivedAt()).isEqualTo(frame(originalTrend, frame.timeframe()).receivedAt());
            assertThat(frame.close()).isNull();
            assertThat(frame.contributions()).isEmpty();
            assertThat(frame.warnings()).anyMatch(reason -> reason.contains("정밀도"));
        });
        feed.periods().forEach(period -> {
            var original = evaluate(input, originalTrend, CandleTimeframe.fromCode(period.timeframe()),
                    "BINANCE_SPOT:SMALLUSDT", AT);
            assertThat(period.quality()).isEqualTo("HELD");
            assertThat(period.score()).isNull();
            assertThat(period.entryScore()).isNull();
            assertThat(period.exitScore()).isNull();
            assertThat(period.context().score()).isNull();
            assertThat(period.metrics()).isNull();
            assertThat(period.parts()).isEmpty();
            assertThat(period.candleThrough()).isEqualTo(original.candleThrough());
            assertThat(period.inputHash()).isEqualTo(original.inputHash());
            assertThat(period.blockers()).anyMatch(reason -> reason.contains("정밀도"));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"ZERO_OHLC", "OFF_UTC_BOUNDARY"})
    void invalidAltCandlePricesOrUtcBoundariesCannotLeakATrendScore(String fault) {
        var input = fixture(BTC_SCALE, BigDecimal.ONE, 1);
        input.replaceAll((tf, bars) -> bars.stream().map(c -> {
            var p = c.bar();
            if (fault.equals("ZERO_OHLC")) {
                return new TrendStateEngine.Candle(new PriceBar(p.openTime(), BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, p.volume()), c.closeTime(), c.closed(), c.receivedAt());
            }
            return new TrendStateEngine.Candle(new PriceBar(p.openTime().minusSeconds(3600), p.open(), p.high(),
                    p.low(), p.close(), p.volume()), c.closeTime().minusSeconds(3600), c.closed(), c.receivedAt().minusSeconds(3600));
        }).toList());
        // This old core path is intentionally unchanged; the alt boundary must suppress these unusable inputs.
        var raw = trend.analyze(input, AT);
        assertThat(raw.score()).isNotNull();
        if (fault.equals("ZERO_OHLC")) assertThat(raw.score()).isEqualTo(50);
        var feed = guarded(input);
        assertThat(feed.trendState().score()).isNull();
        feed.trendState().timeframes().forEach(frame -> {
            assertThat(frame.score()).isNull();
            assertThat(frame.status()).isEqualTo("INSUFFICIENT_DATA");
            assertThat(frame.candleCount()).isEqualTo(250);
            assertThat(frame.warnings()).anyMatch(reason -> reason.contains("원자료 검증 실패"));
        });
        feed.periods().forEach(period -> {
            assertThat(period.quality()).isEqualTo("HELD");
            assertThat(period.score()).isNull();
            assertThat(period.context().score()).isNull();
            assertThat(period.blockers()).anyMatch(reason -> reason.contains("원자료 검증 실패"));
        });
    }

    @Test
    void writesRealJacksonReadyAndHeldFixturesForTheFrontendContractCheck() throws IOException {
        var ready = guarded(fixture(BigDecimal.ONE, BigDecimal.ONE, 1));
        var held = guarded(fixture(TINY_ALT_SCALE, BigDecimal.ONE, 1));
        assertThat(ready.periods()).allMatch(period -> period.quality().equals("READY"));
        assertThat(held.periods()).allMatch(period -> period.quality().equals("HELD"));
        var output = Path.of("target", "alt-rule-fixtures");
        Files.createDirectories(output);
        var json = new ObjectMapper();
        Files.writeString(output.resolve("ready.json"), json.writeValueAsString(ready));
        Files.writeString(output.resolve("held.json"), json.writeValueAsString(held));
    }

    @Test
    void aPrecisionRejectedWeeklyDirectionCannotAuthorizeDailyEntryOrPoisonValidFourHourAnalysis() {
        var input = fixture(BTC_SCALE, BigDecimal.ONE, 1);
        var baseline = guarded(input);
        input.put("1w", fixture(TINY_ALT_SCALE, BigDecimal.ONE, 1).get("1w"));
        var feed = guarded(input);
        assertThat(feed.trendState().score()).isNull();
        assertThat(frame(feed.trendState(), "1w").score()).isNull();
        assertThat(frame(feed.trendState(), "4h")).isEqualTo(frame(baseline.trendState(), "4h"));
        assertThat(frame(feed.trendState(), "1d")).isEqualTo(frame(baseline.trendState(), "1d"));
        assertComparableTiming(period(baseline, CandleTimeframe.HOUR_4), period(feed, CandleTimeframe.HOUR_4));
        var daily = period(feed, CandleTimeframe.DAY_1);
        assertThat(daily.context().score()).isNull();
        assertThat(daily.entryScore()).isLessThan(70);
        assertThat(daily.blockers()).anyMatch(note -> note.contains("상위 방향 자료가 부족"));
        assertThat(period(feed, CandleTimeframe.WEEK_1).quality()).isEqualTo("HELD");
    }

    @Test
    void coarseQuotedPriceTicksRemainValidWithoutPretendingToHaveUnobservedPrecision() {
        // Integer source ticks are intentional: both feeds encode exactly the same relative path.
        var coarse = fixture(BigDecimal.ONE, BigDecimal.ONE, -1);
        var expensive = fixture(BTC_SCALE, BigDecimal.ONE, -1);
        var coarseTrend = trend.analyze(coarse, AT);
        var expensiveTrend = trend.analyze(expensive, AT);
        assertComparableTrend(expensiveTrend, coarseTrend);
        for (var tf : TIMEFRAMES) {
            assertComparableTiming(evaluate(expensive, expensiveTrend, tf, "BINANCE_SPOT:BTCUSDT", AT),
                    evaluate(coarse, coarseTrend, tf, "UPBIT:KRW-ALT", AT));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"50", "0.001"})
    void aYoungAltWithoutEnoughWeeklyHistoryIsNotGivenAFabricatedNeutralScore(String scale) {
        var input = fixture(new BigDecimal(scale), BigDecimal.ONE, 1);
        var weekly = input.get("1w");
        input.put("1w", new ArrayList<>(weekly.subList(weekly.size() - 199, weekly.size())));
        var result = trend.analyze(input, AT);
        assertThat(result.score()).isNull();
        assertThat(result.state()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(frame(result, "1w").status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(frame(result, "4h").score()).isNotNull();
        assertThat(frame(result, "1d").score()).isNotNull();
        var weeklyTiming = evaluate(input, result, CandleTimeframe.WEEK_1, "BINANCE_SPOT:YOUNGUSDT", AT);
        assertThat(weeklyTiming.quality()).isEqualTo("HELD");
        assertThat(weeklyTiming.score()).isNull();
        var dailyTiming = evaluate(input, result, CandleTimeframe.DAY_1, "BINANCE_SPOT:YOUNGUSDT", AT);
        assertThat(dailyTiming.state()).isNotEqualTo("BUY_REVIEW");
        assertThat(dailyTiming.blockers()).anyMatch(note -> note.contains("상위 방향 자료가 부족"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"50", "0.0000000000001"})
    void illiquidZeroVolumeHistoryDoesNotBecomeAReadyTimingScore(String scale) {
        var input = fixture(new BigDecimal(scale), BigDecimal.ZERO, 1);
        var result = trend.analyze(input, AT);
        assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.score()).isNotNull();
        result.timeframes().forEach(frame -> {
            assertThat(part(frame, "volume").points()).isNull();
            assertThat(part(frame, "volume").value()).isNull();
            assertThat(frame.coveragePercent()).isLessThan(100);
        });
        for (var tf : TIMEFRAMES) {
            var evaluated = evaluate(input, result, tf, "BINANCE_SPOT:ILLIQUIDUSDT", AT);
            assertThat(evaluated.quality()).isEqualTo("HELD");
            assertThat(evaluated.score()).isNull();
            assertThat(evaluated.entryScore()).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"50", "0.0000000000001"})
    void missingAndStaleCandlesAreRejectedAtEveryPriceScale(String scale) {
        var input = fixture(new BigDecimal(scale), BigDecimal.ONE, 1);
        input.get("1d").remove(100);
        var gapped = trend.analyze(input, AT);
        assertThat(gapped.score()).isNull();
        assertThat(frame(gapped, "1d").status()).isEqualTo("GAPPED");
        assertThat(evaluate(input, gapped, CandleTimeframe.DAY_1, "BINANCE_SPOT:ALTUSDT", AT).score()).isNull();

        var complete = fixture(new BigDecimal(scale), BigDecimal.ONE, 1);
        var later = AT.plus(Duration.ofDays(8));
        var stale = trend.analyze(complete, later);
        assertThat(stale.score()).isNull();
        stale.timeframes().forEach(frame -> assertThat(frame.status()).isEqualTo("STALE"));
        for (var tf : TIMEFRAMES) {
            assertThat(evaluate(complete, stale, tf, "BINANCE_SPOT:ALTUSDT", later).quality()).isEqualTo("HELD");
        }
    }

    @Test
    void unobservedFutureAltCandlesCannotChangeEitherRulesPastResult() {
        var input = fixture(TINY_ALT_SCALE, BigDecimal.ONE, 1);
        var baselineTrend = trend.analyze(input, AT);
        var baselineTiming = evaluate(input, baselineTrend, CandleTimeframe.HOUR_4, "BINANCE_SPOT:ALTUSDT", AT);
        var last = input.get("4h").getLast();
        var next = new PriceBar(last.closeTime(), new BigDecimal("0.00001"), new BigDecimal("0.00009"),
                new BigDecimal("0.000001"), new BigDecimal("0.00008"), new BigDecimal("999999"));
        input.get("4h").add(new TrendStateEngine.Candle(next,
                CandleTimeframe.HOUR_4.nextOpenTime(last.closeTime()), true, AT.plusSeconds(1)));
        assertThat(trend.analyze(input, AT)).isEqualTo(baselineTrend);
        assertThat(evaluate(input, baselineTrend, CandleTimeframe.HOUR_4, "BINANCE_SPOT:ALTUSDT", AT)).isEqualTo(baselineTiming);
    }

    private void assertComparableTrend(TrendStateResult expected, TrendStateResult actual) {
        assertThat(actual.score()).isEqualTo(expected.score());
        assertThat(actual.state()).isEqualTo(expected.state());
        assertThat(actual.quality()).isEqualTo(expected.quality());
        assertThat(actual.coveragePercent()).isEqualTo(expected.coveragePercent());
        for (var expectedFrame : expected.timeframes()) {
            var actualFrame = frame(actual, expectedFrame.timeframe());
            assertThat(actualFrame.score()).isEqualTo(expectedFrame.score());
            assertThat(actualFrame.status()).isEqualTo(expectedFrame.status());
            assertThat(actualFrame.asOf()).isEqualTo(expectedFrame.asOf());
            assertThat(actualFrame.candleCount()).isEqualTo(expectedFrame.candleCount());
            for (var expectedPart : expectedFrame.contributions()) {
                assertThat(part(actualFrame, expectedPart.id()).points())
                        .as("%s %s points are denomination independent", actualFrame.timeframe(), expectedPart.id())
                        .isEqualTo(expectedPart.points());
            }
            assertThat(actualFrame.movement().closeChangePercent())
                    .isCloseTo(expectedFrame.movement().closeChangePercent(), within(RATIO_TOLERANCE));
            assertThat(actualFrame.movement().ma120ChangePercent())
                    .isCloseTo(expectedFrame.movement().ma120ChangePercent(), within(RATIO_TOLERANCE));
            assertThat(actualFrame.movement().ma120SlopeAtrPerBar())
                    .isCloseTo(expectedFrame.movement().ma120SlopeAtrPerBar(), within(RATIO_TOLERANCE));
        }
    }

    private void assertComparableTiming(TimingEngine.Result expected, TimingEngine.Result actual) {
        assertThat(actual.quality()).isEqualTo(expected.quality());
        assertThat(actual.state()).isEqualTo(expected.state());
        assertThat(actual.score()).isEqualTo(expected.score());
        assertThat(actual.entryScore()).isEqualTo(expected.entryScore());
        assertThat(actual.rawEntryScore()).isEqualTo(expected.rawEntryScore());
        assertThat(actual.exitScore()).isEqualTo(expected.exitScore());
        assertThat(actual.candleThrough()).isEqualTo(expected.candleThrough());
        assertThat(actual.parts()).isEqualTo(expected.parts());
        assertThat(actual.blockers()).isEqualTo(expected.blockers());
    }

    private TimingEngine.Result evaluate(Map<String, List<TrendStateEngine.Candle>> input,
            TrendStateResult contextTrend, CandleTimeframe timeframe, String market, Instant at) {
        String contextTimeframe = timeframe == CandleTimeframe.HOUR_4 ? "1d" : "1w";
        var upper = frame(contextTrend, contextTimeframe);
        var context = new TimingEngine.Context(upper.timeframe(), upper.status(), upper.score(), upper.asOf());
        var bars = input.get(timeframe.code()).stream().map(c ->
                new TimingEngine.Bar(c.bar(), c.closeTime(), c.receivedAt(), c.closed())).toList();
        return timing.evaluate(market, timeframe, bars, context, at);
    }

    private TimingService.Feed guarded(Map<String, List<TrendStateEngine.Candle>> input) {
        var market = WatchlistCatalog.find("BINANCE_SPOT", "SMALLUSDT");
        var history = new LinkedHashMap<String, List<CandleData>>();
        var counts = new LinkedHashMap<String, Integer>();
        input.forEach((tf, bars) -> {
            history.put(tf, bars.stream().map(c -> new CandleData(market.provider(), market.symbol(),
                    CandleTimeframe.fromCode(tf), c.bar().openTime(), c.closeTime(), c.bar().open(), c.bar().high(),
                    c.bar().low(), c.bar().close(), c.bar().volume(), c.bar().volume().multiply(c.bar().close()),
                    c.closed(), CandleSource.REST, c.closeTime(), c.receivedAt())).toList());
            counts.put(tf, bars.size());
        });
        var source = new AltRuleHistoryService.Source("READY", false, AT, AT.plusSeconds(300), counts);
        var service = new TimingService(mock(CandleQueryService.class), trend, timing, Clock.fixed(AT, ZoneOffset.UTC));
        return service.analyzeAlt(market, 12L, new AltRuleHistoryService.View(source, history));
    }

    private TimingEngine.Result period(TimingService.Feed feed, CandleTimeframe timeframe) {
        return feed.periods().stream().filter(period -> period.timeframe().equals(timeframe.code())).findFirst().orElseThrow();
    }

    private TrendStateResult.TimeframeEvidence frame(TrendStateResult result, String timeframe) {
        return result.timeframes().stream().filter(frame -> frame.timeframe().equals(timeframe)).findFirst().orElseThrow();
    }

    private Contribution part(TrendStateResult.TimeframeEvidence frame, String id) {
        return frame.contributions().stream().filter(part -> part.id().equals(id)).findFirst().orElseThrow();
    }

    private Map<String, List<TrendStateEngine.Candle>> fixture(BigDecimal priceScale, BigDecimal volumeScale, int direction) {
        var result = new LinkedHashMap<String, List<TrendStateEngine.Candle>>();
        int[] wave = {0, 6, 12, 18, 12, 6, 0, -6, -12, -18, -12, -6};
        for (var tf : TIMEFRAMES) {
            var candles = new ArrayList<TrendStateEngine.Candle>();
            var through = tf.floorOpenTime(AT);
            var first = through;
            for (int index = 0; index < 250; index++) first = tf.previousOpenTime(first);
            var openTime = first;
            for (int index = 0; index < 250; index++) {
                var close = BigDecimal.valueOf(1000L + direction * index + wave[index % wave.length]);
                var prices = new PriceBar(openTime, close.subtract(BigDecimal.valueOf(direction)).multiply(priceScale),
                        close.add(BigDecimal.valueOf(3)).multiply(priceScale),
                        close.subtract(BigDecimal.valueOf(3)).multiply(priceScale), close.multiply(priceScale),
                        BigDecimal.valueOf(10L + index % 4).multiply(volumeScale));
                var closeTime = tf.nextOpenTime(openTime);
                candles.add(new TrendStateEngine.Candle(prices, closeTime, true, closeTime.plusSeconds(1)));
                openTime = closeTime;
            }
            result.put(tf.code(), candles);
        }
        return result;
    }
}
