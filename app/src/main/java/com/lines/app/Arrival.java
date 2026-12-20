package com.lines.app;

/** One upcoming departure shown on a sign. */
public class Arrival {
    public String lineNumber;
    public String destination;
    public String operator;
    /** Expected arrival time, epoch milliseconds. */
    public long etaEpochMillis;
    /** True for a real-time prediction, false for a planned timetable time. */
    public boolean live;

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
}
