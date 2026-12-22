package com.lines.app;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Picks the last planned departure of the night (and of tomorrow
 * night) for one line at one stop, from timetable arrivals spanning
 * both service days.
 *
 * A "service day" runs from 04:00 to 04:00 the next morning, not
 * midnight to midnight: night lines keep running past midnight
 * (last departure around 03:00, first morning departure around
 * 05:00), and those after-midnight trips belong to the night that
 * started the evening before. So at 23:00 the last bus tonight may
 * be at 02:50, and at 01:00 it is still that same 02:50.
 */
public final class LastBus {

    /** Hour at which one service day ends and the next begins. */
    static final int SERVICE_DAY_START_HOUR = 4;

    /** The last departure tonight, or null when none is scheduled. */
    public final Arrival today;
    /** The last departure tomorrow night, or null when none. */
    public final Arrival tomorrow;
    /** True when tonight's last departure has already left. */
    public final boolean todayPassed;

    private LastBus(Arrival today, Arrival tomorrow, boolean todayPassed) {
        this.today = today;
        this.tomorrow = tomorrow;
        this.todayPassed = todayPassed;
    }

    /**
     * How long a computed last-bus answer may be shown from cache.
     * The timetable horizon fills in during the evening and live
     * tails move, so an answer computed hours ago can hide the
     * real after-midnight last bus (00:04 shown, 01:14 real).
     * Caching for the whole service day was the general fault,
     * for every line and stop, not one line's data.
     */
    static final long CACHE_TTL_MS = 20 * 60 * 1000L;

    /** Stamps a cache value with its computation time. */
    static String wrapCache(String message, long nowEpochMillis) {
        return "@@" + nowEpochMillis + "@@\n" + message;
    }

    /**
     * The cached message when it is still fresh, else null.
     * Values saved by older versions carry no stamp and are
     * treated as stale, never shown.
     */
    static String unwrapCache(String value, long nowEpochMillis) {
        if (value == null || !value.startsWith("@@")) {
            return null;
        }
        int end = value.indexOf("@@\n", 2);
        if (end < 0) {
            return null;
        }
        try {
            long savedAt = Long.parseLong(value.substring(2, end));
            long age = nowEpochMillis - savedAt;
            return age >= 0 && age < CACHE_TTL_MS
                    ? value.substring(end + 3) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Start (04:00) of the service day containing the given moment. */
    static ZonedDateTime serviceDayStart(long epochMillis, ZoneId zone) {
        ZonedDateTime moment = Instant.ofEpochMilli(epochMillis).atZone(zone);
        LocalDate date = moment.toLocalDate();
        if (moment.getHour() < SERVICE_DAY_START_HOUR) {
            date = date.minusDays(1);
        }
        return date.atTime(SERVICE_DAY_START_HOUR, 0).atZone(zone);
    }

    public static LastBus pick(List<Arrival> arrivals, long nowEpochMillis,
                               ZoneId zone) {
        long tonightStart = serviceDayStart(nowEpochMillis, zone)
                .toInstant().toEpochMilli();
        long tomorrowStart = serviceDayStart(nowEpochMillis, zone)
                .plusDays(1).toInstant().toEpochMilli();
        long tomorrowEnd = serviceDayStart(nowEpochMillis, zone)
                .plusDays(2).toInstant().toEpochMilli();
        Arrival lastToday = null;
        Arrival lastTomorrow = null;
        if (arrivals != null) {
            for (Arrival arrival : arrivals) {
                long eta = arrival.etaEpochMillis;
                if (eta >= tonightStart && eta < tomorrowStart) {
                    if (lastToday == null || eta > lastToday.etaEpochMillis) {
                        lastToday = arrival;
                    }
                } else if (eta >= tomorrowStart && eta < tomorrowEnd) {
                    if (lastTomorrow == null
                            || eta > lastTomorrow.etaEpochMillis) {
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
