package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/** Sign row text: line number only on multi-line signs, one separator. */
public class SignAdapterTest {

    private static Arrival arrival(boolean cancelled) {
        Arrival arrival = new Arrival("39", "מרכז תחבורתי הארזים", "אגד",
                0L, true);
        arrival.cancelled = cancelled;
        return arrival;
    }

    @Test
    public void subText_singleSeparatorForEveryState() {
        assertEquals("מרכז תחבורתי הארזים · אגד · live",
                SignAdapter.arrivalSubText(arrival(false), true));
        assertEquals("מרכז תחבורתי הארזים · אגד · timetable",
                SignAdapter.arrivalSubText(arrival(false), false));
        assertEquals("מרכז תחבורתי הארזים · אגד · בוטלה",
                SignAdapter.arrivalSubText(arrival(true), false));
        assertFalse(SignAdapter.arrivalSubText(arrival(false), true)
                .contains("· ·"));
    }

    @Test
    public void statusText_isHebrew() {
        SignData sign = new SignData("39", "9895");
        sign.state = SignData.State.READY;
        sign.lastUpdatedEpochMillis = 100_000L;
        assertEquals("עודכן עכשיו", SignAdapter.statusText(sign, 105_000L));
        assertEquals("עודכן לפני 2 דקות",
                SignAdapter.statusText(sign, 100_000L + 130_000L));
        sign.scheduledOnly = true;
        assertEquals("לפי לוח הזמנים · עודכן עכשיו",
                SignAdapter.statusText(sign, 105_000L));
    }

    @Test
    public void mainText_lineNumberOnlyOnMultiLineSigns() {
        Arrival arrival = arrival(false);
        arrival.etaEpochMillis = 11 * 60_000L;
        assertEquals("02:11 · in 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, false));
        assertEquals("39 · 02:11 · in 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, true));
    }
}
