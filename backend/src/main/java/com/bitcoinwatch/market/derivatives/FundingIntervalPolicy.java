package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;

/** One fail-closed policy for current warnings, normalized changes, and descriptive paths. */
public final class FundingIntervalPolicy {
    public static final String VERSION = "funding-interval-v1.0";
    public static final Duration METADATA_MAX_AGE = Duration.ofMinutes(3);
    public static final Duration TIMESTAMP_TOLERANCE = Duration.ofSeconds(1);
    public record Result(String status, String reason, BigDecimal intervalHours, BigDecimal normalized8hPercent,
            Instant fundingAt, String policyVersion) {
        public boolean ready() { return "READY".equals(status); }
    }

    public Result evaluate(DerivativesSnapshot snapshot, Instant asOf) {
        if (snapshot == null) return missing("METADATA_UNAVAILABLE", "Funding 주기와 확정 정산 자료가 없어요.", null);
        if (snapshot.receivedAt().isAfter(asOf)) return missing("FUTURE_METADATA", "평가시각 이후에 수신한 자료는 사용하지 않아요.", null);
        var sorted = ordered(snapshot.funding(), snapshot.receivedAt());
        if (sorted == null) return missing("INVALID_HISTORY", "동일 시각의 Funding 값이 충돌해 환산을 보류해요.", null);
        Instant latest = sorted.isEmpty() ? null : sorted.getLast().at();
        if (!"READY".equals(snapshot.fundingMetadataStatus())) return missing("METADATA_UNAVAILABLE", "거래소의 현재 Funding 주기를 확보하지 못해 환산·편향 경고를 보류해요.", latest);
        var schedules = snapshot.fundingSchedules().stream().filter(s -> s.provider().equals(snapshot.provider()) && s.symbol().equals("BTCUSDT")).toList();
        if (schedules.stream().anyMatch(s -> s.receivedAt().isAfter(snapshot.receivedAt()))) return missing("FUTURE_METADATA", "Snapshot 수신시각 이후의 주기 정보는 사용하지 않아요.", latest);
        var newest = schedules.stream().max(Comparator.comparing(FundingSchedule::receivedAt));
        if (newest.isEmpty()) return missing("METADATA_UNAVAILABLE", "주기 메타데이터가 없어 정산 시각 차이만으로 환산하지 않아요.", latest);
        if (newest.get().receivedAt().plus(METADATA_MAX_AGE).isBefore(asOf)) return missing("METADATA_STALE", "Funding 주기 정보 수신이 지연돼 현재 편향 판단을 보류해요.", latest);
        if (sorted.size() < 2) return missing("INSUFFICIENT_HISTORY", "직전 정산과 최신 확정 정산이 필요해요.", latest);
        var result = evaluatePair(snapshot.provider(), sorted.get(sorted.size() - 2), sorted.getLast(), schedules, asOf);
        // A newly shortened current schedule must not inherit the older, longer freshness allowance.
        long allowanceMillis = result.ready() ? Math.min(result.intervalHours().multiply(BigDecimal.valueOf(3_600_000)).longValue(),
                newest.get().intervalMinutes() * 60_000L) : 0;
        if (result.ready() && latest.plusMillis(allowanceMillis)
                .plus(Duration.ofMinutes(30)).isBefore(asOf))
            return missing("STALE_SETTLEMENT", "검증된 주기와 30분 여유를 넘도록 다음 정산 자료가 없어요.", latest);
        return result;
    }

