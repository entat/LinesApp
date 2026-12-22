package com.lines.app;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/**
 * Live-first provider chain, shaped like the fast transit apps:
 * one request per stop (the live response already carries every line),
 * live results shown immediately, and the slow timetable fallback only
 * for lines with nothing live, fetched in parallel in the background
 * instead of blocking the board line by line.
 */
public class CompositeArrivalsProvider implements ArrivalsProvider {

    private final CurlbusProvider live = new CurlbusProvider();
    private final SecondLiveProvider live2 = new SecondLiveProvider();
    private final OpenBusProvider planned = new OpenBusProvider();
    // Timetable results barely change minute to minute, but the
    // source takes seconds per query. Cache them: a sign with
    // nothing live (next bus in 48 minutes, say) then repaints
    // instantly on refresh instead of waiting on the slow source
    // every time, and the cache refreshes quietly in the back.
    private static final long PLANNED_CACHE_MS = 15 * 60 * 1000L;
    private final java.util.concurrent.ConcurrentHashMap<String, ProviderResult>
            plannedCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, Long>
            plannedCacheAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> plannedRefreshing =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    private ProviderResult plannedCached(String stopCode, String line)
            throws ProviderException {
        String key = stopCode.trim() + "|" + line.trim();
        ProviderResult cached = plannedCache.get(key);
        Long at = plannedCacheAt.get(key);
        long now = System.currentTimeMillis();
        if (cached != null && at != null
                && now - at < PLANNED_CACHE_MS) {
            if (now - at > PLANNED_CACHE_MS / 3
                    && plannedRefreshing.add(key)) {
                new Thread(() -> {
                    try {
                        ProviderResult fresh =
                                planned.fetch(stopCode, line);
                        if (!fresh.arrivals.isEmpty()) {
                            plannedCache.put(key, fresh);
                            plannedCacheAt.put(key,
                                    System.currentTimeMillis());
                        }
                    } catch (Exception ignored) {
                    } finally {
                        plannedRefreshing.remove(key);
                    }
                }).start();
            }
            // Copy with only still-upcoming departures.
            ProviderResult copy = new ProviderResult();
            copy.stopName = cached.stopName;
            copy.stopNameEn = cached.stopNameEn;
            copy.source = cached.source;
            copy.scheduledOnly = cached.scheduledOnly;
            copy.arrivals = new ArrayList<>();
            for (Arrival arrival : cached.arrivals) {
                if (arrival.etaEpochMillis >= now - 60_000) {
                    copy.arrivals.add(arrival);
                }
            }
            if (!copy.arrivals.isEmpty()) {
                return copy;
            }
            // Every cached departure has left: an empty copy is
            // not an answer, it is a stale cache. Fall through
            // and ask the source again instead of showing an
            // empty sign for the rest of the cache window.
        }
        ProviderResult fresh = planned.fetch(stopCode, line);
        // Never cache an empty timetable answer: it can be a
        // truncated horizon or a gap in the source (verified
        // 2026-12-22: line 402 had no ride-stops at all in the
        // timetable source), and caching it hid departures for
        // fifteen minutes after the source recovered.
        if (!fresh.arrivals.isEmpty()) {
            plannedCache.put(key, fresh);
            plannedCacheAt.put(key, System.currentTimeMillis());
        }
        return fresh;
    }

    @Override
    public ProviderResult fetch(String stopCode, String lineNumber) throws ProviderException {
        List<ProviderResult> results = fetchAllLines(stopCode,
                java.util.Collections.singletonList(lineNumber), null);
        return results.isEmpty() ? new ProviderResult() : results.get(0);
    }

