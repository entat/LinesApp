package com.lines.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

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
    public String stopNameEn;
    public String destination;
    public String operator;
    public List<Arrival> arrivals = new ArrayList<>();
    /** When {@link #arrivals} were last fetched, epoch milliseconds; 0 = never. */
    public long lastUpdatedEpochMillis;
    /** True when the cached arrivals are planned timetable times, not live. */
    public boolean scheduledOnly;
    /**
     * Chosen direction per line: line number -> destination name.
     * Absent (or null on old saved signs) means all directions, which is
     * also the only sensible value when the line serves this stop in
     * one direction only.
     */
    public Map<String, String> directionByLine;
    /** Lines the user was already asked about, so we never nag twice. */
    public List<String> directionAskedLines;

    // Transient UI state, not persisted.
    public transient State state = State.LOADING;
    public transient String errorMessage;
    public transient ProviderException.Kind errorKind;
    /** Destinations seen per line in the latest fetch, before filtering. */
    public transient Map<String, List<String>> availableDirections =
            new LinkedHashMap<>();
    /** Last-bus row expanded on the sign, and its loaded text. */
    public transient boolean lastBusExpanded;
    public transient String lastBusText;

    public SignData() {
    }

    /**
     * Repairs a sign loaded from saved JSON of any older version:
     * null lists/maps, null entries and a missing transient state
     * must never crash launch. Returns false when the sign is too
     * broken to keep (no stop or no line).
     */
    public boolean sanitize() {
        try {
            if (stopCode == null || stopCode.trim().isEmpty()) {
                return false;
            }
            stopCode = stopCode.trim();
            if (lines().isEmpty()) {
                return false;
            }
            if (arrivals == null) {
                arrivals = new ArrayList<>();
            }
            arrivals.removeIf(a -> a == null || a.etaEpochMillis <= 0);
            if (directionByLine != null) {
                directionByLine.entrySet().removeIf(e ->
                        e.getKey() == null || e.getValue() == null);
            }
            if (directionAskedLines != null) {
                directionAskedLines.removeIf(l -> l == null);
            }
            if (availableDirections == null) {
                availableDirections = new LinkedHashMap<>();
            }
            availableDirections.entrySet().removeIf(e ->
                    e.getKey() == null || e.getValue() == null);
            if (state == null) {
                state = State.LOADING;
            }
            if (lastUpdatedEpochMillis < 0) {
                lastUpdatedEpochMillis = 0;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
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

    /**
     * Distinct destinations of one line among these arrivals, in order
     * of first appearance. Near-duplicates (one name containing the
     * other, e.g. live headsign vs timetable terminal) count as one
     * direction, so a single-direction line never looks like two.
     */
    public static List<String> destinationsOf(List<Arrival> arrivals, String line) {
        List<String> destinations = new ArrayList<>();
        if (arrivals == null) {
            return destinations;
        }
        for (Arrival arrival : arrivals) {
            if (arrival.lineNumber == null
                    || !arrival.lineNumber.equalsIgnoreCase(line)) {
                continue;
            }
            String dest = Arrival.cleanDestination(arrival.destination);
            if (dest == null) {
                continue;
            }
            boolean known = false;
            for (String existing : destinations) {
                if (sameDirection(existing, dest)) {
                    known = true;
                    break;
                }
            }
            if (!known) {
                destinations.add(dest);
            }
        }
        return destinations;
    }

    /** Same direction when names match or one contains the other. */
    static boolean sameDirection(String a, String b) {
        String left = Arrival.cleanDestination(a);
        String right = Arrival.cleanDestination(b);
        if (left == null || right == null) {
            return false;
        }
        return left.equals(right) || left.contains(right) || right.contains(left);
    }

    public String chosenDirection(String line) {
        try {
            return directionByLine == null || line == null
                    ? null : directionByLine.get(line);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * True only when a choice is actually needed: this line serves the
     * stop towards more than one destination, nothing is chosen yet,
     * and the user has not already answered (or dismissed) the question.
     */
    public boolean needsDirectionChoice(String line, List<String> destinations) {
        return destinations != null && destinations.size() > 1
                && chosenDirection(line) == null
                && (directionAskedLines == null
                        || !directionAskedLines.contains(line));
    }

    /** Records the answer; a null destination means all directions. */
    public void chooseDirection(String line, String destination) {
        if (directionByLine == null) {
            directionByLine = new LinkedHashMap<>();
        }
        if (destination == null) {
            directionByLine.remove(line);
        } else {
            directionByLine.put(line, destination);
        }
        if (directionAskedLines == null) {
            directionAskedLines = new ArrayList<>();
        }
        if (!directionAskedLines.contains(line)) {
            directionAskedLines.add(line);
        }
    }

    /** Forgets the answer for a line so the choice can be offered again. */
    public void resetDirectionChoice(String line) {
        if (directionByLine != null) {
            directionByLine.remove(line);
        }
        if (directionAskedLines != null) {
            directionAskedLines.remove(line);
        }
    }

    /**
     * Keeps only arrivals heading the chosen way, per line. Lines with
     * no choice pass through untouched, and arrivals whose destination
     * the feed did not provide are kept rather than silently dropped.
     */
    public List<Arrival> filterByDirection(List<Arrival> arrivals) {
        if (arrivals == null || directionByLine == null
                || directionByLine.isEmpty()) {
            return arrivals;
        }
        List<Arrival> kept = new ArrayList<>();
        for (Arrival arrival : arrivals) {
            String chosen = arrival.lineNumber == null
                    ? null : directionByLine.get(arrival.lineNumber);
            if (chosen == null || arrival.destination == null
                    || sameDirection(chosen, arrival.destination)) {
                kept.add(arrival);
            }
        }
        return kept;
    }

    public void applyResult(ProviderResult result) {
        applyResult(result, System.currentTimeMillis());
    }

    void applyResult(ProviderResult result, long now) {
        // An empty result that did not conclusively check everything
        // (a line failed, or the timetable horizon may be truncated)
        // must not wipe arrivals that are still reliable: keep showing
        // those, marked as an error with their age, instead of claiming
        // there are no departures. Arrivals past their freshness limit
        // do not count: showing a fifteen-minute-old live prediction
        // would be worse than admitting the check failed.
        boolean inconclusiveEmpty = result.arrivals == null
                || result.arrivals.isEmpty();
        if (inconclusiveEmpty && (result.incomplete
                || (result.scheduledOnly
                && !Freshness.visibleArrivals(this, now).isEmpty()))) {
            arrivals = Freshness.visibleArrivals(this, now);
            state = State.ERROR;
            errorKind = result.errorKind != null ? result.errorKind
                    : ProviderException.Kind.SOURCE;
            errorMessage = null;
            return;
        }
        if (result.stopName != null && !result.stopName.isEmpty()) {
            stopName = result.stopName;
        }
        if (result.stopNameEn != null && !result.stopNameEn.isEmpty()) {
            stopNameEn = result.stopNameEn;
        }
        arrivals = result.arrivals != null ? result.arrivals : new ArrayList<>();
        // Stamp arrivals from providers that did not, then keep only
        // what is still reliable at this moment.
        for (Arrival arrival : arrivals) {
            if (arrival.fetchedAtEpochMillis <= 0) {
                arrival.fetchedAtEpochMillis = result.fetchedAtEpochMillis;
            }
        }
        arrivals = Freshness.visibleArrivals(this, now);
        // The sign stamp is the newest successful fetch; each arrival
        // keeps its own stamp for ageing.
        lastUpdatedEpochMillis = Math.max(lastUpdatedEpochMillis,
                result.fetchedAtEpochMillis);
        scheduledOnly = result.scheduledOnly && !arrivals.isEmpty()
                && arrivals.stream().allMatch(a -> !a.live);
        if (!arrivals.isEmpty()) {
            destination = arrivals.get(0).destination;
            operator = arrivals.get(0).operator;
        }
        errorMessage = null;
        if (result.incomplete) {
            // Part of the sign could not be checked (for example one
            // line of several failed). Fresh arrivals still show, but
            // the status line must say the picture may be partial.
            state = State.ERROR;
            errorKind = result.errorKind != null ? result.errorKind
                    : ProviderException.Kind.SOURCE;
        } else {
            errorKind = null;
            state = arrivals.isEmpty() ? State.EMPTY : State.READY;
        }
    }
}
