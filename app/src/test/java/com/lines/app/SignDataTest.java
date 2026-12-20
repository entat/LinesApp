package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class SignDataTest {

    @Test
    public void normalizeLineNumber_keepsHebrewSuffixAttached() {
        assertEquals("39א", SignData.normalizeLineNumber("39א"));
        assertEquals("39א", SignData.normalizeLineNumber("39 א"));
        assertEquals("39א", SignData.normalizeLineNumber(" 39א "));
        assertEquals("80", SignData.normalizeLineNumber(" 80 "));
        assertEquals("", SignData.normalizeLineNumber(null));
    }

    @Test
    public void parseLinesInput_multipleLines() {
        assertEquals(Arrays.asList("39", "39א", "80"),
                SignData.parseLinesInput("39, 39א, 80"));
        assertEquals(Arrays.asList("39", "80"),
                SignData.parseLinesInput("39;80,39"));
        assertEquals(Collections.singletonList("39א"),
                SignData.parseLinesInput(" 39 א "));
        assertEquals(Collections.emptyList(), SignData.parseLinesInput(""));
    }

    @Test
    public void lines_migratesOldSingleLineSign() {
        SignData sign = new SignData();
        sign.lineNumber = "80";
        sign.lineNumbers = null;
        assertEquals(Collections.singletonList("80"), sign.lines());
    }

    private static Arrival arrival(String line, String destination, long eta) {
        return new Arrival(line, destination, "אגד", eta, true);
    }

    @Test
    public void direction_singleDestination_needsNoChoice() {
        SignData sign = new SignData("39", "9895");
        java.util.List<Arrival> arrivals = Arrays.asList(
                arrival("39", "מרכז תחבורתי הארזים", 1),
                arrival("39", "מרכז תחבורתי הארזים/הורדה", 2));
        java.util.List<String> destinations =
                SignData.destinationsOf(arrivals, "39");
        assertEquals(1, destinations.size());
        assertFalse(sign.needsDirectionChoice("39", destinations));
    }

    @Test
    public void direction_twoDestinations_asksOnceAndFilters() {
        SignData sign = new SignData(Arrays.asList("39", "80"), "9895");
        java.util.List<Arrival> arrivals = Arrays.asList(
                arrival("39", "מרכזית", 1),
                arrival("39", "הר הצופים", 2),
                arrival("39", "מרכזית", 3),
                arrival("80", "אמפיתאטרון", 4));
        java.util.List<String> destinations =
                SignData.destinationsOf(arrivals, "39");
        assertEquals(Arrays.asList("מרכזית", "הר הצופים"), destinations);
        assertTrue(sign.needsDirectionChoice("39", destinations));
        // The other line on the sign has one direction: no question.
        assertFalse(sign.needsDirectionChoice("80",
                SignData.destinationsOf(arrivals, "80")));

        sign.chooseDirection("39", "הר הצופים");
        assertFalse(sign.needsDirectionChoice("39", destinations));
        java.util.List<Arrival> kept = sign.filterByDirection(arrivals);
        assertEquals(2, kept.size());
        assertEquals("הר הצופים", kept.get(0).destination);
        assertEquals("80", kept.get(1).lineNumber);
    }

    @Test
    public void direction_allDirectionsAnswer_isNotAskedAgain() {
        SignData sign = new SignData("39", "9895");
        java.util.List<String> destinations =
                Arrays.asList("מרכזית", "הר הצופים");
        sign.chooseDirection("39", null);
        assertFalse(sign.needsDirectionChoice("39", destinations));
        java.util.List<Arrival> arrivals = Arrays.asList(
                arrival("39", "מרכזית", 1), arrival("39", "הר הצופים", 2));
        assertEquals(2, sign.filterByDirection(arrivals).size());
    }

    @Test
    public void direction_timetableName_matchesLiveName() {
        SignData sign = new SignData("39", "9895");
        sign.chooseDirection("39", "מרכזית ירושלים");
        java.util.List<Arrival> arrivals = Arrays.asList(
                arrival("39", "מרכזית", 1),
                arrival("39", "הר הצופים", 2),
                arrival("39", null, 3));
        // Short live name matches the chosen terminal; unknown
        // destinations are kept rather than silently dropped.
        assertEquals(2, sign.filterByDirection(arrivals).size());
    }

    @Test
    public void applyResult_inconclusiveEmpty_keepsFutureArrivals() {
        SignData sign = new SignData("39", "9895");
        Arrival cached = new Arrival("39", "מרכזית", "אגד",
                System.currentTimeMillis() + 600_000, true);
        cached.fetchedAtEpochMillis = System.currentTimeMillis();
        sign.arrivals = new java.util.ArrayList<>(Arrays.asList(cached));
        ProviderResult empty = new ProviderResult();
        empty.scheduledOnly = true;
        sign.applyResult(empty);
        // Not "no departures": previous arrivals stay, marked error.
        assertEquals(1, sign.arrivals.size());
        assertEquals(SignData.State.ERROR, sign.state);
        assertEquals(ProviderException.Kind.SOURCE, sign.errorKind);
    }

    @Test
    public void applyResult_conclusiveEmpty_isEmpty() {
        SignData sign = new SignData("39", "9895");
        sign.applyResult(new ProviderResult());
        assertEquals(SignData.State.EMPTY, sign.state);
    }

    @Test
    public void providerException_classifiesNetworkAndSource() {
        assertEquals(ProviderException.Kind.NETWORK,
                new ProviderException("Network error: timeout",
                        new java.io.IOException("timeout")).kind);
        assertEquals(ProviderException.Kind.SOURCE,
                new ProviderException("HTTP 503 from x").kind);
    }
}
