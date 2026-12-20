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
