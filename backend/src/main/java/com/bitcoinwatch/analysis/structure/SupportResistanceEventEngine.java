package com.bitcoinwatch.analysis.structure;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Component;

/** Replays completed candles but never rewrites the boundaries of a previously recorded event. */
@Component
public class SupportResistanceEventEngine {
    public static final String RULE_VERSION = "zone-events-v1";
    private final SupportResistanceEngine zones;
    private final TechnicalIndicatorEngine indicators;

    public SupportResistanceEventEngine(SupportResistanceEngine zones, TechnicalIndicatorEngine indicators) {
        this.zones = zones;
        this.indicators = indicators;
    }

    public record Candle(PriceBar bar, Instant closeTime, boolean closed, Instant receivedAt) { }
    private record EventZone(ZoneType type, BigDecimal lower, BigDecimal upper, Instant firstPivotTime,
            Instant confirmedAt, List<Instant> pivotTimes, String savedId, String savedVersion) { }

    public List<SupportResistanceEvent> analyze(String provider, String symbol, String timeframe,
            List<Candle> input, List<SupportResistanceEvent> recorded, UnaryOperator<Instant> candleEnd, Instant now) {
        List<Candle> candles = input.stream().filter(c -> c.closed() && !c.closeTime().isAfter(now)
                        && !c.receivedAt().isAfter(now) && c.closeTime().equals(candleEnd.apply(c.bar().openTime())))
                .sorted(Comparator.comparing(c -> c.bar().openTime())).toList();
        if (candles.isEmpty()) return List.copyOf(recorded);
        // Conflicting duplicates must not manufacture a continuous sequence or a crossing.
        for (int i = 1; i < candles.size(); i++) {
            if (candles.get(i).bar().openTime().equals(candles.get(i - 1).bar().openTime()))
                throw new IllegalArgumentException("Duplicate Zone candle");
        }
        var events = new LinkedHashMap<String, SupportResistanceEvent>();
        for (var event : recorded) events.put(event.id(), update(event, candles, candleEnd));
        List<PriceBar> bars = candles.stream().map(Candle::bar).toList();
        for (int index = 5; index < bars.size(); index++) {
            Candle crossing = candles.get(index);
            Candle previous = candles.get(index - 1);
            if (!previous.closeTime().equals(crossing.bar().openTime())) continue;
            List<PriceBar> beforeCrossing = bars.subList(0, index);
            var candidates = zones.analyze(beforeCrossing, indicators.calculate(beforeCrossing), candleEnd);
            var visible = new ArrayList<EventZone>();
            // A returned boundary may lie below the midpoint filter. Keep its frozen boundary armed
            // until its origin leaves the fixed tracking window, even if it is no longer nearest.
            events.values().stream().filter(e -> e.invalidatedAt() != null && e.invalidatedAt().isBefore(crossing.closeTime())
                            && !e.firstPivotTime().isBefore(bars.getFirst().openTime()))
                    .sorted(Comparator.comparing(SupportResistanceEvent::invalidatedAt).reversed())
                    .forEach(e -> {
                        if (visible.stream().noneMatch(z -> z.type() == e.type() && shared(z.pivotTimes(), e.zonePivotTimes())))
                            visible.add(new EventZone(e.type(), e.lower(), e.upper(), e.firstPivotTime(), e.pivotConfirmedAt(),
                                    e.zonePivotTimes(), e.zoneId(), e.zoneVersion()));
                    });
            var nearest = new ArrayList<SupportResistanceZone>(candidates.supports());
            nearest.addAll(candidates.resistances());
            for (var candidate : nearest) {
                if (visible.stream().noneMatch(z -> z.type() == candidate.type() && shared(z.pivotTimes(), candidate.pivotTimes())))
                    visible.add(new EventZone(candidate.type(), candidate.lower(), candidate.upper(), candidate.firstPivotTime(),
                            candidate.confirmedAt(), candidate.pivotTimes(), null, null));
            }
            for (var zone : visible) {
                if (!outside(zone.type(), crossing.bar().close(), zone.lower(), zone.upper())
                        || outside(zone.type(), previous.bar().close(), zone.lower(), zone.upper())) continue;
                String zoneId = zone.savedId() == null
                        ? identity(provider, symbol, timeframe, zone.type().name(), zone.firstPivotTime().toString()) : zone.savedId();
                String id = identity(RULE_VERSION, zoneId, crossing.bar().openTime().toString());
                // When the first cluster Pivot rolls out, a remaining shared Pivot must not rename
                // an already recorded crossing into a second event.
                if (events.containsKey(id) || events.values().stream().anyMatch(event -> event.type() == zone.type()
                        && shared(event.zonePivotTimes(), zone.pivotTimes())
                        && event.crossingCandleOpenTime().equals(crossing.bar().openTime()))
                        || events.values().stream().anyMatch(event -> event.type() == zone.type()
                        && (event.zoneId().equals(zoneId) || shared(event.zonePivotTimes(), zone.pivotTimes()))
                        && !event.occurredAt().isAfter(crossing.closeTime())
                        && (event.invalidatedAt() == null || !event.invalidatedAt().isBefore(crossing.closeTime()))
                        && (event.expiredAt() == null || !event.expiredAt().isBefore(crossing.closeTime())))) continue;
                Instant availableAt = candles.subList(0, index + 1).stream().map(Candle::receivedAt)
                        .max(Comparator.naturalOrder()).orElse(crossing.receivedAt());
                String version = zone.savedVersion() == null ? identity(RULE_VERSION, zoneId, zone.confirmedAt().toString(),
                        zone.lower().stripTrailingZeros().toPlainString(), zone.upper().stripTrailingZeros().toPlainString()) : zone.savedVersion();
                var event = new SupportResistanceEvent(id, zoneId, version, RULE_VERSION, provider, symbol, timeframe,
                        zone.type(), zone.lower(), zone.upper(), zone.firstPivotTime(), zone.confirmedAt(), zone.pivotTimes(),
                        crossing.bar().openTime(), crossing.bar().close(), crossing.closeTime(), availableAt, now,
                        true,
                        "BREAK", null, null, null, crossing.closeTime(), "READY", "첫 번째 마감된 캔들의 종가가 당시 Zone 경계를 넘었습니다.");
                events.put(id, update(event, candles, candleEnd));
            }
        }
        return events.values().stream().sorted(Comparator.comparing(SupportResistanceEvent::occurredAt).reversed()
                .thenComparing(SupportResistanceEvent::id)).toList();
    }

