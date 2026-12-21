package com.bitcoinwatch.market.flow;
import static org.assertj.core.api.Assertions.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class FlowExternalTests {
    static final Instant AT=FlowRulesTests.AT;
    static FlowExternalStore.Input input(String metric,double value,Instant at,String definition){return new FlowExternalStore.Input(metric,BigDecimal.valueOf(value),at,at,"provider","https://example.com/metrics",definition,"labels-v1",true,true,"source checked",0);}
    static FlowExternalStore.Entry entry(String metric,double value,int days,String definition){return new FlowExternalStore.Entry(UUID.randomUUID().toString(),1,AT,"a".repeat(64),input(metric,value,AT.minusSeconds(days*86400L),definition));}
    @Test void noObservationsMeanUnknownNotLowPressure(){assertThat(FlowExternalStore.features(List.of(),AT).stream().filter(f->f.id().equals("EXTERNAL_SUPPLY_PRESSURE")).findFirst().orElseThrow().value()).isNull();}
    @Test void twoCompatibleSourcesCanConfirmPotentialPressure(){var entries=List.of(entry("EXCHANGE_NETFLOW",10,2,"v1"),entry("EXCHANGE_NETFLOW",20,1,"v1"),entry("WHALE_BALANCE",100,2,"v1"),entry("WHALE_BALANCE",90,1,"v1"));assertThat(FlowExternalStore.features(entries,AT).stream().filter(f->f.id().equals("EXTERNAL_SUPPLY_PRESSURE")).findFirst().orElseThrow().value()).isEqualByComparingTo("1");}
    @Test void providerDefinitionChangeIsNotAChangeInHoldings(){var entries=List.of(entry("EXCHANGE_NETFLOW",10,2,"v1"),entry("EXCHANGE_NETFLOW",20,1,"v1"),entry("WHALE_BALANCE",100,2,"v1"),entry("WHALE_BALANCE",90,1,"v2"));assertThat(FlowExternalStore.features(entries,AT).stream().filter(f->f.id().equals("EXTERNAL_SUPPLY_PRESSURE")).findFirst().orElseThrow().value()).isNull();}
    @Test void missingFxCannotAssumeDollarParity(){var e=entry("BTC_KRW",100000000,0,"v1");assertThat(FlowExternalStore.features(List.of(e),AT).stream().filter(f->f.id().equals("KIMCHI_PREMIUM")).findFirst().orElseThrow().value()).isNull();}
    @Test void synchronizedPremiumUsesBothFxRates(){var e=List.of(entry("BTC_KRW",110000000,0,"v1"),entry("BTC_USDT",100000,0,"v1"),entry("USD_KRW",1000,0,"v1"),entry("USDT_USD",1,0,"v1"));assertThat(FlowExternalStore.features(e,AT).stream().filter(f->f.id().equals("KIMCHI_PREMIUM")).findFirst().orElseThrow().value()).isEqualByComparingTo("10");}
    @Test void stalePriceCannotBeUsedForPremium(){var e=List.of(entry("BTC_KRW",110000000,1,"v1"),entry("BTC_USDT",100000,0,"v1"),entry("USD_KRW",1000,0,"v1"),entry("USDT_USD",1,0,"v1"));assertThat(FlowExternalStore.features(e,AT).stream().filter(f->f.id().equals("KIMCHI_PREMIUM")).findFirst().orElseThrow().value()).isNull();}
    @Test void manualInputCannotBackdatePublicationOrOmitLicense(){var i=input("WHALE_BALANCE",100,AT,"v1");assertThatCode(()->FlowExternalStore.validate(i,AT)).doesNotThrowAnyException();assertThatThrownBy(()->FlowExternalStore.validate(i,AT.minusSeconds(1))).isInstanceOf(IllegalArgumentException.class);var noLicense=new FlowExternalStore.Input(i.metric(),i.value(),i.observationAt(),i.publishedAt(),i.provider(),i.sourceUrl(),i.definitionVersion(),i.labelVersion(),true,false,i.note(),0);assertThatThrownBy(()->FlowExternalStore.validate(noLicense,AT)).isInstanceOf(IllegalArgumentException.class);}
    @Test void arbitraryUrlIsNeverFetchedAndJavascriptIsRejected(){var i=input("WHALE_BALANCE",100,AT,"v1");var bad=new FlowExternalStore.Input(i.metric(),i.value(),i.observationAt(),i.publishedAt(),i.provider(),"javascript:alert(1)",i.definitionVersion(),i.labelVersion(),true,true,i.note(),0);assertThatThrownBy(()->FlowExternalStore.validate(bad,AT)).isInstanceOf(IllegalArgumentException.class);}
}
