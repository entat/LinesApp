package com.lines.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** Full station map: visible-area filtering and clustering. */
public class StationMapLogicTest {

    private static StopSearch.Stop stop(String code, double lat, double lon) {
        return new StopSearch.Stop(code, "Stop " + code, "City", lat, lon);
    }

    private static final StationMapLogic.Bounds JERUSALEM =
            new StationMapLogic.Bounds(31.70, 31.85, 35.15, 35.28);

    @Test
    public void boundsRoundTripAroundJerusalem() {
        double zoom = 15.0;
        double centerX = StationMapLogic.tileXForLon(35.2137, zoom);
        double centerY = StationMapLogic.tileYForLat(31.7683, zoom);
        // 1080x1200 px viewport, 256 * density(3) px per tile unit.
        StationMapLogic.Bounds bounds =
                StationMapLogic.boundsForCenterTile(
                        centerX, centerY, zoom, 1080, 1200, 768);
        assertTrue(bounds.contains(31.7683, 35.2137));
        assertTrue(bounds.minLat < 31.7683 && bounds.maxLat > 31.7683);
        assertTrue(bounds.minLon < 35.2137 && bounds.maxLon > 35.2137);
        // Wider than tall in pixels, so wider in degrees too, and
        // roughly a couple of kilometres across at this zoom.
        assertTrue(bounds.maxLon - bounds.minLon
                > bounds.maxLat - bounds.minLat);
        assertTrue(bounds.maxLon - bounds.minLon < 0.05);
        // Conversions invert each other.
        assertEquals(35.2137,
                StationMapLogic.lonForTileX(centerX, zoom), 1e-9);
        assertEquals(31.7683,
                StationMapLogic.latForTileY(centerY, zoom), 1e-9);
        // And agree with the existing tile math at integer zoom.
        double[] xy = TileMap.tileXY(31.7683, 35.2137, 16);
        assertEquals(xy[0],
                StationMapLogic.tileXForLon(35.2137, 16), 1e-9);
        assertEquals(xy[1],
                StationMapLogic.tileYForLat(31.7683, 16), 1e-9);
    }

