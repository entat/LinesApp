package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

import org.junit.Test;

/**
 * Launch must survive saved data from older builds and live-feed
 * shapes that only appear at certain times of day. The app worked
 * in the morning and crashed at noon once; these cases pin the
 * state-dependent paths down.
 */
public class LaunchHardeningTest {

    @Test
    public void sanitize_repairsNullCollectionsAndState() {
        SignData sign = new SignData();
        sign.lineNumber = "39";
        sign.stopCode = " 9895 ";
        sign.arrivals = null;
        sign.directionByLine = null;
        sign.directionAskedLines = null;
        sign.availableDirections = null;
        sign.state = null;
        assertTrue(sign.sanitize());
        assertEquals("9895", sign.stopCode);
        assertNotNull(sign.arrivals);
        assertNotNull(sign.availableDirections);
        assertEquals(SignData.State.LOADING, sign.state);
    }

    @Test
    public void sanitize_dropsNullEntriesAndBrokenSigns() {
        SignData sign = new SignData();
        sign.lineNumbers = new ArrayList<>(Arrays.asList("39", null, "39א"));
        sign.stopCode = "9895";
        sign.arrivals = new ArrayList<>(Arrays.asList(
                null,
                new Arrival("39", "יעד", "אגד", 123_000L, true),
                new Arrival("39", "יעד", "אגד", 0L, true)));
        sign.directionByLine = new HashMap<>();
        sign.directionByLine.put("39", null);
        sign.directionAskedLines = new ArrayList<>(Arrays.asList("39", null));
        assertTrue(sign.sanitize());
        assertEquals(1, sign.arrivals.size());
        assertTrue(sign.directionByLine.isEmpty());
        assertEquals(1, sign.directionAskedLines.size());

        SignData broken = new SignData();
        broken.stopCode = " ";
        assertFalse(broken.sanitize());
    }

    @Test
    public void savedJsonFromOlderBuild_loadsAndSanitizes() {
        String json = "{\"lineNumber\":\"39\",\"stopCode\":\"9895\","
                + "\"arrivals\":[null,{\"lineNumber\":\"39\","
                + "\"etaEpochMillis\":9999999999999,\"live\":true}],"
                + "\"directionByLine\":{\"39\":null}}";
        SignData sign = new Gson().fromJson(json, SignData.class);
        assertTrue(sign.sanitize());
        assertEquals(1, sign.arrivals.size());
        assertEquals(Arrays.asList("39"), sign.lines());
    }

    @Test
    public void statusText_nullStateDoesNotCrash() {
        SignData sign = new SignData("39", "9895");
        sign.state = null;
        assertNotNull(SignAdapter.statusText(
                sign, System.currentTimeMillis(), "he"));
    }

    @Test
    public void curlbus_weirdErrorsShapeDoesNotCrash() {
        try {
            CurlbusProvider.parse(
                    "{\"errors\":[{\"code\":7}],\"visits\":{}}",
                    "9895", "39");
        } catch (ProviderException expected) {
            // A source error on the sign, not an app crash.
            assertNotNull(expected.getMessage());
            return;
        }
        throw new AssertionError("expected ProviderException");
    }

    @Test
    public void curlbus_noonLiveDataParses() throws Exception {
        String json = "{\"errors\":null,\"timestamp\":\"2026-12-21T13:00:03+02:00\","
                + "\"visits\":{\"9895\":[{\"line_name\":\"39\","
                + "\"eta\":\"2026-12-21 13:04:00+02:00\",\"status\":null,"
                + "\"static_info\":{\"route\":{\"destination\":{\"name\":"
                + "{\"HE\":\"מרכז תחבורתי הארזים/הורדה\","
                + "\"EN\":\"Transport Center HaArazim\"}},"
                + "\"agency\":{\"name\":{\"HE\":\"אגד\",\"EN\":\"Egged\"}}}}}]},"
                + "\"stop_info\":{\"name\":{\"HE\":\"צומת גבעת מרדכי/בייט\","
                + "\"EN\":\"Giv'at Mordehai Junction/Beyth\"}}}";
        ProviderResult result = CurlbusProvider.parse(json, "9895", "39");
        assertEquals(1, result.arrivals.size());
        assertTrue(result.arrivals.get(0).live);
    }
}
