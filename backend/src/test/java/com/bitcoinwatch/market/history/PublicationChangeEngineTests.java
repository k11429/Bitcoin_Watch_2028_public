package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

class PublicationChangeEngineTests {
    private static final Instant START = Instant.parse("2026-09-09T00:00:00Z");
    private final ObjectMapper json = new ObjectMapper();
    private final PublicationChangeEngine engine = new PublicationChangeEngine();

    private ObjectNode publication(String id, long seconds) {
        var node = (ObjectNode) json.readTree("""
                {
                  "schemaVersion":"analysis-publication-v1","kind":"SCHEDULED_CAPTURE",
                  "market":"BINANCE_SPOT:BTCUSDT","configurationVersion":"sha256:config-v1",
                  "ruleVersions":{"regime":"composite-regime-v1.2","fundingInterval":"funding-interval-v1.0"},
                  "settings":{"captureIntervalSeconds":"300"},
                  "regime":{"direction":"UPTREND","risk":"CAUTION","cycle":"MVRV_1_TO_3","quality":"READY",
                    "areas":[{"id":"TREND","quality":"READY"},{"id":"DERIVATIVES","quality":"READY"}],
                    "warnings":["가격 123456.1234567890123456789 · 최신 1분"],
                    "inputs":{"derivatives":{"quality":"READY","providers":[{
                      "provider":"BYBIT","symbol":"BTCUSDT","status":"READY","priceOiState":"BUILDUP_UP",
                      "priceOiQuality":"READY","fundingQuality":"READY","riskSignals":[],
                      "metrics":{"fundingRatePercent":0.01234567890123456789},"warnings":[]}]},
                      "environment":{"quality":"READY","domains":[{"id":"MACRO","quality":"READY","metrics":[
                        {"id":"VIX","status":"READY","value":21.1234567890123456789,"warnings":[]}
                      ]}]}}},
                  "inputs":{"zoneEvents":[]}
                }
                """);
        node.put("id", id); node.put("evaluatedAt", START.plusSeconds(seconds).toString());
        node.put("publishedAt", START.plusSeconds(seconds + 1).toString());
        return node;
    }
    private ObjectNode regime(JsonNode publication) { return (ObjectNode) publication.path("regime"); }
    private ObjectNode provider(JsonNode publication) {
        return (ObjectNode) publication.path("regime").path("inputs").path("derivatives").path("providers").get(0);
    }
    private ObjectNode environmentMetric(JsonNode publication) {
        return (ObjectNode) publication.path("regime").path("inputs").path("environment").path("domains").get(0).path("metrics").get(0);
    }
    private void signal(ObjectNode publication, String code, String severity) {
        ArrayNode signals = (ArrayNode) provider(publication).path("riskSignals");
        ObjectNode signal = json.createObjectNode(); signal.put("id", "BYBIT:funding-extreme");
        signal.put("code", code); signal.put("severity", severity);
        signal.put("observedAt", START.minusSeconds(3600).toString()); signals.add(signal);
    }
    private ObjectNode event(String id, String state, long occurred, long detected, boolean historical) {
        ObjectNode event = json.createObjectNode(); event.put("id", id); event.put("state", state); event.put("quality", "READY");
        event.put("type", "SUPPORT");
        event.put("occurredAt", START.plusSeconds(occurred).toString());
        event.put("firstDetectedAt", START.plusSeconds(detected).toString()); event.put("historicalReconstruction", historical);
        if (state.equals("CONFIRMED")) event.put("confirmedAt", START.plusSeconds(detected).toString());
        if (state.equals("INVALIDATED")) event.put("invalidatedAt", START.plusSeconds(detected).toString());
        if (state.equals("EXPIRED")) event.put("expiredAt", START.plusSeconds(detected).toString());
        return event;
    }
    private ObjectNode ledger(ObjectNode publication, String status, ObjectNode... events) {
        ObjectNode ledger = json.createObjectNode(); ledger.put("scope", "BINANCE_SPOT/BTCUSDT/1h"); ledger.put("status", status);
        ledger.put("ledgerEvaluatedAt", publication.path("evaluatedAt").asString());
        ArrayNode rows = json.createArrayNode(); for (var event : events) rows.add(event);
        ledger.set("events", rows); ((ArrayNode) publication.path("inputs").path("zoneEvents")).add(ledger); return ledger;
    }

