package com.lines.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Whether a cached arrival is still reliable enough to show.
 *
 * A live prediction is only a prediction: it drifts as the bus moves,
 * so after three minutes (six missed 30-second refreshes) it is hidden
 * rather than presented as a time the user can plan around. A planned
 * timetable departure does not drift, so it may stay for twelve hours,
 * which covers an overnight closure without letting yesterday's plan
 * pose as today's service. Epoch times make midnight a non-event.
 */
public final class Freshness {

    static final long LIVE_MAX_AGE_MS = 3 * 60_000L;
    static final long TIMETABLE_MAX_AGE_MS = 12 * 60 * 60_000L;
    /** A bus predicted a moment ago may still be at the stop. */
    static final long PAST_GRACE_MS = 90_000L;
    /** Small device-clock skew is clamped; a larger one is not trusted. */
    static final long MAX_CLOCK_SKEW_MS = 2 * 60_000L;
    static final long LIVE_MAX_HORIZON_MS = 3 * 60 * 60_000L;
    static final long TIMETABLE_MAX_HORIZON_MS = 36 * 60 * 60_000L;

    private Freshness() {
    }

    /** When this arrival was fetched, falling back to the sign's stamp. */
    static long fetchedAt(SignData sign, Arrival arrival) {
        if (arrival.fetchedAtEpochMillis > 0) {
            return arrival.fetchedAtEpochMillis;
        }
        return sign == null ? 0 : sign.lastUpdatedEpochMillis;
    }

    static boolean isClockUnreliable(long fetchedAt, long now) {
        return fetchedAt > now + MAX_CLOCK_SKEW_MS;
    }

    static boolean isDisplayable(SignData sign, Arrival arrival, long now) {
        if (arrival == null || arrival.etaEpochMillis <= 0) {
            return false;
        }
        long fetchedAt = fetchedAt(sign, arrival);
        if (fetchedAt <= 0 || isClockUnreliable(fetchedAt, now)) {
            return false;
        }
        long age = Math.max(0, now - fetchedAt);
        long maxAge = arrival.live ? LIVE_MAX_AGE_MS : TIMETABLE_MAX_AGE_MS;
        if (age > maxAge) {
            return false;
        }
        if (arrival.etaEpochMillis < now - PAST_GRACE_MS) {
            return false;
        }
        long horizon = arrival.live
                ? LIVE_MAX_HORIZON_MS : TIMETABLE_MAX_HORIZON_MS;
        return arrival.etaEpochMillis <= now + horizon;
    }

    /** Displayable arrivals, soonest first, at most the five sign rows. */
    static List<Arrival> visibleArrivals(SignData sign, long now) {
        List<Arrival> visible = new ArrayList<>();
        if (sign != null && sign.arrivals != null) {
            for (Arrival arrival : sign.arrivals) {
                if (isDisplayable(sign, arrival, now)) {
                    visible.add(arrival);
                }
            }
        }
        visible.sort(Comparator.comparingLong(a -> a.etaEpochMillis));
        return visible.size() > 5
                ? new ArrayList<>(visible.subList(0, 5)) : visible;
    }

    /** Age of the oldest arrival still shown, or -1 when none is shown. */
    static long oldestVisibleAgeMs(SignData sign, long now) {
        long oldest = -1;
        for (Arrival arrival : visibleArrivals(sign, now)) {
            long age = Math.max(0, now - fetchedAt(sign, arrival));
            oldest = Math.max(oldest, age);
        }
        return oldest;
    }

    /** True when cached arrivals exist but every one was hidden as stale. */
    static boolean hasOnlyStaleArrivals(SignData sign, long now) {
        return sign != null && sign.arrivals != null && !sign.arrivals.isEmpty()
                && visibleArrivals(sign, now).isEmpty();
    }
}
