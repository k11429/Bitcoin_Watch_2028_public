package com.bitcoinwatch.market.flow;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class EtfFlowsTests {
    static final Instant AT=Instant.parse("2026-09-23T00:00:00Z");
    static EtfFlows.Entry entry(LocalDate date,int revision,String status,BigDecimal value,Instant available){return new EtfFlows.Entry(UUID.randomUUID().toString(),date,revision,status,value,status.equals("REPORTED")||status.equals("REVISED"),date.atTime(17,0).atZone(EtfCalendar.NEW_YORK).toInstant(),available,"https://farside.co.uk/btc/",EtfFlows.COVERAGE,"test","a".repeat(64));}
    @Test void weekendsAndPublishedHolidayAreNotMissingTradingDays(){assertThat(EtfCalendar.latestClosed(Instant.parse("2026-09-07T21:00:00Z"))).isEqualTo(LocalDate.parse("2026-09-04"));assertThat(EtfCalendar.trading(LocalDate.parse("2027-12-31"))).isTrue();assertThat(EtfCalendar.trading(LocalDate.parse("2026-04-03"))).isFalse();}
    @Test void earlyCloseAndDstUseNewYorkTime(){assertThat(EtfCalendar.close(LocalDate.parse("2026-11-27"))).isEqualTo(Instant.parse("2026-11-27T18:00:00Z"));assertThat(EtfCalendar.close(LocalDate.parse("2026-09-22"))).isEqualTo(Instant.parse("2026-09-22T20:00:00Z"));}
    @Test void unsupportedCalendarIsNotInvented(){assertThat(EtfFlows.evaluate(List.of(),Instant.parse("2029-02-01T20:00:00Z")).status()).isEqualTo("CALENDAR_UNSUPPORTED");}
    @Test void allMissingDoesNotBecomeZero(){var r=EtfFlows.evaluate(List.of(),AT);assertThat(r.windows()).allMatch(w->w.netUsd()==null&&w.status().equals("PENDING"));}
    @Test void pendingEvenWithErroneousNumericZeroIsExcluded(){var r=EtfFlows.evaluate(List.of(entry(LocalDate.parse("2026-09-22"),1,"PENDING",BigDecimal.ZERO,AT)),AT);assertThat(r.windows().getFirst().netUsd()).isNull();}
    @Test void actualReportedZeroIsValid(){var r=EtfFlows.evaluate(List.of(entry(LocalDate.parse("2026-09-22"),1,"REPORTED",BigDecimal.ZERO,AT)),AT);assertThat(r.windows().getFirst().netUsd()).isZero();}
    @Test void futureRevisionCannotRewritePriorSnapshot(){var date=LocalDate.parse("2026-09-22");var first=entry(date,1,"REPORTED",BigDecimal.ONE,AT);var second=entry(date,2,"REVISED",BigDecimal.TEN,AT.plusSeconds(60));assertThat(EtfFlows.evaluate(List.of(first,second),AT).windows().getFirst().netUsd()).isEqualByComparingTo("1");assertThat(EtfFlows.evaluate(List.of(first,second),AT.plusSeconds(60)).windows().getFirst().netUsd()).isEqualByComparingTo("10");}
    @Test void fiveTradingDaysSkipWeekendButRequireEveryDay(){var rows=EtfCalendar.ending(LocalDate.parse("2026-09-22"),5).stream().map(d->entry(d,1,"REPORTED",new BigDecimal("1000000"),AT)).toList();assertThat(EtfFlows.evaluate(rows,AT).windows().get(2).netUsd()).isEqualByComparingTo("5000000");assertThat(EtfFlows.evaluate(rows.subList(0,4),AT).windows().get(2).netUsd()).isNull();}
    @Test void missingLatestDoesNotUseOldReadyDayAsCurrent(){var r=EtfFlows.evaluate(List.of(entry(LocalDate.parse("2026-09-21"),1,"REPORTED",BigDecimal.TEN,AT)),AT);assertThat(r.expectedThrough()).isEqualTo(LocalDate.parse("2026-09-22"));assertThat(r.windows().getFirst().netUsd()).isNull();}
    @Test void manualInputsRejectFuturePublishedPartialCompleteAndPendingZero(){var d=LocalDate.parse("2026-09-22");for(var i:List.of(new MarketFlowStore.EtfInput(d,"PENDING",BigDecimal.ZERO,false,null,"https://farside.co.uk/btc/","",0),new MarketFlowStore.EtfInput(d,"REPORTED",BigDecimal.ONE,true,AT.plusSeconds(1),"https://farside.co.uk/btc/","",0),new MarketFlowStore.EtfInput(d,"PARTIAL",BigDecimal.ONE,true,AT,"https://farside.co.uk/btc/","",0)))assertThatThrownBy(()->MarketFlowStore.validate(i,AT)).isInstanceOf(IllegalArgumentException.class);}
    @Test void sourceAndHolidayScopeAreStrict(){assertThatThrownBy(()->MarketFlowStore.validate(new MarketFlowStore.EtfInput(LocalDate.parse("2026-09-22"),"PENDING",null,false,null,"http://localhost","",0),AT)).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->MarketFlowStore.validate(new MarketFlowStore.EtfInput(LocalDate.parse("2026-09-20"),"REPORTED",BigDecimal.ZERO,true,AT,"https://farside.co.uk/btc/","",0),AT)).isInstanceOf(IllegalArgumentException.class);}
}
