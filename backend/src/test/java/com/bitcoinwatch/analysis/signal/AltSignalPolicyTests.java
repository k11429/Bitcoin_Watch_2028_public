package com.bitcoinwatch.analysis.signal;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.watchlist.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AltSignalPolicyTests {
    final AltSignalPolicy policy = new AltSignalPolicy(new TechnicalIndicatorEngine());
    final WatchlistCatalog.Market market = WatchlistCatalog.find("UPBIT", "KRW-LINK");
    final Instant at = SignalEngineTests.AT;
    SignalEngine.Result base(Integer score) {
        return new SignalEngine.Result(SignalEngine.SPOT_VERSION, "RESEARCH_PREVIEW", market.key(), "4h", at, "input", "btc-regime", score == null ? "HELD" : "INTEREST",
                score, 90, "READY", 100, "NO_ELEVATED_FLAG", at, 200, List.of(), List.of(), List.of());
    }
    WatchlistMarketService.View view(String status, String relative, String amount) {
        var r = new RelativePerformance.Comparison(7, relative == null ? "WAITING_FOR_SOURCE" : "READY", at.minusSeconds(604800), at,
                BigDecimal.TEN, BigDecimal.ONE, relative == null ? null : new BigDecimal(relative));
        return new WatchlistMarketService.View(market, status, false, at, at,
                new WatchlistMarketClient.Quote(BigDecimal.TEN, BigDecimal.ONE, "UTC_PREVIOUS_CLOSE", at, at, amount == null ? null : new BigDecimal(amount)), at, r, r);
    }
    SignalEngine.Result apply(Integer score, String relative, String amount, String history, String source, boolean caution) {
        return policy.apply(base(score), market, List.of(), view(source, relative, amount), view("READY", "0", "1000000"), history, caution);
    }
    @Test void completePositiveRelativeEvidenceCanRetainScoreWithoutAddingPoints() {
        var result = apply(90, "2", "10000", "READY", "READY", false);
        assertThat(result.score()).isEqualTo(90); assertThat(result.state()).isEqualTo("INTEREST");
        assertThat(result.market()).isEqualTo("UPBIT:KRW-LINK");
        assertThat(result.notes()).anyMatch(n -> n.contains("Funding·OI·뉴스"));
    }
    @Test void missingAndWeakRelativePerformanceCapInsteadOfInventingEvidence() {
        assertThat(apply(90, null, "10000", "READY", "READY", false).score()).isEqualTo(59);
        assertThat(apply(90, "0", "10000", "READY", "READY", false).score()).isEqualTo(69);
        assertThat(apply(90, "-4", "10000", "READY", "READY", false).state()).isEqualTo("WATCH");
    }
    @Test void absentAndVeryLowTurnoverAreLimited() {
        assertThat(apply(90, "2", null, "READY", "READY", false).score()).isEqualTo(59);
        assertThat(apply(90, "2", "999", "READY", "READY", false).score()).isEqualTo(59);
        assertThat(apply(90, "2", "1000", "READY", "READY", false).score()).isEqualTo(90);
    }
    @Test void staleFailedMissingHistoryAndExchangeCautionHoldFinalScore() {
        for (var status : List.of("STALE", "SOURCE_UNAVAILABLE", "NOT_LISTED", "LOADING", "BUSY", "DISABLED")) {
            assertThat(apply(90, "2", "10000", status, "READY", false).score()).isNull();
            assertThat(apply(90, "2", "10000", "READY", status, false).score()).isNull();
        }
        assertThat(apply(90, "2", "10000", "READY", "READY", true).state()).isEqualTo("HELD");
        assertThat(apply(null, "2", "10000", "READY", "READY", false).score()).isNull();
    }
    @Test void stablePriceAssetsAreRegisteredButNotScored() {
        var result = policy.apply(base(90), WatchlistCatalog.find("UPBIT", "KRW-USDC"), List.of(), view("READY", "2", "10000"), view("READY", "0", "1000000"), "READY", false);
        assertThat(result.state()).isEqualTo("HELD"); assertThat(result.limitations()).anyMatch(l -> l.contains("가격 연동형"));
    }
    @Test void altInputsStaySeparatedAndCannotUseAnotherMarketsBarsHash() {
        var fixture = new SignalEngineTests();
        var btc = fixture.engine.evaluate(fixture.bars(), fixture.regime("READY", "NO_ELEVATED_FLAG"));
        var alt = fixture.engine.evaluate(fixture.bars(), fixture.regime("READY", "NO_ELEVATED_FLAG"), market.key());
        assertThat(alt.market()).isEqualTo(market.key()); assertThat(alt.ruleVersion()).isEqualTo(SignalEngine.SPOT_VERSION);
        assertThat(alt.inputHash()).isNotEqualTo(btc.inputHash()); assertThat(alt.technicalSubtotal()).isEqualTo(btc.technicalSubtotal());
    }
    @Test void veryLargeAtrCapsAnOtherwisePositiveResearchScore() {
        var bars = new SignalEngineTests().bars().stream().map(b -> {
            var p = b.prices();
            return new SignalEngine.Bar(new com.bitcoinwatch.analysis.PriceBar(p.openTime(), p.open(), p.high().multiply(BigDecimal.TWO),
                    p.low().divide(BigDecimal.TWO), p.close(), p.volume()), b.closeTime(), b.receivedAt(), b.closed());
        }).toList();
        var result = policy.apply(base(90), market, bars, view("READY", "2", "10000"), view("READY", "0", "1000000"), "READY", false);
        assertThat(result.score()).isEqualTo(59); assertThat(result.limitations()).anyMatch(l -> l.contains("ATR / 종가"));
    }
}
