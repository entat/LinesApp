package com.lines.app;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class SignOrderTest {

    @Test
    public void moveUpAndDown_swapsNeighbours() {
        List<String> signs = new ArrayList<>(
                Arrays.asList("a", "b", "c"));
        assertEquals(0, MainActivity.moveInList(signs, 1, -1));
        assertEquals(Arrays.asList("b", "a", "c"), signs);
        assertEquals(2, MainActivity.moveInList(signs, 1, 1));
        assertEquals(Arrays.asList("b", "c", "a"), signs);
    }

    @Test
    public void movePastEdge_doesNothing() {
        List<String> signs = new ArrayList<>(
                Arrays.asList("a", "b"));
        assertEquals(-1, MainActivity.moveInList(signs, 0, -1));
        assertEquals(-1, MainActivity.moveInList(signs, 1, 1));
        assertEquals(Arrays.asList("a", "b"), signs);
    }
}
