package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stop search by name.
 *
 * The Open Bus Stride API has no name filter on /gtfs_stops/list (only
 * code and exact city), so the full stop list for today (~30k stops,
 * paged 10k at a time) is downloaded once, cached on disk by the caller,
 * and searched locally. Verified against the live API: four pages,
 * ~4.4 MB, a few seconds; afterwards search is instant and offline.
 */
final class StopSearch {

    static final int PAGE_SIZE = 10_000;
    static final int MAX_SUGGESTIONS = 8;

    static final class Stop {
        final String code;
        final String name;
        final String city;
        /** From the source when present; 0 when unknown. */
        final double lat;
        final double lon;

        Stop(String code, String name, String city) {
            this(code, name, city, 0, 0);
        }

        Stop(String code, String name, String city, double lat, double lon) {
            this.code = code;
            this.name = name;
            this.city = city;
            this.lat = lat;
            this.lon = lon;
        }

        boolean hasLocation() {
            return lat != 0 && lon != 0;
        }

        /**
         * Street part of the stop name. The source has no street
         * field (verified live: code/name/city/lat/lon only), but
         * names are usually "place/street", so the part after the
         * slash is the street. Empty when the name has no slash.
         */
        String street() {
            int slash = name.indexOf('/');
            if (slash < 0 || slash == name.length() - 1) {
                return "";
            }
            return name.substring(slash + 1).trim();
        }
    }

    private StopSearch() {
    }

    static String pageUrl(int offset) {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Jerusalem"));
        return OpenBusProvider.BASE_URL + "/gtfs_stops/list"
                + "?date_from=" + today
                + "&date_to=" + today.plusDays(1)
                + "&limit=" + PAGE_SIZE
                + "&offset=" + offset;
    }

    /** Parses one gtfs_stops page. Visible for tests. */
    static List<Stop> parseStops(String json) throws ProviderException {
        JsonArray array;
        try {
            array = JsonParser.parseString(json).getAsJsonArray();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad stop list response", e);
        }
        List<Stop> stops = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject row = element.getAsJsonObject();
            JsonElement code = row.get("code");
            String name = asString(row.get("name"));
            if (code == null || !code.isJsonPrimitive() || name == null
                    || name.trim().isEmpty()) {
                continue;
            }
            stops.add(new Stop(
                    String.valueOf(code.getAsInt()),
                    name.trim(),
                    asString(row.get("city")),
                    asDouble(row.get("lat")),
                    asDouble(row.get("lon"))));
        }
        return stops;
    }

    /** Deduplicates by stop code, keeping the first occurrence. */
    static List<Stop> dedupe(List<Stop> stops) {
        Map<String, Stop> byCode = new LinkedHashMap<>();
        for (Stop stop : stops) {
            byCode.putIfAbsent(stop.code, stop);
        }
        return new ArrayList<>(byCode.values());
    }

    /**
     * Local name search: every query word must appear in the stop name
     * (or city). Exact-name and name-start matches rank first, then
     * word-start matches, then plain contains; shorter names first
     * within a rank. At most {@link #MAX_SUGGESTIONS} results.
     */
    static List<Stop> search(List<Stop> stops, String query) {
        String normalized = normalize(query);
        if (normalized.length() < 2) {
            return new ArrayList<>();
        }
        String[] words = normalized.split(" ");
        List<Stop> matches = new ArrayList<>();
        for (Stop stop : stops) {
            String haystack = normalize(stop.name + " "
                    + (stop.city == null ? "" : stop.city));
            boolean all = true;
            for (String word : words) {
                if (!haystack.contains(word)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                matches.add(stop);
            }
        }
        matches.sort(Comparator
                .comparingInt((Stop s) -> rank(s, normalized))
                .thenComparingInt(s -> s.name.length())
                .thenComparing(s -> s.name));
        return matches.size() > MAX_SUGGESTIONS
                ? new ArrayList<>(matches.subList(0, MAX_SUGGESTIONS))
                : matches;
    }

    private static int rank(Stop stop, String query) {
        String name = normalize(stop.name);
        if (name.equals(query)) {
            return 0;
        }
        if (name.startsWith(query)) {
            return 1;
        }
        if (name.contains(" " + query) || name.contains("/" + query)) {
            return 2;
        }
        return 3;
    }

    /** Trims, collapses whitespace, drops quote marks people may type. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.trim()
                .replaceAll("[\"'׳״]", "")
                .replaceAll("\\s+", " ");
    }

    static boolean isNumeric(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            if (!Character.isDigit(trimmed.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static double asDouble(JsonElement element) {
        try {
            return element != null && element.isJsonPrimitive()
                    ? element.getAsDouble() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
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
