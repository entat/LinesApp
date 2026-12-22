package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Parser tests against saved real API responses
 * (src/test/resources/curlbus_40001.json was captured live from
 * https://curlbus.app/40001; openbus_ride_stops.json mirrors the live
 * Open Bus gtfs_ride_stops shape for the same stop and line).
 */
public class ProviderParsingTest {

    private static String fixture(String name) throws Exception {
        try (InputStream in = ProviderParsingTest.class.getResourceAsStream("/" + name)) {
            if (in == null) {
                fail("Missing fixture " + name);
            }
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))
                    .lines().collect(Collectors.joining("\n"));
        }
    }

    @Test
    public void curlbus_parsesLiveArrivalsForRequestedLine() throws Exception {
        ProviderResult result = CurlbusProvider.parse(
                fixture("curlbus_40001.json"), "40001", "80");

        assertEquals("אמפיתאטרון", result.stopName);
        assertFalse(result.scheduledOnly);
        assertFalse(result.arrivals.isEmpty());
        Arrival first = result.arrivals.get(0);
        assertEquals("80", first.lineNumber);
        assertTrue(first.live);
        assertTrue(first.destination.contains("קיסריה"));
        assertEquals("קווים", first.operator);
        for (int i = 1; i < result.arrivals.size(); i++) {
            assertTrue(result.arrivals.get(i).etaEpochMillis
                    >= result.arrivals.get(i - 1).etaEpochMillis);
        }
    }

