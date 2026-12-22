package com.lines.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Interactive embedded map: OpenStreetMap tiles drawn in code, no
 * key and no WebView. Drag to move, pinch or double-tap to zoom.
 * Two modes: one pinned stop (tap the pin to choose it), or the
 * full station map, where the caller feeds in the markers for the
 * visible area (see {@link StationMapLogic}) and is told whenever
 * the visible area changes. The view clips to its own bounds, so
 * the map stays inside the card that holds it.
 */
final class TileMapView extends View {

    interface PinListener {
        void onPinTap();
    }

    interface MapListener {
        /**
         * The visible area changed. {@code userGesture} is false for
         * the first layout and for programmatic recentring, true
         * when the user dragged, pinched or tapped a zoom control.
         */
        void onViewportChanged(StationMapLogic.Bounds bounds,
                               double zoom, boolean userGesture);

        void onMarkerTap(StationMapLogic.Marker marker,
                         double tapLat, double tapLon);
    }

    private static final double MIN_ZOOM = 13.0;
    /** The full station map may pull back further, to see a city. */
    private static final double MIN_STATION_ZOOM = 11.0;
    static final double MAX_ZOOM = 19.0;
    private static final int TILE_PX = 256;

    private final double stopLat;
    private final double stopLon;
    private final PinListener pinListener;
    private final MapListener mapListener;
    private final double minZoom;
    private final int clusterFill;
    private final int clusterText;
    private List<StationMapLogic.Marker> markers = new ArrayList<>();
    private String selectedStopCode;
    private Double myLat;
    private Double myLon;
    private float myAccuracyMeters;
    private long lastViewportNotifyMillis;
    private final float density;
    private final ExecutorService tileExecutor =
            Executors.newFixedThreadPool(4);
    private final Map<String, Bitmap> tiles = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    // Centre of the view in fractional tile coordinates at zoom.
    private double centerX;
    private double centerY;
    private double zoom = 16.0;
    private float lastTouchX;
    private float lastTouchY;
    private boolean moved;
    // Own tap tracking. GestureDetector alone never delivered the
    // tap: SimpleOnGestureListener.onDown returns false by default,
    // and the system then ignores the rest of the gesture, so
    // onSingleTapUp was never called and tapping a station or the
    // pin did nothing. Taps are therefore recognised here, on the
    // raw touch stream, with a generous finger-sized allowance.
    private float downX;
    private float downY;
    private long downTimeMillis;
    private boolean multiTouch;
    private boolean dragging;

    /** One pinned stop; tapping the pin chooses it. */
    TileMapView(Context context, double lat, double lon,
                PinListener pinListener) {
        this(context, lat, lon, 16.0, pinListener, null);
    }

    /** Full station map; markers are fed in with setMarkers. */
    TileMapView(Context context, double lat, double lon, double zoom,
                MapListener mapListener) {
        this(context, lat, lon, zoom, null, mapListener);
    }

