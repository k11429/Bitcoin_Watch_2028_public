package com.bitcoinwatch.market.history;

import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Describes adjacent immutable publications without re-running any market rule. */
@Component
public final class PublicationChangeEngine {
    private static final Set<String> UNKNOWN = Set.of("UNKNOWN", "PARTIAL_UNKNOWN", "INSUFFICIENT_DATA",
            "UNAVAILABLE", "NOT_AVAILABLE", "NOT_EVALUATED", "WAITING", "DISABLED", "ERROR", "STALE",
            "LEGACY_UNVERIFIED", "UNVERIFIED_INTERVAL", "METADATA_UNAVAILABLE");
    private static final Set<String> PRICE_SIGNALS = Set.of("DELEVERAGING");
    private static final Set<String> FUNDING_SIGNALS = Set.of("POSITIVE_FUNDING_EXTREME", "NEGATIVE_FUNDING_EXTREME");
    private static final Set<String> COMBINED_SIGNALS = Set.of("LONG_CROWDING", "SHORT_CROWDING");
    private static final Set<String> ZONE_STATES = Set.of("BREAK", "CONFIRMED", "INVALIDATED", "EXPIRED");
    private static final Set<String> STATES = Set.of("STRONG_UPTREND", "UPTREND", "SIDEWAYS", "DOWNTREND", "STRONG_DOWNTREND",
            "HIGH", "CAUTION", "NO_ELEVATED_FLAG", "BELOW_REALIZED_VALUE", "VALUATION_GAP_HIGH", "MVRV_1_TO_3",
            "DELEVERAGING", "LONG_CROWDING", "SHORT_CROWDING", "BUILDUP_UP", "BUILDUP_DOWN", "NO_STRONG_PATTERN",
            "POSITIVE_FUNDING_EXTREME", "NEGATIVE_FUNDING_EXTREME");
    private static final String ZONE_LIMIT = "Zone 장부는 범위별 최근 최대 12건만 포함합니다. 목록에서 사라졌거나 장부가 미확인인 사건을 해소·종료로 추론하지 않습니다.";

    public record Change(String id, String kind, String key, String title, String before, String after,
            String publicationId, Instant evaluatedAt, Instant occurredAt, boolean historical, ZoneDetails zone) { }
    /** Display evidence copied from this publication, never from today's nearest Zone or live ledger. */
    public record ZoneDetails(String type, BigDecimal lower, BigDecimal upper, String quoteUnit,
            Instant firstOccurredAt, Instant confirmedAt, Instant invalidatedAt, Instant expiredAt) { }
    public record Comparison(List<Change> changes, List<String> notes) {
        public Comparison { changes = List.copyOf(changes); notes = List.copyOf(notes); }
    }

    public Comparison compare(JsonNode before, JsonNode after) {
        var context = new Context(before, after);
        if (!object(before) || !object(after) || context.beforeId == null || context.afterId == null
                || context.beforeAt == null || context.afterAt == null) {
            context.notes.add("비교할 두 발행의 식별자·평가 시각이 필요합니다. 누락 자료를 정상 상태로 간주하지 않습니다.");
            return context.result();
        }
        if (context.beforeId.equals(context.afterId)) {
            if (!before.equals(after)) context.notes.add("같은 발행 ID의 본문이 달라 비교를 보류합니다. 기존 발행을 수정하거나 새 변화로 해석하지 않습니다.");
            return context.result();
        }
        if (context.afterAt.isBefore(context.beforeAt)) {
            context.notes.add("평가 시각이 역전된 발행은 비교하지 않습니다.");
            return context.result();
        }
        if (Duration.between(context.beforeAt, context.afterAt).compareTo(Duration.ofMinutes(10)) > 0)
            context.notes.add("발행 간격이 10분을 초과합니다. 두 기록 사이의 중간 변화와 정확한 전환 시점은 확인할 수 없습니다.");
        List<String> changedConfiguration = new ArrayList<>();
        for (String field : List.of("schemaVersion", "kind", "market", "configurationVersion", "ruleVersions", "settings"))
            if (!Objects.equals(before.path(field), after.path(field))) changedConfiguration.add(field);
        if (!changedConfiguration.isEmpty()) {
            context.add("CONFIGURATION", "publication.configuration", "발행 형식·규칙·설정 변경", "이전 비교 기준", "새 비교 기준", null, false);
            context.notes.add("변경 항목: " + String.join(", ", changedConfiguration) + ". 이 경계의 시장 상태 비교는 보류하고 다음 발행 쌍부터 새 기준을 사용합니다.");
            return context.result();
        }
        if (!AnalysisPublication.SCHEMA_VERSION.equals(text(after, "schemaVersion"))
                || !AnalysisPublication.KIND.equals(text(after, "kind"))
                || text(after, "configurationVersion") == null || !object(after.path("ruleVersions"))
                || !object(after.path("settings")) || text(after, "market") == null) {
            context.notes.add("지원되는 발행 형식과 비교 기준을 확인할 수 없어 상태 비교를 보류합니다.");
            return context.result();
        }

        JsonNode oldRegime = before.path("regime"), newRegime = after.path("regime");
        context.state("regime.direction", "종합 방향", text(oldRegime, "direction"), text(newRegime, "direction"), true);
        context.state("regime.risk", "관측 위험", text(oldRegime, "risk"), text(newRegime, "risk"), true);
        context.state("regime.cycle", "가치 구간", text(oldRegime, "cycle"), text(newRegime, "cycle"), true);
        context.quality("regime.quality", "종합 자료", text(oldRegime, "quality"), text(newRegime, "quality"));
        compareQualities(context, oldRegime.path("areas"), newRegime.path("areas"), "id", "quality", "regime.area.", "영역 자료");

        JsonNode oldInputs = oldRegime.path("inputs"), newInputs = newRegime.path("inputs");
        compareDerivatives(context, oldInputs.path("derivatives"), newInputs.path("derivatives"));
        compareEnvironment(context, oldInputs.path("environment"), newInputs.path("environment"));
        compareZones(context, before.path("inputs").path("zoneEvents"), after.path("inputs").path("zoneEvents"));
        return context.result();
    }

