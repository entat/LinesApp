package com.lines.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure logic for the full station map: which stops are inside the
 * visible map area, and how they collapse into markers when there
 * are too many to draw one by one. No Android types, so it is unit
 * tested directly.
 */
final class StationMapLogic {

    /** Most markers ever drawn at once; beyond this, stops cluster. */
    static final int MAX_MARKERS = 80;

    private StationMapLogic() {
    }

    /** Visible map area in degrees. Edges are inclusive. */
    static final class Bounds {
        final double minLat;
        final double maxLat;
        final double minLon;
        final double maxLon;

        Bounds(double minLat, double maxLat, double minLon, double maxLon) {
            this.minLat = minLat;
            this.maxLat = maxLat;
            this.minLon = minLon;
            this.maxLon = maxLon;
        }

        boolean contains(double lat, double lon) {
            return lat >= minLat && lat <= maxLat
                    && lon >= minLon && lon <= maxLon;
        }
    }

    /**
     * One thing drawn on the map: either a single stop, or a cluster
     * of stops that are too close together at this zoom. A cluster
     * sits at the average position of its stops and shows the count;
     * tapping it zooms in until the stops separate.
     */
    static final class Marker {
        final double lat;
        final double lon;
        final List<StopSearch.Stop> stops;

        Marker(double lat, double lon, List<StopSearch.Stop> stops) {
            this.lat = lat;
            this.lon = lon;
            this.stops = Collections.unmodifiableList(
                    new ArrayList<>(stops));
        }

        boolean isCluster() {
            return stops.size() > 1;
        }

        int count() {
            return stops.size();
        }

        /** The stop itself, or null when this is a cluster. */
        StopSearch.Stop stop() {
            return stops.size() == 1 ? stops.get(0) : null;
        }
    }

    // --- Web Mercator conversions, matching TileMap.tileXY. ---

    /** Fractional tile X for a longitude at a (possibly fractional) zoom. */
    static double tileXForLon(double lon, double zoom) {
        return (lon + 180.0) / 360.0 * Math.pow(2, zoom);
    }