    @Test void unchangedPublicationsAndNumericExplanationNoiseProduceNoChangesAndNeverMutateInput() {
        var before = publication("a", 0); var after = publication("b", 300);
        ((ObjectNode) provider(after).path("metrics")).put("fundingRatePercent", new java.math.BigDecimal("0.0999999999999999999999"));
        environmentMetric(after).put("value", new java.math.BigDecimal("21.9999999999999999999999"));
        regime(after).put("summary", "최신 2분 · 가격 999999.12");
        regime(after).set("warnings", json.readTree("[\"가격 999999.12 · 최신 2분\"]"));
        provider(after).set("warnings", json.readTree("[\"OI 12345.67 · 3분\"]"));
        environmentMetric(after).set("warnings", json.readTree("[\"자료 4분 경과\"]"));
        String originalBefore = json.writeValueAsString(before), originalAfter = json.writeValueAsString(after);
        var comparison = engine.compare(before, after);
        assertThat(comparison.changes()).isEmpty();
        assertThat(json.writeValueAsString(before)).isEqualTo(originalBefore);
        assertThat(json.writeValueAsString(after)).isEqualTo(originalAfter);
        assertThatThrownBy(() -> comparison.changes().add(null)).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> comparison.notes().add("changed")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void adjacentRoundTripKeepsBothTransitionsWithStableDistinctIdentities() {
        var before = publication("a", 0); var middle = publication("b", 300); var after = publication("c", 600);
        regime(before).put("risk", "HIGH"); regime(after).put("risk", "HIGH");
        var down = engine.compare(before, middle).changes(); var up = engine.compare(middle, after).changes();
        assertThat(down).hasSize(1); assertThat(up).hasSize(1);
        assertThat(down.getFirst().kind()).isEqualTo("STATE");
        assertThat(down.getFirst().before()).isEqualTo("HIGH"); assertThat(down.getFirst().after()).isEqualTo("CAUTION");
        assertThat(up.getFirst().before()).isEqualTo("CAUTION"); assertThat(up.getFirst().after()).isEqualTo("HIGH");
        assertThat(down.getFirst().id()).isNotEqualTo(up.getFirst().id());
        assertThat(engine.compare(before, middle).changes()).isEqualTo(down);
        assertThat(engine.compare(before, after).changes()).isEmpty();
        assertThat(up.getFirst().publicationId()).isEqualTo("c");
        assertThat(up.getFirst().evaluatedAt()).isEqualTo(START.plusSeconds(600));
        assertThat(up.getFirst().occurredAt()).isNull();
    }

    @Test void missingRiskToNoFlagIsEvidenceRecoveryRatherThanMarketNormalization() {
        var before = publication("a", 0); var after = publication("b", 300);
        regime(before).put("risk", "PARTIAL_UNKNOWN"); regime(after).put("risk", "NO_ELEVATED_FLAG");
        provider(before).put("fundingQuality", "UNVERIFIED_INTERVAL");
        environmentMetric(before).remove("status");
        var result = engine.compare(before, after);
        assertThat(result.changes()).isNotEmpty().allMatch(change -> change.kind().equals("QUALITY"));
        assertThat(result.changes()).anyMatch(change -> change.key().equals("regime.risk") && change.after().equals("NO_ELEVATED_FLAG"));
        assertThat(result.notes()).anyMatch(note -> note.contains("복구") && note.contains("정상화"));
    }

    @Test void lossOfProviderAndFundingQualityNeverEndsARecordedWarningAndRecoveryDoesNotInventAnEnd() {
        var before = publication("a", 0); signal(before, "POSITIVE_FUNDING_EXTREME", "CAUTION");
        var missing = publication("b", 300); provider(missing).put("fundingQuality", "UNVERIFIED_INTERVAL");
        var loss = engine.compare(before, missing);
        assertThat(loss.changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
        assertThat(loss.notes()).anyMatch(note -> note.contains("경고 종료로 판단하지"));
        var recovered = publication("c", 600);
        assertThat(engine.compare(missing, recovered).changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
        var absent = publication("d", 900);
        ((ObjectNode) absent.path("regime").path("inputs").path("derivatives")).set("providers", json.createArrayNode());
        assertThat(engine.compare(before, absent).changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
    }

    @Test void warningCodesUseTheirOwnQualityAndChangingNumbersOrObservationTimeDoesNotReannounce() {
        var before = publication("a", 0); var after = publication("b", 300);
        signal(before, "POSITIVE_FUNDING_EXTREME", "CAUTION"); signal(after, "POSITIVE_FUNDING_EXTREME", "CAUTION");
        ((ObjectNode) provider(after).path("riskSignals").get(0)).put("observedAt", START.toString());
        assertThat(engine.compare(before, after).changes()).isEmpty();
        provider(after).set("riskSignals", json.createArrayNode()); signal(after, "NEGATIVE_FUNDING_EXTREME", "CAUTION");
        var reversed = engine.compare(before, after).changes();
        assertThat(reversed).extracting(PublicationChangeEngine.Change::kind).containsExactlyInAnyOrder("WARNING_ADDED", "WARNING_ENDED");
        provider(before).put("fundingQuality", "UNVERIFIED_INTERVAL");
        provider(after).put("fundingQuality", "UNVERIFIED_INTERVAL");
        provider(before).set("riskSignals", json.createArrayNode()); provider(after).set("riskSignals", json.createArrayNode());
        signal(before, "DELEVERAGING", "HIGH");
        assertThat(engine.compare(before, after).changes()).singleElement().satisfies(change -> assertThat(change.kind()).isEqualTo("WARNING_ENDED"));
    }

    @Test void recoveryCanRevealAWarningWithoutClaimingItsMarketOnsetIsKnown() {
        var before = publication("a", 0); var after = publication("b", 300);
        provider(before).put("fundingQuality", "UNVERIFIED_INTERVAL"); signal(after, "POSITIVE_FUNDING_EXTREME", "CAUTION");
        assertThat(engine.compare(before, after).changes()).filteredOn(change -> change.kind().equals("WARNING_ADDED"))
                .singleElement().satisfies(change -> {
                    assertThat(change.title()).contains("근거 확보"); assertThat(change.before()).contains("미확인");
                    assertThat(change.occurredAt()).isNull();
                });
    }

    @Test void missingStructuredWarningArrayAndDuplicateCodesDoNotImplyWarningRemoval() {
        var before = publication("a", 0); signal(before, "DELEVERAGING", "HIGH");
        var after = publication("b", 300); provider(after).remove("riskSignals");
        assertThat(engine.compare(before, after).changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
        provider(after).set("riskSignals", json.createArrayNode());
        signal(after, "DELEVERAGING", "HIGH"); signal(after, "DELEVERAGING", "CAUTION");
        var duplicate = engine.compare(before, after);
        assertThat(duplicate.changes()).noneMatch(change -> change.kind().startsWith("WARNING"));
        assertThat(duplicate.notes()).anyMatch(note -> note.contains("중복 식별자"));
    }

    @ParameterizedTest @ValueSource(strings = {
            "{\"id\":\"x\",\"severity\":\"HIGH\"}", "{\"code\":\"\",\"severity\":\"HIGH\"}",
            "{\"code\":\"  \",\"severity\":\"HIGH\"}", "{\"code\":null,\"severity\":\"HIGH\"}",
            "{\"code\":123,\"severity\":\"HIGH\"}", "42", "null", "\"DELEVERAGING\""
    })
    void unidentifiableWarningRowsOnEitherSideCannotProveWarningEnded(String malformed) {
        var before = publication("a", 0); signal(before, "DELEVERAGING", "HIGH");
        var after = publication("b", 300); provider(after).set("riskSignals", json.readTree("[" + malformed + "]"));
        var incompleteAfter = engine.compare(before, after);
        assertThat(incompleteAfter.changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
        assertThat(incompleteAfter.notes()).anyMatch(note -> note.contains("경고 목록이 불완전"));
        ((ArrayNode) provider(before).path("riskSignals")).add(json.readTree(malformed));
        provider(after).set("riskSignals", json.createArrayNode());
        var incompleteBefore = engine.compare(before, after);
        assertThat(incompleteBefore.changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
        assertThat(incompleteBefore.notes()).anyMatch(note -> note.contains("경고 목록이 불완전"));
    }

    @Test void unrelatedDuplicateWarningCodesMakeAbsenceUnverifiable() {
        var before = publication("a", 0); signal(before, "DELEVERAGING", "HIGH");
        var after = publication("b", 300);
        signal(after, "POSITIVE_FUNDING_EXTREME", "CAUTION"); signal(after, "POSITIVE_FUNDING_EXTREME", "CAUTION");
        assertThat(engine.compare(before, after).changes()).noneMatch(change -> change.kind().equals("WARNING_ENDED"));
    }

    @ParameterizedTest @ValueSource(strings = {"schemaVersion", "configurationVersion", "ruleVersions", "settings", "market"})
    void changedComparisonContractStopsAllMarketDiffsUntilTheNextPair(String field) {
        var before = publication("a", 0); var after = publication("b", 300); regime(after).put("direction", "DOWNTREND");
        if (field.equals("ruleVersions") || field.equals("settings")) ((ObjectNode) after.path(field)).put("new", "v2");
        else after.put(field, "changed");
        var result = engine.compare(before, after);
        assertThat(result.changes()).singleElement().satisfies(change -> assertThat(change.kind()).isEqualTo("CONFIGURATION"));
        assertThat(result.notes()).anyMatch(note -> note.contains("다음 발행 쌍"));
        if (field.equals("configurationVersion")) {
            var next = after.deepCopy(); next.put("id", "c"); next.put("evaluatedAt", START.plusSeconds(600).toString());
            regime(next).put("direction", "UPTREND");
            assertThat(engine.compare(after, next).changes()).singleElement().satisfies(change -> assertThat(change.kind()).isEqualTo("STATE"));
        }
    }

    @Test void publicationGapsAreDescribedWithoutInventingIntermediateEvents() {
        var before = publication("a", 0); var after = publication("b", 601); regime(after).put("direction", "DOWNTREND");
        var result = engine.compare(before, after);
        assertThat(result.changes()).hasSize(1);
        assertThat(result.notes()).anyMatch(note -> note.contains("10분") && note.contains("중간 변화"));
        assertThat(engine.compare(before, publication("c", 600)).notes()).noneMatch(note -> note.contains("10분"));
    }

    @Test void historicalZoneDiscoveryIsNeverANewRealtimeEvent() {
        var before = publication("a", 0); ledger(before, "RECORDED");
        var after = publication("b", 300);
        ledger(after, "RECORDED", event("old-occurrence", "CONFIRMED", -3600, 200, false),
                event("reconstructed", "BREAK", 100, 200, true), event("already-detected", "CONFIRMED", -100, -20, false));
        var result = engine.compare(before, after);
        assertThat(result.changes()).hasSize(3).allMatch(change -> change.kind().equals("ZONE_HISTORY") && change.historical());
        assertThat(result.notes()).anyMatch(note -> note.contains("최대 12건"));
    }

    @Test void freshRecordedZoneUsesScopedIdentityAndItsSubsequentStateIsNotNewDiscovery() {
        var before = publication("a", 0); ledger(before, "RECORDED");
        var middle = publication("b", 300); ledger(middle, "RECORDED", event("zone-1", "BREAK", 100, 120, false));
        var added = engine.compare(before, middle).changes();
        assertThat(added).singleElement().satisfies(change -> {
            assertThat(change.kind()).isEqualTo("ZONE_NEW"); assertThat(change.historical()).isFalse();
            assertThat(change.occurredAt()).isEqualTo(START.plusSeconds(100));
        });
        var after = publication("c", 600);
        var invalidated = event("zone-1", "INVALIDATED", 100, 120, false); invalidated.put("invalidatedAt", START.plusSeconds(500).toString());
        ledger(after, "RECORDED", invalidated);
        assertThat(engine.compare(middle, after).changes()).singleElement().satisfies(change -> {
            assertThat(change.kind()).isEqualTo("ZONE_STATE"); assertThat(change.before()).contains("BREAK");
            assertThat(change.after()).contains("INVALIDATED"); assertThat(change.key()).contains("BINANCE_SPOT/BTCUSDT/1h").contains("zone-1");
            assertThat(change.historical()).isFalse(); assertThat(change.occurredAt()).isEqualTo(START.plusSeconds(500));
            assertThat(change.title()).contains("지지 이탈");
        });
    }

    @Test void ZoneListEvictionAndUnrecordedScopeCannotMeanResolutionOrNewLiveDiscoveryOnRecovery() {
        var before = publication("a", 0); ledger(before, "RECORDED", event("zone-1", "CONFIRMED", -3600, -300, true));
        var empty = publication("b", 300); ledger(empty, "RECORDED");
        assertThat(engine.compare(before, empty).changes()).isEmpty();
        var unavailable = publication("c", 600); ledger(unavailable, "AS_OF_UNAVAILABLE");
        assertThat(engine.compare(before, unavailable).changes()).allMatch(change -> change.kind().equals("QUALITY"));
        var recovered = publication("d", 900); ledger(recovered, "RECORDED", event("zone-2", "BREAK", 700, 800, false));
        assertThat(engine.compare(unavailable, recovered).changes()).filteredOn(change -> change.key().contains(".event."))
                .singleElement().satisfies(change -> { assertThat(change.kind()).isEqualTo("ZONE_HISTORY"); assertThat(change.historical()).isTrue(); });
    }

    @Test void absentMalformedOrReversedPublicationIsNotAClearStateAndSameIdIsImmutable() {
        var before = publication("a", 0); var after = publication("b", 300);
        assertThat(engine.compare(null, after).changes()).isEmpty();
        assertThat(engine.compare(after, before).notes()).anyMatch(note -> note.contains("역전"));
        var unsupported = publication("c", 600); unsupported.remove("schemaVersion");
        assertThat(engine.compare(unsupported, unsupported.deepCopy().put("id", "d")).changes()).isEmpty();
        var conflicting = before.deepCopy(); regime(conflicting).put("risk", "HIGH");
        assertThat(engine.compare(before, conflicting).changes()).isEmpty();
        assertThat(engine.compare(before, conflicting).notes()).anyMatch(note -> note.contains("같은 발행 ID"));
    }

    @Test void futureOrMissingZoneTimestampsCannotCreateEvents() {
        var before = publication("a", 0); ledger(before, "RECORDED");
        var after = publication("b", 300);
        var missing = event("missing-time", "BREAK", 100, 200, false); missing.remove("occurredAt");
        ledger(after, "RECORDED", event("future", "BREAK", 400, 500, false), missing);
        var result = engine.compare(before, after);
        assertThat(result.changes()).isEmpty(); assertThat(result.notes()).anyMatch(note -> note.contains("시각"));
    }

    @Test void twoSupportZonesAtTheSameConfirmationTimeKeepTheirOwnPricesAndFirstCrossings() {
        var before = publication("a", 0);
        var earlier = event("zone-old", "BREAK", -3600, -3500, true);
        earlier.put("lower", new java.math.BigDecimal("79371.53784")); earlier.put("upper", new java.math.BigDecimal("79769.39016"));
        ledger(before, "RECORDED", earlier);
        var after = publication("b", 300);
        var confirmed = earlier.deepCopy().put("state", "CONFIRMED").put("confirmedAt", START.plusSeconds(100).toString());
        var fresh = event("zone-new", "BREAK", 100, 120, true);
        fresh.put("lower", new java.math.BigDecimal("79059.35625")); fresh.put("upper", new java.math.BigDecimal("79455.64375"));
        ledger(after, "RECORDED", fresh, confirmed);
        String originalBefore = json.writeValueAsString(before), originalAfter = json.writeValueAsString(after);
        var result = engine.compare(before, after).changes();
        assertThat(result).hasSize(2);
        var added = result.stream().filter(c -> c.key().endsWith("zone-new")).findFirst().orElseThrow();
        var changed = result.stream().filter(c -> c.key().endsWith("zone-old")).findFirst().orElseThrow();
        assertThat(added.zone().lower()).isEqualByComparingTo("79059.35625"); assertThat(added.zone().confirmedAt()).isNull();
        assertThat(changed.zone().lower()).isEqualByComparingTo("79371.53784"); assertThat(changed.zone().quoteUnit()).isEqualTo("USDT");
        assertThat(changed.zone().firstOccurredAt()).isEqualTo(START.minusSeconds(3600));
        assertThat(changed.zone().confirmedAt()).isEqualTo(START.plusSeconds(100));
        assertThat(changed.occurredAt()).isEqualTo(START.plusSeconds(100)); // Preserve the legacy transition field.
        assertThat(added.zone().firstOccurredAt()).isEqualTo(changed.zone().confirmedAt());
        assertThat(engine.compare(before, after).changes()).isEqualTo(result);
        assertThat(json.writeValueAsString(before)).isEqualTo(originalBefore); assertThat(json.writeValueAsString(after)).isEqualTo(originalAfter);
        var withoutPrices = after.deepCopy();
        for (var node : withoutPrices.path("inputs").path("zoneEvents").get(0).path("events")) { ((ObjectNode) node).remove("lower"); ((ObjectNode) node).remove("upper"); }
        assertThat(engine.compare(before, withoutPrices).changes()).extracting(PublicationChangeEngine.Change::id)
                .containsExactlyElementsOf(result.stream().map(PublicationChangeEngine.Change::id).toList());
    }

    @Test void reconstructedResistancePreservesCrossingConfirmationAndLaterReturnSeparately() {
        var before = publication("a", 0); ledger(before, "RECORDED");
        var after = publication("b", 300);
        var resistance = event("resistance", "INVALIDATED", -7200, 200, true).put("type", "RESISTANCE")
                .put("confirmedAt", START.minusSeconds(3600).toString()).put("invalidatedAt", START.plusSeconds(100).toString());
        resistance.put("lower", new java.math.BigDecimal("105000000.1")); resistance.put("upper", new java.math.BigDecimal("106000000.2"));
        ledger(after, "RECORDED", resistance).put("scope", "UPBIT/KRW-BTC/1h");
        var row = engine.compare(before, after).changes().stream().filter(c -> c.kind().equals("ZONE_HISTORY")).findFirst().orElseThrow();
        assertThat(row.zone().type()).isEqualTo("RESISTANCE"); assertThat(row.zone().quoteUnit()).isEqualTo("KRW");
        assertThat(row.zone().firstOccurredAt()).isEqualTo(START.minusSeconds(7200));
        assertThat(row.zone().confirmedAt()).isEqualTo(START.minusSeconds(3600)); assertThat(row.zone().invalidatedAt()).isEqualTo(START.plusSeconds(100));
    }

    @Test void missingInvalidPricesAndFutureConfirmationAreNotInferredFromEvaluationTime() {
        var before = publication("a", 0); ledger(before, "RECORDED");
        var after = publication("b", 300);
        var old = event("old", "BREAK", -3600, 100, true).put("confirmedAt", START.plusSeconds(900).toString());
        old.put("lower", 200); old.put("upper", 100);
        ledger(after, "RECORDED", old);
        var row = engine.compare(before, after).changes().getFirst();
        assertThat(row.zone().lower()).isNull(); assertThat(row.zone().upper()).isNull(); assertThat(row.zone().confirmedAt()).isNull();
        assertThat(row.zone().firstOccurredAt()).isEqualTo(START.minusSeconds(3600));
        old.remove("lower"); old.remove("upper"); old.put("confirmedAt", START.minusSeconds(4000).toString());
        var legacy = engine.compare(before, after).changes().getFirst();
        assertThat(legacy.id()).isEqualTo(row.id()); assertThat(legacy.zone().lower()).isNull(); assertThat(legacy.zone().confirmedAt()).isNull();
    }

    @Test void unknownZoneStateBadQualityAndMissingTransitionTimeCannotImplyConfirmedOrReturned() {
        for (String failure : new String[]{"state", "quality", "time"}) {
            var before = publication("a", 0); ledger(before, "RECORDED", event("zone", "BREAK", -300, -60, false));
            var after = publication("b", 300); var now = event("zone", "CONFIRMED", -300, -60, false);
            now.put("confirmedAt", START.plusSeconds(100).toString());
            if (failure.equals("state")) now.put("state", "UNKNOWN");
            if (failure.equals("quality")) now.put("quality", "MISSING_CANDLES");
            if (failure.equals("time")) now.remove("confirmedAt");
            ledger(after, "RECORDED", now);
            var result = engine.compare(before, after);
            assertThat(result.changes()).isNotEmpty().allMatch(change -> change.kind().equals("QUALITY"));
            assertThat(result.notes()).anyMatch(note -> note.contains("전환 시각"));
        }
    }
}
