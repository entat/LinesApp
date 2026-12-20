package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

/** Approaching-bus vibration and update-sound logic. */
public class AlertLogicTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long MINUTE = 60_000L;

    private static Arrival arrival(String line, long etaInMinutes) {
        return new Arrival(line, "מרכזית", "אגד",
                NOW + etaInMinutes * MINUTE, true);
    }

    @Test
    public void alertsInsideThreshold_notOutside() {
        List<AlertLogic.Alerted> alerted = new ArrayList<>();
        assertEquals(1, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 5)), 5, NOW,
                alerted).size());
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("80", 6)), 5, NOW,
                alerted).size());
    }

    @Test
    public void off_neverAlerts() {
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 3)), 0, NOW,
                new ArrayList<>()).size());
    }

    @Test
    public void sameArrival_neverAlertsTwice_evenWhenEtaDrifts() {
        List<AlertLogic.Alerted> alerted = new ArrayList<>();
        assertEquals(1, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 5)), 5, NOW,
                alerted).size());
        // Next refresh: prediction drifted a minute closer.
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 4)),
                5, NOW + MINUTE, alerted).size());
        // And again a minute later.
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 3)),
                5, NOW + 2 * MINUTE, alerted).size());
    }

    @Test
    public void nextBusAfterFirstPassed_alertsAgain() {
        List<AlertLogic.Alerted> alerted = new ArrayList<>();
        AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", 5)), 5, NOW,
                alerted);
        long later = NOW + 20 * MINUTE;
        Arrival next = new Arrival("39", "מרכזית", "אגד",
                later + 4 * MINUTE, true);
        assertEquals(1, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(next), 5, later,
                alerted).size());
    }

    @Test
    public void cancelledOrGone_neverAlerts() {
        Arrival cancelled = arrival("39", 3);
        cancelled.cancelled = true;
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(cancelled), 5, NOW,
                new ArrayList<>()).size());
        assertEquals(0, AlertLogic.arrivalsToAlert("9895",
                Collections.singletonList(arrival("39", -5)), 5, NOW,
                new ArrayList<>()).size());
    }

    @Test
    public void differentLineOrStop_alertsSeparately() {
        List<AlertLogic.Alerted> alerted = new ArrayList<>();
        List<Arrival> due = AlertLogic.arrivalsToAlert("9895",
                Arrays.asList(arrival("39", 4), arrival("80", 4)),
                5, NOW, alerted);
        assertEquals(2, due.size());
    }

    @Test
    public void timesChanged_onlyOnRealChange() {
        List<Arrival> before = Arrays.asList(
                arrival("39", 10), arrival("39", 25));
        // Same times, seconds of drift: silent.
        List<Arrival> drift = Arrays.asList(
                new Arrival("39", "מרכזית", "אגד",
                        NOW + 10 * MINUTE + 20_000L, true),
                arrival("39", 25));
        assertFalse(AlertLogic.timesChanged(before, drift));
        // A minute moved: sound.
        assertTrue(AlertLogic.timesChanged(before,
                Arrays.asList(arrival("39", 11), arrival("39", 25))));
        // A bus appeared or vanished: sound.
        assertTrue(AlertLogic.timesChanged(before,
                Collections.singletonList(arrival("39", 10))));
        // First load and empty boards: silent.
        assertFalse(AlertLogic.timesChanged(
                Collections.emptyList(), before));
        assertFalse(AlertLogic.timesChanged(before,
                Collections.emptyList()));
    }
}
