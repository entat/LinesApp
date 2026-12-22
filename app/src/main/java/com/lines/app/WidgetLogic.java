package com.lines.app;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Pure text building for the home-screen widget, unit-tested. */
final class WidgetLogic {
    static final int MAX_ROWS = 3;

    private WidgetLogic() {
    }

    /**
     * Arrival rows that fit a placed widget height, so small
     * placements on tight launcher grids show fewer rows instead
     * of clipping. Unknown height (0) shows the full sign.
     */
    static int visibleRows(int heightDp) {
        if (heightDp <= 0 || heightDp >= 120) {
            return MAX_ROWS;
        }
        return heightDp >= 80 ? 2 : 1;
    }

    /**
     * Rows for the widget: only arrivals the freshness rules still
     * allow, soonest first. A filled dot is a live prediction, a
     * hollow dot is the planned timetable, exactly like the sign.
     */
    static List<String> rows(SignData sign, List<Arrival> arrivals,
                             long now, boolean hebrew) {
        SignData probe = new SignData();
        if (sign != null) {
            probe.stopCode = sign.stopCode;
            probe.lastUpdatedEpochMillis = sign.lastUpdatedEpochMillis;
        }
        probe.arrivals = arrivals == null
                ? new ArrayList<>() : new ArrayList<>(arrivals);
        List<Arrival> visible = Freshness.visibleArrivals(probe, now);
        List<String> rows = new ArrayList<>();
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.US);
        for (Arrival arrival : visible) {
            if (rows.size() >= MAX_ROWS) {
                break;
            }
            long minutes = Math.max(0,
                    Math.round((arrival.etaEpochMillis - now) / 60_000.0));
            StringBuilder row = new StringBuilder();
            row.append(arrival.cancelled ? "✕ " : arrival.live ? "● " : "○ ");
            if (arrival.lineNumber != null
                    && sign != null && sign.lines().size() > 1) {
                row.append(arrival.lineNumber).append(" · ");
            }
            row.append(clock.format(new Date(arrival.etaEpochMillis)));
            row.append(" · ");
            if (minutes <= 0) {
                row.append(hebrew ? "עכשיו" : "now");
            } else if (hebrew) {
                row.append("בעוד ").append(minutes).append(" דקות");
            } else {
                row.append("in ").append(minutes).append(" min");
            }
            String destination = Arrival.cleanDestination(
                    arrival.destination);
            if (destination != null) {
                row.append(" · ").append(destination);
            }
            rows.add(row.toString());
        }
        return rows;
    }
}
