package com.lines.app;

/** One upcoming departure shown on a sign. */
public class Arrival {
    public String lineNumber;
    public String destination;
    public String operator;
    /** Official English names from the feed, when it provides them. */
    public String destinationEn;
    public String operatorEn;
    /** Expected arrival time, epoch milliseconds. */
    public long etaEpochMillis;
    /** True for a real-time prediction, false for a planned timetable time. */
    public boolean live;
    /** True when the live feed marks this trip as cancelled. */
    public boolean cancelled;
    /**
     * When this arrival was fetched, epoch milliseconds; 0 on arrivals
     * cached by older versions. Per-arrival, so one line failing on a
     * multi-line sign ages on its own instead of borrowing the fresh
     * stamp of a line that succeeded.
     */
    public long fetchedAtEpochMillis;

    public Arrival() {
    }

    public Arrival(String lineNumber, String destination, String operator,
                   long etaEpochMillis, boolean live) {
        this.lineNumber = lineNumber;
        this.destination = destination;
        this.operator = operator;
        this.etaEpochMillis = etaEpochMillis;
        this.live = live;
    }

    /**
     * Shortens a destination for display, e.g.
     * "מסוף רכבת קיסריה פרדס חנה/הורדה-פרדס חנה כרכור" ->
     * "מסוף רכבת קיסריה פרדס חנה". Applied at display time (not only when
     * parsing) so arrivals cached by older versions are shortened too.
     */
    static String cleanDestination(String destination) {
        if (destination == null) {
            return null;
        }
        String dest = destination.trim();
        int arrow = dest.indexOf("<->");
        if (arrow >= 0) {
            dest = dest.substring(0, arrow).trim();
        }
        int slash = dest.indexOf('/');
        if (slash >= 0) {
            dest = dest.substring(0, slash).trim();
        }
        dest = dest.replaceFirst("-\\d+$", "").trim();
        return dest.isEmpty() || dest.equals("-") ? null : dest;
    }

}
