package com.bitcoinwatch.market.flow;
import static org.assertj.core.api.Assertions.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class FlowPerformanceTests {
    Instant start=FlowRulesTests.END;
    List<FlowPerformance.Bar> bars(){var out=new ArrayList<FlowPerformance.Bar>();for(int i=0;i<168;i++)out.add(new FlowPerformance.Bar(start.plusSeconds(i*3600L),BigDecimal.valueOf(100),BigDecimal.valueOf(120),BigDecimal.valueOf(90),BigDecimal.valueOf(110)));return out;}
    @Test void futurePeriodCannotBeEvaluatedEarly(){assertThat(FlowPerformance.calculate(7,start,start.plusSeconds(100),bars()).status()).isEqualTo("NOT_MATURED");}
    @Test void completePeriodHasReturnAndMfeMaeDca(){var o=FlowPerformance.calculate(7,start,start.plusSeconds(7*86400),bars());assertThat(o.returnPercent()).isEqualByComparingTo("10");assertThat(o.maePercent()).isEqualByComparingTo("-10");assertThat(o.mfePercent()).isEqualByComparingTo("20");assertThat(o.dailyDcaPercent()).isEqualByComparingTo("10");assertThat(o.inputHash()).hasSize(64);}
    @Test void missingHourlyCandleIsGapNotZeroReturn(){var b=new ArrayList<>(bars());b.remove(50);var o=FlowPerformance.calculate(7,start,start.plusSeconds(7*86400),b);assertThat(o.status()).isEqualTo("GAP");assertThat(o.returnPercent()).isNull();}
    @Test void duplicateOrOffsetCandleCannotFillGap(){var b=new ArrayList<>(bars());b.set(50,b.get(49));assertThat(FlowPerformance.calculate(7,start,start.plusSeconds(7*86400),b).status()).isEqualTo("GAP");}
}
