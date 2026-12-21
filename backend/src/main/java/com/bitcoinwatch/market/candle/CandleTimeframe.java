package com.bitcoinwatch.market.candle;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;

public enum CandleTimeframe {
    MINUTE_1("1m", Duration.ofMinutes(1), "1m", "1", "minutes/1"),
    MINUTE_5("5m", Duration.ofMinutes(5), "5m", "5", "minutes/5"),
    MINUTE_15("15m", Duration.ofMinutes(15), "15m", "15", "minutes/15"),
    HOUR_1("1h", Duration.ofHours(1), "1h", "60", "minutes/60"),
    HOUR_4("4h", Duration.ofHours(4), "4h", "240", "minutes/240"),
    DAY_1("1d", Duration.ofDays(1), "1d", null, "days"),
    WEEK_1("1w", Duration.ofDays(7), "1w", null, "weeks"),
    MONTH_1("1M", null, "1M", null, "months");

    private final String code;
    private final Duration fixedDuration;
    private final String binanceCode;
    private final String upbitMinuteUnit;
    private final String upbitRestPath;

    CandleTimeframe(
            String code,
            Duration fixedDuration,
            String binanceCode,
            String upbitMinuteUnit,
            String upbitRestPath
    ) {
        this.code = code;
        this.fixedDuration = fixedDuration;
        this.binanceCode = binanceCode;
        this.upbitMinuteUnit = upbitMinuteUnit;
        this.upbitRestPath = upbitRestPath;
    }

    public String code() { return code; }
    public String binanceCode() { return binanceCode; }
    public String upbitMinuteUnit() { return upbitMinuteUnit; }
    public String upbitRestPath() { return upbitRestPath; }
    public boolean supportsUpbitWebSocket() { return upbitMinuteUnit != null; }

    /** UTC exchange candle boundary, including calendar months and Monday-based weeks. */
    public Instant floorOpenTime(Instant instant) {
        var utc = instant.atZone(ZoneOffset.UTC);
        if (this == MONTH_1) return utc.withDayOfMonth(1).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        if (this == WEEK_1) return utc.toLocalDate().minusDays(utc.getDayOfWeek().getValue() - 1L)
                .atStartOfDay(ZoneOffset.UTC).toInstant();
        long seconds = fixedDuration.toSeconds();
        return Instant.ofEpochSecond(Math.floorDiv(instant.getEpochSecond(), seconds) * seconds);
    }

    public Instant nextOpenTime(Instant openTime) {
        if (fixedDuration != null) {
            return openTime.plus(fixedDuration);
        }
        return openTime.atZone(ZoneOffset.UTC).plusMonths(1).toInstant();
    }

    public Instant previousOpenTime(Instant openTime) {
        if (fixedDuration != null) {
            return openTime.minus(fixedDuration);
        }
        return openTime.atZone(ZoneOffset.UTC).minusMonths(1).toInstant();
    }

    public long intervalsBetween(Instant startInclusive, Instant endExclusive) {
        if (fixedDuration != null) {
            return Duration.between(startInclusive, endExclusive).toMillis() / fixedDuration.toMillis();
        }
        return ChronoUnit.MONTHS.between(
                startInclusive.atZone(ZoneOffset.UTC),
                endExclusive.atZone(ZoneOffset.UTC)
        );
    }

    public static CandleTimeframe fromCode(String code) {
        return Arrays.stream(values())
                .filter(timeframe -> timeframe.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("지원하지 않는 타임프레임입니다: " + code));
    }

    public static CandleTimeframe fromBinanceCode(String code) {
        return Arrays.stream(values())
                .filter(timeframe -> timeframe.binanceCode.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("지원하지 않는 Binance 타임프레임입니다: " + code));
    }

    public static CandleTimeframe fromUpbitType(String type) {
        if (type == null || !type.startsWith("candle.")) {
            throw new IllegalArgumentException("올바르지 않은 Upbit Candle 유형입니다: " + type);
        }
        String unit = type.substring("candle.".length());
        return Arrays.stream(values())
                .filter(CandleTimeframe::supportsUpbitWebSocket)
                .filter(timeframe -> (timeframe.upbitMinuteUnit + "m").equals(unit))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("지원하지 않는 Upbit 타임프레임입니다: " + type));
    }
}
