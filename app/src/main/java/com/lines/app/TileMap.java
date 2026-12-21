package com.lines.app;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Small embedded map drawn in code from OpenStreetMap tiles, no key
 * and no WebView. The old embed page needs JavaScript, which a plain
 * WebView has off, so it rendered as a blank white box. Fetching the
 * 3x3 tiles around the stop and stitching them here cannot go blank
 * that way; a failed tile just leaves its square empty.
 */
final class TileMap {

    static final int ZOOM = 16;
    static final int TILE_PX = 256;
    static final int GRID = 3;

    private TileMap() {
    }

    /** Fractional tile coordinates for a lat/lon at the given zoom. */
    static double[] tileXY(double lat, double lon, int zoom) {
        double n = Math.pow(2, zoom);
        double x = (lon + 180.0) / 360.0 * n;
        double latRad = Math.toRadians(lat);
        double y = (1.0 - Math.log(Math.tan(latRad)
                + 1.0 / Math.cos(latRad)) / Math.PI) / 2.0 * n;
        return new double[]{x, y};
    }

    /**
     * Fetch and stitch the tiles around the stop, pin at the exact
     * spot. Returns null when not a single tile could be loaded, so
     * the caller can say so instead of showing an empty box.
     * Call off the UI thread.
     */
    static Bitmap render(double lat, double lon) {
        double[] xy = tileXY(lat, lon, ZOOM);
        int centerX = (int) Math.floor(xy[0]);
        int centerY = (int) Math.floor(xy[1]);
        int size = TILE_PX * GRID;
        Bitmap out = Bitmap.createBitmap(size, size,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.rgb(232, 232, 224));
        int loaded = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Bitmap tile = fetchTile(centerX + dx, centerY + dy);
                if (tile != null) {
                    canvas.drawBitmap(tile,
                            (dx + 1) * TILE_PX, (dy + 1) * TILE_PX, null);
                    tile.recycle();
                    loaded++;
                }
            }
        }
        if (loaded == 0) {
            out.recycle();
            return null;
        }
        float pinX = (float) ((xy[0] - (centerX - 1)) * TILE_PX);
        float pinY = (float) ((xy[1] - (centerY - 1)) * TILE_PX);
        drawPin(canvas, pinX, pinY);
        Paint credit = new Paint(Paint.ANTI_ALIAS_FLAG);
        credit.setColor(Color.argb(200, 40, 40, 40));
        credit.setTextSize(20f);
        String text = "© OpenStreetMap";
        canvas.drawText(text, size - credit.measureText(text) - 8,
                size - 8, credit);
        return out;
    }

    private static Bitmap fetchTile(int x, int y) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://tile.openstreetmap.org/"
                    + ZOOM + "/" + x + "/" + y + ".png");
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            // Tile policy asks for an identifying user agent.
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

    private static void drawPin(Canvas canvas, float x, float y) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.rgb(200, 30, 30));
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(Color.WHITE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(5f);
        float r = 26f;
        Path tail = new Path();
        tail.moveTo(x - r * 0.62f, y - r * 0.75f);
        tail.lineTo(x + r * 0.62f, y - r * 0.75f);
        tail.lineTo(x, y);
        tail.close();
        canvas.drawPath(tail, fill);
        canvas.drawPath(tail, stroke);
        canvas.drawCircle(x, y - r * 1.15f, r, fill);
        canvas.drawCircle(x, y - r * 1.15f, r, stroke);
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setColor(Color.WHITE);
        canvas.drawCircle(x, y - r * 1.15f, r * 0.42f, dot);
    }
}
