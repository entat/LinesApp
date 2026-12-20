package com.lines.app;

import java.util.ArrayList;
import java.util.List;

/** Result of one arrivals lookup from an {@link ArrivalsProvider}. */
public class ProviderResult {
    public String stopName;
    public List<Arrival> arrivals = new ArrayList<>();
    /** True when arrivals are planned timetable times rather than live predictions. */
    public boolean scheduledOnly;
    public long fetchedAtEpochMillis = System.currentTimeMillis();
    /** Human-readable source name, e.g. "curlbus" or "Open Bus (planned)". */
    public String source;
}
