package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TileMapTest {

    @Test
    public void jerusalemTileAtZoom16() {
        double[] xy = TileMap.tileXY(31.7683, 35.2137, 16);
        assertEquals(39178.458, xy[0], 0.01);
        assertEquals(26663.408, xy[1], 0.01);
    }

    @Test
    public void equatorAndMeridianAreCenter() {
        double[] xy = TileMap.tileXY(0, 0, 16);
        assertEquals(32768.0, xy[0], 0.001);
        assertEquals(32768.0, xy[1], 0.001);
    }

    @Test
    public void eastIsRightAndNorthIsUp() {
        double[] a = TileMap.tileXY(31.77, 35.21, 16);
        double[] b = TileMap.tileXY(31.78, 35.22, 16);
        assertTrue(b[0] > a[0]);
        assertTrue(b[1] < a[1]);
    }
}
