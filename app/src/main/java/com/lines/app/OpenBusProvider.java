package com.lines.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Planned (timetable) arrivals from the Open Bus Stride API by the Public
 * Knowledge Workshop (Hasadna): https://open-bus-stride-api.hasadna.org.il
 * Free, no authentication. Used as a fallback when live data is unavailable;
 * results are always marked scheduled-only so the UI can label them
 * "according to timetable" and never present them as real-time.
 *
 * Endpoints verified against the live API:
 *   GET /gtfs_stops/list?code=<stop_code>&date_from=..&date_to=..
 *   GET /gtfs_ride_stops/list?gtfs_stop__code=..&gtfs_route__route_short_name=..
 *       &arrival_time_from=<ISO>&arrival_time_to=<ISO>&order_by=arrival_time asc
 * arrival_time is returned in UTC with offset; we convert to epoch millis
 * and format in Asia/Jerusalem in the UI.
 */
public class OpenBusProvider implements ArrivalsProvider {

    static final String BASE_URL = "https://open-bus-stride-api.hasadna.org.il";
    static final ZoneId ISRAEL = ZoneId.of("Asia/Jerusalem");

    /**
     * Set by fetchTodayAndTomorrow: true when tomorrow's timetable
     * is not loaded yet, so tonight's after-midnight tail may be
     * missing or inferred. Such a result must not be cached for
     * the whole service day; the horizon fills in later.
     */
    boolean lastFetchTruncated;

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber) throws ProviderException {
        ZonedDateTime now = ZonedDateTime.now(ISRAEL);
        // Narrow window first: measured against the live API, a
        // 6-hour query answers in ~3s where the old 36-hour query
        // took ~11s. Only when nothing is planned in 6 hours
        // (night, Shabbat) widen to 36 hours so the board still
        // shows the next departures instead of going empty.
        ProviderResult soon = fetchWindow(stopCode, lineNumber, now, 6);
        if (!soon.arrivals.isEmpty()) {
            return soon;
        }
        return fetchWindow(stopCode, lineNumber, now, 36);
    }

    private ProviderResult fetchWindow(String stopCode, String lineNumber,
                                       ZonedDateTime now, int hours)
            throws ProviderException {
        String url = BASE_URL + "/gtfs_ride_stops/list"
                + "?gtfs_stop__code=" + encode(stopCode.trim())
                + "&gtfs_route__route_short_name=" + encode(lineNumber.trim())
                + "&arrival_time_from=" + encode(now.toOffsetDateTime().toString())
                + "&arrival_time_to=" + encode(now.plusHours(hours).toOffsetDateTime().toString())
                + "&limit=20&order_by=" + encode("arrival_time asc");
        String json = HttpJsonClient.get(url, 15_000);
        return parse(json, lineNumber.trim(), now.toInstant().toEpochMilli());
    }

    /**
     * Planned departures of one line at one stop for tonight's and
     * tomorrow night's service days (04:00 to 04:00, so after-
     * midnight night trips are included), for the last-bus lookup.
     */
    public List<Arrival> fetchTodayAndTomorrow(String stopCode, String lineNumber)
            throws ProviderException {
        ZonedDateTime startOfToday = LastBus.serviceDayStart(
                System.currentTimeMillis(), ISRAEL);
        // Narrow descending queries: only the tail of each service
        // day is needed for the last departure, and the service
        // answers these much faster than a full two-day ascending
        // scan. 100 rows covers every direction's last departures
        // even on frequent lines. The caller also prefetches and
        // caches.
        // Both service days at once, not one after the other.
        List<List<Arrival>> days = new ArrayList<>();
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            List<java.util.concurrent.Future<List<Arrival>>> futures =
                    new ArrayList<>();
            for (int day = 0; day < 2; day++) {
                final int d = day;
                futures.add(pool.submit(() -> fetchServiceDay(
                        stopCode, lineNumber, startOfToday.plusDays(d))));
            }
            for (java.util.concurrent.Future<List<Arrival>> future : futures) {
                try {
                    days.add(future.get());
                } catch (Exception e) {
                    throw new ProviderException(
                            "Last-bus lookup failed", e);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // After-midnight trips are filed in the source under the
        // next calendar date, and that date's timetable is loaded
        // only later (verified 2026-12-21: stop 9895 line 39 ended
        // at 00:04 while the real last bus was 01:14, and the whole
        // next day was still empty). An empty tomorrow means the
        // horizon is truncated, so tonight's after-midnight tail is
        // missing too. Fill the gap from the same weekday last
        // week, whose pattern matches (01:14 for line 39), keeping
        // only departures later than anything actually loaded.
        lastFetchTruncated = horizonTruncated(days);
        if (lastFetchTruncated) {
            // Both week-ago days at once; a failure keeps whatever
            // actually loaded, and the truncated flag stops the
            // caller caching the result for the whole day.
            java.util.concurrent.ExecutorService weekPool =
                    java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                List<java.util.concurrent.Future<List<Arrival>>> pending =
                        new ArrayList<>();
                for (int day = 0; day < 2; day++) {
                    final int d = day;
                    pending.add(weekPool.submit(() -> fetchServiceDay(
                            stopCode, lineNumber,
                            startOfToday.plusDays(d).minusWeeks(1))));
                }
                for (int day = 0; day < 2; day++) {
                    try {
                        days.set(day, mergeWeekAgoFallback(days.get(day),
                                pending.get(day).get(),
                                startOfToday.plusDays(day)));
                    } catch (Exception ignored) {
                        // Keep whatever actually loaded.
                    }
                }
            } finally {
                weekPool.shutdownNow();
            }
        }
        List<Arrival> all = new ArrayList<>();
        for (List<Arrival> dayArrivals : days) {
            all.addAll(dayArrivals);
        }
        return all;
    }

    /**
     * True when tomorrow's service day has nothing at all, which
     * means that date's timetable is not loaded into the source
     * yet, so tonight's after-midnight tail (filed under that
     * same date) may be missing too. Visible for tests.
     */
    static boolean horizonTruncated(List<List<Arrival>> days) {
        return days == null || days.size() < 2
                || days.get(1) == null || days.get(1).isEmpty();
    }

    private List<Arrival> fetchServiceDay(String stopCode, String lineNumber,
                                          ZonedDateTime from)
            throws ProviderException {
        String url = BASE_URL + "/gtfs_ride_stops/list"
                + "?gtfs_stop__code=" + encode(stopCode.trim())
                + "&gtfs_route__route_short_name=" + encode(lineNumber.trim())
                + "&arrival_time_from=" + encode(from.toOffsetDateTime().toString())
                + "&arrival_time_to=" + encode(from.plusDays(1)
                        .toOffsetDateTime().toString())
                // Descending, and far more than the old 100 rows:
                // on a frequent line the latest 100 departures can
                // all belong to one direction or alternative, and
                // the other direction's last bus fell off the end.
                + "&limit=1000&order_by=" + encode("arrival_time desc");
        String json;
        try {
            json = HttpJsonClient.get(url, 45_000);
        } catch (ProviderException first) {
            json = HttpJsonClient.get(url, 45_000);
        }
        // Keep the whole service day, including departures already
        // gone: the last-bus pick needs the tail, not just upcoming.
        return parse(json, lineNumber.trim(),
                from.toInstant().toEpochMilli(), true).arrivals;
    }

    /**
     * Shifts last week's same-weekday departures one week forward
     * and keeps only those later than the latest departure actually
     * loaded for this service day (all of them when none loaded),
     * so a truncated horizon gains its missing after-midnight tail
     * without duplicating or overriding real data. Visible for tests.
     */
    static List<Arrival> mergeWeekAgoFallback(List<Arrival> actual,
                                              List<Arrival> weekAgo,
                                              ZonedDateTime dayStart) {
        long dayStartMillis = dayStart.toInstant().toEpochMilli();
        long dayEndMillis = dayStart.plusDays(1).toInstant().toEpochMilli();
        long latestActual = Long.MIN_VALUE;
        for (Arrival arrival : actual) {
            latestActual = Math.max(latestActual, arrival.etaEpochMillis);
        }
        List<Arrival> merged = new ArrayList<>(actual);
        for (Arrival arrival : weekAgo) {
            long shifted = ZonedDateTime
                    .ofInstant(java.time.Instant.ofEpochMilli(
                            arrival.etaEpochMillis), ISRAEL)
                    .plusWeeks(1).toInstant().toEpochMilli();
            if (shifted > latestActual && shifted >= dayStartMillis
                    && shifted < dayEndMillis) {
                Arrival copy = new Arrival(arrival.lineNumber,
                        arrival.destination, arrival.operator, shifted,
                        arrival.live);
                copy.destinationEn = arrival.destinationEn;
                copy.operatorEn = arrival.operatorEn;
                merged.add(copy);
            }
        }
        return merged;
    }

    /** Parses a gtfs_ride_stops response. Visible for tests. */
    static ProviderResult parse(String json, String lineNumber, long nowEpochMillis)
            throws ProviderException {
        return parse(json, lineNumber, nowEpochMillis, false);
    }

    private static ProviderResult parse(String json, String lineNumber,
                                        long nowEpochMillis, boolean keepAll)
            throws ProviderException {
        JsonArray array;
        try {
            array = JsonParser.parseString(json).getAsJsonArray();
        } catch (RuntimeException e) {
            throw new ProviderException("Bad response from Open Bus", e);
        }
        ProviderResult result = new ProviderResult();
        result.source = "Open Bus (planned)";
        result.scheduledOnly = true;

        List<Arrival> arrivals = new ArrayList<>();
        for (JsonElement element : array) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject row = element.getAsJsonObject();
            if (result.stopName == null) {
                result.stopName = asString(row.get("gtfs_stop__name"));
            }
            long eta = parseTime(asString(row.get("arrival_time")));
            // Skip departures already gone (small grace for clock skew).
            if (eta <= 0 || eta < nowEpochMillis - 60_000) {
                continue;
            }
            String destination = destinationFromLongName(
                    asString(row.get("gtfs_route__route_long_name")),
                    asString(row.get("gtfs_route__route_direction")));
            arrivals.add(new Arrival(
                    lineNumber,
                    destination,
                    asString(row.get("gtfs_route__agency_name")),
                    eta,
                    false));
        }
        arrivals.sort(Comparator.comparingLong(a -> a.etaEpochMillis));
        // More than the five rows a sign shows, so direction filtering
        // (and multi-line merging) still has arrivals to work with.
        // The last-bus lookup needs the whole day, uncapped.
        result.arrivals = !keepAll && arrivals.size() > 12
                ? new ArrayList<>(arrivals.subList(0, 12)) : arrivals;
        return result;
    }

    /**
     * GTFS route_long_name looks like
     * "Origin/Street-City<->Destination/Street-City-10".
     * Direction "1" travels towards the second part, otherwise the first.
     * Only the terminal name before the "/" is kept: the full string is far
     * too long for a sign row (e.g. "מסוף רכבת קיסריה פרדס חנה/הורדה-...").
     */
    /** The other end of the route, for the line picker. */
    static String originFromLongName(String longName, String direction) {
        if (longName == null) {
            return null;
        }
        String[] parts = longName.split("<->", -1);
        if (parts.length != 2) {
            return null;
        }
        return destinationFromLongName(longName,
                "1".equals(direction) ? "2" : "1");
    }

    static String destinationFromLongName(String longName, String direction) {
        if (longName == null) {
            return null;
        }
        String[] parts = longName.split("<->", -1);
        String dest = parts.length == 2
                ? ("1".equals(direction) ? parts[1] : parts[0])
                : longName;
        int slash = dest.indexOf('/');
        if (slash >= 0) {
            dest = dest.substring(0, slash);
        }
        // Strip a trailing "-<alternative>" suffix, e.g. "Destination-10".
        dest = dest.replaceFirst("-\\d+$", "").trim();
        // GTFS sometimes carries "-" placeholders instead of a real name;
        // treat them as missing so the UI omits the field entirely.
        return dest.isEmpty() || dest.equals("-") ? null : dest;
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        try {
            ZonedDateTime now = ZonedDateTime.now(ISRAEL);
            String today = now.toLocalDate().toString();
            String tomorrow = now.plusDays(1).toLocalDate().toString();
            String stopsJson = HttpJsonClient.get(BASE_URL + "/gtfs_stops/list"
                    + "?code=" + encode(stopCode.trim())
                    + "&date_from=" + today + "&date_to=" + tomorrow + "&limit=1");
            JsonArray stops = JsonParser.parseString(stopsJson).getAsJsonArray();
            if (stops.size() == 0) {
                return "Stop " + stopCode + " was not found. Check the number on the stop sign.";
            }
            // Does this line stop here at all in the coming week?
            // (A week covers Shabbat and infrequent lines.)
            String ridesJson = HttpJsonClient.get(BASE_URL + "/gtfs_ride_stops/list"
                    + "?gtfs_stop__code=" + encode(stopCode.trim())
                    + "&gtfs_route__route_short_name=" + encode(lineNumber.trim())
                    + "&arrival_time_from=" + encode(now.toOffsetDateTime().toString())
                    + "&arrival_time_to=" + encode(now.plusDays(7).toOffsetDateTime().toString())
                    + "&limit=1");
            JsonArray rides = JsonParser.parseString(ridesJson).getAsJsonArray();
            if (rides.size() == 0) {
                return "Line " + lineNumber + " does not stop at stop " + stopCode + ".";
            }
            return null;
        } catch (ProviderException e) {
            return NETWORK_ERROR_PREFIX + e.getMessage();
        } catch (RuntimeException e) {
            return NETWORK_ERROR_PREFIX + e.getMessage();
        }
    }

    static long parseTime(String time) {
        if (time == null) {
            return -1;
        }
        try {
            return OffsetDateTime.parse(time.trim()).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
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

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }
}
