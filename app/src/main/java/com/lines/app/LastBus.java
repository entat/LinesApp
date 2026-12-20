package com.lines.app;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Picks the last planned departure of the day (and of tomorrow) for one
 * line at one stop, from timetable arrivals spanning both days.
 */
public final class LastBus {

    /** The last departure today, or null when none is scheduled. */
    public final Arrival today;
    /** The last departure tomorrow, or null when none is scheduled. */
    public final Arrival tomorrow;
    /** True when today's last departure has already left. */
    public final boolean todayPassed;

    private LastBus(Arrival today, Arrival tomorrow, boolean todayPassed) {
        this.today = today;
        this.tomorrow = tomorrow;
        this.todayPassed = todayPassed;
    }

    public static LastBus pick(List<Arrival> arrivals, long nowEpochMillis,
                               ZoneId zone) {
        LocalDate todayDate = Instant.ofEpochMilli(nowEpochMillis)
                .atZone(zone).toLocalDate();
        Arrival lastToday = null;
        Arrival lastTomorrow = null;
        if (arrivals != null) {
            for (Arrival arrival : arrivals) {
                LocalDate date = Instant.ofEpochMilli(arrival.etaEpochMillis)
                        .atZone(zone).toLocalDate();
                if (date.equals(todayDate)) {
                    if (lastToday == null
                            || arrival.etaEpochMillis > lastToday.etaEpochMillis) {
                        lastToday = arrival;
                    }
                } else if (date.equals(todayDate.plusDays(1))) {
                    if (lastTomorrow == null
                            || arrival.etaEpochMillis > lastTomorrow.etaEpochMillis) {
                        lastTomorrow = arrival;
                    }
                }
            }
        }
        boolean passed = lastToday != null
                && lastToday.etaEpochMillis <= nowEpochMillis;
        return new LastBus(lastToday, lastTomorrow, passed);
    }
}