    private void compareDerivatives(Context context, JsonNode before, JsonNode after) {
        context.quality("derivatives.quality", "파생 자료", text(before, "quality"), text(after, "quality"));
        var oldProviders = indexed(before.path("providers"), "provider", context, "이전 파생 거래소");
        var newProviders = indexed(after.path("providers"), "provider", context, "현재 파생 거래소");
        for (String provider : keys(oldProviders, newProviders)) {
            JsonNode old = oldProviders.get(provider), now = newProviders.get(provider);
            if (ambiguous(old) || ambiguous(now)) continue;
            String key = "derivatives." + provider;
            context.quality(key + ".status", provider + " 수집", text(old, "status"), text(now, "status"));
            context.quality(key + ".priceOiQuality", provider + " 가격·OI 자료", text(old, "priceOiQuality"), text(now, "priceOiQuality"));
            context.quality(key + ".fundingQuality", provider + " Funding 자료", text(old, "fundingQuality"), text(now, "fundingQuality"));
            boolean sameContract = text(old, "symbol") != null && Objects.equals(text(old, "symbol"), text(now, "symbol"));
            context.state(key + ".priceOiState", provider + " 가격·OI 상태", text(old, "priceOiState"), text(now, "priceOiState"),
                    sameContract && ready(old, "priceOiQuality") && ready(now, "priceOiQuality"));
            if (old != null && now != null && !sameContract) {
                context.notes.add(provider + " 계약 식별자가 없거나 달라 경고 비교를 보류합니다.");
                continue;
            }
            compareSignals(context, provider, old, now);
        }
    }

    private void compareSignals(Context context, String provider, JsonNode before, JsonNode after) {
        JsonNode oldArray = child(before, "riskSignals"), newArray = child(after, "riskSignals");
        boolean oldComplete = identifiedList(oldArray, "code"), newComplete = identifiedList(newArray, "code");
        if (!oldComplete || !newComplete)
            context.notes.add(provider + "의 이전 또는 현재 경고 목록이 불완전해 목록에서 빠진 경고를 종료로 판단하지 않습니다.");
        var oldSignals = indexed(oldArray, "code", context, provider + " 이전 경고");
        var newSignals = indexed(newArray, "code", context, provider + " 현재 경고");
        for (String code : keys(oldSignals, newSignals)) {
            JsonNode old = oldSignals.get(code), now = newSignals.get(code);
            if (ambiguous(old) || ambiguous(now)) continue;
            boolean oldReady = signalReady(before, code) && oldComplete;
            boolean newReady = signalReady(after, code) && newComplete;
            String key = "warning." + provider + "." + code;
            if (old == null && now != null && newReady && text(now, "severity") != null) {
                context.add("WARNING_ADDED", key, provider + (oldReady ? " 발행 경고 추가" : " 근거 확보 후 경고 확인"),
                        oldReady ? "경고 목록에 없음" : "이전 근거 미확인", signalText(now), null, false);
            } else if (old != null && now == null && oldReady && newReady) {
                context.add("WARNING_ENDED", key, provider + " 발행 경고 조건 미충족", signalText(old), "유효 자료에서 경고 목록에 없음", null, false);
            } else if (old != null && now != null && oldReady && newReady
                    && !Objects.equals(text(old, "severity"), text(now, "severity"))) {
                context.state(key + ".severity", provider + " 경고 수준", text(old, "severity"), text(now, "severity"), true);
            } else if (old != null && !newReady) {
                context.notes.add(provider + " " + code + "의 현재 근거가 미확인이라 경고 종료로 판단하지 않습니다.");
            }
        }
    }

