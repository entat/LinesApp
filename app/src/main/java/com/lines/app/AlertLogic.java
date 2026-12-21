package com.lines.app;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure logic for the bus-approaching vibration and the update sound,
 * kept separate from Android so it can be unit tested.
 */
public final class AlertLogic {

    private AlertLogic() {
    }

    /** One arrival already vibrated for, remembered by identity. */
    static final class Alerted {
        final String stopCode;
        final String line;
        final String destination;
        final long etaEpochMillis;

        Alerted(String stopCode, Arrival arrival) {
            this.stopCode = stopCode;
            this.line = arrival.lineNumber;
            this.destination = Arrival.cleanDestination(arrival.destination);
            this.etaEpochMillis = arrival.etaEpochMillis;
        }

        boolean matches(String otherStop, Arrival arrival) {
            if (stopCode == null ? otherStop != null
                    : !stopCode.equals(otherStop)) {
                return false;
            }
            if (line == null ? arrival.lineNumber != null
                    : !line.equalsIgnoreCase(arrival.lineNumber)) {
                return false;
            }
            String dest = Arrival.cleanDestination(arrival.destination);
            if (destination == null ? dest != null
                    : !destination.equals(dest)) {
                return false;
            }
            // The same trip's prediction drifts by minutes between
            // refreshes; ten minutes of drift is still the same bus,
            // while the next bus on the line is usually further away
            // and, once this one has passed, the record is pruned.
            return Math.abs(arrival.etaEpochMillis - etaEpochMillis)
                    <= 10 * 60_000L;
        }
    }

    /**
     * Arrivals that should vibrate now: within the chosen minutes,
     * not already gone, and not already alerted for. Newly alerted
     * arrivals are recorded in {@code alerted}, and records for buses
     * that have passed are pruned so the next bus can alert again.
     */
    static List<Arrival> arrivalsToAlert(String stopCode,
                                         List<Arrival> visible,
                                         int thresholdMinutes, long now,
                                         List<Alerted> alerted) {
        alerted.removeIf(record ->
                record.etaEpochMillis < now - Freshness.PAST_GRACE_MS);
        List<Arrival> due = new ArrayList<>();
        if (thresholdMinutes <= 0 || visible == null) {
            return due;
        }
        for (Arrival arrival : visible) {
            long remaining = arrival.etaEpochMillis - now;
            if (arrival.cancelled
                    || remaining < -Freshness.PAST_GRACE_MS
                    || remaining > thresholdMinutes * 60_000L) {
                continue;
            }
            boolean already = false;
            for (Alerted record : alerted) {
                if (record.matches(stopCode, arrival)) {
                    already = true;
                    break;
                }
            }
            if (!already) {
                alerted.add(new Alerted(stopCode, arrival));
                due.add(arrival);
            }
        }
        return due;
    }

    /**
     * True when the shown times really changed between refreshes: a
     * different set of arrivals, or any time moving by a minute or
     * more. The first load never counts, so opening the app is silent.
     */
    static boolean timesChanged(List<Arrival> previous,
                                List<Arrival> current) {
        if (previous == null || previous.isEmpty()
                || current == null || current.isEmpty()) {
            return false;
        }
        List<Long> before = minutesOf(previous);
        List<Long> after = minutesOf(current);
        if (before.size() != after.size()) {
            return true;
        }
        for (int i = 0; i < before.size(); i++) {
            if (!before.get(i).equals(after.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static List<Long> minutesOf(List<Arrival> arrivals) {
        List<Long> minutes = new ArrayList<>();
        for (Arrival arrival : arrivals) {
            minutes.add(arrival.etaEpochMillis / 60_000L);
        }
        minutes.sort(Long::compareTo);
        return minutes;
    }
}
