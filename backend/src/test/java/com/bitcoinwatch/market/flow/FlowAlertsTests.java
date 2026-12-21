package com.bitcoinwatch.market.flow;
import static org.assertj.core.api.Assertions.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class FlowAlertsTests {
    static final Instant SLOT=FlowRulesTests.END;
    com.bitcoinwatch.market.flow.MarketFlowEngine.Assessment risk(){return FlowRulesTests.assess(List.of(FlowRulesTests.feature("PRICE_CHANGE_4H",-4),FlowRulesTests.feature("BYBIT_OI_4H",-5)),List.of(FlowRulesTests.window("BYBIT_LIQUIDATION",4,0,2000000,0),FlowRulesTests.window("BYBIT_LIQUIDATION",72,0,4000000,0)));}
    @Test void oneCloseDoesNotIssueNormalAlert(){assertThat(FlowAlerts.evaluate(risk(),null,SLOT,null,List.of())).isEmpty();}
    @Test void twoAdjacentClosesIssueAlert(){assertThat(FlowAlerts.evaluate(risk(),risk(),SLOT,SLOT.minusSeconds(14400),List.of())).extracting(FlowAlerts.Proposal::code).containsExactly("LEVERAGE_FLUSH");}
    @Test void offlineGapBreaksConsecutiveCondition(){assertThat(FlowAlerts.evaluate(risk(),risk(),SLOT,SLOT.minusSeconds(28800),List.of())).isEmpty();}
    @Test void duplicateSuppressedForSixHours(){var old=new FlowAlerts.Alert("a","b","LEVERAGE_FLUSH","WARNING",SLOT.minusSeconds(3600),"old");assertThat(FlowAlerts.evaluate(risk(),risk(),SLOT,SLOT.minusSeconds(14400),List.of(old))).isEmpty();}
    @Test void expiredCooldownCanNotifyAgain(){var old=new FlowAlerts.Alert("a","b","LEVERAGE_FLUSH","WARNING",SLOT.minusSeconds(21601),"old");assertThat(FlowAlerts.evaluate(risk(),risk(),SLOT,SLOT.minusSeconds(14400),List.of(old))).hasSize(1);}
    @Test void higherSeverityIsNotSuppressedByLowerSeverity(){var old=new FlowAlerts.Alert("a","b","LEVERAGE_FLUSH","INFO",SLOT.minusSeconds(60),"old");assertThat(FlowAlerts.evaluate(risk(),risk(),SLOT,SLOT.minusSeconds(14400),List.of(old))).hasSize(1);}
    @Test void missingDataIsNotRiskResolved(){var missing=FlowRulesTests.assess(List.of(),List.of());assertThat(FlowAlerts.evaluate(missing,risk(),SLOT,SLOT.minusSeconds(14400),List.of())).isEmpty();}
    @Test void urgentCollapseNeedsClosedStructureAndThreePercentDrop(){var a=FlowRulesTests.assess(List.of(FlowRulesTests.feature("PRICE_CHANGE_4H",-4),FlowRulesTests.feature("STRUCTURE_BROKEN",1)),List.of());assertThat(FlowAlerts.evaluate(a,null,SLOT,null,List.of())).extracting(FlowAlerts.Proposal::code).containsExactly("URGENT_STRUCTURE_BREAK");}
}