    /**
     * Fetches every line of a sign with a single live request.
     * {@code onLiveResults} (nullable) receives the per-line live results
     * as soon as they arrive, before any timetable fallback, so the UI
     * can show live times immediately. Returns the final per-line list.
     */
    public List<ProviderResult> fetchAllLines(String stopCode, List<String> lines,
            Consumer<List<ProviderResult>> onLiveResults) throws ProviderException {
        List<ProviderResult> results = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        ProviderException liveError = null;
        String liveStopName = null;
        String liveStopNameEn = null;
        try {
            String json = live.fetchStopJson(stopCode);
            for (String line : lines) {
                ProviderResult result = CurlbusProvider.parse(json, stopCode.trim(), line.trim());
                liveStopName = result.stopName;
                liveStopNameEn = result.stopNameEn;
                if (result.arrivals.isEmpty()) {
                    missing.add(line);
                } else {
                    results.add(result);
                }
            }
        } catch (ProviderException e) {
            if (e.invalidStop) {
                throw e;
            }
            liveError = e;
            missing.addAll(lines);
        }
        if (!missing.isEmpty()) {
            // Second live source for the lines the first one missed
            // or refused: real SIRI times beat the timetable, and
            // on 2026-12-22 the first source answered HTTP 403 to
            // everything while this one returned live arrivals.
            try {
                String json2 = live2.fetchStopJson(stopCode);
                List<String> stillMissing = new ArrayList<>();
                for (String line : missing) {
                    ProviderResult result2 =
                            SecondLiveProvider.parse(json2, line.trim());
                    if (liveStopName == null) {
                        liveStopName = result2.stopName;
                    }
                    if (result2.arrivals.isEmpty()) {
                        stillMissing.add(line);
                    } else {
                        results.add(result2);
                    }
                }
                missing = stillMissing;
                if (!missing.isEmpty() && liveError != null
                        && !results.isEmpty()) {
                    // Some lines are live now; the remaining ones
                    // still deserve the timetable below.
                } else if (missing.isEmpty()) {
                    liveError = null;
                }
            } catch (ProviderException e2) {
                if (e2.invalidStop && liveError == null) {
                    throw e2;
                }
                if (liveError == null) {
                    liveError = e2;
                }
            }
        }
        if (!results.isEmpty() && onLiveResults != null) {
            onLiveResults.accept(new ArrayList<>(results));
        }
        if (missing.isEmpty()) {
            return results;
        }
        // Timetable fallback for the missing lines only, in parallel:
        // this source takes many seconds per query, so serial queries
        // were the whole twenty-second wait.
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(4, missing.size()));
        try {
            List<Future<ProviderResult>> futures = new ArrayList<>();
            for (String line : missing) {
                futures.add(pool.submit(() -> plannedCached(stopCode, line)));
            }
            ProviderException plannedError = null;
            for (Future<ProviderResult> future : futures) {
                try {
                    ProviderResult plannedResult = future.get();
                    if (plannedResult.stopName == null) {
                        plannedResult.stopName = liveStopName;
                    }
                    if (plannedResult.stopNameEn == null) {
                        plannedResult.stopNameEn = liveStopNameEn;
                    }
                    results.add(plannedResult);
                } catch (Exception e) {
                    if (plannedError == null) {
                        plannedError = e.getCause() instanceof ProviderException
                                ? (ProviderException) e.getCause()
                                : new ProviderException(String.valueOf(e.getMessage()));
                    }
                }
            }
            boolean anyArrivals = false;
            for (ProviderResult r : results) {
                if (!r.arrivals.isEmpty()) {
                    anyArrivals = true;
                }
            }
            if (!anyArrivals && liveError != null) {
                throw liveError;
            }
            if (results.isEmpty() && plannedError != null) {
                throw plannedError;
            }
            if (plannedError != null && !results.isEmpty()) {
                results.get(0).incomplete = true;
                results.get(0).errorKind = plannedError.kind;
            }
            if (liveError != null && anyArrivals && !results.isEmpty()) {
                // Timetable is showing because live failed; say so
                // in the status line instead of presenting the
                // fallback as the whole picture.
                results.get(0).incomplete = true;
                if (results.get(0).errorKind == null) {
                    results.get(0).errorKind = liveError.kind;
                }
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Override
    public String validate(String stopCode, String lineNumber) {
        // Fast path first: a live arrival for this line proves both the
        // stop and the line in one quick request. The timetable proof
        // (two slow queries) is only needed at night or on Shabbat.
        try {
            ProviderResult result = live.fetch(stopCode, lineNumber);
            if (!result.arrivals.isEmpty()) {
                return null;
            }
        } catch (ProviderException e) {
            if (e.invalidStop) {
                return "Stop " + stopCode + " was not found. Check the number on the stop sign.";
            }
        }
        // The second live source knows lines the timetable
        // source is missing entirely; a line arriving there
        // stops here whatever the timetable says.
        try {
            if (!live2.fetch(stopCode, lineNumber).arrivals.isEmpty()) {
                return null;
            }
        } catch (ProviderException ignored) {
            // Fall through to the timetable proof.
        }
        String plannedResult = planned.validate(stopCode, lineNumber);
        if (plannedResult == null || !plannedResult.startsWith(NETWORK_ERROR_PREFIX)) {
            return plannedResult;
        }
        return NETWORK_ERROR_PREFIX + "Could not verify the line right now.";
    }
}
