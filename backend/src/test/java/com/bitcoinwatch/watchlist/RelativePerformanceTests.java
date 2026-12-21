package com.bitcoinwatch.watchlist;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class RelativePerformanceTests {
    static final Instant AT = Instant.parse("2026-09-09T12:00:00Z");
    List<RelativePerformance.Close> closes(int endPrice) {
        var result = new ArrayList<RelativePerformance.Close>();
        for (int i = 31; i >= 1; i--) result.add(new RelativePerformance.Close(AT.truncatedTo(ChronoUnit.DAYS).minus(i, ChronoUnit.DAYS), BigDecimal.valueOf(i == 1 ? endPrice : 100)));
        return result;
    }
    @Test void ratioIsNotPercentagePointSubtraction() {
        var result = RelativePerformance.calculate(closes(120), closes(110), 7, AT);
        assertThat(result.status()).isEqualTo("READY");
        assertThat(result.assetReturnPercent()).isEqualByComparingTo("20");
        assertThat(result.btcReturnPercent()).isEqualByComparingTo("10");
        assertThat(result.relativePercent().doubleValue()).isCloseTo(9.090909, within(0.00001));
        assertThat(result.through()).isEqualTo(Instant.parse("2026-09-09T00:00:00Z"));
    }
    @Test void btcSelfComparisonIsZeroForBothPeriods() {
        for (int days : List.of(7, 30)) assertThat(RelativePerformance.calculate(closes(120), closes(120), days, AT).relativePercent()).isZero();
    }
    @Test void missingDayIsNotReplacedWithAnOlderBar() {
        var a = closes(120); a.remove(25);
        assertThat(RelativePerformance.calculate(a, closes(110), 7, AT).status()).isEqualTo("INSUFFICIENT_HISTORY");
    }
    @Test void shorterListingHistoryCannotCalculateThirtyDays() {
        assertThat(RelativePerformance.calculate(closes(120).subList(1, 31), closes(110), 30, AT).relativePercent()).isNull();
    }
    @Test void duplicateOrZeroPriceIsInvalid() {
        var a = closes(120); a.add(a.getLast());
        assertThat(RelativePerformance.calculate(a, closes(110), 7, AT).status()).isEqualTo("INVALID_HISTORY");
        assertThat(RelativePerformance.calculate(closes(0), closes(110), 7, AT).status()).isEqualTo("INVALID_HISTORY");
    }
    @Test void currentDayDoesNotContaminateClosedDayComparison() {
        var a = closes(120); a.add(new RelativePerformance.Close(AT.truncatedTo(ChronoUnit.DAYS), BigDecimal.valueOf(900)));
        Collections.reverse(a);
        assertThat(RelativePerformance.calculate(a, closes(110), 7, AT).assetReturnPercent()).isEqualByComparingTo("20");
    }
    @Test void utcRolloverRequiresNewCommonClose() {
        assertThat(RelativePerformance.calculate(closes(120), closes(110), 7, AT.plus(1, ChronoUnit.DAYS)).status()).isEqualTo("INSUFFICIENT_HISTORY");
    }
}
