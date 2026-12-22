package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Live arrivals from curlbus (https://curlbus.app), a third-party service
 * that republishes the Ministry of Transport SIRI feed as JSON.
 * No API key. Response shape verified against the live service:
 * <pre>
 * {"errors": null, "timestamp": "...",
 *  "visits": {"40001": [{"line_name": "80", "eta": "2026-12-20 15:04:00+02:00",
 *    "static_info": {"route": {"destination": {"name": {"HE": "..."}},
 *                    "agency": {"name": {"HE": "..."}}, "headsign": {"HE": "..."}}}}]},
 *  "stop_info": {"name": {"HE": "אמפיתאטרון"}}}
 * </pre>
 * An unknown stop returns {@code {"errors": ["Invalid stop code ..."]}}.
 */
public class CurlbusProvider implements ArrivalsProvider {

    static final String BASE_URL = "https://curlbus.app/";
    private static final DateTimeFormatter ETA_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX", Locale.US);

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber) throws ProviderException {
        return parse(fetchStopJson(stopCode), stopCode.trim(), lineNumber.trim());
    }

    /**
     * One request for the whole stop: the response already contains every
     * line serving it, so a multi-line sign must not re-ask per line.
     * Short timeout: live data that takes longer than this is stale anyway,
     * and the timetable fallback should start sooner rather than later.
     */
    // Short-lived per-stop cache with in-flight dedupe: refreshes,
    // direction lookups and signs sharing a stop ask repeatedly
    // within seconds; one answer serves them all, and concurrent
    // asks for the same stop share one request instead of racing.
    private static final java.util.Map<String, String[]> JSON_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String,
            java.util.concurrent.CompletableFuture<String>> IN_FLIGHT =
            new java.util.concurrent.ConcurrentHashMap<>();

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
            String json;
            try {
                json = HttpJsonClient.get(BASE_URL + code, 8_000);
            } catch (ProviderException first) {
                if (first.invalidStop
                        || (first.getMessage() != null
                        && first.getMessage().startsWith("HTTP 403"))) {
                    // A 403 refusal (verified 2026-12-22) does not
                    // heal on retry; go straight to the second
                    // live source instead of wasting a cycle.
                    throw first;
                }
                // The live source sometimes answers a phone with a
                // transient refusal (HTTP 403) or a slow first byte.
                // One retry with a longer budget recovers most of
                // those instead of dropping the sign to timetable
                // only for a whole refresh cycle.
                try {
                    Thread.sleep(600);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw first;
                }
                json = HttpJsonClient.get(BASE_URL + code, 15_000);
            }
            if (JSON_CACHE.size() > 64) {
                JSON_CACHE.clear();
            }
            JSON_CACHE.put(code, new String[]{json,
                    String.valueOf(System.currentTimeMillis())});
            mine.complete(json);
            return json;
        } catch (ProviderException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            IN_FLIGHT.remove(code, mine);
        }
    }

    /** Parses a curlbus JSON response, keeping only the requested line. Visible for tests. */
    static ProviderResult parse(String json, String stopCode, String lineNumber)
            throws ProviderException {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad response from curlbus", e);
        }

        JsonElement errors = root.get("errors");
        if (errors != null && errors.isJsonArray() && errors.getAsJsonArray().size() > 0) {
            String message = asString(errors.getAsJsonArray().get(0));
            if (message == null) {
                message = "Live source error";
            }
            boolean invalid = message.toLowerCase(Locale.US).contains("invalid stop");
            throw new ProviderException(message.trim(), invalid);
        }

        ProviderResult result = new ProviderResult();
        result.source = "curlbus";
        result.scheduledOnly = false;

        JsonObject stopInfo = asObject(root.get("stop_info"));
        if (stopInfo != null) {
            result.stopName = hebrewName(stopInfo.get("name"));
            result.stopNameEn = englishName(stopInfo.get("name"));
        }

        List<Arrival> arrivals = new ArrayList<>();
        JsonObject visits = asObject(root.get("visits"));
        JsonArray stopVisits = visits != null ? asArray(visits.get(stopCode)) : null;
        if (stopVisits != null) {
            for (JsonElement element : stopVisits) {
                JsonObject visit = asObject(element);
                if (visit == null) {
                    continue;
                }
                String line = asString(visit.get("line_name"));
                if (line == null || !line.equalsIgnoreCase(lineNumber)) {
                    continue;
                }
                long eta = parseEta(asString(visit.get("eta")));
                if (eta <= 0) {
                    continue;
                }
                String destination = null;
                String operator = null;
                String destinationEn = null;
                String operatorEn = null;
                JsonObject staticInfo = asObject(visit.get("static_info"));
                if (staticInfo != null) {
                    // In the live response, destination/agency/headsign all
                    // sit under static_info.route (verified against fixture).
                    JsonObject route = asObject(staticInfo.get("route"));
                    if (route != null) {
                        JsonObject dest = asObject(route.get("destination"));
                        if (dest != null) {
                            destination = hebrewName(dest.get("name"));
                            destinationEn = englishName(dest.get("name"));
                        }
                        if (destination == null) {
                            destination = hebrewName(route.get("headsign"));
                        }
                        if (destinationEn == null) {
                            destinationEn = englishName(route.get("headsign"));
                        }
                        JsonObject agency = asObject(route.get("agency"));
                        if (agency != null) {
                            operator = hebrewName(agency.get("name"));
                            operatorEn = englishName(agency.get("name"));
                        }
                    }
                }
                Arrival arrival = new Arrival(line, destination, operator, eta, true);
                arrival.destinationEn = destinationEn;
                arrival.operatorEn = operatorEn;
                // SIRI ArrivalStatus, republished by curlbus as "status":
                // OnTime / early / delayed / cancelled / arrived / noReport
                // (often null for buses, mainly set by Israel Railways).
                String status = asString(visit.get("status"));
                arrival.cancelled = status != null
                        && (status.equalsIgnoreCase("cancelled")
                        || status.equalsIgnoreCase("canceled"));
                arrivals.add(arrival);
            }
        }
        arrivals.sort(Comparator.comparingLong(a -> a.etaEpochMillis));
        // More than the five rows a sign shows, so direction filtering
        // (and multi-line merging) still has arrivals to work with.
        result.arrivals = arrivals.size() > 12
                ? new ArrayList<>(arrivals.subList(0, 12)) : arrivals;
        return result;
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        // Stop existence is checked here; "line stops here" is verified by the
        // composite provider against Open Bus, because a live feed alone
        // cannot prove it at night or on Shabbat.
        try {
            fetch(stopCode, lineNumber);
            return null;
        } catch (ProviderException e) {
            if (e.invalidStop) {
                return "Stop " + stopCode + " was not found. Check the number on the stop sign.";
            }
            return NETWORK_ERROR_PREFIX + e.getMessage();
        }
    }

    static long parseEta(String eta) {
        if (eta == null) {
            return -1;
        }
        try {
            return OffsetDateTime.parse(eta.trim(), ETA_FORMAT).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(eta.trim()).toInstant().toEpochMilli();
            } catch (RuntimeException ignored) {
                return -1;
            }
        }
    }

    private static String hebrewName(JsonElement element) {
        JsonObject obj = asObject(element);
        if (obj == null) {
            return asString(element);
        }
        String he = asString(obj.get("HE"));
        return he != null ? he : asString(obj.get("EN"));
    }

    /** Official English name from a multilingual name object, if present. */
    private static String englishName(JsonElement element) {
        JsonObject obj = asObject(element);
        if (obj == null) {
            return null;
        }
        String en = asString(obj.get("EN"));
        return en != null && !en.trim().isEmpty() ? en.trim() : null;
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonArray asArray(JsonElement element) {
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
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
