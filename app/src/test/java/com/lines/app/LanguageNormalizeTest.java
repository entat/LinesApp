package com.lines.app;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Stored language values must never break launch. */
public class LanguageNormalizeTest {

    @Test
    public void legacyHebrewCodeNormalizes() {
        assertEquals("he", MainActivity.normalizeLanguage("iw"));
        assertEquals("he", MainActivity.normalizeLanguage("he"));
    }

    @Test
    public void knownLanguagesPassThrough() {
        assertEquals("en", MainActivity.normalizeLanguage("en"));
        assertEquals("es", MainActivity.normalizeLanguage("es"));
    }

    @Test
    public void junkFallsBackToHebrew() {
        assertEquals("he", MainActivity.normalizeLanguage(null));
        assertEquals("he", MainActivity.normalizeLanguage(""));
        assertEquals("he", MainActivity.normalizeLanguage("xx"));
    }
}
