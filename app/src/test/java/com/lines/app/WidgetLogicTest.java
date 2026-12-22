package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class WidgetLogicTest {
    private static final long NOW = 1_700_000_000_000L;

    private SignData sign() {
        SignData sign = new SignData("39", "9895");
        sign.lastUpdatedEpochMillis = NOW;
        return sign;
    }

    private Arrival arrival(long eta, boolean live, long fetchedAt) {
        Arrival arrival = new Arrival("39", "מרכז העיר", "אגד", eta, live);
        arrival.fetchedAtEpochMillis = fetchedAt;
        return arrival;
    }

    @Test
    public void liveRowShowsFilledDotAndMinutes() {
        List<String> rows = WidgetLogic.rows(sign(),
                Arrays.asList(arrival(NOW + 7 * 60_000L, true, NOW)),
                NOW, true);
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).startsWith("● "));
        assertTrue(rows.get(0).contains("בעוד 7 דקות"));
    }

    @Test
    public void staleLiveArrivalIsHidden() {
        // Fetched ten minutes ago: past the three-minute live limit.
        List<String> rows = WidgetLogic.rows(sign(),
                Arrays.asList(arrival(NOW + 7 * 60_000L, true,
                        NOW - 10 * 60_000L)),
                NOW, true);
        assertTrue(rows.isEmpty());
    }

    @Test
    public void timetableRowShowsHollowDot() {
        List<String> rows = WidgetLogic.rows(sign(),
                Arrays.asList(arrival(NOW + 20 * 60_000L, false,
                        NOW - 60 * 60_000L)),
                NOW, false);
        assertEquals(1, rows.size());
        assertTrue(rows.get(0).startsWith("○ "));
        assertTrue(rows.get(0).contains("in 20 min"));
    }

    @Test
    public void smallPlacementsShowFewerRows() {
        assertEquals(3, WidgetLogic.visibleRows(0));
        assertEquals(3, WidgetLogic.visibleRows(160));
        assertEquals(2, WidgetLogic.visibleRows(100));
        assertEquals(1, WidgetLogic.visibleRows(50));
    }

    @Test
    public void atMostThreeRowsSoonestFirst() {
        List<String> rows = WidgetLogic.rows(sign(), Arrays.asList(
                arrival(NOW + 40 * 60_000L, true, NOW),
                arrival(NOW + 5 * 60_000L, true, NOW),
                arrival(NOW + 15 * 60_000L, true, NOW),
                arrival(NOW + 25 * 60_000L, true, NOW)), NOW, true);
        assertEquals(3, rows.size());
        assertTrue(rows.get(0).contains("בעוד 5 דקות"));
    }
}