    private SupportResistanceEvent update(SupportResistanceEvent event, List<Candle> candles, UnaryOperator<Instant> candleEnd) {
        if (event.state().equals("INVALIDATED") || event.state().equals("EXPIRED")) return event;
        Instant through = candles.getLast().closeTime();
        if (event.firstPivotTime().isBefore(candles.getFirst().bar().openTime())) {
            return changed(event, "EXPIRED", event.confirmedAt(), null, through, through, event.quality(),
                    "기준 Pivot이 고정 분석창 밖으로 이동해 추적을 종료했습니다. 시장에서 구간 효력이 사라졌다는 뜻은 아닙니다.");
        }
        var crossing = candles.stream().filter(c -> c.bar().openTime().equals(event.crossingCandleOpenTime())).findFirst();
        if (crossing.isEmpty()) return changed(event, event.state(), event.confirmedAt(), null, null, through,
                "MISSING_CANDLES", "사건 근거 봉이 누락돼 확인을 보류합니다. 이전 사건 경계와 기록은 유지합니다.");
        if (crossing.get().bar().close().compareTo(event.crossingClose()) != 0) {
            return changed(event, event.state(), event.confirmedAt(), null, null, through, "REVISED_CANDLE",
                    "사건 근거 봉이 정정됐습니다. 최초 경계·종가 기록을 유지하고 추가 확인을 보류합니다.");
        }
        Instant expected = event.occurredAt();
        Instant confirmedAt = event.confirmedAt();
        boolean missing = false;
        for (var candle : candles) {
            if (!candle.bar().openTime().isAfter(event.crossingCandleOpenTime())) continue;
            if (!candle.bar().openTime().equals(expected)) missing = true;
            expected = candleEnd.apply(candle.bar().openTime());
            if (!outside(event.type(), candle.bar().close(), event.lower(), event.upper())) {
                return changed(event, "INVALIDATED", confirmedAt, candle.closeTime(), null, through,
                        missing ? "MISSING_CANDLES" : "READY", "마감된 캔들의 종가가 이탈·돌파 경계 안쪽으로 복귀해 이번 사건 추적을 종료했습니다.");
            }
            if (confirmedAt == null && !missing) confirmedAt = candle.closeTime();
        }
        return changed(event, confirmedAt == null ? "BREAK" : "CONFIRMED", confirmedAt, null, null, through,
                missing ? "MISSING_CANDLES" : "READY", missing
                        ? "봉 누락이 있어 연속성을 확인할 수 없습니다. 기존 확인 기록은 보존하며 누락을 정상으로 취급하지 않습니다."
                        : confirmedAt == null ? "첫 번째 마감된 캔들의 종가가 경계를 넘었습니다. 바로 다음 캔들의 마감을 기다립니다."
                        : "연속으로 마감된 두 캔들의 종가가 당시 고정한 Zone 경계 밖에 있습니다. 가격 예측이나 주문 신호가 아닙니다.");
    }

    private SupportResistanceEvent changed(SupportResistanceEvent e, String state, Instant confirmed, Instant invalidated,
            Instant expired, Instant through, String quality, String explanation) {
        return new SupportResistanceEvent(e.id(), e.zoneId(), e.zoneVersion(), e.ruleVersion(), e.provider(), e.symbol(),
                e.timeframe(), e.type(), e.lower(), e.upper(), e.firstPivotTime(), e.pivotConfirmedAt(), e.zonePivotTimes(), e.crossingCandleOpenTime(),
                e.crossingClose(), e.occurredAt(), e.evidenceAvailableAt(), e.firstDetectedAt(), e.historicalReconstruction(),
                state, confirmed, invalidated, expired, through, quality, explanation);
    }

    private boolean outside(ZoneType type, BigDecimal price, BigDecimal lower, BigDecimal upper) {
        return type == ZoneType.SUPPORT ? price.compareTo(lower) < 0 : price.compareTo(upper) > 0;
    }

    private String identity(String... parts) {
        return UUID.nameUUIDFromBytes(String.join("|", parts).getBytes(StandardCharsets.UTF_8)).toString();
    }

    private boolean shared(List<Instant> left, List<Instant> right) {
        return left != null && right != null && left.stream().anyMatch(right::contains);
    }
}