    private boolean signalReady(JsonNode provider, String code) {
        if (!Set.of("READY", "PARTIAL").contains(orMissing(text(provider, "status")))
                || !"BTCUSDT".equals(text(provider, "symbol"))) return false;
        if (PRICE_SIGNALS.contains(code)) return ready(provider, "priceOiQuality");
        if (FUNDING_SIGNALS.contains(code)) return ready(provider, "fundingQuality");
        return COMBINED_SIGNALS.contains(code) && ready(provider, "priceOiQuality") && ready(provider, "fundingQuality");
    }

    /** Absence proves nothing if an unidentifiable or duplicate row may be the missing warning. */
    private boolean identifiedList(JsonNode nodes, String identity) {
        if (!array(nodes)) return false;
        Set<String> identities = new TreeSet<>();
        for (JsonNode node : nodes) {
            String id = text(node, identity);
            if (!object(node) || id == null || !identities.add(id)) return false;
        }
        return true;
    }

    private void compareEnvironment(Context context, JsonNode before, JsonNode after) {
        context.quality("environment.quality", "외부 환경 자료", text(before, "quality"), text(after, "quality"));
        var oldDomains = indexed(before.path("domains"), "id", context, "이전 환경 영역");
        var newDomains = indexed(after.path("domains"), "id", context, "현재 환경 영역");
        for (String domain : keys(oldDomains, newDomains)) {
            JsonNode old = oldDomains.get(domain), now = newDomains.get(domain);
            if (ambiguous(old) || ambiguous(now)) continue;
            context.quality("environment." + domain + ".quality", domain + " 자료", text(old, "quality"), text(now, "quality"));
            compareQualities(context, child(old, "metrics"), child(now, "metrics"), "id", "status",
                    "environment." + domain + ".metric.", "지표 자료");
        }
    }

    private void compareQualities(Context context, JsonNode before, JsonNode after, String identity,
            String quality, String prefix, String title) {
        var oldItems = indexed(before, identity, context, "이전 " + title);
        var newItems = indexed(after, identity, context, "현재 " + title);
        for (String id : keys(oldItems, newItems)) {
            if (ambiguous(oldItems.get(id)) || ambiguous(newItems.get(id))) continue;
            context.quality(prefix + id, id + " " + title, text(oldItems.get(id), quality), text(newItems.get(id), quality));
        }
    }

