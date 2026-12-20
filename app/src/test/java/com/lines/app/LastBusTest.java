package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class LastBusTest {

    private static final ZoneId ISRAEL = ZoneId.of("Asia/Jerusalem");

    private static long at(int dayOffset, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, 20 + dayOffset, hour, minute, 0, 0,
                ISRAEL).toInstant().toEpochMilli();
    }

    private static Arrival arrival(long eta) {
        return new Arrival("39", "יעד", "אגד", eta, false);
    }

    @Test
    public void picksLatestTodayAndTomorrow() {
        LastBus last = LastBus.pick(Arrays.asList(
                arrival(at(0, 6, 0)), arrival(at(0, 23, 45)),
                arrival(at(0, 12, 30)), arrival(at(1, 23, 15)),
                arrival(at(1, 7, 0)), arrival(at(2, 23, 59))),
                at(0, 20, 0), ISRAEL);
        assertEquals(at(0, 23, 45), last.today.etaEpochMillis);
        assertEquals(at(1, 23, 15), last.tomorrow.etaEpochMillis);
        assertFalse(last.todayPassed);
    }

    @Test
    public void marksTodayPassedAfterLastDeparture() {
        LastBus last = LastBus.pick(Arrays.asList(
                arrival(at(0, 22, 10)), arrival(at(1, 23, 15))),
                at(0, 22, 40), ISRAEL);
        assertEquals(at(0, 22, 10), last.today.etaEpochMillis);
        assertTrue(last.todayPassed);
        assertEquals(at(1, 23, 15), last.tomorrow.etaEpochMillis);
    }

    @Test
    public void nightServicePastMidnightIsTonightsLast() {
        // Night line: last departure 02:50, first morning one 05:10.
        // At 23:00 tonight's last is the 02:50, not the 23:30.
        LastBus last = LastBus.pick(Arrays.asList(
                arrival(at(0, 23, 30)), arrival(at(1, 0, 40)),
                arrival(at(1, 2, 50)), arrival(at(1, 5, 10)),
                arrival(at(1, 23, 20)), arrival(at(2, 2, 40)),
                arrival(at(2, 5, 10))),
                at(0, 23, 0), ISRAEL);
        assertEquals(at(1, 2, 50), last.today.etaEpochMillis);
        assertFalse(last.todayPassed);
        assertEquals(at(2, 2, 40), last.tomorrow.etaEpochMillis);
    }

    @Test
    public void afterMidnightStillSameNight() {
        // At 01:00 the 02:50 ahead is still tonight's last bus.
        LastBus last = LastBus.pick(Arrays.asList(
                arrival(at(0, 23, 30)), arrival(at(1, 2, 50)),
                arrival(at(1, 5, 10)), arrival(at(2, 2, 40))),
                at(1, 1, 0), ISRAEL);
        assertEquals(at(1, 2, 50), last.today.etaEpochMillis);
        assertFalse(last.todayPassed);
        assertEquals(at(2, 2, 40), last.tomorrow.etaEpochMillis);
    }

    @Test
    public void truncatedHorizonFilledFromLastWeek() {
        // Real case, stop 9895 line 39 on 2026-12-20: the source
        // had loaded only up to 00:04, missing the real 01:14 last
        // bus, because after-midnight trips sit under the next
        // date's timetable. Last Sunday's tail, shifted a week,
        // restores it without duplicating loaded departures.
        ZonedDateTime dayStart = ZonedDateTime.of(2026, 12, 20, 4, 0,
                0, 0, ISRAEL);
        java.util.List<Arrival> actual = Arrays.asList(
                arrival(at(0, 23, 24)), arrival(at(1, 0, 4)));
        java.util.List<Arrival> weekAgo = Arrays.asList(
                arrival(at(-7, 23, 24)), arrival(at(-6, 0, 4)),
                arrival(at(-6, 1, 14)));
        java.util.List<Arrival> merged =
                OpenBusProvider.mergeWeekAgoFallback(actual, weekAgo,
                        dayStart);
        assertEquals(3, merged.size());
        LastBus last = LastBus.pick(merged, at(1, 0, 12), ISRAEL);
        assertEquals(at(1, 1, 14), last.today.etaEpochMillis);
        assertFalse(last.todayPassed);
    }

    @Test
    public void noDeparturesAtAll() {
        LastBus last = LastBus.pick(Collections.emptyList(),
                at(0, 20, 0), ISRAEL);
        assertNull(last.today);
        assertNull(last.tomorrow);
        assertFalse(last.todayPassed);
    }

    @Test
    public void noneTodayButTomorrowExists() {
        LastBus last = LastBus.pick(
                Collections.singletonList(arrival(at(1, 23, 15))),
                at(0, 20, 0), ISRAEL);
        assertNull(last.today);
        assertEquals(at(1, 23, 15), last.tomorrow.etaEpochMillis);
    }
}
