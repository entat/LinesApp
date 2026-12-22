package com.lines.app;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Home-screen sign: one saved sign, its next arrivals, tap opens the
 * full sign in the app. The system refreshes it every half hour at
 * most (updatePeriodMillis), which is the battery-friendly floor;
 * stale live times are hidden by the same freshness rules as the
 * sign itself, so old data never poses as live.
 */
public class SignWidgetProvider extends AppWidgetProvider {
    static final String WIDGET_PREFS = "WidgetPrefs";
    static final String EXTRA_STOP_CODE = "widget_stop_code";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager,
                         int[] widgetIds) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                for (int widgetId : widgetIds) {
                    updateOne(context, manager, widgetId);
                }
            } catch (RuntimeException ignored) {
                // A widget must never crash the launcher.
            } finally {
                pending.finish();
            }
        }).start();
    }

    /** Resized on the home screen: redraw for the new size. */
    @Override
    public void onAppWidgetOptionsChanged(Context context,
                                          AppWidgetManager manager,
                                          int widgetId,
                                          Bundle newOptions) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                updateOne(context, manager, widgetId);
            } catch (RuntimeException ignored) {
            } finally {
                pending.finish();
            }
        }).start();
    }

    @Override
    public void onDeleted(Context context, int[] widgetIds) {
        SharedPreferences.Editor editor = context.getSharedPreferences(
                WIDGET_PREFS, Context.MODE_PRIVATE).edit();
        for (int widgetId : widgetIds) {
            editor.remove("sign_" + widgetId);
        }
        editor.apply();
    }

    /** Refreshes every placed widget, e.g. after signs or theme change. */
    static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(
                    context, SignWidgetProvider.class));
            if (ids.length == 0) {
                return;
            }
            Intent intent = new Intent(context, SignWidgetProvider.class);
            intent.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
            context.sendBroadcast(intent);
        } catch (RuntimeException ignored) {
        }
    }

    static void updateOne(Context context, AppWidgetManager manager,
                          int widgetId) {
        RemoteViews views = new RemoteViews(context.getPackageName(),
                R.layout.widget_sign);
        try {
            applyTheme(context, views);
            String key = context.getSharedPreferences(WIDGET_PREFS,
                    Context.MODE_PRIVATE).getString("sign_" + widgetId, null);
            List<SignData> signs = SavedSigns.load(context);
            SignData sign = SavedSigns.findByKey(signs, key);
            if (sign == null && !signs.isEmpty()) {
                sign = signs.get(0);
            }
            boolean hebrew = MainActivity.isHebrew(context);
            if (sign == null) {
                views.setTextViewText(R.id.widget_lines, "Lines");
                views.setTextViewText(R.id.widget_station,
                        context.getString(R.string.widget_no_signs));
                setRows(views, new ArrayList<>());
                views.setTextViewText(R.id.widget_footer, "");
            } else {
                List<Arrival> arrivals = fetchArrivals(sign);
                if (arrivals == null) {
                    // Fetch failed: cached times only while the
                    // freshness rules still allow them.
                    arrivals = sign.arrivals;
                }
                long now = System.currentTimeMillis();
                views.setTextViewText(R.id.widget_lines,
                        String.join(" ", sign.lines()));
                String station = sign.stopName;
                if (!hebrew && sign.stopNameEn != null) {
                    station = sign.stopNameEn;
                }
                views.setTextViewText(R.id.widget_station,
                        (station == null ? "" : station + " · ")
                                + sign.stopCode);
                List<String> rows = WidgetLogic.rows(sign, arrivals,
                        now, hebrew);
                if (rows.isEmpty()) {
                    rows.add(context.getString(
                            R.string.widget_no_fresh_data));
                }
                setRows(views, rows);
                String updated = new SimpleDateFormat("HH:mm", Locale.US)
                        .format(new Date(now));
                views.setTextViewText(R.id.widget_footer,
                        context.getString(R.string.widget_updated, updated));
            }
            Intent open = new Intent(context, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            if (sign != null) {
                open.putExtra(EXTRA_STOP_CODE, sign.stopCode);
            }
            PendingIntent pending = PendingIntent.getActivity(context,
                    widgetId, open, PendingIntent.FLAG_UPDATE_CURRENT
                            | PendingIntent.FLAG_IMMUTABLE);
            applySize(manager, widgetId, views);
            views.setOnClickPendingIntent(R.id.widget_root, pending);
        } catch (RuntimeException ignored) {
            // Show whatever was built so far rather than nothing.
        }
        manager.updateAppWidget(widgetId, views);
    }

    /**
     * Small placements show fewer rows instead of clipping: one
     * row under 80dp tall, two under 120dp, all three above that.
     * Launchers that report no size get the full sign.
     */
    private static void applySize(AppWidgetManager manager,
                                  int widgetId, RemoteViews views) {
        int heightDp = 0;
        try {
            Bundle options = manager.getAppWidgetOptions(widgetId);
            if (options != null) {
                heightDp = options.getInt(
                        AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0);
            }
        } catch (RuntimeException ignored) {
        }
        int rows = WidgetLogic.visibleRows(heightDp);
        views.setViewVisibility(R.id.widget_row_2,
                rows >= 2 ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_row_3,
                rows >= 3 ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_footer,
                rows >= 2 ? View.VISIBLE : View.GONE);
    }

    private static void setRows(RemoteViews views, List<String> rows) {
        int[] rowIds = {R.id.widget_row_1, R.id.widget_row_2,
                R.id.widget_row_3};
        for (int i = 0; i < rowIds.length; i++) {
            views.setTextViewText(rowIds[i],
                    i < rows.size() ? rows.get(i) : "");
        }
    }

    /** Fresh arrivals for every line, or null when the fetch failed. */
    private static List<Arrival> fetchArrivals(SignData sign) {
        try {
            CompositeArrivalsProvider provider =
                    new CompositeArrivalsProvider();
            List<Arrival> all = new ArrayList<>();
            boolean anySuccess = false;
            for (String line : sign.lines()) {
                try {
                    ProviderResult result =
                            provider.fetch(sign.stopCode, line);
                    all.addAll(sign.filterByDirection(result.arrivals));
                    anySuccess = true;
                } catch (ProviderException ignored) {
                    // Keep the other lines.
                }
            }
            if (!anySuccess) {
                return null;
            }
            sign.lastUpdatedEpochMillis = System.currentTimeMillis();
            return all;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Sign colors of the chosen theme, on the widget. */
    private static void applyTheme(Context context, RemoteViews views) {
        int themeId = R.style.Theme_Lines;
        try {
            themeId = context.getSharedPreferences(SavedSigns.PREFS_NAME,
                    Context.MODE_PRIVATE).getInt(SavedSigns.KEY_THEME,
                    R.style.Theme_Lines);
        } catch (RuntimeException ignored) {
        }
        int background;
        int header;
        int headerText;
        int text;
        if (themeId == R.style.Theme_Lines_Dark) {
            background = R.drawable.widget_bg_dark;
            header = 0xFF2E4A7A;
            headerText = 0xFFE3E7F0;
            text = 0xFF1A1A1A;
        } else if (themeId == R.style.Theme_Lines_Orange) {
            background = R.drawable.widget_bg_orange;
            header = 0xFF1B1D21;
            headerText = 0xFFFF8345;
            text = 0xFFFF8345;
        } else if (themeId == R.style.Theme_Lines_LCD) {
            background = R.drawable.widget_bg_lcd;
            header = 0xFF455944;
            headerText = 0xFF121412;
            text = 0xFF121412;
        } else {
            background = R.drawable.widget_bg_default;
            header = 0xFF2A4F9C;
            headerText = 0xFFFFFFFF;
            text = 0xFF000000;
        }
        views.setInt(R.id.widget_root, "setBackgroundResource", background);
        views.setInt(R.id.widget_header, "setBackgroundColor", header);
        views.setTextColor(R.id.widget_lines, headerText);
        views.setTextColor(R.id.widget_station, headerText);
        views.setTextColor(R.id.widget_row_1, text);
        views.setTextColor(R.id.widget_row_2, text);
        views.setTextColor(R.id.widget_row_3, text);
        views.setTextColor(R.id.widget_footer, text);
    }
}
