package com.lines.app;

import java.util.ArrayList;
import java.util.LinkedHashSet;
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

    /** First line, kept for signs saved before multi-line support. */
    public String lineNumber;
    /** All lines shown on this sign; null on old saved signs. */
    public List<String> lineNumbers;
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
        this.lineNumbers = new ArrayList<>();
        if (!this.lineNumber.isEmpty()) {
            this.lineNumbers.add(this.lineNumber);
        }
        this.stopCode = stopCode == null ? null : stopCode.trim();
    }

    public SignData(List<String> lineNumbers, String stopCode) {
        this.lineNumbers = dedupeLines(lineNumbers);
        this.lineNumber = this.lineNumbers.isEmpty() ? "" : this.lineNumbers.get(0);
        this.stopCode = stopCode == null ? null : stopCode.trim();
    }

    /** Lines on this sign, migrating old single-line signs in place. */
    public List<String> lines() {
        List<String> lines = dedupeLines(lineNumbers);
        if (lines.isEmpty() && lineNumber != null
                && !normalizeLineNumber(lineNumber).isEmpty()) {
            lines.add(normalizeLineNumber(lineNumber));
        }
        lineNumbers = lines;
        lineNumber = lines.isEmpty() ? "" : lines.get(0);
        return lines;
    }

    /** "39, 39א, 80" (also ; or + separated) -> [39, 39א, 80]. */
    public static List<String> parseLinesInput(String input) {
        List<String> lines = new ArrayList<>();
        if (input != null) {
            for (String part : input.split("[,;+]")) {
                String line = normalizeLineNumber(part);
                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
        }
        return dedupeLines(lines);
    }

    static List<String> dedupeLines(List<String> lines) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (lines != null) {
            for (String line : lines) {
                String normalized = normalizeLineNumber(line);
                if (!normalized.isEmpty()) {
                    unique.add(normalized);
                }
            }
        }
        return new ArrayList<>(unique);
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
