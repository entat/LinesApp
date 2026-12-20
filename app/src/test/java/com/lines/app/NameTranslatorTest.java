package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class NameTranslatorTest {

    @Test
    public void translatesOperatorsAndCommonWords() {
        assertEquals("Egged", NameTranslator.toEnglish("אגד"));
        assertEquals("Kavim", NameTranslator.toEnglish("קווים"));
        assertEquals("Junction Givat Mordechai/Beyth",
                NameTranslator.toEnglish("צומת גבעת מרדכי/בייט"));
        assertEquals("Transport Center HaArazim",
                NameTranslator.toEnglish("מרכז תחבורתי הארזים"));
    }

    @Test
    public void transliteratesUnknownNamesReadably() {
        String english = NameTranslator.toEnglish("שמואל הנביא");
        assertFalse(NameTranslator.hasHebrew(english));
        assertTrue(english.contains("Shmoal") || english.contains("Shmual")
                || english.startsWith("Sh"));
    }

    @Test
    public void latinAndDigitsPassThrough() {
        assertEquals("Egged 39", NameTranslator.toEnglish("Egged 39"));
        assertEquals(null, NameTranslator.toEnglish(null));
    }

    @Test
    public void spanishTranslatesCommonWordsKeepsProperNames() {
        assertEquals("Centro de transporte HaArazim",
                NameTranslator.toSpanish("מרכז תחבורתי הארזים"));
        assertEquals("Cruce Givat Mordechai/Beyth",
                NameTranslator.toSpanish("צומת גבעת מרדכי/בייט"));
        // Official English name as the base, common words in Spanish.
        assertEquals("Giv'at Mordehai Cruce/Beyth",
                NameTranslator.forLanguage("צומת גבעת מרדכי/בייט",
                        "Giv'at Mordehai Junction/Beyth", "es"));
        assertEquals("Egged", NameTranslator.toSpanish("אגד"));
        assertEquals("Jerusalén", NameTranslator.toSpanish("ירושלים"));
        assertFalse(NameTranslator.hasHebrew(
                NameTranslator.toSpanish("תחנה מרכזית ירושלים")));
    }

    @Test
    public void curlbusParsesOfficialEnglishNames() throws Exception {
        String json = "{\"errors\": null, \"visits\": {\"9895\": ["
                + "{\"line_name\": \"39\", \"eta\": \"2026-12-20 22:43:00+02:00\","
                + " \"static_info\": {\"route\": {"
                + "\"destination\": {\"name\": {\"HE\": \"מרכז תחבורתי הארזים\","
                + " \"EN\": \"Transport Center HaArazim\"}},"
                + "\"agency\": {\"name\": {\"HE\": \"אגד\", \"EN\": \"Egged\"}}}}}]}"
                + ", \"stop_info\": {\"name\": {\"HE\": \"צומת גבעת מרדכי/בייט\","
                + " \"EN\": \"Giv'at Mordehai Junction/Beyth\"}}}";
        ProviderResult result = CurlbusProvider.parse(json, "9895", "39");
        assertEquals("צומת גבעת מרדכי/בייט", result.stopName);
        assertEquals("Giv'at Mordehai Junction/Beyth", result.stopNameEn);
        assertEquals("מרכז תחבורתי הארזים", result.arrivals.get(0).destination);
        assertEquals("Transport Center HaArazim",
                result.arrivals.get(0).destinationEn);
        assertEquals("Egged", result.arrivals.get(0).operatorEn);
    }

    @Test
    public void englishSubTextUsesOfficialNamesAndKeepsOriginal() {
        Arrival arrival = new Arrival("39", "מרכז תחבורתי הארזים", "אגד",
                System.currentTimeMillis() + 600_000, true);
        arrival.destinationEn = "Transport Center HaArazim";
        arrival.operatorEn = "Egged";
        String english = SignAdapter.arrivalSubText(arrival, true, false);
        assertTrue(english.contains("Transport Center HaArazim"));
        assertTrue(english.contains("Egged"));
        assertFalse(NameTranslator.hasHebrew(english));
        // Original values untouched, so direction filtering still matches.
        assertEquals("מרכז תחבורתי הארזים", arrival.destination);
        String hebrew = SignAdapter.arrivalSubText(arrival, true, true);
        assertTrue(hebrew.contains("מרכז תחבורתי הארזים"));
        assertTrue(hebrew.contains("אגד"));
    }

    @Test
    public void englishSubTextFallsBackToTranslationWithoutOfficialNames() {
        Arrival arrival = new Arrival("39", "מרכז תחבורתי הארזים", "אגד",
                System.currentTimeMillis() + 600_000, false);
        String english = SignAdapter.arrivalSubText(arrival, false, false);
        assertEquals("Transport Center HaArazim · Egged · timetable", english);
    }
}
