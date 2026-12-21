package com.bitcoinwatch.market.flow;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Manual, source-confirmed US spot BTC ETF daily totals. Never AUM or intraday order flow. */
public final class EtfFlows {
    public static final String COVERAGE = "FARSIDE_US_SPOT_BTC_DAILY_TOTAL_V1";
    public record Entry(String id, LocalDate tradeDate, int revision, String status, BigDecimal netUsd,
            boolean completeCoverage, Instant publishedAt, Instant availableAt, String sourceUrl,
            String coverageId, String note, String payloadHash) { }
    public record Window(int tradingDays, String status, LocalDate from, LocalDate through,
            BigDecimal netUsd, List<String> entryIds, List<LocalDate> missingDates) { }
    public record View(String calendarVersion, String coverageId, LocalDate expectedThrough, String status,
            List<Window> windows, List<Entry> entries) { }
    public static View evaluate(List<Entry> versions, Instant at) {
        var latest = new TreeMap<LocalDate, Entry>(Comparator.reverseOrder());
        for (var e : versions) {
            if (e.availableAt().isAfter(at) || e.publishedAt() != null && e.publishedAt().isAfter(at)
                    || !COVERAGE.equals(e.coverageId())) continue;
            latest.merge(e.tradeDate(), e, (a,b) -> a.revision() > b.revision() ? a : b);
        }
        LocalDate end = EtfCalendar.latestClosed(at);
        var windows = new ArrayList<Window>();
        for (int count : List.of(1,3,5,20)) {
            var dates = EtfCalendar.ending(end, count);
            var missing = new ArrayList<LocalDate>();
            var ids = new ArrayList<String>();
            BigDecimal sum = BigDecimal.ZERO;
            for (var date : dates) {
                var e = latest.get(date);
                if (e == null || !Set.of("REPORTED","REVISED").contains(e.status()) || !e.completeCoverage()
                        || e.netUsd() == null || e.publishedAt() == null || e.publishedAt().isBefore(EtfCalendar.close(date))) missing.add(date);
                else { ids.add(e.id()); sum = sum.add(e.netUsd()); }
            }
            String status = dates.size() < count ? "CALENDAR_UNSUPPORTED" : missing.isEmpty() ? "READY" : "PENDING";
            windows.add(new Window(count, status, dates.isEmpty() ? null : dates.getLast(), end,
                    status.equals("READY") ? sum : null, List.copyOf(ids), List.copyOf(missing)));
        }
        return new View(EtfCalendar.VERSION, COVERAGE, end, windows.getFirst().status(), List.copyOf(windows),
                latest.values().stream().limit(30).toList());
    }
}