    @Test
    public void visibleStopsFiltersOutsideAndLocationless() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        stops.add(stop("1", 31.77, 35.21));
        stops.add(stop("2", 32.08, 34.78)); // Tel Aviv: outside
        stops.add(new StopSearch.Stop("3", "No location", "City"));
        stops.add(stop("4", 31.85, 35.28)); // exactly on the edge
        List<StopSearch.Stop> visible =
                StationMapLogic.visibleStops(stops, JERUSALEM);
        assertEquals(2, visible.size());
        assertEquals("1", visible.get(0).code);
        assertEquals("4", visible.get(1).code);
        assertTrue(StationMapLogic.visibleStops(null, JERUSALEM).isEmpty());
    }

    @Test
    public void fewStopsStaySingleMarkers() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            stops.add(stop(String.valueOf(i),
                    31.72 + i * 0.01, 35.17 + i * 0.01));
        }
        List<StationMapLogic.Marker> markers =
                StationMapLogic.markers(stops, JERUSALEM);
        assertEquals(10, markers.size());
        for (StationMapLogic.Marker marker : markers) {
            assertFalse(marker.isCluster());
            assertEquals(1, marker.count());
            assertEquals(marker.stop().lat, marker.lat, 0.0);
            assertEquals(marker.stop().lon, marker.lon, 0.0);
        }
    }

    @Test
    public void manyStopsClusterUnderTheCap() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        // 400 stops spread evenly over the whole area.
        for (int row = 0; row < 20; row++) {
            for (int col = 0; col < 20; col++) {
                stops.add(stop(row + "-" + col,
                        31.705 + row * 0.007, 35.155 + col * 0.006));
            }
        }
        List<StationMapLogic.Marker> markers =
                StationMapLogic.markers(stops, JERUSALEM);
        assertTrue(markers.size() <= StationMapLogic.MAX_MARKERS);
        int total = 0;
        boolean anyCluster = false;
        for (StationMapLogic.Marker marker : markers) {
            total += marker.count();
            anyCluster |= marker.isCluster();
            assertTrue(JERUSALEM.contains(marker.lat, marker.lon));
            if (marker.isCluster()) {
                assertNull(marker.stop());
            }
        }
        // Clustering hides nothing: every stop is in some marker.
        assertEquals(400, total);
        assertTrue(anyCluster);
    }

    @Test
    public void zoomingInBreaksClustersUp() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            stops.add(stop(String.valueOf(i),
                    31.72 + (i % 20) * 0.005, 35.17 + (i / 20) * 0.008));
        }
        List<StationMapLogic.Marker> wide =
                StationMapLogic.markers(stops, JERUSALEM);
        assertTrue(wide.stream().anyMatch(
                StationMapLogic.Marker::isCluster));
        // A small area around a few of the same stops: singles again.
        StationMapLogic.Bounds small = new StationMapLogic.Bounds(
                31.719, 31.732, 35.169, 35.179);
        List<StationMapLogic.Marker> zoomed =
                StationMapLogic.markers(stops, small);
        assertFalse(zoomed.isEmpty());
        assertTrue(zoomed.stream().noneMatch(
                StationMapLogic.Marker::isCluster));
    }

    @Test
    public void sameSpotStopsClusterAndNearestPicksClosest() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            stops.add(stop(String.valueOf(i), 31.77, 35.21));
        }
        stops.add(stop("near", 31.7701, 35.2101));
        List<StationMapLogic.Marker> markers =
                StationMapLogic.markers(stops, JERUSALEM);
        assertEquals(1, markers.size());
        assertTrue(markers.get(0).isCluster());
        assertEquals(101, markers.get(0).count());
        assertEquals("near", StationMapLogic.nearest(
                markers.get(0).stops, 31.7702, 35.2102).code);
        assertNull(StationMapLogic.nearest(new ArrayList<>(), 0, 0));
    }

    @Test
    public void tapCountsDespiteFingerWobble() {
        // Clean tap, and one whose finger slid a little and rested.
        assertTrue(StationMapLogic.isTap(100, 100, 100, 100,
                0, 120, 72, false));
        assertTrue(StationMapLogic.isTap(100, 100, 130, 140,
                0, 600, 72, false));
    }

    @Test
    public void dragPinchAndHoldAreNotTaps() {
        assertFalse(StationMapLogic.isTap(100, 100, 300, 100,
                0, 200, 72, false));
        assertFalse(StationMapLogic.isTap(100, 100, 100, 100,
                0, 200, 72, true));
        assertFalse(StationMapLogic.isTap(100, 100, 100, 100,
                0, 1500, 72, false));
    }

    @Test
    public void emptyAreaHasNoMarkers() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        stops.add(stop("1", 32.08, 34.78));
        assertTrue(StationMapLogic.markers(stops, JERUSALEM).isEmpty());
        assertTrue(StationMapLogic.markers(
                new ArrayList<>(), JERUSALEM).isEmpty());
    }

    @Test
    public void panningKeepsClusterCountsStable() {
        List<StopSearch.Stop> stops = new ArrayList<>();
        for (int row = 0; row < 20; row++) {
            for (int col = 0; col < 20; col++) {
                stops.add(stop(row + "-" + col,
                        31.705 + row * 0.007, 35.155 + col * 0.006));
            }
        }
        // Same area, panned by small amounts: every cluster that
        // appears in both views must keep its exact count, because
        // the grid is anchored to the world, not the viewport.
        java.util.Map<String, Integer> first = new java.util.HashMap<>();
        for (StationMapLogic.Marker m :
                StationMapLogic.markers(stops, JERUSALEM)) {
            if (m.isCluster()) {
                first.put(m.stops.get(0).code, m.count());
            }
        }
        assertFalse(first.isEmpty());
        for (double shift : new double[]{0.001, 0.003, 0.007}) {
            StationMapLogic.Bounds panned = new StationMapLogic.Bounds(
                    JERUSALEM.minLat + shift, JERUSALEM.maxLat + shift,
                    JERUSALEM.minLon + shift, JERUSALEM.maxLon + shift);
            for (StationMapLogic.Marker m :
                    StationMapLogic.markers(stops, panned)) {
                Integer before = first.get(m.stops.get(0).code);
                if (before != null && m.isCluster()) {
                    assertEquals(before.intValue(), m.count());
                }
            }
        }
    }
}
