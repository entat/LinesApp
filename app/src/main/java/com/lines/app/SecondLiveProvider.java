package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Second live source, used when the first one refuses or has nothing.
 * Verified 2026-12-22 against stop 9895: the first source answered
 * HTTP 403 (Cloudflare) to the app, to browsers and to public
 * proxies, while this source returned real SIRI arrivals for lines
 * 39 and 39א with no key. Response shape:
 * <pre>
 * {"stop_info": {"name": "..."},
 *  "incoming_routes": [{"eta": 11,
 *    "expected_arrival_time": "2026-12-22T14:24:00+02:00",
 *    "route": {"short_name": "39", "to_stop_name": "...",
 *              "agency": {"name": "..."}}}]}
 * </pre>
 * An unknown stop answers HTTP 422 with a "not found" detail.
 */
public class SecondLiveProvider implements ArrivalsProvider {

    static final String BASE_URL =
            "https://api.ginzburg.io/il_transport/siri/get_routes_for_stop/";

    private static final java.util.Map<String, String[]> JSON_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String,
            java.util.concurrent.CompletableFuture<String>> IN_FLIGHT =
            new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber)
            throws ProviderException {
        return parse(fetchStopJson(stopCode), lineNumber.trim());
    }

    String fetchStopJson(String stopCode) throws ProviderException {
        String code = stopCode.trim();
        String[] hit = JSON_CACHE.get(code);
        if (hit != null
                && System.currentTimeMillis() - Long.parseLong(hit[1]) < 25_000) {
            return hit[0];
        }
        java.util.concurrent.CompletableFuture<String> mine =
                new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<String> existing =
                IN_FLIGHT.putIfAbsent(code, mine);
        if (existing != null) {
            try {
                return existing.get(10, java.util.concurrent.TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new ProviderException("Live source busy", e);
            }
        }
        try {
            String json = HttpJsonClient.get(BASE_URL + code, 10_000);
            if (JSON_CACHE.size() > 64) {
                JSON_CACHE.clear();
            }
            JSON_CACHE.put(code, new String[]{json,
                    String.valueOf(System.currentTimeMillis())});
            mine.complete(json);
            return json;
        } catch (ProviderException e) {
            mine.completeExceptionally(e);
            // HTTP 422 with a not-found detail is this source's
            // definitive "no such stop".
            if (e.getMessage() != null && e.getMessage().startsWith("HTTP 422")) {
                throw new ProviderException(
                        "Invalid stop code " + code, true);
            }
            throw e;
        } finally {
            IN_FLIGHT.remove(code, mine);
        }
    }

    /** Parses a response, keeping only the requested line. Visible for tests. */
    static ProviderResult parse(String json, String lineNumber)
            throws ProviderException {
        return parse(json, lineNumber, 12);
    }

    /**
     * Same parse with a caller-chosen cap. The last-bus lookup
     * needs every arrival: capping at the first twelve hid the
     * latest departure whenever more than twelve buses came
     * before it, on any line.
     */
    static ProviderResult parse(String json, String lineNumber, int cap)
            throws ProviderException {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad response from live source", e);
        }
        ProviderResult result = new ProviderResult();
        result.source = "live2";
        result.scheduledOnly = false;
        JsonObject stopInfo = asObject(root.get("stop_info"));
        if (stopInfo != null) {
            result.stopName = asString(stopInfo.get("name"));
        }
        List<Arrival> arrivals = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JsonArray routes = asArray(root.get("incoming_routes"));
        if (routes != null) {
            for (JsonElement element : routes) {
                JsonObject visit = asObject(element);
                if (visit == null) {
                    continue;
                }
                JsonObject route = asObject(visit.get("route"));
                if (route == null) {
                    continue;
                }
                String line = asString(route.get("short_name"));
                if (line == null || !line.equalsIgnoreCase(lineNumber)) {
                    continue;
                }
                long eta = parseEta(asString(visit.get("expected_arrival_time")));
                if (eta <= 0) {
                    continue;
                }
                String destination = asString(route.get("to_stop_name"));
                // The feed sometimes repeats one journey with two
                // vehicle records at the same minute; one row is enough.
                String key = line + "|" + (eta / 60_000) + "|" + destination;
                if (!seen.add(key)) {
                    continue;
                }
                String operator = null;
                JsonObject agency = asObject(route.get("agency"));
                if (agency != null) {
                    operator = asString(agency.get("name"));
                }
                // Not every row here is a live prediction. Verified
                // 2026-12-22 evening at stops 9895 and 21558: a
                // journey that has not departed yet carries
                // aimed_arrival_time with expected_arrival_time
                // exactly equal to it, which is the timetable, not
                // a vehicle position. A monitored journey has no
                // aimed time, or an expected time that moved away
                // from it. Marking all rows live painted the whole
                // board green, timetable rows included.
                long aimed = parseEta(
                        asString(visit.get("aimed_arrival_time")));
                boolean live = aimed <= 0 || aimed != eta;
                arrivals.add(new Arrival(line, destination, operator, eta, live));
            }
        }
        arrivals.sort(Comparator.comparingLong(a -> a.etaEpochMillis));
        result.scheduledOnly = arrivals.stream().noneMatch(a -> a.live);
        result.arrivals = cap > 0 && arrivals.size() > cap
                ? new ArrayList<>(arrivals.subList(0, cap)) : arrivals;
        return result;
    }

    /** Every arrival of one line at one stop, uncapped. */
    List<Arrival> fetchAllArrivals(String stopCode, String lineNumber)
            throws ProviderException {
        return parse(fetchStopJson(stopCode), lineNumber.trim(), 0)
                .arrivals;
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        try {
            fetch(stopCode, lineNumber);
            return null;
        } catch (ProviderException e) {
            if (e.invalidStop) {
                return "Stop " + stopCode
                        + " was not found. Check the number on the stop sign.";
            }
            return NETWORK_ERROR_PREFIX + e.getMessage();
        }
    }

    private static long parseEta(String eta) {
        if (eta == null) {
            return -1;
        }
        try {
            return OffsetDateTime.parse(eta.trim()).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject()
                ? element.getAsJsonObject() : null;
    }

    private static JsonArray asArray(JsonElement element) {
        return element != null && element.isJsonArray()
                ? element.getAsJsonArray() : null;
    }

    private static String asString(JsonElement element) {
        try {
            return element != null && element.isJsonPrimitive()
                    ? element.getAsString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
