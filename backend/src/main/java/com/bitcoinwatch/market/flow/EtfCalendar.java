package com.bitcoinwatch.market.flow;

import java.time.*;
import java.util.*;

/** Versioned NYSE published calendar, NOT an unlimited generic weekday calendar. */
public final class EtfCalendar {
    public static final String VERSION = "nyse-published-2026-2028-v1";
    public static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final Set<LocalDate> HOLIDAYS = dates("2026-01-01,2026-01-19,2026-02-16,2026-04-03,2026-05-25,2026-06-19,2026-07-03,2026-09-07,2026-11-26,2026-12-25,2027-01-01,2027-01-18,2027-02-15,2027-03-26,2027-05-31,2027-06-18,2027-07-05,2027-09-06,2027-11-25,2027-12-24,2028-01-17,2028-02-21,2028-04-14,2028-05-29,2028-06-19,2028-07-04,2028-09-04,2028-11-23,2028-12-25");
    private static final Set<LocalDate> EARLY = dates("2026-11-27,2026-12-24,2027-11-26,2028-07-03,2028-11-24");
    private EtfCalendar() { }
    private static Set<LocalDate> dates(String value) {
        var result = new HashSet<LocalDate>();
        for (String date : value.split(",")) result.add(LocalDate.parse(date));
        return Set.copyOf(result);
    }
    public static boolean supported(LocalDate date) { return date != null && date.getYear() >= 2026 && date.getYear() <= 2028; }
    public static boolean trading(LocalDate date) {
        return supported(date) && date.getDayOfWeek().getValue() <= 5 && !HOLIDAYS.contains(date);
    }
    public static Instant close(LocalDate date) {
        return date.atTime(EARLY.contains(date) ? 13 : 16, 0).atZone(NEW_YORK).toInstant();
    }
    public static LocalDate latestClosed(Instant at) {
        LocalDate day = at.atZone(NEW_YORK).toLocalDate();
        for (int n = 0; n < 12 && supported(day); n++, day = day.minusDays(1))
            if (trading(day) && !close(day).isAfter(at)) return day;
        return null;
    }
    public static List<LocalDate> ending(LocalDate end, int count) {
        var days = new ArrayList<LocalDate>();
        for (var day = end; day != null && supported(day) && days.size() < count; day = day.minusDays(1))
            if (trading(day)) days.add(day);
        return List.copyOf(days);
    }
}
