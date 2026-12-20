package com.lines.app;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Result of one arrivals lookup from an {@link ArrivalsProvider}. */
public class ProviderResult {
    public String stopName;
    public String stopNameEn;
    public List<Arrival> arrivals = new ArrayList<>();
    /** True when arrivals are planned timetable times rather than live predictions. */
    public boolean scheduledOnly;
    public long fetchedAtEpochMillis = System.currentTimeMillis();
    /** Human-readable source name, e.g. "curlbus" or "Open Bus (planned)". */
    public String source;
    /** True when part of the check failed, so an empty result is not proof of no service. */
    public boolean incomplete;
    public ProviderException.Kind errorKind;

    /**
     * Merges per-line results for a multi-line sign: arrivals from all
     * lines together, soonest first. More than the five sign rows are
     * kept so expired arrivals cannot crowd out later valid ones when
     * the freshness filter runs at display time. scheduledOnly only
     * when every contributing result was timetable-only.
     */
    public static ProviderResult merge(List<ProviderResult> results) {
        ProviderResult merged = new ProviderResult();
        merged.scheduledOnly = true;
        merged.fetchedAtEpochMillis = 0;
        for (ProviderResult result : results) {
            if (merged.stopName == null) {
                merged.stopName = result.stopName;
            }
            if (merged.stopNameEn == null) {
                merged.stopNameEn = result.stopNameEn;
            }
            if (result.arrivals != null) {
                for (Arrival arrival : result.arrivals) {
                    if (arrival.fetchedAtEpochMillis <= 0) {
                        arrival.fetchedAtEpochMillis =
                                result.fetchedAtEpochMillis;
                    }
                    merged.arrivals.add(arrival);
                }
            }
            if (result.incomplete) {
                merged.incomplete = true;
                if (merged.errorKind == null) {
                    merged.errorKind = result.errorKind;
                }
            }
            if (!result.scheduledOnly) {
                merged.scheduledOnly = false;
            }
            merged.fetchedAtEpochMillis = Math.max(
                    merged.fetchedAtEpochMillis, result.fetchedAtEpochMillis);
            if (merged.source == null) {
                merged.source = result.source;
            } else if (result.source != null
                    && !merged.source.equals(result.source)) {
                merged.source = "mixed";
            }
        }
        merged.arrivals.sort(Comparator.comparingLong(a -> a.etaEpochMillis));
        if (merged.arrivals.size() > 12) {
            merged.arrivals = new ArrayList<>(merged.arrivals.subList(0, 12));
        }
        if (merged.fetchedAtEpochMillis == 0) {
            merged.fetchedAtEpochMillis = System.currentTimeMillis();
        }
        return merged;
    }
}