@Test
    public void curlbus_parsesCancelledStatus() throws Exception {
        String json = "{\"errors\": null, \"visits\": {\"9895\": ["
                + "{\"line_name\": \"39\", \"eta\": \"2026-12-20 16:22:00+02:00\","
                + " \"status\": \"cancelled\"},"
                + "{\"line_name\": \"39\", \"eta\": \"2026-12-20 16:42:00+02:00\","
                + " \"status\": null}]},"
                + " \"stop_info\": {\"name\": {\"HE\": \"test\"}}}";
        ProviderResult result = CurlbusProvider.parse(json, "9895", "39");
        assertEquals(2, result.arrivals.size());
        assertTrue(result.arrivals.get(0).cancelled);
        assertFalse(result.arrivals.get(1).cancelled);
    }

    @Test
    public void curlbus_filtersOtherLines() throws Exception {
        ProviderResult result = CurlbusProvider.parse(
                fixture("curlbus_40001.json"), "40001", "999");
        assertTrue(result.arrivals.isEmpty());
        // Stop name is still known even when the line has no live departures.
        assertEquals("אמפיתאטרון", result.stopName);
    }

    @Test
    public void curlbus_invalidStopIsDefinitive() {
        try {
            CurlbusProvider.parse("{\"errors\": [\"Invalid stop code 21345\\n\"]}",
                    "21345", "80");
            fail("Expected ProviderException");
        } catch (ProviderException e) {
            assertTrue(e.invalidStop);
        }
    }

    @Test
    public void curlbus_etaParsing() {
        long eta = CurlbusProvider.parseEta("2026-12-20 15:04:00+02:00");
        assertEquals(OffsetDateTime.parse("2026-12-20T15:04:00+02:00")
                .toInstant().toEpochMilli(), eta);
        assertEquals(-1, CurlbusProvider.parseEta("not a time"));
        assertEquals(-1, CurlbusProvider.parseEta(null));
    }

    @Test
    public void openBus_parsesPlannedArrivalsAndDestination() throws Exception {
        long now = OffsetDateTime.parse("2026-12-20T12:00:00+00:00")
                .toInstant().toEpochMilli();
        ProviderResult result = OpenBusProvider.parse(
                fixture("openbus_ride_stops.json"), "80", now);

        assertTrue(result.scheduledOnly);
        assertEquals("אמפיתאטרון", result.stopName);
        assertEquals(2, result.arrivals.size());
        Arrival first = result.arrivals.get(0);
        assertFalse(first.live);
        assertEquals("קווים", first.operator);
        // Direction 1 -> second part of the long name, shortened to the
        // terminal name before the "/" so it fits a sign row.
        assertEquals("מסוף רכבת קיסריה פרדס חנה", first.destination);
    }

    @Test
    public void openBus_skipsPastDepartures() throws Exception {
        long now = OffsetDateTime.parse("2026-12-20T14:00:00+00:00")
                .toInstant().toEpochMilli();
        ProviderResult result = OpenBusProvider.parse(
                fixture("openbus_ride_stops.json"), "80", now);
        assertEquals(1, result.arrivals.size());
    }

    @Test
    public void destinationFromLongName_shortensAndDropsPlaceholders() {
        assertEquals("מסוף רכבת קיסריה פרדס חנה",
                OpenBusProvider.destinationFromLongName(
                        "ת. רכבת בנימינה/הטחנה-בנימינה גבעת עדה"
                                + "<->מסוף רכבת קיסריה פרדס חנה/הורדה-פרדס חנה כרכור-10",
                        "1"));
        assertEquals(null,
                OpenBusProvider.destinationFromLongName("-<->-", "1"));
        assertEquals(null,
                OpenBusProvider.destinationFromLongName(null, "1"));
    }

    @Test
    public void cleanDestination_shortensCachedDestinations() {
        // Arrivals cached before destination shortening existed still carry
        // the full "/street-city" suffix; display-time cleaning drops it.
        assertEquals("מסוף רכבת קיסריה פרדס חנה",
                Arrival.cleanDestination("מסוף רכבת קיסריה פרדס חנה/הורדה-פרדס חנה כרכור"));
        assertEquals("מסוף רכבת קיסריה פרדס חנה",
                Arrival.cleanDestination("מסוף רכבת קיסריה פרדס חנה"));
        assertEquals(null, Arrival.cleanDestination("-"));
        assertEquals(null, Arrival.cleanDestination(null));
        assertEquals(null, Arrival.cleanDestination("  "));
    }

    @Test
    public void destinationFromLongName_bothDirections() {
        String longName = "Origin<->Destination-10";
        assertEquals("Destination",
                OpenBusProvider.destinationFromLongName(longName, "1"));
        assertEquals("Origin",
                OpenBusProvider.destinationFromLongName(longName, "2"));
    }

    @Test
    public void stopSearch_parsesAndRanksByName() throws Exception {
        // Real gtfs_stops records captured live from Open Bus.
        List<StopSearch.Stop> stops =
                StopSearch.parseStops(fixture("gtfs_stops.json"));
        assertEquals(8, stops.size());

        List<StopSearch.Stop> givat = StopSearch.search(stops, "גבעת מרדכי");
        assertFalse(givat.isEmpty());
        // Exact name first, then longer names containing the query.
        assertEquals("גבעת מרדכי", givat.get(0).name);
        boolean found9895 = false;
        for (StopSearch.Stop stop : givat) {
            if ("9895".equals(stop.code)) {
                found9895 = true;
                assertEquals("ירושלים", stop.city);
            }
        }
        assertTrue(found9895);

        List<StopSearch.Stop> amphitheatre =
                StopSearch.search(stops, "אמפיתאטרון");
        assertEquals(2, amphitheatre.size());
        assertTrue(StopSearch.search(stops, "אין תחנה כזאת").isEmpty());
        assertTrue(StopSearch.isNumeric("9895"));
        assertFalse(StopSearch.isNumeric("גבעת מרדכי"));
    }

    @Test
    public void merge_multiLineArrivalsSortedAndCapped() {
        ProviderResult a = new ProviderResult();
        a.scheduledOnly = false;
        a.arrivals = Arrays.asList(
                new Arrival("39", "x", "y", 300_000L, true),
                new Arrival("39", "x", "y", 900_000L, true));
        ProviderResult b = new ProviderResult();
        b.scheduledOnly = true;
        b.arrivals = Arrays.asList(
                new Arrival("80", "x", "y", 100_000L, false),
                new Arrival("80", "x", "y", 200_000L, false),
                new Arrival("80", "x", "y", 400_000L, false),
                new Arrival("80", "x", "y", 500_000L, false));
        ProviderResult merged = ProviderResult.merge(Arrays.asList(a, b));
        // More than five are kept; the sign shows five after the
        // freshness filter, so expired rows cannot crowd out valid ones.
        assertEquals(6, merged.arrivals.size());
        assertEquals("80", merged.arrivals.get(0).lineNumber);
        assertEquals("39", merged.arrivals.get(2).lineNumber);
        assertFalse(merged.scheduledOnly);
    }

    @Test
    public void secondLive_parsesRealShapeAndDedupes() throws Exception {
        // Shape captured live 2026-12-22 from stop 9895, line 39,
        // including the duplicated journey record the feed sent.
        String json = "{\"stop_info\":{\"name\":\"צומת גבעת מרדכי/בייט\"},"
                + "\"incoming_routes\":["
                + "{\"eta\":11,\"expected_arrival_time\":\"2026-12-22T14:24:00+02:00\","
                + "\"route\":{\"short_name\":\"39\",\"to_stop_name\":\"מרכז תחבורתי הארזים/הורדה\","
                + "\"agency\":{\"name\":\"אגד\"}}},"
                + "{\"eta\":11,\"expected_arrival_time\":\"2026-12-22T14:24:00+02:00\","
                + "\"route\":{\"short_name\":\"39\",\"to_stop_name\":\"מרכז תחבורתי הארזים/הורדה\","
                + "\"agency\":{\"name\":\"אגד\"}}},"
                + "{\"eta\":22,\"expected_arrival_time\":\"2026-12-22T14:35:00+02:00\","
                + "\"route\":{\"short_name\":\"39א\",\"to_stop_name\":\"מרכז תחבורתי הארזים/הורדה\","
                + "\"agency\":{\"name\":\"אגד\"}}}"
                + "]}";
        ProviderResult result = SecondLiveProvider.parse(json, "39");
        assertEquals("צומת גבעת מרדכי/בייט", result.stopName);
        assertFalse(result.scheduledOnly);
        assertEquals(1, result.arrivals.size());
        assertTrue(result.arrivals.get(0).live);
        assertEquals("אגד", result.arrivals.get(0).operator);
        ProviderResult alef = SecondLiveProvider.parse(json, "39א");
        assertEquals(1, alef.arrivals.size());
        assertTrue(alef.arrivals.get(0).live);
    }

    @Test
    public void secondLive_notYetDepartedIsTimetableNotLive() throws Exception {
        // Shape captured live 2026-12-22 evening from stop 9895:
        // the monitored 39א has no aimed time, the later 39א has
        // not departed (origin 20:00) and expected equals aimed,
        // and a delayed journey has expected moved off aimed.
        String json = "{\"stop_info\":{\"name\":\"צומת גבעת מרדכי/בייט\"},"
                + "\"incoming_routes\":["
                + "{\"eta\":0,\"aimed_arrival_time\":null,"
                + "\"expected_arrival_time\":\"2026-12-22T19:48:00+02:00\","
                + "\"route\":{\"short_name\":\"39א\",\"to_stop_name\":\"הארזים\","
                + "\"agency\":{\"name\":\"אגד\"}}},"
                + "{\"eta\":24,\"aimed_arrival_time\":\"2026-12-22T20:12:00+02:00\","
                + "\"expected_arrival_time\":\"2026-12-22T20:12:00+02:00\","
                + "\"route\":{\"short_name\":\"39א\",\"to_stop_name\":\"הארזים\","
                + "\"agency\":{\"name\":\"אגד\"}}},"
                + "{\"eta\":29,\"aimed_arrival_time\":\"2026-12-22T20:17:00+02:00\","
                + "\"expected_arrival_time\":\"2026-12-22T20:20:00+02:00\","
                + "\"route\":{\"short_name\":\"39א\",\"to_stop_name\":\"הארזים\","
                + "\"agency\":{\"name\":\"אגד\"}}}"
                + "]}";
        ProviderResult result = SecondLiveProvider.parse(json, "39א");
        assertEquals(3, result.arrivals.size());
        assertTrue(result.arrivals.get(0).live);
        assertFalse(result.arrivals.get(1).live);
        assertTrue(result.arrivals.get(2).live);
        assertFalse(result.scheduledOnly);
    }

    @Test
    public void secondLive_uncappedKeepsLatestDeparture() throws Exception {
        // Last-bus lookup: more than twelve arrivals before the
        // last one must not cut it off, on any line.
        StringBuilder json = new StringBuilder(
                "{\"incoming_routes\":[");
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                json.append(",");
            }
            json.append("{\"expected_arrival_time\":\"2026-12-23T")
                    .append(String.format("%02d:%02d:00+02:00", i / 2,
                            (i % 2) * 30))
                    .append("\",\"route\":{\"short_name\":\"7\",")
                    .append("\"to_stop_name\":\"יעד\"}}");
        }
        json.append("]}");
        assertEquals(12, SecondLiveProvider.parse(
                json.toString(), "7").arrivals.size());
        ProviderResult all = SecondLiveProvider.parse(
                json.toString(), "7", 0);
        assertEquals(20, all.arrivals.size());
        assertEquals("יעד", all.arrivals.get(19).destination);
    }
}
