package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class DerivativesPayloadMapperTests {
    private final DerivativesPayloadMapper mapper = new DerivativesPayloadMapper(new ObjectMapper());
    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private static final String FUNDING = "[{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"0.0001\",\"fundingTime\":1000},{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"0.0002\",\"fundingTime\":2000}]";
    private static final String OI = "[{\"symbol\":\"BTCUSDT\",\"sumOpenInterest\":\"10\",\"sumOpenInterestValue\":\"1000000\",\"timestamp\":1000}]";
    private static final String PRICES = "[[1000,\"100\",\"110\",\"90\",\"105\"]]";

    @Test
    void binanceUsesBtcQuantityNotNotionalAndPriceOpenNotUnclosedCandleClose() {
        var snapshot = mapper.parse("BINANCE_FUTURES", FUNDING, OI, PRICES, NOW, "https://example.test");
        assertThat(snapshot.openInterestBtc().getFirst().value()).isEqualByComparingTo("10");
        assertThat(snapshot.pricesUsdt().getFirst().value()).isEqualByComparingTo("100");
        assertThat(snapshot.funding().getLast().value()).isEqualByComparingTo("0.0002");
    }

    @Test
    void bybitUsesSingleSideAndNormalizesBothSideFallback() {
        String rates = wrap("[{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"0.0001\",\"fundingRateTimestamp\":\"1000\"}]");
        String both = "[{\"openInterest\":\"20\",\"timestamp\":\"1000\"}]";
        String single = "[{\"openInterest\":\"20\",\"singleOpenInterest\":\"10\",\"timestamp\":\"1000\"}]";
        var a = mapper.parse("BYBIT", rates, wrap(both), wrap(PRICES), NOW, "https://example.test");
        var b = mapper.parse("BYBIT", rates, wrap(single), wrap(PRICES), NOW, "https://example.test");
        assertThat(a.openInterestBtc()).isEqualTo(b.openInterestBtc());
        assertThat(a.openInterestBasis()).isEqualTo("BYBIT_BOTH_SIDES_DIVIDED_BY_TWO");
        assertThat(b.openInterestBasis()).isEqualTo("BYBIT_SINGLE_SIDE");
    }

    @Test
    void sortsDescendingInputAndRejectsConflictingDuplicates() {
        var snapshot = mapper.parse("BINANCE_FUTURES", FUNDING, OI, "[[2000,\"102\"],[1000,\"100\"]]", NOW, "https://example.test");
        assertThat(snapshot.pricesUsdt().getFirst().at()).isEqualTo(Instant.ofEpochMilli(1000));
        assertThatThrownBy(() -> mapper.parse("BINANCE_FUTURES", FUNDING, OI, "[[1000,\"102\"],[1000,\"100\"]]", NOW, "https://example.test"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsWrongSymbolInverseCategoryErrorCodeAndMissingNumbers() {
        assertThatThrownBy(() -> mapper.parse("BINANCE_FUTURES", FUNDING.replace("BTCUSDT", "ETHUSDT"), OI, PRICES, NOW, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.parse("BYBIT", wrap("[]").replace("linear", "inverse"), wrap("[]"), wrap("[]"), NOW, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.parse("BYBIT", "{\"retCode\":10006}", wrap("[]"), wrap("[]"), NOW, "x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.parse("BINANCE_FUTURES", FUNDING, OI.replace("\"10\"", "\"\""), PRICES, NOW, "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }
    private String wrap(String rows) { return "{\"retCode\":0,\"result\":{\"category\":\"linear\",\"symbol\":\"BTCUSDT\",\"list\":" + rows + "}}"; }
    @Test void intervalMetadataUsesProviderUnitsAndNeverBackdatesCurrentInformation() {
        var bybit = mapper.fundingSchedules("BYBIT",wrap("[{\"symbol\":\"BTCUSDT\",\"fundingInterval\":240}]"),NOW,"official").getFirst();
        var binance = mapper.fundingSchedules("BINANCE_FUTURES","[{\"symbol\":\"BTCUSDT\",\"fundingIntervalHours\":4}]",NOW,"official").getFirst();
        assertThat(bybit.intervalMinutes()).isEqualTo(240); assertThat(binance.intervalMinutes()).isEqualTo(240);
        assertThat(bybit.observedFrom()).isEqualTo(NOW); assertThat(bybit.receivedAt()).isEqualTo(NOW);
        assertThat(bybit.effectiveFrom()).isNull(); assertThat(binance.effectiveFrom()).isNull();
    }
    @Test void absentBinanceAdjustedContractDoesNotMeanEightHoursAndMalformedMetadataFailsClosed() {
        assertThat(mapper.fundingSchedules("BINANCE_FUTURES","[]",NOW,"official")).isEmpty();
        assertThat(mapper.fundingSchedules("BINANCE_FUTURES","[{\"symbol\":\"ETHUSDT\",\"fundingIntervalHours\":8}]",NOW,"official")).isEmpty();
        assertThatThrownBy(() -> mapper.fundingSchedules("BINANCE_FUTURES","[{\"symbol\":\"BTCUSDT\"}]",NOW,"official"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.fundingSchedules("BYBIT",wrap("[{\"symbol\":\"BTCUSDT\",\"fundingInterval\":0}]"),NOW,"official"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