    /** Fractional tile Y for a latitude at a (possibly fractional) zoom. */
    static double tileYForLat(double lat, double zoom) {
        double latRad = Math.toRadians(lat);
        return (1.0 - Math.log(Math.tan(latRad)
                + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0
                * Math.pow(2, zoom);
    }

    static double lonForTileX(double tileX, double zoom) {
        return tileX / Math.pow(2, zoom) * 360.0 - 180.0;
    }

    static double latForTileY(double tileY, double zoom) {
        double n = Math.PI - 2.0 * Math.PI * tileY / Math.pow(2, zoom);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    /**
     * Bounds of a viewport centred on fractional tile coordinates.
     * {@code pxPerTile} is how many screen pixels one tile unit at
     * this zoom spans (TileMapView: 256 * density).
     */
    static Bounds boundsForCenterTile(double centerX, double centerY,
                                      double zoom, double widthPx,
                                      double heightPx, double pxPerTile) {
        double halfSpanX = widthPx / 2.0 / pxPerTile;
        double halfSpanY = heightPx / 2.0 / pxPerTile;
        return new Bounds(
                latForTileY(centerY + halfSpanY, zoom),
                latForTileY(centerY - halfSpanY, zoom),
                lonForTileX(centerX - halfSpanX, zoom),
                lonForTileX(centerX + halfSpanX, zoom));
    }

    /** Stops with a known location inside the bounds, in input order. */
    static List<StopSearch.Stop> visibleStops(
            List<StopSearch.Stop> stops, Bounds bounds) {
        List<StopSearch.Stop> visible = new ArrayList<>();
        if (stops == null || bounds == null) {
            return visible;
        }
        for (StopSearch.Stop stop : stops) {
            if (stop.hasLocation()
                    && bounds.contains(stop.lat, stop.lon)) {
                visible.add(stop);
            }
        }
        return visible;
    }

    static List<Marker> markers(List<StopSearch.Stop> stops,
                                Bounds bounds) {
        return markers(stops, bounds, MAX_MARKERS);
    }

    /**
     * Markers for the visible area, at most about {@code maxMarkers}
     * of them. Few enough stops: one marker each. Too many: stops
     * cluster on a fixed world grid. The grid is anchored to
     * absolute coordinates (never to the viewport) and its cell
     * size is a power of two chosen from the visible span, so
     * panning does not move cell borders: the same stops stay in
     * the same cluster with the same count while dragging. Cells
     * are counted whole, including stops just outside the edge, so
     * a cluster number does not change as it slides on or off
     * screen. Zooming in shrinks the span, the cell size halves at
     * fixed thresholds, and clusters break up on their own.
     */
    static List<Marker> markers(List<StopSearch.Stop> stops,
                                Bounds bounds, int maxMarkers) {
        List<StopSearch.Stop> visible = visibleStops(stops, bounds);
        List<Marker> markers = new ArrayList<>();
        if (visible.size() <= maxMarkers) {
            for (StopSearch.Stop stop : visible) {
                markers.add(new Marker(stop.lat, stop.lon,
                        Collections.singletonList(stop)));
            }
            return markers;
        }
        int cellsPerSide = Math.max(1,
                (int) Math.floor(Math.sqrt(maxMarkers)));
        double span = Math.max(bounds.maxLat - bounds.minLat,
                bounds.maxLon - bounds.minLon);
        // Power-of-two cell size: stable across small zoom changes,
        // and identical for every pan at the same zoom.
        double cell = Math.pow(2, Math.ceil(
                Math.log(span / cellsPerSide) / Math.log(2)));
        if (!(cell > 0) || Double.isInfinite(cell)) {
            cell = span / cellsPerSide;
        }
        // Pad by one cell so every cell touching the viewport is
        // counted whole, not clipped at the screen edge.
        Bounds padded = new Bounds(bounds.minLat - cell,
                bounds.maxLat + cell, bounds.minLon - cell,
                bounds.maxLon + cell);
        Map<Long, List<StopSearch.Stop>> cells = new LinkedHashMap<>();
        for (StopSearch.Stop stop : visibleStops(stops, padded)) {
            long row = (long) Math.floor(stop.lat / cell);
            long col = (long) Math.floor(stop.lon / cell);
            long key = (row << 32) ^ (col & 0xffffffffL);
            cells.computeIfAbsent(key,
                    k -> new ArrayList<>()).add(stop);
        }
        List<Long> keys = new ArrayList<>(cells.keySet());
        Collections.sort(keys);
        for (long key : keys) {
            List<StopSearch.Stop> cellStops = cells.get(key);
            double lat = 0;
            double lon = 0;
            for (StopSearch.Stop stop : cellStops) {
                lat += stop.lat;
                lon += stop.lon;
            }
            lat /= cellStops.size();
            lon /= cellStops.size();
            // Only cells touching the viewport are drawn; their
            // count and centre come from the whole cell, so both
            // stay put while panning.
            long row = key >> 32;
            long col = (int) key;
            boolean touches = (row + 1) * cell >= bounds.minLat
                    && row * cell <= bounds.maxLat
                    && (col + 1) * cell >= bounds.minLon
                    && col * cell <= bounds.maxLon;
            if (!touches) {
                continue;
            }
            if (cellStops.size() == 1) {
                StopSearch.Stop stop = cellStops.get(0);
                markers.add(new Marker(stop.lat, stop.lon, cellStops));
            } else {
                markers.add(new Marker(lat, lon, cellStops));
            }
        }
        return markers;
    }

    /**
     * Whether a touch counts as a tap on the map rather than a drag
     * or a pinch: one finger, lifted near where it landed, without
     * resting so long that it was really a press-and-hold. The
     * allowances are finger-sized on purpose; a stricter test is
     * what made station taps feel dead.
     */
    static boolean isTap(double downX, double downY, double upX,
                         double upY, long downTimeMillis,
                         long upTimeMillis, double maxMovePx,
                         boolean multiTouch) {
        if (multiTouch) {
            return false;
        }
        if (upTimeMillis - downTimeMillis > 700) {
            return false;
        }
        return Math.hypot(upX - downX, upY - downY) <= maxMovePx;
    }

    /**
     * Closest stop to a point, or null for an empty list. Used when a
     * cluster is tapped at maximum zoom and cannot break up further
     * (stops at nearly the same spot, e.g. opposite sides of a road).
     */
    static StopSearch.Stop nearest(List<StopSearch.Stop> stops,
                                   double lat, double lon) {
        StopSearch.Stop best = null;
        double bestDistance = Double.MAX_VALUE;
        double lonScale = Math.cos(Math.toRadians(lat));
        for (StopSearch.Stop stop : stops) {
            double dx = (stop.lon - lon) * lonScale;
            double dy = stop.lat - lat;
            double distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = stop;
            }
        }
        return best;
    }
}
