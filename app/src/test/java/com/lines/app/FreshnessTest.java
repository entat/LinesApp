package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;

import org.junit.Test;

/** Reliability limits for cached arrivals. */
public class FreshnessTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60 * MINUTE;

    private static Arrival arrival(String line, boolean live,
                                   long fetchedAgoMs, long etaInMs) {
        Arrival arrival = new Arrival(line, "מרכזית", "אגד",
                NOW + etaInMs, live);
        arrival.fetchedAtEpochMillis = NOW - fetchedAgoMs;
        return arrival;
    }

    private static SignData signWith(Arrival... arrivals) {
        SignData sign = new SignData("39", "9895");
        sign.arrivals = new ArrayList<>(Arrays.asList(arrivals));
        sign.lastUpdatedEpochMillis = NOW;
        return sign;
    }

    @Test
    public void live_freshShown_staleHidden() {
        assertTrue(Freshness.isDisplayable(signWith(),
                arrival("39", true, 2 * MINUTE, 10 * MINUTE), NOW));
        // The user's case: fifteen minutes old is not a time to plan on.
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", true, 15 * MINUTE, 10 * MINUTE), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", true, 4 * MINUTE, 10 * MINUTE), NOW));
    }

    @Test
    public void timetable_keptLonger_butNotForever() {
        assertTrue(Freshness.isDisplayable(signWith(),
                arrival("39", false, 6 * HOUR, 30 * MINUTE), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", false, 13 * HOUR, 30 * MINUTE), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", false, 24 * HOUR, 30 * MINUTE), NOW));
    }

    @Test
    public void pastArrival_hiddenAfterShortGrace() {
        assertTrue(Freshness.isDisplayable(signWith(),
                arrival("39", true, 0, -30_000L), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", true, 0, -5 * MINUTE), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", false, 0, -5 * MINUTE), NOW));
    }

    @Test
    public void unknownOrFutureStamp_notTrusted() {
        Arrival unstamped = arrival("39", true, 0, 10 * MINUTE);
        unstamped.fetchedAtEpochMillis = 0;
        SignData sign = signWith(unstamped);
        sign.lastUpdatedEpochMillis = 0;
        assertFalse(Freshness.isDisplayable(sign, unstamped, NOW));

        // Device clock moved backwards: a stamp from the future means
        // ages and countdowns cannot be trusted.
        Arrival future = arrival("39", true, -30 * MINUTE, 10 * MINUTE);
        assertFalse(Freshness.isDisplayable(signWith(future), future, NOW));
        assertTrue(Freshness.isClockUnreliable(NOW + 30 * MINUTE, NOW));
        // Small skew is clamped, not punished.
        Arrival skew = arrival("39", true, -MINUTE, 10 * MINUTE);
        assertTrue(Freshness.isDisplayable(signWith(skew), skew, NOW));
    }

    @Test
    public void oldCacheWithoutPerArrivalStamp_usesSignStamp() {
        Arrival cached = arrival("39", true, 0, 10 * MINUTE);
        cached.fetchedAtEpochMillis = 0;
        SignData sign = signWith(cached);
        sign.lastUpdatedEpochMillis = NOW - 15 * MINUTE;
        assertFalse(Freshness.isDisplayable(sign, cached, NOW));
        sign.lastUpdatedEpochMillis = NOW - MINUTE;
        assertTrue(Freshness.isDisplayable(sign, cached, NOW));
    }

    @Test
    public void partialFailure_linesAgeIndependently() {
        SignData sign = signWith(
                arrival("39", true, 15 * MINUTE, 10 * MINUTE),
                arrival("80", true, 0, 12 * MINUTE));
        // The sign stamp is fresh thanks to line 80; line 39 must not
        // borrow it.
        sign.lastUpdatedEpochMillis = NOW;
        java.util.List<Arrival> visible =
                Freshness.visibleArrivals(sign, NOW);
        assertEquals(1, visible.size());
        assertEquals("80", visible.get(0).lineNumber);
    }

    @Test
    public void ageingWhileWatching_expiresWithoutNewData() {
        SignData sign = signWith(arrival("39", true, 0, 20 * MINUTE));
        assertEquals(1, Freshness.visibleArrivals(sign, NOW).size());
        assertEquals(1,
                Freshness.visibleArrivals(sign, NOW + 2 * MINUTE).size());
        assertEquals(0,
                Freshness.visibleArrivals(sign, NOW + 4 * MINUTE).size());
        assertTrue(Freshness.hasOnlyStaleArrivals(sign, NOW + 4 * MINUTE));
    }

    @Test
    public void midnightCrossing_epochTimesUnaffected() {
        // Fetched 23:58, shown 00:01 for a 00:14 departure.
        long fetched = NOW;
        Arrival night = new Arrival("39", "מרכזית", "אגד",
                fetched + 16 * MINUTE, true);
        night.fetchedAtEpochMillis = fetched;
        SignData sign = signWith(night);
        assertTrue(Freshness.isDisplayable(sign, night,
                fetched + 3 * MINUTE - 1));
        assertFalse(Freshness.isDisplayable(sign, night,
                fetched + 15 * MINUTE));
    }

    @Test
    public void absurdHorizon_hidden() {
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", true, 0, 10 * HOUR), NOW));
        assertFalse(Freshness.isDisplayable(signWith(),
                arrival("39", false, 0, 72 * HOUR), NOW));
    }

    @Test
    public void oldestVisibleAge_reportsOldestShown() {
        SignData sign = signWith(
                arrival("39", false, 2 * HOUR, 30 * MINUTE),
                arrival("80", true, MINUTE, 10 * MINUTE));
        assertEquals(2 * HOUR, Freshness.oldestVisibleAgeMs(sign, NOW));
    }

    @Test
    public void applyResult_incompleteEmpty_hidesStaleLive() {
        SignData sign = signWith(
                arrival("39", true, 15 * MINUTE, 10 * MINUTE));
        ProviderResult failed = new ProviderResult();
        failed.incomplete = true;
        failed.errorKind = ProviderException.Kind.NETWORK;
        failed.arrivals = new ArrayList<>();
        sign.applyResult(failed, NOW);
        assertEquals(0, sign.arrivals.size());
        assertEquals(SignData.State.ERROR, sign.state);
        assertEquals(ProviderException.Kind.NETWORK, sign.errorKind);
    }

    @Test
    public void applyResult_partialFailure_keepsFreshAndWarns() {
        SignData sign = new SignData("39", "9895");
        ProviderResult partial = new ProviderResult();
        partial.incomplete = true;
        partial.errorKind = ProviderException.Kind.SOURCE;
        partial.fetchedAtEpochMillis = NOW;
        partial.arrivals = new ArrayList<>(Arrays.asList(
                arrival("80", true, 0, 12 * MINUTE),
                arrival("39", true, 15 * MINUTE, 10 * MINUTE)));
        sign.applyResult(partial, NOW);
        assertEquals(1, sign.arrivals.size());
        assertEquals("80", sign.arrivals.get(0).lineNumber);
        assertEquals(SignData.State.ERROR, sign.state);
    }

    @Test
    public void statusText_errorShowsAgeAndStaleNote() {
        SignData sign = signWith(
                arrival("39", false, 2 * HOUR, 30 * MINUTE));
        sign.state = SignData.State.ERROR;
        sign.errorKind = ProviderException.Kind.SOURCE;
        String status = SignAdapter.statusText(sign, NOW, "he");
        assertTrue(status.contains("מקור הנתונים לא זמין"));
        assertTrue(status.contains("שעתיים"));

        SignData stale = signWith(
                arrival("39", true, 15 * MINUTE, 10 * MINUTE));
        stale.state = SignData.State.ERROR;
        stale.errorKind = ProviderException.Kind.NETWORK;
        stale.lastUpdatedEpochMillis = NOW - 15 * MINUTE;
        String staleStatus = SignAdapter.statusText(stale, NOW, "he");
        assertTrue(staleStatus.contains("ישן מדי ולא מוצג"));
        assertTrue(staleStatus.contains("15 דקות"));
    }
}
