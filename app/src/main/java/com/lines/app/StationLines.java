package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Every line that stops at one station, for the add-sign picker.
 * Two sources are merged: the planned timetable (all lines over
 * the coming week, so infrequent lines appear too) and the second
 * live source (covers lines the timetable source is missing
 * entirely, verified 2026-12-22 for line 402). Either source
 * alone is enough; only when both fail is it an error.
 */
public class StationLines {

    public static class Option {
        public final String line;
        public final String destination;
        public final String operator;
        public final String origin;
        public final String originCity;
        public final String destinationCity;

        public Option(String line, String destination, String operator) {
            this(line, destination, operator, null, null, null);
        }

        public Option(String line, String destination, String operator,
                      String origin, String originCity,
                      String destinationCity) {
            this.line = line;
            this.destination = destination;
            this.operator = operator;
            this.origin = origin;
            this.originCity = originCity;
            this.destinationCity = destinationCity;
        }
    }

    public static List<Option> fetch(String stopCode)
            throws ProviderException {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<List<Option>> planned = pool.submit(
                    () -> fetchPlanned(stopCode));
            Future<List<Option>> live = pool.submit(
                    () -> parseLive(new SecondLiveProvider()
                            .fetchStopJson(stopCode)));
            List<Option> plannedOptions = null;
            List<Option> liveOptions = null;
            ProviderException failure = null;
            try {
                plannedOptions = planned.get();
            } catch (Exception e) {
                failure = new ProviderException(
                        "Station lines lookup failed", e);
            }
            try {
                liveOptions = live.get();
            } catch (Exception e) {
                if (failure == null) {
                    failure = new ProviderException(
                            "Station lines lookup failed", e);
                }
            }
            if (plannedOptions == null && liveOptions == null) {
                throw failure;
            }
            return merge(plannedOptions, liveOptions);
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<Option> fetchPlanned(String stopCode)
            throws ProviderException {
        ZonedDateTime now = ZonedDateTime.now(OpenBusProvider.ISRAEL);
        String url = OpenBusProvider.BASE_URL + "/gtfs_ride_stops/list"
                + "?gtfs_stop__code=" + encode(stopCode.trim())
                + "&arrival_time_from="
                + encode(now.toOffsetDateTime().toString())
                + "&arrival_time_to="
                + encode(now.plusDays(7).toOffsetDateTime().toString())
                + "&limit=5000&order_by="
                + encode("arrival_time asc");
        return parsePlanned(HttpJsonClient.get(url, 30_000));
    }

    /** Parses a gtfs_ride_stops response. Visible for tests. */
    static List<Option> parsePlanned(String json)
            throws ProviderException {
        JsonArray array;
        try {
            array = JsonParser.parseString(json).getAsJsonArray();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad response from Open Bus", e);
        }
        List<Option> options = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject row = element.getAsJsonObject();
            String line = asString(
                    row.get("gtfs_route__route_short_name"));
            if (line == null || line.trim().isEmpty()) {
                continue;
            }
            String longName = asString(row.get(
                    "gtfs_route__route_long_name"));
            String direction = asString(row.get(
                    "gtfs_route__route_direction"));
            options.add(new Option(line.trim(),
                    OpenBusProvider.destinationFromLongName(
                            longName, direction),
                    asString(row.get("gtfs_route__agency_name")),
                    OpenBusProvider.originFromLongName(
                            longName, direction),
                    null, null));
        }
        return merge(options, null);
    }

    /** Parses the second live source response. Visible for tests. */
    static List<Option> parseLive(String json)
            throws ProviderException {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad response from live source", e);
        }
        List<Option> options = new ArrayList<>();
        JsonElement routes = root.get("incoming_routes");
        if (routes != null && routes.isJsonArray()) {
            for (JsonElement element : routes.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject route = asObject(
                        element.getAsJsonObject().get("route"));
                if (route == null) {
                    continue;
                }
                String line = asString(route.get("short_name"));
                if (line == null || line.trim().isEmpty()) {
                    continue;
                }
                JsonObject agency = asObject(route.get("agency"));
                options.add(new Option(line.trim(),
                        cleanTerminal(asString(route.get("to_stop_name"))),
                        agency == null ? null
                                : asString(agency.get("name")),
                        cleanTerminal(asString(route.get("from_stop_name"))),
                        cleanTerminal(asString(route.get("from_city"))),
                        cleanTerminal(asString(route.get("to_city")))));
            }
        }
        return merge(options, null);
    }

    /**
     * One row per line and destination, sorted by line number
     * (39 before 39א before 80). Visible for tests.
     */
    static List<Option> merge(List<Option> first, List<Option> second) {
        Map<String, Option> byKey = new LinkedHashMap<>();
        for (List<Option> list : new List[]{first, second}) {
            if (list == null) {
                continue;
            }
            for (Option option : list) {
                String key = option.line.toLowerCase()
                        + "|" + (option.destination == null
                        ? "" : option.destination.trim());
                Option existing = byKey.get(key);
                if (existing == null) {
                    byKey.put(key, option);
                } else {
                    // Fill whatever one source knows and the other
                    // does not, so the row can show the full route
                    // and the operator together.
                    byKey.put(key, new Option(existing.line,
                            existing.destination,
                            existing.operator != null
                                    ? existing.operator : option.operator,
                            existing.origin != null
                                    ? existing.origin : option.origin,
                            existing.originCity != null
                                    ? existing.originCity
                                    : option.originCity,
                            existing.destinationCity != null
                                    ? existing.destinationCity
                                    : option.destinationCity));
                }
            }
        }
        List<Option> merged = new ArrayList<>(byKey.values());
        merged.sort(Comparator
                .comparingInt((Option o) -> numericPart(o.line))
                .thenComparing(o -> o.line)
                .thenComparing(o -> o.destination == null
                        ? "" : o.destination));
        return merged;
    }

    /** Terminal name before the street slash, or null. */
    private static String cleanTerminal(String name) {
        if (name == null) {
            return null;
        }
        int slash = name.indexOf('/');
        if (slash >= 0) {
            name = name.substring(0, slash);
        }
        name = name.trim();
        return name.isEmpty() || name.equals("-") ? null : name;
    }

    private static int numericPart(String line) {
        int value = 0;
        boolean any = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c < '0' || c > '9') {
                break;
            }
            value = value * 10 + (c - '0');
            any = true;
        }
        return any ? value : Integer.MAX_VALUE;
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject()
                ? element.getAsJsonObject() : null;
    }

    private static String asString(JsonElement element) {
        try {
            return element != null && element.isJsonPrimitive()
                    ? element.getAsString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }
}