    public Result evaluatePair(String provider, Point previous, Point current, List<FundingSchedule> schedules, Instant asOf) {
        if (previous == null || current == null || !previous.at().isBefore(current.at()) || current.at().isAfter(asOf))
            return missing("INVALID_HISTORY", "정산 시각 중복·역전·미래 자료를 확인해야 해요.", current == null ? null : current.at());
        var known = schedules.stream().filter(s -> s.provider().equals(provider) && s.symbol().equals("BTCUSDT") && !s.receivedAt().isAfter(asOf)).toList();
        // A continuous observed range is established only by successful, fresh polls of the same source and interval.
        // Explicit historical effective ranges may be supplied only when a provider actually publishes them.
        var covering = known.stream().filter(s -> covers(s, previous.at(), current.at())).toList();
        if (covering.isEmpty()) return missing("UNVERIFIED_INTERVAL", "해당 정산 구간의 주기 적용 근거가 없어요. 현재 주기를 과거에 소급하지 않아요.", current.at());
        if (covering.stream().map(FundingSchedule::intervalMinutes).distinct().count() != 1)
            return missing("UNVERIFIED_INTERVAL", "같은 적용 구간의 주기 정보가 충돌해 환산을 보류해요.", current.at());
        int minutes = covering.getFirst().intervalMinutes();
        if (known.stream().anyMatch(s -> s.intervalMinutes() != minutes && overlaps(s, previous.at(), current.at())))
            return missing("UNVERIFIED_INTERVAL", "정산 구간 안에 다른 주기 정보가 겹쳐요. 적용 변경 확인 전에는 환산하지 않아요.", current.at());
        if (!matchesInterval(previous.at(), current.at(), BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), MathContext.DECIMAL128)))
            return missing("GAPPED_SETTLEMENTS", "거래소가 확인한 주기와 정산 간격이 달라요. 누락/변경 확인 전에는 긴 간격으로 재환산하지 않아요.", current.at());
        BigDecimal hours = BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), MathContext.DECIMAL128);
        return new Result("READY", "거래소 주기 정보의 적용 구간과 연속 정산 시각을 대조했어요.", hours,
                current.value().multiply(BigDecimal.valueOf(800)).divide(hours, MathContext.DECIMAL128), current.at(), VERSION);
    }

    public static boolean matchesInterval(Instant previous, Instant current, BigDecimal hours) {
        if (hours == null || hours.signum() <= 0 || !previous.isBefore(current)) return false;
        long expected = hours.multiply(BigDecimal.valueOf(3_600_000)).longValue();
        return Math.abs(Duration.between(previous, current).toMillis() - expected) <= TIMESTAMP_TOLERANCE.toMillis();
    }
    private boolean covers(FundingSchedule s, Instant from, Instant to) {
        if (s.effectiveFrom() != null) return !from.isBefore(s.effectiveFrom())
                && (s.effectiveUntil() == null || !to.isAfter(s.effectiveUntil()));
        return !from.isBefore(s.observedFrom()) && !to.isAfter(s.receivedAt());
    }
    private boolean overlaps(FundingSchedule s, Instant from, Instant to) {
        Instant start = s.effectiveFrom() == null ? s.observedFrom() : s.effectiveFrom();
        Instant end = s.effectiveFrom() == null ? s.receivedAt() : s.effectiveUntil();
        return start.isBefore(to) && (end == null || end.isAfter(from));
    }
    public static List<Point> ordered(List<Point> points, Instant asOf) {
        var map = new TreeMap<Instant, Point>();
        for (var point : points) if (!point.at().isAfter(asOf)) {
            var old = map.putIfAbsent(point.at(), point);
            if (old != null && old.value().compareTo(point.value()) != 0) return null;
        }
        return List.copyOf(map.values());
    }
    public static DerivativesSnapshot mergeObservedSchedules(DerivativesSnapshot previous, DerivativesSnapshot fresh) {
        return mergeObservedSchedules(previous, fresh, true);
    }
    public static DerivativesSnapshot mergeObservedSchedules(DerivativesSnapshot previous, DerivativesSnapshot fresh, boolean previousCollectionSucceeded) {
        var ranges = new ArrayList<FundingSchedule>();
        if (previous != null && previous.provider().equals(fresh.provider())) ranges.addAll(previous.fundingSchedules().stream()
                .filter(s -> !s.receivedAt().isBefore(fresh.receivedAt().minus(Duration.ofDays(8)))).toList());
        for (var next : fresh.fundingSchedules()) {
            FundingSchedule last = ranges.isEmpty() ? null : ranges.getLast();
            if (previousCollectionSucceeded && last != null && last.effectiveFrom() == null && next.effectiveFrom() == null
                    && last.source().equals(next.source()) && last.provider().equals(next.provider()) && last.symbol().equals(next.symbol())
                    && last.intervalMinutes() == next.intervalMinutes() && !next.receivedAt().isBefore(last.receivedAt())
                    && !next.receivedAt().isAfter(last.receivedAt().plus(METADATA_MAX_AGE))
                    && previous != null && "READY".equals(previous.fundingMetadataStatus())) {
                ranges.set(ranges.size() - 1, new FundingSchedule(next.provider(), next.symbol(), next.intervalMinutes(), next.source(),
                        next.receivedAt(), last.observedFrom(), null, null));
            } else ranges.add(next);
        }
        if (ranges.size() > 512) ranges = new ArrayList<>(ranges.subList(ranges.size() - 512, ranges.size()));
        return new DerivativesSnapshot(fresh.provider(), fresh.receivedAt(), fresh.source(), fresh.funding(), fresh.openInterestBtc(),
                fresh.pricesUsdt(), fresh.openInterestBasis(), List.copyOf(ranges), fresh.fundingMetadataStatus());
    }
    public static Result missing(String status, String reason, Instant at) { return new Result(status, reason, null, null, at, VERSION); }
}
