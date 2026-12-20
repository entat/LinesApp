package com.lines.app;

import java.util.ArrayList;
import java.util.List;

/**
 * A personal station sign: one line at one stop, with its next arrivals.
 *
 * Persisted as JSON in SharedPreferences. The cached {@link #arrivals} list
 * doubles as the offline cache, so a sign shows its last known times
 * immediately on launch while fresh data loads.
 *
 * Legacy signs saved by older versions used {@code LineNumber}/{@code Station}
 * plus five hard-coded time rows. {@link MainActivity} migrates those fields
 * into {@link #lineNumber}/{@link #stopCode} on load; the fake rows are dropped.
 */
public class SignData {

    public enum State {LOADING, READY, EMPTY, ERROR}

    public String lineNumber;
    /** Public stop code printed on the stop sign (not the internal GTFS stop_id). */
    public String stopCode;
    public String stopName;
    public String destination;
    public String operator;
    public List<Arrival> arrivals = new ArrayList<>();
    /** When {@link #arrivals} were last fetched, epoch milliseconds; 0 = never. */
    public long lastUpdatedEpochMillis;
    /** True when the cached arrivals are planned timetable times, not live. */
    public boolean scheduledOnly;

    // Transient UI state, not persisted.
    public transient State state = State.LOADING;
    /** True while showing built-in demo data; never shown as live. */
    public transient boolean demo;
    public transient String errorMessage;

    public SignData() {
    }

    public SignData(String lineNumber, String stopCode) {
        this.lineNumber = normalizeLineNumber(lineNumber);
        this.stopCode = stopCode == null ? null : stopCode.trim();
    }

    /** "39 א" and " 39א " both become "39א", as providers name the line. */
    public static String normalizeLineNumber(String line) {
        return line == null ? "" : line.replaceAll("\\s+", "");
    }

    public void applyResult(ProviderResult result) {
        if (result.stopName != null && !result.stopName.isEmpty()) {
            stopName = result.stopName;
        }
        arrivals = result.arrivals != null ? result.arrivals : new ArrayList<>();
        lastUpdatedEpochMillis = result.fetchedAtEpochMillis;
        scheduledOnly = result.scheduledOnly;
        demo = "Demo data".equals(result.source);
        if (!arrivals.isEmpty()) {
            destination = arrivals.get(0).destination;
            operator = arrivals.get(0).operator;
        }
        errorMessage = null;
        state = arrivals.isEmpty() ? State.EMPTY : State.READY;
    }
}
