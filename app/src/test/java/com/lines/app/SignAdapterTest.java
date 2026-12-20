package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/** Secondary sign line: exactly one separator between parts. */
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
                SignAdapter.arrivalSubText(arrival(false), true, false));
        assertEquals("מרכז תחבורתי הארזים · אגד · timetable",
                SignAdapter.arrivalSubText(arrival(false), false, false));
        assertEquals("מרכז תחבורתי הארזים · אגד · demo",
                SignAdapter.arrivalSubText(arrival(false), false, true));
        assertEquals("מרכז תחבורתי הארזים · אגד · בוטלה",
                SignAdapter.arrivalSubText(arrival(true), false, false));
        assertFalse(SignAdapter.arrivalSubText(arrival(false), true, false)
                .contains("· ·"));
    }
}
