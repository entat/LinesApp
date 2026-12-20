package com.lines.app;

import static org.junit.Assert.assertEquals;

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
}
