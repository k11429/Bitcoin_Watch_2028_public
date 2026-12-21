package com.bitcoinwatch.investment;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.investment.InvestmentDecisionEngine.*;

class InvestmentDecisionEngineTests {
    final InvestmentDecisionEngine engine = new InvestmentDecisionEngine();
    static final Instant AT = Instant.parse("2026-09-12T04:01:00Z");
    static BigDecimal d(String s) { return s == null ? null : new BigDecimal(s); }
    static InvestmentPlan plan(String cash, String other, String weight, String risk, String fee) {
        return new InvestmentPlan("UPBIT",d("1"),d("0.5"),d("80"),d(cash),d(other),d(weight),d(risk),d(fee),d("105"),d("120"),d("90"),"keep",null);
    }
    static Evidence evidence(String price, String quality, String risk, int day, int week, Instant closed) {
        return new Evidence(AT,"UPBIT:KRW-BTC",true,d(price),d("99"),closed,
                new Horizon("1d","READY","UP",day,AT.minusSeconds(60)),
                new Horizon("1w","READY","UP",week,AT.minusSeconds(4*86400)),quality,risk,"regime-fixture","hash","trend-v1","regime-v1",d("95"),d("120"),List.of());
    }
    Evidence good() { return evidence("100","READY","NO_ELEVATED_FLAG",70,70,AT.minusSeconds(60)); }
    @Test void separatesCoreAndTradingAndMeetsOnlyAllBuyConditions() {
        var r=engine.evaluate(plan("100","0","80","30","0"),good());
        assertThat(r.core().state()).isEqualTo("MAINTAIN");
        assertThat(r.buy().state()).isEqualTo("CONDITIONS_MET");
        assertThat(r.sell().state()).isEqualTo("WAIT");
        assertThat(r.coreQuantity()).isEqualByComparingTo("1");
        assertThat(r.tradingQuantity()).isEqualByComparingTo("0.5");
        assertThat(r.capacity().maximumAdditionalQuantity()).isEqualByComparingTo("0.5");
        assertThat(r.capacity().unrealizedPnl()).isEqualByComparingTo("30");
    }
    @Test void feesAndExistingTradingRiskLimitCapacityWithoutCountingCoreRisk() {
        var c=engine.capacity(plan("1000","0","100","15","1"),d("100"));
        assertThat(c.existingTradingRisk()).isEqualByComparingTo("5.45");
        assertThat(c.remainingRisk()).isEqualByComparingTo("9.55");
        assertThat(c.maximumAdditionalQuantity()).isEqualByComparingTo("0.802521");
        assertThat(c.maximumAdditionalCash()).isEqualByComparingTo("81.054621");
    }
    @Test void purchaseFeesAlsoShrinkWeightDenominatorAndNeverExceedCash() {
        var p=plan("100","0","80","10000","1");
        var c=engine.capacity(p,d("100"));
        var q=c.maximumAdditionalQuantity();
        assertThat(q).isEqualByComparingTo("0.49603174");
        var afterBtc=d("150").add(q.multiply(d("100")));
        var afterTotal=d("250").subtract(q);
        assertThat(afterBtc.divide(afterTotal,java.math.MathContext.DECIMAL128)).isLessThanOrEqualTo(d("0.8"));
        var cash=engine.capacity(plan("1","1000","100","10000","1"),d("100"));
        assertThat(cash.maximumAdditionalCash()).isLessThanOrEqualTo(d("1"));
    }
    @Test void missingIsHeldWhileExplicitZeroIsZeroCapacity() {
        assertThat(engine.capacity(plan(null,"0","80","30","0"),d("100")).maximumAdditionalCash()).isNull();
        var zero=engine.capacity(plan("0","100","80","30","0"),d("100"));
        assertThat(zero.status()).isEqualTo("READY");
        assertThat(zero.maximumAdditionalCash()).isZero();
        assertThat(engine.capacity(plan("100","0","80","0","0"),d("100")).maximumAdditionalQuantity()).isZero();
    }
    @Test void stopsAndProfitsStillShowWithUnknownMacroAndWeakLongTrend() {
        var p=plan("100","0","80","30","0");
        var stop=engine.evaluate(p,evidence("89","HELD","UNKNOWN",20,20,AT.minusSeconds(60)));
        assertThat(stop.sell().state()).isEqualTo("STOP_REVIEW");
        assertThat(stop.buy().state()).isEqualTo("WAIT");
        assertThat(stop.capacity().status()).isEqualTo("HELD");
        assertThat(stop.core().state()).isEqualTo("REVIEW");
        var profit=engine.evaluate(p,evidence("120","HELD","UNKNOWN",70,70,AT.minusSeconds(60)));
        assertThat(profit.sell().state()).isEqualTo("PROFIT_REVIEW");
    }
    @Test void futureAndStalePricesCannotProduceActionableConditions() {
        for(var time:List.of(AT.plusSeconds(1),AT.minusSeconds(4*3600+181))) {
            var r=engine.evaluate(plan("100","0","80","30","0"),evidence("120","READY","NO_ELEVATED_FLAG",70,70,time));
            assertThat(r.sell().state()).isEqualTo("HELD"); assertThat(r.buy().state()).isEqualTo("HELD"); assertThat(r.referencePrice()).isNull();
        }
    }
    @Test void noTradingPositionDoesNotSellCoreAndReviewDateIsIndependent() {
        var p=new InvestmentPlan("UPBIT",d("1"),d("0"),null,d("100"),d("0"),d("80"),d("30"),d("0"),d("105"),d("120"),d("90"),"memo",LocalDate.parse("2026-09-12"));
        var r=engine.evaluate(p,evidence("130","READY","NO_ELEVATED_FLAG",70,70,AT.minusSeconds(60)));
        assertThat(r.sell().state()).isEqualTo("NO_POSITION"); assertThat(r.core().state()).isEqualTo("REVIEW");
    }
    @Test void weakLongTrendAndElevatedRiskBlockBuyingAndWrongMarketIsRejected() {
        var p=plan("100","0","80","30","0");
        assertThat(engine.evaluate(p,evidence("100","READY","CAUTION",70,70,AT.minusSeconds(60))).buy().state()).isEqualTo("WAIT");
        assertThat(engine.evaluate(p,evidence("100","READY","NO_ELEVATED_FLAG",39,70,AT.minusSeconds(60))).buy().state()).isEqualTo("WAIT");
        var foreign=new InvestmentPlan("BINANCE_SPOT",p.coreQuantity(),p.tradingQuantity(),p.averageCost(),p.cash(),p.otherAssets(),p.maxWeightPercent(),p.lossBudget(),p.feePercent(),p.buyBelow(),p.takeProfit(),p.stopLoss(),p.thesis(),p.reviewDate());
        assertThatThrownBy(()->engine.evaluate(foreign,good())).isInstanceOf(IllegalArgumentException.class);
    }
}
