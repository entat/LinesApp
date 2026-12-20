package com.lines.app;

import static org.junit.Assert.assertEquals;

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
}
