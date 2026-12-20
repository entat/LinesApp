package com.lines.app;

import java.util.ArrayList;

/**
 * Built-in demo data so the app can be shown offline or on Shabbat.
 * Enabled from the drawer menu ("Demo data"); clearly labelled in the UI
 * through {@link ProviderResult#source}.
 */
public class MockProvider implements ArrivalsProvider {

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber) {
        ProviderResult result = new ProviderResult();
        result.source = "Demo data";
        result.scheduledOnly = false;
        result.stopName = "תחנת הדגמה";
        long now = System.currentTimeMillis();
        int[] minutes = {3, 11, 19, 32, 47};
        result.arrivals = new ArrayList<>();
        for (int m : minutes) {
            result.arrivals.add(new Arrival(
                    lineNumber, "מסוף מרכזי", "מפעיל לדוגמה",
                    now + m * 60_000L, true));
        }
        return result;
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        return null;
    }
}
