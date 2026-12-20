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
        assertEquals("Transport Center HaArazim · Egged · live",
                SignAdapter.arrivalSubText(arrival(false), true, false));
        assertEquals("Transport Center HaArazim · Egged · timetable",
                SignAdapter.arrivalSubText(arrival(false), false, false));
        assertEquals("מרכז תחבורתי הארזים · אגד · בוטלה",
                SignAdapter.arrivalSubText(arrival(true), false, true));
        assertFalse(SignAdapter.arrivalSubText(arrival(false), true, false)
                .contains("· ·"));
    }

    @Test
    public void statusText_isHebrew() {
        SignData sign = new SignData("39", "9895");
        sign.state = SignData.State.READY;
        sign.lastUpdatedEpochMillis = 100_000L;
        assertEquals("עודכן עכשיו", SignAdapter.statusText(sign, 105_000L, true));
        assertEquals("עודכן לפני 2 דקות",
                SignAdapter.statusText(sign, 100_000L + 130_000L, true));
        sign.scheduledOnly = true;
        assertEquals("לפי לוח הזמנים · עודכן עכשיו",
                SignAdapter.statusText(sign, 105_000L, true));
    }

    @Test
    public void mainText_lineNumberOnlyOnMultiLineSigns() {
        Arrival arrival = arrival(false);
        arrival.etaEpochMillis = 11 * 60_000L;
        assertEquals("02:11 · in 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, false, false));
        assertEquals("\u202A39\u202C · 02:11 · in 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, true, false));
    }

    @Test
    public void texts_followInterfaceLanguage() {
        assertEquals("מרכז תחבורתי הארזים · אגד · חי",
                SignAdapter.arrivalSubText(arrival(false), true, true));
        assertEquals("מרכז תחבורתי הארזים · אגד · לוח זמנים",
                SignAdapter.arrivalSubText(arrival(false), false, true));
        assertEquals("Transport Center HaArazim · Egged · cancelled",
                SignAdapter.arrivalSubText(arrival(true), false, false));
        Arrival arrival = arrival(false);
        arrival.etaEpochMillis = 11 * 60_000L;
        assertEquals("02:11 · בעוד 11 דקות",
                SignAdapter.arrivalMainText(arrival, 0L, false, true));
        SignData sign = new SignData("39", "9895");
        sign.state = SignData.State.READY;
        sign.lastUpdatedEpochMillis = 100_000L;
        assertEquals("Updated just now",
                SignAdapter.statusText(sign, 105_000L, false));
        sign.scheduledOnly = true;
        assertEquals("According to timetable · Updated just now",
                SignAdapter.statusText(sign, 105_000L, false));
    }

    @Test
    public void texts_spanish() {
        assertEquals("Centro de transporte HaArazim · Egged · en vivo",
                SignAdapter.arrivalSubText(arrival(false), true, "es"));
        assertEquals("Centro de transporte HaArazim · Egged · horario",
                SignAdapter.arrivalSubText(arrival(false), false, "es"));
        assertEquals("Centro de transporte HaArazim · Egged · cancelada",
                SignAdapter.arrivalSubText(arrival(true), false, "es"));
        Arrival arrival = arrival(false);
        arrival.etaEpochMillis = 11 * 60_000L;
        assertEquals("02:11 · en 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, false, "es"));
        SignData sign = new SignData("39", "9895");
        sign.state = SignData.State.READY;
        sign.lastUpdatedEpochMillis = 100_000L;
        assertEquals("Actualizado ahora",
                SignAdapter.statusText(sign, 105_000L, "es"));
        sign.scheduledOnly = true;
        assertEquals("Según el horario · Actualizado ahora",
                SignAdapter.statusText(sign, 105_000L, "es"));
    }

    @Test
    public void mainText_letterLineKeepsOrderAndSide() {
        Arrival arrival = new Arrival("39א", "יעד", "אגד", 11 * 60_000L, true);
        assertEquals("\u202A39א\u202C · 02:11 · in 11 min",
                SignAdapter.arrivalMainText(arrival, 0L, true, false));
        SignData sign = new SignData(java.util.Arrays.asList("39", "39א"), "9895");
        assertEquals("\u202A39\u202C\n\u202A39א\u202C",
                SignAdapter.headerLines(sign));
    }
}