    private void compareZones(Context context, JsonNode before, JsonNode after) {
        var oldScopes = indexed(before, "scope", context, "이전 Zone 범위");
        var newScopes = indexed(after, "scope", context, "현재 Zone 범위");
        if (!oldScopes.isEmpty() || !newScopes.isEmpty()) context.notes.add(ZONE_LIMIT);
        for (String scope : keys(oldScopes, newScopes)) {
            JsonNode old = oldScopes.get(scope), now = newScopes.get(scope);
            if (ambiguous(old) || ambiguous(now)) continue;
            String key = "zone." + scope;
            context.quality(key + ".ledger", scope + " 장부", text(old, "status"), text(now, "status"));
            if (!"RECORDED".equals(text(now, "status"))) continue;
            boolean oldRecorded = "RECORDED".equals(text(old, "status")) && array(child(old, "events"));
            var oldEvents = indexed(oldRecorded ? child(old, "events") : null, "id", context, scope + " 이전 사건");
            var newEvents = indexed(child(now, "events"), "id", context, scope + " 현재 사건");
            for (var entry : newEvents.entrySet()) {
                String eventId = entry.getKey();
                JsonNode event = entry.getValue(), previous = oldEvents.get(eventId);
                if (ambiguous(event) || ambiguous(previous)) continue;
                Instant occurred = time(event, "occurredAt"), detected = time(event, "firstDetectedAt");
                if (occurred == null || detected == null || occurred.isAfter(context.afterAt) || detected.isAfter(context.afterAt)
                        || occurred.isAfter(detected)) {
                    context.notes.add(scope + " 사건의 발생·첫 기록 시각을 확인할 수 없어 사건 변화 비교를 보류합니다.");
                    continue;
                }
                String eventKey = key + ".event." + eventId;
                String eventLabel = switch (orMissing(text(event, "type"))) {
                    case "SUPPORT" -> "지지 이탈";
                    case "RESISTANCE" -> "저항 돌파";
                    default -> "Zone 사건";
                };
                if (previous == null) {
                    if (!ready(event, "quality") || !ZONE_STATES.contains(orMissing(text(event, "state")))) {
                        context.quality(eventKey + ".quality", scope + " " + eventLabel + " 기록 근거", null, eventText(event));
                        context.notes.add(scope + " 새 사건의 상태·품질이 불명확해 새 이탈·돌파로 알리지 않습니다.");
                        continue;
                    }
                    boolean historical = !child(event, "historicalReconstruction").isBoolean()
                            || child(event, "historicalReconstruction").asBoolean(false)
                            || !oldRecorded || !occurred.isAfter(context.beforeAt) || !detected.isAfter(context.beforeAt);
                    context.add(historical ? "ZONE_HISTORY" : "ZONE_NEW", eventKey,
                            scope + " " + eventLabel + (historical ? " 과거 기록 추가 확인" : " 새 기록"),
                            "이전 발행 목록에 없음", eventText(event), occurred, historical, zoneDetails(event, scope, context.afterAt));
                } else {
                    context.quality(eventKey + ".quality", scope + " 사건 자료", text(previous, "quality"), text(event, "quality"));
                    if (!Objects.equals(text(previous, "state"), text(event, "state"))) {
                        Instant transitionAt = switch (orMissing(text(event, "state"))) {
                            case "CONFIRMED" -> time(event, "confirmedAt");
                            case "INVALIDATED" -> time(event, "invalidatedAt");
                            case "EXPIRED" -> time(event, "expiredAt");
                            default -> occurred;
                        };
                        if (!ZONE_STATES.contains(orMissing(text(previous, "state")))
                                || !ZONE_STATES.contains(orMissing(text(event, "state")))
                                || !ready(previous, "quality") || !ready(event, "quality")
                                || transitionAt == null || transitionAt.isAfter(context.afterAt) || transitionAt.isBefore(occurred)) {
                            context.quality(eventKey + ".state", scope + " 사건 상태 자료", text(previous, "state"), text(event, "state"));
                            context.notes.add(scope + " 사건의 상태·품질·전환 시각이 불명확해 확인·복귀·종료 전환으로 알리지 않습니다.");
                        } else {
                            boolean historical = !child(event, "historicalReconstruction").isBoolean()
                                    || child(event, "historicalReconstruction").asBoolean(false)
                                    || !transitionAt.isAfter(context.beforeAt);
                            context.add("ZONE_STATE", eventKey, scope + " " + eventLabel
                                            + (historical ? " 과거 기록 상태 변경" : " 기록 상태 변경"),
                                    eventText(previous), eventText(event), transitionAt, historical, zoneDetails(event, scope, context.afterAt));
                            if ("EXPIRED".equals(text(event, "state")))
                                context.notes.add("Zone EXPIRED는 장부의 추적 종료이며 시장에서 구간의 효력이 사라졌다는 뜻이 아닙니다.");
                        }
                    }
                }
            }
        }
    }

    private static ZoneDetails zoneDetails(JsonNode event, String scope, Instant asOf) {
        BigDecimal lower = price(event, "lower"), upper = price(event, "upper");
        if (lower == null || upper == null || lower.signum() <= 0 || lower.compareTo(upper) > 0) { lower = null; upper = null; }
        String[] parts = scope.split("/", -1);
        String unit = parts.length == 3 && "BINANCE_SPOT".equals(parts[0]) && parts[1].endsWith("USDT") ? "USDT"
                : parts.length == 3 && "UPBIT".equals(parts[0]) && parts[1].startsWith("KRW-") ? "KRW" : null;
        Instant first = time(event, "occurredAt");
        return new ZoneDetails(text(event, "type"), lower, upper, unit, first,
                eventTime(event, "confirmedAt", first, asOf), eventTime(event, "invalidatedAt", first, asOf), eventTime(event, "expiredAt", first, asOf));
    }
    private static BigDecimal price(JsonNode event, String field) {
        var node = child(event, field);
        if (!node.isNumber()) return null;
        try { return new BigDecimal(node.toString()); } catch (NumberFormatException invalid) { return null; }
    }
    private static Instant eventTime(JsonNode event, String field, Instant first, Instant asOf) {
        Instant value = time(event, field);
        return value != null && first != null && !value.isBefore(first) && !value.isAfter(asOf) ? value : null;
    }

