package com.lines.app;

/**
 * Live-first provider chain:
 *   1. curlbus for real-time arrivals;
 *   2. Open Bus planned timetable when curlbus fails or has no live
 *      departures for this line right now (labelled scheduled-only).
 *
 * This layering is the insurance policy for depending on a third-party
 * live service: if curlbus goes down, signs keep working from the timetable.
 * A future official SIRI provider (via a proxy server holding the
 * RequestorRef) slots in here as the new first choice.
 */
public class CompositeArrivalsProvider implements ArrivalsProvider {

    private final CurlbusProvider live = new CurlbusProvider();
    private final OpenBusProvider planned = new OpenBusProvider();

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber) throws ProviderException {
        ProviderException liveError = null;
        try {
            ProviderResult result = live.fetch(stopCode, lineNumber);
            if (!result.arrivals.isEmpty()) {
                return result;
            }
            // Stop exists but nothing live for this line now: fall through
            // to the timetable so the sign shows the next planned departures.
            ProviderResult plannedResult = planned.fetch(stopCode, lineNumber);
            if (plannedResult.stopName == null) {
                plannedResult.stopName = result.stopName;
            }
            if (plannedResult.stopNameEn == null) {
                plannedResult.stopNameEn = result.stopNameEn;
            }
            return plannedResult;
        } catch (ProviderException e) {
            if (e.invalidStop) {
                throw e;
            }
            liveError = e;
        }
        try {
            ProviderResult plannedResult = planned.fetch(stopCode, lineNumber);
            if (plannedResult.arrivals.isEmpty() && liveError != null) {
                // Live check failed and the timetable shows nothing:
                // that is not proof of no service (the timetable
                // horizon can be truncated), so report the failure
                // instead of an empty board.
                throw liveError;
            }
            return plannedResult;
        } catch (ProviderException plannedError) {
            throw liveError != null ? liveError : plannedError;
        }
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        // Open Bus can prove both "stop exists" and "line stops here" from
        // the timetable, including at night and on Shabbat.
        String plannedResult = planned.validate(stopCode, lineNumber);
        if (plannedResult == null || !plannedResult.startsWith(NETWORK_ERROR_PREFIX)) {
            return plannedResult;
        }
        // Timetable check unreachable: at least verify the stop live.
        String liveResult = live.validate(stopCode, lineNumber);
        if (liveResult == null) {
            return NETWORK_ERROR_PREFIX + "Could not verify the line right now.";
        }
        return liveResult;
    }
}
