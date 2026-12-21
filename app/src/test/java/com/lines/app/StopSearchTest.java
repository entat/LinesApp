package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** Stop suggestion helpers: location parsing. */
public class StopSearchTest {

    @Test
    public void parseStopsReadsLocation() throws Exception {
        String json = "[{\"code\":9895,\"name\":\"צומת גבעת מרדכי/בייט\","
                + "\"city\":\"ירושלים\",\"lat\":31.767092,\"lon\":35.193225},"
                + "{\"code\":1,\"name\":\"ללא מיקום\",\"city\":\"\"}]";
        List<StopSearch.Stop> stops = StopSearch.parseStops(json);
        assertEquals(2, stops.size());
        assertTrue(stops.get(0).hasLocation());
        assertEquals(31.767092, stops.get(0).lat, 0.000001);
        assertFalse(stops.get(1).hasLocation());
    }
}
