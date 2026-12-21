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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Interactive embedded map: OpenStreetMap tiles drawn in code, no
 * key and no WebView. Drag to move, pinch or double-tap to zoom,
 * tap the pin to choose the stop. The view clips to its own
 * bounds, so the map stays inside the card that holds it.
 */
final class TileMapView extends View {

    interface PinListener {
        void onPinTap();
    }

    private static final double MIN_ZOOM = 13.0;
    private static final double MAX_ZOOM = 19.0;
    private static final int TILE_PX = 256;

    private final double stopLat;
    private final double stopLon;
    private final PinListener pinListener;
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

    TileMapView(Context context, double lat, double lon,
                PinListener pinListener) {
        super(context);
        this.stopLat = lat;
        this.stopLon = lon;
        this.pinListener = pinListener;
        this.density = context.getResources()
                .getDisplayMetrics().density;
        double[] xy = TileMap.tileXY(lat, lon, (int) zoom);
        centerX = xy[0];
        centerY = xy[1];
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
                                detector.getFocusX(), detector.getFocusY());
                        return true;
                    }
                });
        gestureDetector = new GestureDetector(context,
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        zoomBy(1.0, e.getX(), e.getY());
                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        if (nearPin(e.getX(), e.getY())
                                && pinListener != null) {
                            pinListener.onPinTap();
                            return true;
                        }
                        return false;
                    }
                });
    }

    /** Screen position of the pin tip, for drawing and tap tests. */
    private float[] pinScreen() {
        int z = (int) Math.floor(zoom);
        double[] xy = TileMap.tileXY(stopLat, stopLon, z);
        double scale = tileScale();
        double cx = centerX * Math.pow(2, z - zoom);
        double cy = centerY * Math.pow(2, z - zoom);
        float x = (float) (getWidth() / 2.0
                + (xy[0] - cx) * TILE_PX * density * scale);
        float y = (float) (getHeight() / 2.0
                + (xy[1] - cy) * TILE_PX * density * scale);
        return new float[]{x, y};
    }

    private double tileScale() {
        return Math.pow(2, zoom - Math.floor(zoom));
    }

    private boolean nearPin(float x, float y) {
        float[] pin = pinScreen();
        float density = getResources().getDisplayMetrics().density;
        float r = 30f * density;
        // Pin head sits above the tip; accept taps on either.
        float headY = pin[1] - 30f * density;
        return Math.hypot(x - pin[0], y - headY) <= r
                || Math.hypot(x - pin[0], y - pin[1]) <= r * 0.8;
    }

    private void zoomBy(double delta, float focusX, float focusY) {
        double newZoom = Math.max(MIN_ZOOM,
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
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                moved = false;
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 1
                        && !scaleDetector.isInProgress()) {
                    float dx = event.getX() - lastTouchX;
                    float dy = event.getY() - lastTouchY;
                    if (Math.abs(dx) + Math.abs(dy) > 2) {
                        moved = true;
                    }
                    // One tile unit at the current zoom is
                    // TILE_PX*density screen pixels.
                    centerX -= dx / (TILE_PX * density);
                    centerY -= dy / (TILE_PX * density);
                    invalidate();
                }
                lastTouchX = event.getX();
                lastTouchY = event.getY();
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                performClick();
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
        float[] pin = pinScreen();
        drawPin(canvas, pin[0], pin[1]);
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

    private void drawPin(Canvas canvas, float x, float y) {
        float density = getResources().getDisplayMetrics().density;
        float r = 15f * density;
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