    private Map<String, JsonNode> indexed(JsonNode array, String field, Context context, String title) {
        Map<String, JsonNode> result = new TreeMap<>();
        if (!array(array)) return result;
        Set<String> duplicates = new TreeSet<>();
        for (JsonNode item : array) {
            String key = text(item, field);
            if (key == null) { context.notes.add(title + "에 식별자가 없는 항목이 있어 해당 항목을 비교하지 않습니다."); continue; }
            if (result.putIfAbsent(key, item) != null) duplicates.add(key);
        }
        for (String duplicate : duplicates) {
            result.put(duplicate, tools.jackson.databind.node.MissingNode.getInstance());
            context.notes.add(title + "에 중복 식별자 " + duplicate + "가 있어 해당 항목을 비교하지 않습니다.");
        }
        return result;
    }

    private static Set<String> keys(Map<String, JsonNode> before, Map<String, JsonNode> after) {
        Set<String> keys = new TreeSet<>(before.keySet()); keys.addAll(after.keySet()); return keys;
    }
    private static boolean object(JsonNode node) { return node != null && node.isObject(); }
    private static boolean ambiguous(JsonNode node) { return node != null && !node.isObject(); }
    private static boolean array(JsonNode node) { return node != null && node.isArray(); }
    private static JsonNode child(JsonNode node, String name) { return node == null ? tools.jackson.databind.node.MissingNode.getInstance() : node.path(name); }
    private static String text(JsonNode node, String name) {
        JsonNode value = child(node, name);
        return value.isTextual() && !value.asString().isBlank() ? value.asString() : null;
    }
    private static Instant time(JsonNode node, String name) {
        try { String value = text(node, name); return value == null ? null : Instant.parse(value); }
        catch (DateTimeParseException invalid) { return null; }
    }
    private static boolean ready(JsonNode node, String name) { return "READY".equals(text(node, name)); }
    private static String orMissing(String text) { return text == null ? "미제공" : text; }
    private static boolean known(String value) { return value != null && !UNKNOWN.contains(value); }
    private static String signalText(JsonNode node) { return orMissing(text(node, "code")) + " · " + orMissing(text(node, "severity")); }
    private static String eventText(JsonNode node) { return orMissing(text(node, "state")) + " · " + orMissing(text(node, "quality")); }

    private static final class Context {
        final String beforeId, afterId;
        final Instant beforeAt, afterAt;
        final List<Change> changes = new ArrayList<>();
        final LinkedHashSet<String> notes = new LinkedHashSet<>();
        Context(JsonNode before, JsonNode after) {
            beforeId = text(before, "id"); afterId = text(after, "id");
            beforeAt = time(before, "evaluatedAt"); afterAt = time(after, "evaluatedAt");
        }
        void state(String key, String title, String before, String after, boolean comparable) {
            if (Objects.equals(before, after)) return;
            if (!comparable || before == null || after == null || !STATES.contains(before) || !STATES.contains(after)) {
                quality(key, title + " 판단 근거", before, after);
                return;
            }
            add("STATE", key, title + " 변경", before, after, null, false);
        }
        void quality(String key, String title, String before, String after) {
            if (Objects.equals(before, after)) return;
            add("QUALITY", key, title + " 상태 변경", orMissing(before), orMissing(after), null, false);
            if (!known(before) || !known(after)) notes.add("미확인·누락에서 복구된 상태는 새 비교 근거이며 시장이 정상화되거나 경고가 해소됐다는 뜻이 아닙니다.");
        }
        void add(String kind, String key, String title, String before, String after, Instant occurredAt, boolean historical) {
            add(kind, key, title, before, after, occurredAt, historical, null);
        }
        void add(String kind, String key, String title, String before, String after, Instant occurredAt, boolean historical, ZoneDetails zone) {
            String identity = beforeId + "\n" + afterId + "\n" + kind + "\n" + key;
            String id = UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
            changes.add(new Change(id, kind, key, title, before, after, afterId, afterAt, occurredAt, historical, zone));
        }
        Comparison result() { return new Comparison(changes, List.copyOf(notes)); }
    }
}