    private TileMapView(Context context, double lat, double lon,
                        double zoom, PinListener pinListener,
                        MapListener mapListener) {
        super(context);
        this.stopLat = lat;
        this.stopLon = lon;
        this.pinListener = pinListener;
        this.mapListener = mapListener;
        this.minZoom = mapListener != null ? MIN_STATION_ZOOM : MIN_ZOOM;
        this.zoom = Math.max(minZoom, Math.min(MAX_ZOOM, zoom));
        // Cluster circles in sign colours, readable in every theme:
        // the second sign colour with its square text colour on top.
        this.clusterFill = SignDialog.color(context,
                R.attr.signCardSecond);
        this.clusterText = SignDialog.color(context,
                R.attr.signCardTextSquare);
        this.density = context.getResources()
                .getDisplayMetrics().density;
        centerX = StationMapLogic.tileXForLon(lon, this.zoom);
        centerY = StationMapLogic.tileYForLat(lat, this.zoom);
        setClickable(true);
        setFocusable(true);

        scaleDetector = new ScaleGestureDetector(context,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(ScaleGestureDetector detector) {
                        double factor = detector.getScaleFactor();
                        if (factor <= 0) {
                            return false;
                        }
                        zoomBy(Math.log(factor) / Math.log(2),
                                detector.getFocusX(), detector.getFocusY(),
                                true, false);
                        return true;
                    }

                    @Override
                    public void onScaleEnd(ScaleGestureDetector detector) {
                        notifyViewport(true, true);
                    }
                });
        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        // Must return true, or the detector ignores
                        // the rest of the gesture (this was the bug
                        // that made station taps do nothing).
                        return true;
                    }

                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        zoomBy(1.0, e.getX(), e.getY(), true, true);
                        return true;
                    }
                    // Single taps are handled in onTouchEvent itself,
                    // so a tap still counts when the finger wobbles
                    // a little or rests a moment before lifting.
                });
    }

    /** Markers to draw (station map mode), and which stop is chosen. */
    void setMarkers(List<StationMapLogic.Marker> markers,
                    String selectedStopCode) {
        this.markers = markers == null
                ? new ArrayList<>() : new ArrayList<>(markers);
        this.selectedStopCode = selectedStopCode;
        invalidate();
    }

    /** The "you are here" dot; null clears it. */
    void setMyLocation(Double lat, Double lon, float accuracyMeters) {
        myLat = lat;
        myLon = lon;
        myAccuracyMeters = accuracyMeters;
        invalidate();
    }

    void setSelectedStopCode(String selectedStopCode) {
        this.selectedStopCode = selectedStopCode;
        invalidate();
    }

    double getZoomLevel() {
        return zoom;
    }

    /** Centre on a place at a new zoom (cluster tap, first fix). */
    void zoomTo(double lat, double lon, double newZoom,
                boolean userGesture) {
        zoom = Math.max(minZoom, Math.min(MAX_ZOOM, newZoom));
        centerX = StationMapLogic.tileXForLon(lon, zoom);
        centerY = StationMapLogic.tileYForLat(lat, zoom);
        invalidate();
        notifyViewport(userGesture, true);
    }

    /** Zoom buttons: one level around the centre of the view. */
    void zoomByStep(double delta) {
        zoomBy(delta, getWidth() / 2f, getHeight() / 2f, true, true);
    }

    /** Visible area right now; null before the view is laid out. */
    StationMapLogic.Bounds currentBounds() {
        if (getWidth() == 0 || getHeight() == 0) {
            return null;
        }
        return StationMapLogic.boundsForCenterTile(centerX, centerY,
                zoom, getWidth(), getHeight(), TILE_PX * density);
    }

    private void notifyViewport(boolean userGesture, boolean force) {
        if (mapListener == null) {
            return;
        }
        long now = System.currentTimeMillis();
        // While dragging or pinching, refresh the markers a few
        // times a second rather than on every touch event; the
        // final position always goes through (force).
        if (!force && now - lastViewportNotifyMillis < 150) {
            return;
        }
        StationMapLogic.Bounds bounds = currentBounds();
        if (bounds == null) {
            return;
        }
        lastViewportNotifyMillis = now;
        mapListener.onViewportChanged(bounds, zoom, userGesture);
    }

    @Override
    protected void onSizeChanged(int width, int height,
                                 int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        notifyViewport(false, true);
    }

    /** A tap on the map: choose the station or pin under it. */
    private void handleTap(float x, float y) {
        if (mapListener != null) {
            StationMapLogic.Marker marker = markerAt(x, y);
            if (marker == null) {
                return;
            }
            double tileX = centerX + (x - getWidth() / 2.0)
                    / (TILE_PX * density);
            double tileY = centerY + (y - getHeight() / 2.0)
                    / (TILE_PX * density);
            mapListener.onMarkerTap(marker,
                    StationMapLogic.latForTileY(tileY, zoom),
                    StationMapLogic.lonForTileX(tileX, zoom));
        } else if (pinListener != null && nearPin(x, y)) {
            pinListener.onPinTap();
        }
    }

    /** Nearest marker within a finger's reach of the tap, if any. */
    private StationMapLogic.Marker markerAt(float x, float y) {
        StationMapLogic.Marker best = null;
        double bestDistance = 44 * density;
        for (StationMapLogic.Marker marker : markers) {
            float[] pos = screenPos(marker.lat, marker.lon);
            // A single stop's pin head sits above its tip; accept
            // taps on the head as well as the tip.
            double distance = marker.isCluster()
                    ? Math.hypot(x - pos[0], y - pos[1])
                    : Math.min(Math.hypot(x - pos[0], y - pos[1]),
                            Math.hypot(x - pos[0],
                                    y - (pos[1] - 19 * density)));
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = marker;
            }
        }
        return best;
    }

    /** Screen position of a place, for drawing and tap tests. */
    private float[] screenPos(double lat, double lon) {
        double tileX = StationMapLogic.tileXForLon(lon, zoom);
        double tileY = StationMapLogic.tileYForLat(lat, zoom);
        float x = (float) (getWidth() / 2.0
                + (tileX - centerX) * TILE_PX * density);
        float y = (float) (getHeight() / 2.0
                + (tileY - centerY) * TILE_PX * density);
        return new float[]{x, y};
    }

    /** Screen position of the pin tip, for drawing and tap tests. */
    private float[] pinScreen() {
        return screenPos(stopLat, stopLon);
    }

    private double tileScale() {
        return Math.pow(2, zoom - Math.floor(zoom));
    }

    private boolean nearPin(float x, float y) {
        float[] pin = pinScreen();
        float density = getResources().getDisplayMetrics().density;
        float r = 44f * density;
        // Pin head sits above the tip; accept taps on either, and
        // anywhere along the pin between them.
        float headY = pin[1] - 28.5f * density;
        return Math.hypot(x - pin[0], y - headY) <= r
                || Math.hypot(x - pin[0], y - pin[1]) <= r;
    }

    private void zoomBy(double delta, float focusX, float focusY,
                        boolean userGesture, boolean forceNotify) {
        double newZoom = Math.max(minZoom,
                Math.min(MAX_ZOOM, zoom + delta));
        if (newZoom == zoom) {
            return;
        }
        // Keep the ground point under the focus fixed on screen.
        double worldBefore = TILE_PX * density * Math.pow(2, zoom);
        double fracX = centerX / Math.pow(2, zoom)
                + (focusX - getWidth() / 2.0) / worldBefore;
        double fracY = centerY / Math.pow(2, zoom)
                + (focusY - getHeight() / 2.0) / worldBefore;
        zoom = newZoom;
        double worldAfter = TILE_PX * density * Math.pow(2, zoom);
        centerX = fracX * Math.pow(2, zoom)
                - (focusX - getWidth() / 2.0) * Math.pow(2, zoom)
                / worldAfter;
        centerY = fracY * Math.pow(2, zoom)
                - (focusY - getHeight() / 2.0) * Math.pow(2, zoom)
                / worldAfter;
        invalidate();
        notifyViewport(userGesture, forceNotify);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                downX = event.getX();
                downY = event.getY();
                downTimeMillis = event.getEventTime();
                moved = false;
                dragging = false;
                multiTouch = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // A second finger means pinch, never a tap.
                multiTouch = true;
                dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1
                        && !scaleDetector.isInProgress()) {
                    // The map stays put until the finger has clearly
                    // started a drag, so the small wobble of a tap
                    // does not slide the station out from under it.
                    if (!dragging && Math.hypot(event.getX() - downX,
                            event.getY() - downY) > 12 * density) {
                        dragging = true;
                        moved = true;
                        lastTouchX = event.getX();
                        lastTouchY = event.getY();
                    }
                    if (dragging) {
                        float dx = event.getX() - lastTouchX;
                        float dy = event.getY() - lastTouchY;
                        // One tile unit at the current zoom is
                        // TILE_PX*density screen pixels.
                        centerX -= dx / (TILE_PX * density);
                        centerY -= dy / (TILE_PX * density);
                        invalidate();
                        notifyViewport(true, false);
                    }
                }
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                break;
            case MotionEvent.ACTION_UP:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (moved) {
                    // Final resting position always refreshes markers.
                    notifyViewport(true, true);
                }
                if (StationMapLogic.isTap(downX, downY,
                        event.getX(), event.getY(), downTimeMillis,
                        event.getEventTime(), 24 * density, multiTouch)) {
                    handleTap(event.getX(), event.getY());
                }
                performClick();
                break;
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                if (moved) {
                    notifyViewport(true, true);
                }
                break;
            default:
                break;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.drawColor(Color.rgb(232, 232, 224));
        int z = (int) Math.floor(zoom);
        double scale = tileScale();
        double drawTile = TILE_PX * density * scale;
        double cx = centerX * Math.pow(2, z - zoom);
        double cy = centerY * Math.pow(2, z - zoom);
        int minTileX = (int) Math.floor(cx
                - getWidth() / 2.0 / drawTile);
        int maxTileX = (int) Math.floor(cx
                + getWidth() / 2.0 / drawTile);
        int minTileY = (int) Math.floor(cy
                - getHeight() / 2.0 / drawTile);
        int maxTileY = (int) Math.floor(cy
                + getHeight() / 2.0 / drawTile);
        int maxIndex = (1 << z) - 1;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        for (int tx = minTileX; tx <= maxTileX; tx++) {
            for (int ty = minTileY; ty <= maxTileY; ty++) {
                if (ty < 0 || ty > maxIndex) {
                    continue;
                }
                int wrappedX = ((tx % (maxIndex + 1)) + maxIndex + 1)
                        % (maxIndex + 1);
                float left = (float) (getWidth() / 2.0
                        + (tx - cx) * drawTile);
                float top = (float) (getHeight() / 2.0
                        + (ty - cy) * drawTile);
                Bitmap tile = tile(z, wrappedX, ty);
                if (tile != null) {
                    canvas.drawBitmap(tile, null, new RectF(left, top,
                            (float) (left + drawTile),
                            (float) (top + drawTile)), paint);
                }
            }
        }
        if (mapListener != null) {
            drawMarkers(canvas);
            drawMyLocation(canvas);
        } else {
            float[] pin = pinScreen();
            drawPin(canvas, pin[0], pin[1], 15f);
        }
        Paint credit = new Paint(Paint.ANTI_ALIAS_FLAG);
        credit.setColor(Color.argb(200, 40, 40, 40));
        credit.setTextSize(11 * getResources()
                .getDisplayMetrics().scaledDensity);
        String text = "© OpenStreetMap";
        canvas.drawText(text, getWidth() - credit.measureText(text) - 6,
                getHeight() - 6, credit);
        canvas.restore();
    }

    private Bitmap tile(int z, int x, int y) {
        String key = z + "/" + x + "/" + y;
        synchronized (tiles) {
            Bitmap cached = tiles.get(key);
            if (cached != null) {
                return cached;
            }
            if (!loading.add(key)) {
                return null;
            }
        }
        tileExecutor.execute(() -> {
            Bitmap fetched = fetchTile(z, x, y);
            synchronized (tiles) {
                loading.remove(key);
                if (fetched != null) {
                    if (tiles.size() > 96) {
                        tiles.clear();
                    }
                    tiles.put(key, fetched);
                }
            }
            postInvalidate();
        });
        return null;
    }

    private static Bitmap fetchTile(int z, int x, int y) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://tile.openstreetmap.org/"
                    + z + "/" + x + "/" + y + ".png");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent",
                    "LinesApp/1.2 (personal station sign app)");
            if (conn.getResponseCode() != 200) {
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                return BitmapFactory.decodeStream(in);
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Station markers: a small red pin per stop (bigger when chosen),
     * and a sign-coloured circle with the count for a cluster.
     * Clusters first, then pins, the chosen pin last so it is never
     * hidden under a neighbour.
     */
    private void drawMarkers(Canvas canvas) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(clusterFill);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2.5f * density);
        Paint count = new Paint(Paint.ANTI_ALIAS_FLAG);
        count.setColor(clusterText);
        count.setTextAlign(Paint.Align.CENTER);
        count.setTextSize(16 * getResources()
                .getDisplayMetrics().scaledDensity);
        count.setFakeBoldText(true);
        float clusterR = 19f * density;
        for (StationMapLogic.Marker marker : markers) {
            if (!marker.isCluster()) {
                continue;
            }
            float[] pos = screenPos(marker.lat, marker.lon);
            canvas.drawCircle(pos[0], pos[1], clusterR, fill);
            canvas.drawCircle(pos[0], pos[1], clusterR, stroke);
            String text = String.valueOf(marker.count());
            float baseline = pos[1]
                    - (count.descent() + count.ascent()) / 2f;
            canvas.drawText(text, pos[0], baseline, count);
        }
        StationMapLogic.Marker selected = null;
        for (StationMapLogic.Marker marker : markers) {
            if (marker.isCluster()) {
                continue;
            }
            if (selectedStopCode != null
                    && selectedStopCode.equals(marker.stop().code)) {
                selected = marker;
                continue;
            }
            float[] pos = screenPos(marker.lat, marker.lon);
            drawPin(canvas, pos[0], pos[1], 10f);
        }
        if (selected != null) {
            float[] pos = screenPos(selected.lat, selected.lon);
            drawPin(canvas, pos[0], pos[1], 16f);
        }
    }

    /** Blue dot with a white ring and a soft accuracy circle. */
    private void drawMyLocation(Canvas canvas) {
        if (myLat == null || myLon == null) {
            return;
        }
        float[] pos = screenPos(myLat, myLon);
        if (pos[0] < -80 || pos[0] > getWidth() + 80
                || pos[1] < -80 || pos[1] > getHeight() + 80) {
            return;
        }
        if (myAccuracyMeters > 0) {
            // Metres per pixel at this zoom and latitude.
            double metersPerPixel = 156543.03392
                    * Math.cos(Math.toRadians(myLat))
                    / Math.pow(2, zoom) / density;
            float radius = (float) (myAccuracyMeters / metersPerPixel);
            if (radius > 14 * density) {
                Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
                halo.setColor(Color.argb(45, 30, 110, 255));
                canvas.drawCircle(pos[0], pos[1],
                        Math.min(radius, getWidth()), halo);
            }
        }
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.rgb(30, 110, 255));
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setColor(Color.WHITE);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3.5f * density);
        canvas.drawCircle(pos[0], pos[1], 9 * density, fill);
        canvas.drawCircle(pos[0], pos[1], 9 * density, ring);
    }

    private void drawPin(Canvas canvas, float x, float y, float radiusDp) {
        float density = getResources().getDisplayMetrics().density;
        float r = radiusDp * density;
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.rgb(200, 30, 30));
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(2.5f * density);
        Path tail = new Path();
        tail.moveTo(x - r * 0.62f, y - r * 1.3f);
        tail.lineTo(x + r * 0.62f, y - r * 1.3f);
        tail.lineTo(x, y);
        tail.close();
        canvas.drawPath(tail, fill);
        canvas.drawPath(tail, stroke);
        canvas.drawCircle(x, y - r * 1.9f, r, fill);
        canvas.drawCircle(x, y - r * 1.9f, r, stroke);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(Color.WHITE);
        canvas.drawCircle(x, y - r * 1.9f, r * 0.42f, dot);
    }

    @Override
    protected void onDetachedFromWindow() {
        tileExecutor.shutdownNow();
        super.onDetachedFromWindow();
    }
}
