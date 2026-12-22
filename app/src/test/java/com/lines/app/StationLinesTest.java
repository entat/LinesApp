package com.lines.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

public class StationLinesTest {

    @Test
    public void plannedLinesAreDedupedSortedWithDestination()
            throws Exception {
        String json = "["
                + "{\"gtfs_route__route_short_name\":\"80\","
                + "\"gtfs_route__route_long_name\":\"א/רחוב-עיר<->ב/רחוב-עיר-1\","
                + "\"gtfs_route__route_direction\":\"1\","
                + "\"gtfs_route__agency_name\":\"אגד\"},"
                + "{\"gtfs_route__route_short_name\":\"39א\","
                + "\"gtfs_route__route_long_name\":\"ג/רחוב-עיר<->ד/רחוב-עיר-1א\","
                + "\"gtfs_route__route_direction\":\"1\","
                + "\"gtfs_route__agency_name\":\"אגד\"},"
                + "{\"gtfs_route__route_short_name\":\"39\","
                + "\"gtfs_route__route_long_name\":\"ג/רחוב-עיר<->ד/רחוב-עיר-1\","
                + "\"gtfs_route__route_direction\":\"1\","
                + "\"gtfs_route__agency_name\":\"אגד\"},"
                + "{\"gtfs_route__route_short_name\":\"39\","
                + "\"gtfs_route__route_long_name\":\"ג/רחוב-עיר<->ד/רחוב-עיר-1\","
                + "\"gtfs_route__route_direction\":\"1\","
                + "\"gtfs_route__agency_name\":\"אגד\"}]";
        List<StationLines.Option> options =
                StationLines.parsePlanned(json);
        assertEquals(3, options.size());
        assertEquals("39", options.get(0).line);
        assertEquals("39א", options.get(1).line);
        assertEquals("80", options.get(2).line);
        assertEquals("ד", options.get(0).destination);
        assertEquals("ג", options.get(0).origin);
        assertEquals("אגד", options.get(0).operator);
    }

    @Test
    public void liveLinesCoverLinesMissingFromTimetable()
            throws Exception {
        String json = "{\"incoming_routes\":["
                + "{\"route\":{\"short_name\":\"402\","
                + "\"from_stop_name\":\"מוצא/רחוב\","
                + "\"from_city\":\"ירושלים\","
                + "\"to_stop_name\":\"יעד/הורדה\","
                + "\"to_city\":\"תל אביב יפו\","
                + "\"agency\":{\"name\":\"אגד\"}}},"
                + "{\"route\":{\"short_name\":\"402\","
                + "\"to_stop_name\":\"יעד/הורדה\","
                + "\"agency\":{\"name\":\"אגד\"}}}]}";
        List<StationLines.Option> options = StationLines.parseLive(json);
        assertEquals(1, options.size());
        assertEquals("402", options.get(0).line);
        assertEquals("יעד", options.get(0).destination);
        assertEquals("מוצא", options.get(0).origin);
        assertEquals("ירושלים", options.get(0).originCity);
        assertEquals("תל אביב יפו", options.get(0).destinationCity);
        assertEquals("אגד", options.get(0).operator);
    }

    @Test
    public void mergeFillsRouteAndOperatorFromEitherSource() {
        List<StationLines.Option> merged = StationLines.merge(
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "יעד", null,
                                "מוצא", null, null)),
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "יעד", "אגד",
                                null, "ירושלים", "ירושלים")));
        assertEquals(1, merged.size());
        assertEquals("מוצא", merged.get(0).origin);
        assertEquals("אגד", merged.get(0).operator);
        assertEquals("ירושלים", merged.get(0).originCity);
    }

    @Test
    public void plannedWindowsCoverPastWeekServiceDays() {
        // Late at night the coming week is not in the source yet;
        // the picker must still list every line, from the past
        // week of service days (04:00 to 04:00).
        java.time.ZonedDateTime now = java.time.ZonedDateTime.of(
                2026, 12, 23, 0, 35, 0, 0, OpenBusProvider.ISRAEL);
        java.util.List<java.time.ZonedDateTime> starts =
                StationLines.plannedWindowStarts(now);
        assertEquals(8, starts.size());
        assertEquals(java.time.ZonedDateTime.of(
                2026, 12, 15, 4, 0, 0, 0, OpenBusProvider.ISRAEL),
                starts.get(0));
        assertEquals(java.time.ZonedDateTime.of(
                2026, 12, 22, 4, 0, 0, 0, OpenBusProvider.ISRAEL),
                starts.get(7));
    }

    @Test
    public void mergeKeepsBothDirectionsOfSameLine() {
        List<StationLines.Option> merged = StationLines.merge(
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "צפון", "אגד")),
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "דרום", "אגד")));
        assertEquals(2, merged.size());
    }

    @Test
    public void summaryDirectionsDedupeAcrossSources() {
        // Confirmation summary: both directions, each once, even
        // when sources dress the terminal differently and the
        // line name carries a space.
        java.util.List<StationLines.Option> options =
                java.util.Arrays.asList(
                        new StationLines.Option("39", "צפון", "אגד"),
                        new StationLines.Option("39", "צפון/הורדה", "אגד"),
                        new StationLines.Option("39", "דרום-1", "אגד"),
                        new StationLines.Option("39א", "צפון", "אגד"),
                        new StationLines.Option("80", "מזרח", "אגד"));
        assertEquals(java.util.Arrays.asList("צפון", "דרום"),
                StationLines.destinationsFor("39", options));
        assertEquals(java.util.Collections.singletonList("צפון"),
                StationLines.destinationsFor("39 א", options));
        assertEquals(0, StationLines.destinationsFor("999", options)
                .size());
        assertEquals(0, StationLines.destinationsFor("39", null)
                .size());
    }

    @Test
    public void mergeUnifiesTerminalDress() {
        java.util.List<StationLines.Option> merged = StationLines.merge(
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "יעד", null,
                                "מוצא", null, null)),
                java.util.Collections.singletonList(
                        new StationLines.Option("39", "יעד/הורדה",
                                "אגד", null, null, null)));
        assertEquals(1, merged.size());
        assertEquals("אגד", merged.get(0).operator);
        assertEquals("מוצא", merged.get(0).origin);
    }
}
