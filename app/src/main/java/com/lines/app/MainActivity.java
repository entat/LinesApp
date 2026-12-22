package com.lines.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.Callable;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS_NAME = "AppPrefs";
    private static final String KEY_THEME = "SelectedTheme_V2";
    static final String KEY_LANGUAGE = "SelectedLanguage";
    static final String LANG_HEBREW = "he";
    static final String LANG_ENGLISH = "en";
    static final String LANG_SPANISH = "es";
    private static final String KEY_DATA_LIST = "SignDataList";
    private static final String KEY_ALERT_MINUTES = "AlertMinutes";
    private static final String KEY_KEEP_SCREEN_ON = "KeepScreenOn";
    private static final String KEY_LARGE_TEXT = "LargeText";
    private static final String KEY_UPDATE_SOUND = "UpdateSound";
    /** Vibrate this many minutes before a bus, unless changed. */
    private static final int DEFAULT_ALERT_MINUTES = 5;
    private static final long REFRESH_INTERVAL_MS = 30_000;

    // Saved values from older builds can carry a different type;
    // a ClassCastException here used to kill launch outright.
    // Every preference read goes through these and falls back.
    private static String safeString(SharedPreferences prefs,
                                     String key, String fallback) {
        try {
            String value = prefs.getString(key, fallback);
            return value == null ? fallback : value;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static int safeInt(SharedPreferences prefs,
                               String key, int fallback) {
        try {
            return prefs.getInt(key, fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static long safeLong(SharedPreferences prefs,
                                 String key, long fallback) {
        try {
            return prefs.getLong(key, fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static boolean safeBoolean(SharedPreferences prefs,
                                       String key, boolean fallback) {
        try {
            return prefs.getBoolean(key, fallback);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    // Initialized up front: onResume can run even when onCreate
    // returned early for a language change, before loadData().
    private List<SignData> signDataList = new ArrayList<>();
    private SignAdapter adapter;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private static final int LOCATION_PERMISSION_REQUEST = 41;
    /** Runs after the location permission answer, granted or not. */
    private Runnable pendingLocationAction;
    // Last-bus preload runs on its own pool: its slow timetable
    // queries must never queue ahead of live arrivals refresh.
    private final ExecutorService lastBusExecutor =
            Executors.newFixedThreadPool(4);
    // Suggestion directions: wide pool + cache shared across dialog
    // openings, so a direction shows at once the second time.
    private final ExecutorService directionExecutor =
            Executors.newFixedThreadPool(8);
    private static final ConcurrentHashMap<String, String>
            directionCache = new ConcurrentHashMap<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CompositeArrivalsProvider liveProvider = new CompositeArrivalsProvider();
    private volatile List<StopSearch.Stop> cachedStops;
    // Last-bus results prefetched in the background and cached for
    // the day, so tapping the chip shows them at once instead of
    // waiting on the slow timetable service.
    private final ConcurrentHashMap<String, String> lastBusCache =
            new ConcurrentHashMap<>();
    private final Set<String> lastBusLoading =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private TextView clockView;
    /** Arrivals already vibrated for, so none vibrates twice. */
    private final List<AlertLogic.Alerted> alertedArrivals =
            new ArrayList<>();
    private int appNameTaps;
    private long lastAppNameTapMillis;

    /** Ten quick taps on the app name: the duck appears. */
    private void onAppNameTap() {
        long now = System.currentTimeMillis();
        if (now - lastAppNameTapMillis > 3000) {
            appNameTaps = 0;
        }
        lastAppNameTapMillis = now;
        if (++appNameTaps >= 10) {
            appNameTaps = 0;
            try {
                EasterEgg.show(this);
            } catch (RuntimeException ignored) {
            }
        }
    }
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
          try {
            java.time.ZonedDateTime now = java.time.ZonedDateTime.now(
                    java.time.ZoneId.of("Asia/Jerusalem"));
            String time = String.format(Locale.US, "%02d:%02d",
                    now.getHour(), now.getMinute());
            if (clockView != null) {
                clockView.setText(time);
            }
            TextView headerClock = findViewById(R.id.headerClock);
            if (headerClock != null) {
                headerClock.setText(time);
                Locale locale = new Locale(languageCode(MainActivity.this));
                TextView headerDate = findViewById(R.id.headerDate);
                if (headerDate != null) {
                headerDate.setText(now.format(
                        java.time.format.DateTimeFormatter
                                .ofPattern("EEEE d.M", locale)));
                SignAdapter.applySignFonts(headerDate);
                }
            }
          } catch (RuntimeException ignored) {
            // The clock must never take the board down.
          }
            handler.postDelayed(this, 10_000);
        }
    };

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshAllSigns();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    /**
     * Interface language chosen in the drawer (Hebrew by default).
     * Applied through AppCompat per-app locales so every resource
     * lookup — layouts, dialogs, menus — follows the chosen
     * language instead of the system language, and the layout
     * direction flips with it (RTL for Hebrew). Wrapping the base
     * context manually does not work here: AppCompatActivity's own
     * attachBaseContext re-wraps with the delegate's locales and
     * silently overrides the manual configuration, which left
     * resource strings (e.g. the add-sign dialog) in the system
     * language while preference-driven text followed the choice.
     *
     * @return true when the locales changed and the activity is
     *         being recreated with the chosen language
     */
    /** Legacy Hebrew code "iw" and junk values normalize to "he". */
    static String normalizeLanguage(String language) {
        if (LANG_ENGLISH.equals(language) || LANG_SPANISH.equals(language)) {
            return language;
        }
        return LANG_HEBREW;
    }

    private boolean applyChosenLanguage() {
        try {
            String language = normalizeLanguage(safeString(
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE),
                    KEY_LANGUAGE, LANG_HEBREW));
            LocaleListCompat current =
                    AppCompatDelegate.getApplicationLocales();
            if (!current.isEmpty()
                    && language.equals(normalizeLanguage(
                            current.get(0).getLanguage()))) {
                return false;
            }
            if (current.isEmpty() && language.equals(normalizeLanguage(
                    Locale.getDefault().getLanguage()))) {
                // Already the system language: no recreate needed.
                return false;
            }
            AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(language));
            return true;
        } catch (RuntimeException e) {
            // Language plumbing must never block the board: build
            // the UI in whatever language is active right now.
            return false;
        }
    }

    static boolean isHebrew(Context context) {
        return LANG_HEBREW.equals(languageCode(context));
    }

    /** Chosen interface language: "he", "en" or "es". */
    static String languageCode(Context context) {
        return normalizeLanguage(safeString(context
                .getSharedPreferences(PREFS_NAME, MODE_PRIVATE),
                KEY_LANGUAGE, LANG_HEBREW));
    }

    /** Stop/destination/operator name in the chosen language. */
    private String localizedName(String hebrewName, String englishName) {
        return NameTranslator.forLanguage(hebrewName, englishName,
                languageCode(this));
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int themeId = safeInt(prefs, KEY_THEME, R.style.Theme_Lines);
        if (themeId != R.style.Theme_Lines
                && themeId != R.style.Theme_Lines_Dark
                && themeId != R.style.Theme_Lines_Orange
                && themeId != R.style.Theme_Lines_LCD) {
            // Stored resource ids can go stale across builds; a
            // stale id must never crash launch.
            themeId = R.style.Theme_Lines;
        }

        setTheme(themeId);
        super.onCreate(savedInstanceState);
        if (applyChosenLanguage()) {
            // Recreated with the chosen language; build nothing yet.
            return;
        }
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        DrawerLayout drawerLayout = findViewById(R.id.drawer_layout);
        // Dim the signs behind the small settings panel.
        drawerLayout.setScrimColor(0x66000000);
        findViewById(R.id.menuButton).setOnClickListener(
                v -> drawerLayout.openDrawer(GravityCompat.END));
        // No refresh-all button in the header: tapping a sign
        // refreshes it, and signs also refresh on their own.
        TextView headerAppName = findViewById(R.id.headerAppName);
        headerAppName.setTypeface(SignAdapter.hebrewTypeface(this));
        // Easter egg: ten taps on the app name.
        headerAppName.setOnClickListener(v -> onAppNameTap());
        ((TextView) findViewById(R.id.headerDate))
                .setTypeface(SignAdapter.hebrewTypeface(this));
        findViewById(R.id.close_panel).setOnClickListener(
                v -> drawerLayout.closeDrawer(GravityCompat.END));

        // Category headings in the Hebrew sign font too: the retro
        // font has blank Hebrew glyphs, which hid the headings.
        for (int headingId : new int[]{R.id.settings_title,
                R.id.themes_heading, R.id.language_heading,
                R.id.alert_heading, R.id.display_heading,
                R.id.sound_heading}) {
            TextView heading = findViewById(headingId);
            heading.setTypeface(SignAdapter.hebrewTypeface(this));
            SignAdapter.applySignFonts(heading);
        }
        // Themes and language live directly in the panel; the
        // current choice is marked. Tapping outside closes it
        // (DrawerLayout scrim), as does the close button.
        int[] themeOptionIds = {R.id.theme_default_option,
                R.id.theme_dark_option, R.id.theme_orange_option,
                R.id.theme_lcd_option};
        int[] themeIds = {R.style.Theme_Lines, R.style.Theme_Lines_Dark,
                R.style.Theme_Lines_Orange, R.style.Theme_Lines_LCD};
        for (int i = 0; i < themeOptionIds.length; i++) {
            TextView option = findViewById(themeOptionIds[i]);
            option.setTypeface(SignAdapter.hebrewTypeface(this));
            SignAdapter.applySignFonts(option);
            if (themeIds[i] == themeId) {
                option.setText("✓ " + option.getText());
            }
            int chosenTheme = themeIds[i];
            option.setOnClickListener(v -> {
                prefs.edit().putInt(KEY_THEME, chosenTheme).apply();
                drawerLayout.closeDrawer(GravityCompat.END);
                recreate();
            });
        }
        String[] languageCodes = {LANG_HEBREW, LANG_ENGLISH, LANG_SPANISH};
        int[] languageOptionIds = {R.id.language_hebrew_option,
                R.id.language_english_option, R.id.language_spanish_option};
        String currentLanguage = safeString(prefs, KEY_LANGUAGE, LANG_HEBREW);
        for (int i = 0; i < languageOptionIds.length; i++) {
            TextView option = findViewById(languageOptionIds[i]);
            option.setTypeface(SignAdapter.hebrewTypeface(this));
            SignAdapter.applySignFonts(option);
            if (languageCodes[i].equals(currentLanguage)) {
                option.setText("✓ " + option.getText());
            }
            String chosenLanguage = languageCodes[i];
            option.setOnClickListener(v -> {
                prefs.edit().putString(KEY_LANGUAGE, chosenLanguage).apply();
                drawerLayout.closeDrawer(GravityCompat.END);
                AppCompatDelegate.setApplicationLocales(
                        LocaleListCompat.forLanguageTags(chosenLanguage));
            });
        }

        try {
            setupExtraSettings(prefs);
        } catch (RuntimeException ignored) {
            // Settings panel trouble must not block the signs.
        }
        try {
            applyKeepScreenOn(prefs);
        } catch (RuntimeException ignored) {
        }

        Button btnAdd = findViewById(R.id.btnAdd);
        RecyclerView recyclerView = findViewById(R.id.recyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        loadData();

        adapter = new SignAdapter(signDataList, languageCode(this),
                // Long press = sign actions. A normal tap stays a
                // manual refresh (below) and is not overridden.
                position -> showSignOptions(signDataList.get(position), position),
                // Tap = manual refresh / retry after an error.
                position -> refreshSign(signDataList.get(position)));
        adapter.setLargeText(safeBoolean(prefs, KEY_LARGE_TEXT, false));
        adapter.setOnLastBusClickListener(
                position -> toggleLastBus(signDataList.get(position), position));
        recyclerView.setAdapter(adapter);
        for (SignData sign : signDataList) {
            try {
                preloadLastBus(sign);
            } catch (RuntimeException ignored) {
            }
        }

        btnAdd.setOnClickListener(v -> showAddSignDialog());
        // Hebrew label in the theme's Hebrew sign font (the retro fonts
        // have blank Hebrew glyphs).
        btnAdd.setTypeface(SignAdapter.hebrewTypeface(this));
        btnAdd.setText(R.string.add_sign_button);
        SignAdapter.applySignFonts(btnAdd);
        clockView = findViewById(R.id.clock);
        TextView clockLabel = findViewById(R.id.clockLabel);
        clockLabel.setTypeface(SignAdapter.hebrewTypeface(this));
        clockLabel.setText(R.string.clock_label);
        SignAdapter.applySignFonts(clockLabel);

        handler.postDelayed(() -> {
            try {
                checkForUpdate();
            } catch (RuntimeException ignored) {
            }
        }, 3000);
        // Warm the stop list in the background so the station map
        // and name search open with stops already there. Delayed
        // a few seconds so live arrivals refresh goes first.
        handler.postDelayed(() -> lastBusExecutor.execute(() -> {
            try {
                loadStops();
            } catch (Exception ignored) {
            }
        }), 4000);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), systemBars.top,
                    v.getPaddingRight(), v.getPaddingBottom() + systemBars.bottom);
            return insets;
        });
    }


    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        RecyclerView recyclerView = findViewById(R.id.recyclerView);
        if (recyclerView != null) {
            }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (findViewById(R.id.recyclerView) == null) {
            // onCreate returned early for a language change and the
            // activity is being recreated; nothing to refresh yet.
            return;
        }
        // Refresh now and every 30 seconds while the screen is open.
        handler.removeCallbacks(refreshRunnable);
        handler.post(refreshRunnable);
        handler.removeCallbacks(clockRunnable);
        handler.post(clockRunnable);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
        handler.removeCallbacks(clockRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        lastBusExecutor.shutdownNow();
        directionExecutor.shutdownNow();
    }


    /**
     * Extra settings categories, in panel order after themes and
     * language: approaching-bus alert, display, sound. Choices are
     * marked with a check, saved at once, and the panel stays open
     * so the user sees the mark move.
     */
    private void setupExtraSettings(SharedPreferences prefs) {
        int[] alertOptionIds = {R.id.alert_off_option, R.id.alert_3_option,
                R.id.alert_5_option, R.id.alert_10_option};
        int[] alertMinutes = {0, 3, 5, 10};
        for (int i = 0; i < alertOptionIds.length; i++) {
            TextView option = findViewById(alertOptionIds[i]);
            int minutes = alertMinutes[i];
            option.setOnClickListener(v -> {
                prefs.edit().putInt(KEY_ALERT_MINUTES, minutes).apply();
                markExtraSettings(prefs);
            });
        }
        findViewById(R.id.keep_screen_option).setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON,
                    !safeBoolean(prefs, KEY_KEEP_SCREEN_ON, false)).apply();
            applyKeepScreenOn(prefs);
            markExtraSettings(prefs);
        });
        findViewById(R.id.text_regular_option).setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_LARGE_TEXT, false).apply();
            if (adapter != null) {
                adapter.setLargeText(false);
                adapter.notifyDataSetChanged();
            }
            markExtraSettings(prefs);
        });
        findViewById(R.id.text_large_option).setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_LARGE_TEXT, true).apply();
            if (adapter != null) {
                adapter.setLargeText(true);
                adapter.notifyDataSetChanged();
            }
            markExtraSettings(prefs);
        });
        findViewById(R.id.update_sound_option).setOnClickListener(v -> {
            prefs.edit().putBoolean(KEY_UPDATE_SOUND,
                    !safeBoolean(prefs, KEY_UPDATE_SOUND, false)).apply();
            markExtraSettings(prefs);
        });
        markExtraSettings(prefs);
    }

    /** Checks the current choice in every extra category. */
    private void markExtraSettings(SharedPreferences prefs) {
        int alert = safeInt(prefs, KEY_ALERT_MINUTES, DEFAULT_ALERT_MINUTES);
        markOption(R.id.alert_off_option, getString(R.string.alert_off),
                alert == 0);
        markOption(R.id.alert_3_option,
                getString(R.string.alert_minutes, 3), alert == 3);
        markOption(R.id.alert_5_option,
                getString(R.string.alert_minutes, 5), alert == 5);
        markOption(R.id.alert_10_option,
                getString(R.string.alert_minutes, 10), alert == 10);
        markOption(R.id.keep_screen_option,
                getString(R.string.keep_screen_on),
                safeBoolean(prefs, KEY_KEEP_SCREEN_ON, false));
        boolean large = safeBoolean(prefs, KEY_LARGE_TEXT, false);
        markOption(R.id.text_regular_option,
                getString(R.string.text_size_regular), !large);
        markOption(R.id.text_large_option,
                getString(R.string.text_size_large), large);
        markOption(R.id.update_sound_option,
                getString(R.string.update_sound),
                safeBoolean(prefs, KEY_UPDATE_SOUND, false));
    }

    private void markOption(int viewId, String label, boolean chosen) {
        TextView option = findViewById(viewId);
        option.setTypeface(SignAdapter.hebrewTypeface(this));
        option.setText(chosen ? "✓ " + label : label);
        SignAdapter.applySignFonts(option);
    }

    /** Like a real sign: the screen stays on while the app is open. */
    private void applyKeepScreenOn(SharedPreferences prefs) {
        if (safeBoolean(prefs, KEY_KEEP_SCREEN_ON, false)) {
            getWindow().addFlags(
                    android.view.WindowManager.LayoutParams
                            .FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(
                    android.view.WindowManager.LayoutParams
                            .FLAG_KEEP_SCREEN_ON);
        }
    }

    /**
     * After a sign refresh: vibrate once for a bus inside the chosen
     * minutes, and play a short soft sound when the shown times
     * really changed, if that setting is on.
     */
    private void onSignUpdated(SignData sign, List<Arrival> previousVisible) {
      try {
        SharedPreferences prefs =
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        long now = System.currentTimeMillis();
        List<Arrival> visible = Freshness.visibleArrivals(sign, now);
        int threshold = safeInt(prefs, KEY_ALERT_MINUTES,
                DEFAULT_ALERT_MINUTES);
        if (!AlertLogic.arrivalsToAlert(sign.stopCode, visible,
                threshold, now, alertedArrivals).isEmpty()) {
            vibrateForBus();
        }
        if (safeBoolean(prefs, KEY_UPDATE_SOUND, false)
                && AlertLogic.timesChanged(previousVisible, visible)) {
            playUpdateSound();
        }
      } catch (RuntimeException ignored) {
        // Alert/sound are niceties; never crash a refresh.
      }
    }

    private void vibrateForBus() {
        android.os.VibratorManager manager = (android.os.VibratorManager)
                getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
        if (manager == null) {
            return;
        }
        try {
            manager.getDefaultVibrator().vibrate(
                    android.os.VibrationEffect.createWaveform(
                            new long[]{0, 140, 90, 140}, -1));
        } catch (RuntimeException ignored) {
            // Vibration is a nicety; never crash over it.
        }
    }

    /** One short, quiet blip, generated in code; no sound file. */
    private void playUpdateSound() {
        try {
            android.media.ToneGenerator tone =
                    new android.media.ToneGenerator(
                            android.media.AudioManager.STREAM_NOTIFICATION,
                            35);
            tone.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120);
            handler.postDelayed(tone::release, 300);
        } catch (RuntimeException ignored) {
            // Sound is a nicety; never crash a refresh over it.
        }
    }

    private void refreshAllSigns() {
        if (signDataList == null) {
            return;
        }
        for (SignData sign : signDataList) {
            refreshSign(sign);
        }
    }

    /**
     * Quiet check for a newer GitHub release, at most once an hour
     * on launch, so a release published today is offered today.
     * A dismissed offer returns after a day, not on every launch.
     * Android's installer still asks before installing,
     * and the new APK must carry the same signing key. Publishing
     * a release with a higher version tag and an APK attached is
     * what triggers this — plain commits do not.
     */
    private void checkForUpdate() {
        SharedPreferences prefs =
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        long lastCheck = safeLong(prefs, "LastUpdateCheck", 0);
        if (System.currentTimeMillis() - lastCheck < 60L * 60 * 1000) {
            return;
        }
        String installed;
        try {
            installed = getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return;
        }
        try {
            executor.execute(() -> {
            UpdateChecker.Result result = UpdateChecker.check(installed);
            if (!result.succeeded) {
                // Offline or GitHub unreachable: do not stamp the
                // check, so the next launch retries instead of
                // waiting a whole day on a failed attempt.
                return;
            }
            prefs.edit().putLong("LastUpdateCheck",
                    System.currentTimeMillis()).apply();
            UpdateChecker.Update update = result.update;
            if (update == null) {
                return;
            }
            boolean offeredBefore = update.version.equals(
                    safeString(prefs, "UpdateOffered", null));
            long offeredAt = safeLong(prefs, "UpdateOfferedAt", 0);
            if (offeredBefore && System.currentTimeMillis() - offeredAt
                    < 24L * 60 * 60 * 1000) {
                return;
            }
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    // Not shown, so not offered: a later launch
                    // can still present this version.
                    return;
                }
                prefs.edit().putString("UpdateOffered", update.version)
                        .putLong("UpdateOfferedAt",
                                System.currentTimeMillis())
                        .apply();
                try {
                SignDialog.showMessage(this,
                        getString(R.string.update_title),
                        getString(R.string.update_message, update.version),
                        getString(R.string.update_download),
                        () -> {
                            try {
                                startActivity(new android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(
                                                update.downloadUrl)));
                            } catch (RuntimeException ignored) {
                                // No browser to hand the link to;
                                // the board keeps working.
                            }
                        },
                        getString(R.string.update_later));
                } catch (RuntimeException ignored) {
                }
            });
            });
        } catch (RuntimeException ignored) {
            // Update check is optional; never crash launch over it.
        }
    }

    private boolean directionDialogShowing;

    /** Long-press actions for one sign. Tap stays refresh. */
    @SuppressLint("NotifyDataSetChanged")
    private void showSignOptions(SignData sign, int position) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        // Only offered when a line on this sign actually runs in
        // more than one direction at this stop.
        if (hasDirectionOptions(sign)) {
            labels.add(getString(R.string.choose_direction));
            actions.add(() -> {
                for (String line : sign.lines()) {
                    sign.resetDirectionChoice(line);
                }
                saveData();
                maybePromptDirections(sign, true);
            });
        }
        // Reorder: offered only when the move is possible. The
        // list order is what saveData persists, so the chosen
        // order survives restarts.
        if (position > 0) {
            labels.add(getString(R.string.move_sign_up));
            actions.add(() -> moveSign(position, -1));
        }
        if (position < signDataList.size() - 1) {
            labels.add(getString(R.string.move_sign_down));
            actions.add(() -> moveSign(position, 1));
        }
        labels.add(getString(R.string.remove_sign_title));
        actions.add(() -> SignDialog.showMessage(this,
                getString(R.string.remove_sign_title),
                getString(R.string.remove_sign_message),
                getString(R.string.remove),
                () -> {
                    signDataList.remove(position);
                    saveData();
                    adapter.notifyDataSetChanged();
                },
                getString(R.string.cancel)));
        SignDialog.showItems(this, signTitle(sign), null,
                labels.toArray(new String[0]), labels.size() - 1,
                which -> actions.get(which).run(),
                getString(R.string.cancel), null);
    }

    /** Moves one sign up or down and saves the new order. */
    @SuppressLint("NotifyDataSetChanged")
    private void moveSign(int position, int delta) {
        if (moveInList(signDataList, position, delta) >= 0) {
            saveData();
            adapter.notifyDataSetChanged();
        }
    }

    /**
     * Swaps the item at position with its neighbour in the delta
     * direction. Returns the new position, or -1 when the move
     * would leave the list.
     */
    static <T> int moveInList(List<T> list, int position, int delta) {
        int target = position + delta;
        if (position < 0 || position >= list.size()
                || target < 0 || target >= list.size()) {
            return -1;
        }
        T item = list.remove(position);
        list.add(target, item);
        return target;
    }

    private String signTitle(SignData sign) {
        String name = localizedName(sign.stopName, sign.stopNameEn);
        return name == null || name.isEmpty()
                ? String.valueOf(sign.stopCode) : name;
    }

    /**
     * Last planned departure of the day per line on this sign, from
     * the timetable. Toggled by the visible chip on the sign itself:
     * expands a row inside the sign, a second tap closes it. Loads
     * in the background; the board is never blocked. A normal tap
     * on the sign body stays a refresh, long press stays actions.
     */
    private void toggleLastBus(SignData sign, int position) {
        if (sign.lastBusExpanded) {
            sign.lastBusExpanded = false;
            adapter.notifyItemChanged(position);
            return;
        }
        sign.lastBusExpanded = true;
        // Only a fresh cached answer is shown. An old one can
        // hide the real after-midnight last bus, because the
        // timetable horizon fills in during the evening; stale
        // values (including unstamped ones from older versions)
        // are dropped, not displayed.
        String cached = LastBus.unwrapCache(
                lastBusCache.get(lastBusKey(sign)),
                System.currentTimeMillis());
        if (cached == null) {
            String saved = safeString(getSharedPreferences(
                    PREFS_NAME, MODE_PRIVATE),
                    "LastBus|" + lastBusKey(sign), null);
            cached = LastBus.unwrapCache(saved,
                    System.currentTimeMillis());
            if (cached != null) {
                lastBusCache.put(lastBusKey(sign), saved);
            }
        }
        if (cached != null) {
            sign.lastBusText = cached;
            adapter.notifyItemChanged(position);
            // Show the cached answer at once, but always refetch:
            // the timetable horizon fills in during the evening,
            // and a result cached earlier can miss the real
            // after-midnight last bus (00:04 shown, 01:14 real).
            loadLastBus(sign, true);
            return;
        }
        sign.lastBusText = getString(R.string.last_bus_loading);
        adapter.notifyItemChanged(position);
        loadLastBus(sign, true);
    }

    private String lastBusKey(SignData sign) {
        StringBuilder sb = new StringBuilder();
        sb.append(sign.stopCode).append('|')
                .append(LastBus.serviceDayStart(
                        System.currentTimeMillis(),
                        OpenBusProvider.ISRAEL).toLocalDate())
                .append('|').append(isHebrew(this) ? "he" : "en");
        for (String line : sign.lines()) {
            sb.append('|').append(line).append('=')
                    .append(sign.chosenDirection(line));
        }
        return sb.toString();
    }

    /**
     * Warms the last-bus cache in the background for one sign.
     * Called for every saved sign at launch, so tapping
     * "last tonight" shows the answer immediately. Results are
     * also kept on disk for the current service day, so reopening
     * the app the same day needs no wait at all.
     */
    private void preloadLastBus(SignData sign) {
        String key = lastBusKey(sign);
        long now = System.currentTimeMillis();
        if (LastBus.unwrapCache(lastBusCache.get(key), now) != null) {
            return;
        }
        String saved = safeString(getSharedPreferences(
                PREFS_NAME, MODE_PRIVATE), "LastBus|" + key, null);
        if (LastBus.unwrapCache(saved, now) != null) {
            lastBusCache.put(key, saved);
            return;
        }
        // Stale or missing: recompute in the background instead
        // of trusting an answer from hours ago.
        loadLastBus(sign, false);
    }

    private void loadLastBus(SignData sign, boolean showWhenReady) {
        String key;
        try {
            key = lastBusKey(sign);
        } catch (RuntimeException e) {
            return;
        }
        if (!lastBusLoading.add(key)) {
            return;
        }
        try {
        lastBusExecutor.execute(() -> {
            String message;
            boolean ok = false;
            try {
                // Each line on its own, from both sources: one
                // line failing, or one source missing a line
                // entirely, must not erase the other lines or
                // the other source. That coupling was the
                // general fault behind "no last bus" on signs
                // whose arrivals were on screen: a shared
                // provider whose truncated flag raced between
                // lines, one exception aborting every line, and
                // the live merge stopping at the first failure.
                java.util.Map<String, List<Arrival>> byLine =
                        new java.util.concurrent.ConcurrentHashMap<>();
                java.util.Set<String> complete =
                        java.util.Collections.newSetFromMap(
                                new java.util.concurrent
                                        .ConcurrentHashMap<>());
                ExecutorService linePool =
                        Executors.newFixedThreadPool(
                                Math.max(1, sign.lines().size()));
                try {
                    List<Future<?>> pending = new ArrayList<>();
                    for (String line : sign.lines()) {
                        pending.add(linePool.submit(() -> {
                            List<Arrival> all = new ArrayList<>();
                            boolean plannedOk = false;
                            boolean truncated = true;
                            try {
                                OpenBusProvider provider =
                                        new OpenBusProvider();
                                all.addAll(provider
                                        .fetchTodayAndTomorrow(
                                                sign.stopCode, line));
                                plannedOk = true;
                                truncated = provider.lastFetchTruncated;
                            } catch (Exception ignored) {
                                // The live source below may still
                                // know this line.
                            }
                            try {
                                // Uncapped: the latest departure
                                // is the point, and a twelve-row
                                // cap hid it on busy lines.
                                all.addAll(new SecondLiveProvider()
                                        .fetchAllArrivals(
                                                sign.stopCode, line));
                            } catch (Exception ignored) {
                                // The timetable result stands.
                            }
                            byLine.put(line, all);
                            if (plannedOk && !truncated) {
                                complete.add(line);
                            }
                            return null;
                        }));
                    }
                    for (Future<?> future : pending) {
                        try {
                            future.get();
                        } catch (Exception ignored) {
                            // Per-line failures are already
                            // isolated inside each task.
                        }
                    }
                } finally {
                    linePool.shutdownNow();
                }
                StringBuilder sb = new StringBuilder();
                for (String line : sign.lines()) {
                    List<Arrival> all = byLine.getOrDefault(line,
                            new ArrayList<>());
                    String chosen = sign.chosenDirection(line);
                    if (chosen != null) {
                        List<Arrival> filtered = new ArrayList<>();
                        for (Arrival arrival : all) {
                            if (arrival.destination != null
                                    && SignData.sameDirection(chosen,
                                            arrival.destination)) {
                                filtered.add(arrival);
                            }
                        }
                        // A direction with no named arrivals
                        // keeps the unfiltered list rather than
                        // claiming there is no bus at all.
                        if (!filtered.isEmpty()) {
                            all = filtered;
                        }
                    }
                    LastBus last = LastBus.pick(all,
                            System.currentTimeMillis(), OpenBusProvider.ISRAEL);
                    if (sb.length() > 0) {
                        sb.append("\n");
                    }
                    sb.append(lastBusText(line, last));
                }
                message = sb.toString();
                // Cached only when every line's timetable was
                // complete, and even then only for the cache
                // lifetime in LastBus, never the whole day.
                ok = complete.size() == sign.lines().size();
            } catch (Exception e) {
                message = getString(R.string.last_bus_error);
            }
            lastBusLoading.remove(key);
            if (ok) {
                String stamped = LastBus.wrapCache(message,
                        System.currentTimeMillis());
                lastBusCache.put(key, stamped);
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                        .putString("LastBus|" + key, stamped).apply();
            }
            if (showWhenReady || sign.lastBusExpanded) {
                String result = message;
                runOnUiThread(() -> {
                    sign.lastBusText = result;
                    if (!isFinishing() && !isDestroyed()
                            && adapter != null) {
                        int current = signDataList.indexOf(sign);
                        if (current >= 0) {
                            adapter.notifyItemChanged(current);
                        }
                    }
                });
            }
        });
        } catch (RuntimeException e) {
            lastBusLoading.remove(key);
        }
    }

    private String lastBusText(String line, LastBus last) {
        if (last.today == null && last.tomorrow == null) {
            return getString(R.string.last_bus_none, line);
        }
        StringBuilder sb = new StringBuilder();
        if (last.today != null) {
            sb.append(getString(R.string.last_bus_today, line,
                    formatTime(last.today.etaEpochMillis),
                    destinationLabel(last.today)));
            if (last.todayPassed) {
                sb.append("\n").append(getString(R.string.last_bus_passed));
            }
        } else {
            sb.append(getString(R.string.last_bus_none_today, line));
        }
        if ((last.today == null || last.todayPassed) && last.tomorrow != null) {
            sb.append("\n").append(getString(R.string.last_bus_tomorrow, line,
                    formatTime(last.tomorrow.etaEpochMillis),
                    destinationLabel(last.tomorrow)));
        }
        return sb.toString();
    }

    private String destinationLabel(Arrival arrival) {
        String dest = Arrival.cleanDestination(arrival.destination);
        if (dest == null) {
            return "";
        }
        String destEn = Arrival.cleanDestination(arrival.destinationEn);
        return " · " + localizedName(dest, destEn);
    }

    private String formatTime(long epochMillis) {
        return java.time.Instant.ofEpochMilli(epochMillis)
                .atZone(OpenBusProvider.ISRAEL).toLocalTime()
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
    }

    private boolean hasDirectionOptions(SignData sign) {
        if (sign.availableDirections == null) {
            return false;
        }
        for (List<String> destinations : sign.availableDirections.values()) {
            if (destinations != null && destinations.size() > 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * Offers a direction choice only where one is needed: a line whose
     * arrivals at this stop head to more than one destination, with no
     * answer recorded yet. Single-direction lines never prompt. On a
     * multi-line sign each line is asked separately, one short dialog
     * at a time, over the already-visible sign.
     */
    private void maybePromptDirections(SignData sign, boolean force) {
        if (directionDialogShowing || isFinishing() || isDestroyed()) {
            return;
        }
        if (sign.availableDirections == null) {
            return;
        }
        for (String line : sign.lines()) {
            List<String> destinations = sign.availableDirections.get(line);
            // Force only skips nothing: the caller reset the recorded
            // answers first, so needsDirectionChoice covers both paths
            // and an "all directions" answer is never re-asked.
            boolean needed = sign.needsDirectionChoice(line, destinations);
            if (needed) {
                showDirectionDialog(sign, line, destinations, force);
                return;
            }
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void showDirectionDialog(SignData sign, String line,
                                     List<String> destinations, boolean force) {
        String[] options = new String[destinations.size() + 1];
        options[0] = getString(R.string.all_directions);
        for (int i = 0; i < destinations.size(); i++) {
            options[i + 1] = localizedName(destinations.get(i), null);
        }
        boolean[] answered = {false};
        directionDialogShowing = true;
        try {
        SignDialog.showItems(this,
                getString(R.string.direction_title, line),
                getString(R.string.direction_message), options, -1,
                which -> {
                    answered[0] = true;
                    sign.chooseDirection(line,
                            which == 0 ? null : destinations.get(which - 1));
                    // Reflect the choice at once, then reload so the
                    // sign refills with arrivals in that direction.
                    sign.arrivals = sign.filterByDirection(sign.arrivals);
                    saveData();
                    adapter.notifyDataSetChanged();
                    refreshSign(sign);
                },
                getString(R.string.cancel),
                () -> {
                    directionDialogShowing = false;
                    if (!answered[0]) {
                        // Dismissed: all directions, and do not ask again.
                        sign.chooseDirection(line, null);
                        saveData();
                    }
                    maybePromptDirections(sign, force);
                });
        } catch (RuntimeException e) {
            directionDialogShowing = false;
        }
    }

    private final java.util.Set<SignData> refreshing =
            java.util.Collections.newSetFromMap(
                    new java.util.concurrent.ConcurrentHashMap<>());

    private void notifySignChanged(SignData sign) {
        if (adapter == null) {
            return;
        }
        int pos = signDataList == null ? -1 : signDataList.indexOf(sign);
        if (pos >= 0) {
            adapter.notifyItemChanged(pos);
        } else {
            adapter.notifyDataSetChanged();
        }
    }

    private void refreshSign(SignData sign) {
        if (!refreshing.add(sign)) {
            return; // already in flight: tap/interval duplicates merge
        }
        sign.state = SignData.State.LOADING;
        notifySignChanged(sign);
        CompositeArrivalsProvider provider = liveProvider;
        executor.execute(() -> {
            try {
                // Live times appear as soon as the single stop request
                // returns; the slow timetable fallback for lines with
                // nothing live fills in afterwards instead of blocking.
                List<ProviderResult> results = provider.fetchAllLines(
                        sign.stopCode, sign.lines(), liveResults ->
                                runOnUiThread(() -> {
                                    sign.applyResult(mergeLineResults(sign, liveResults));
                                    notifySignChanged(sign);
                                }));
                runOnUiThread(() -> {
                    refreshing.remove(sign);
                    sign.applyResult(mergeLineResults(sign, results));
                    saveDataSoon();
                    notifySignChanged(sign);
                    maybePromptDirections(sign, false);
                });
            } catch (ProviderException e) {
                runOnUiThread(() -> {
                    refreshing.remove(sign);
                    sign.state = SignData.State.ERROR;
                    sign.errorKind = e.kind;
                    sign.errorMessage = e.getMessage();
                    notifySignChanged(sign);
                });
            }
        });
    }

    /**
     * Records destinations per line (for the direction choice), applies
     * chosen direction filters, and merges per-line results by time.
     */
    private ProviderResult mergeLineResults(SignData sign,
            List<ProviderResult> results) {
        for (ProviderResult result : results) {
            if (!result.arrivals.isEmpty()) {
                String line = result.arrivals.get(0).lineNumber;
                java.util.List<String> destinations =
                        SignData.destinationsOf(result.arrivals, line);
                java.util.List<String> known = sign.availableDirections.get(line);
                if (known == null || destinations.size() > known.size()) {
                    sign.availableDirections.put(line, destinations);
                }
            }
            result.arrivals = sign.filterByDirection(
                    new java.util.ArrayList<>(result.arrivals));
        }
        return ProviderResult.merge(results);
    }

    /** Inline error inside the add-sign dialog, in sign style. */
    private void showDialogError(TextView statusView, int messageRes) {
        statusView.setText(messageRes);
        statusView.setTextColor(android.graphics.Color.rgb(209, 0, 0));
        statusView.setVisibility(View.VISIBLE);
        SignAdapter.applySignFonts(statusView);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void showAddSignDialog() {
        android.app.Dialog[] dialogHolder = new android.app.Dialog[1];
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_add_sign, null);

        // One uniform font for the whole dialog: the theme's Hebrew
        // display font (it also carries Latin and digits). Mixing the
        // retro sign font (blank Hebrew glyphs) with it made the dialog
        // look broken and hid Hebrew while typing.
        Typeface dialogFont = SignAdapter.hebrewTypeface(this);
        TextView tvTitle = dialogView.findViewById(R.id.tvDialogTitle);
        EditText etLineNumber = dialogView.findViewById(R.id.etLineNumber);
        EditText etStationNumber = dialogView.findViewById(R.id.etStationNumber);
        TextView tvStatus = dialogView.findViewById(R.id.tvStopSearchStatus);
        ListView lvSuggestions = dialogView.findViewById(R.id.lvStopSuggestions);
        Button btnDialogAdd = dialogView.findViewById(R.id.btnDialogAdd);
        Button btnChooseOnMap = dialogView.findViewById(R.id.btnChooseOnMap);
        Button btnChooseLines = dialogView.findViewById(R.id.btnChooseLines);
        ListView lvLineOptions = dialogView.findViewById(R.id.lvLineOptions);
        for (TextView view : new TextView[]{tvTitle, etLineNumber,
                etStationNumber, tvStatus, btnDialogAdd, btnChooseOnMap,
                btnChooseLines}) {
            view.setTypeface(dialogFont);
        }

        // Lines at the chosen station, ticked in the list and
        // mirrored into the line field, so manual typing and
        // picking stay the same sign either way.
        List<StationLines.Option> lineOptions = new ArrayList<>();
        // Which station lineOptions belong to. The confirmation
        // summary must never show directions loaded for a
        // previous station, and typing a station by hand used
        // to leave the old options in place.
        String[] lineOptionsStation = {null};
        java.util.Set<String> pickedLines = new java.util.LinkedHashSet<>(
                SignData.parseLinesInput(etLineNumber.getText().toString()));
        int[] linesGeneration = {0};
        ArrayAdapter<StationLines.Option> lineOptionsAdapter =
                new ArrayAdapter<StationLines.Option>(this,
                        android.R.layout.simple_list_item_1, lineOptions) {
                    @Override
                    public View getView(int position, View convertView,
                                        ViewGroup parent) {
                        StationLines.Option option = getItem(position);
                        // Station-sign row, in the app's own design:
                        // tick, the line number in the sign's colored
                        // box, then route and operator beside it.
                        // Colors come from the current theme, so all
                        // themes keep their own look.
                        TypedValue value = new TypedValue();
                        getTheme().resolveAttribute(
                                R.attr.signCardText, value, true);
                        TypedValue boxValue = new TypedValue();
                        getTheme().resolveAttribute(
                                R.attr.signCardSecond, boxValue, true);
                        TypedValue boxTextValue = new TypedValue();
                        getTheme().resolveAttribute(
                                R.attr.signCardTextSquare, boxTextValue,
                                true);
                        float density = getResources()
                                .getDisplayMetrics().density;
                        LinearLayout row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        int pad = (int) (10 * density);
                        row.setPadding(pad, pad / 2, pad, pad / 2);
                        boolean picked = pickedLines.contains(option.line);
                        TextView tick = new TextView(MainActivity.this);
                        tick.setTypeface(dialogFont);
                        tick.setTextSize(24);
                        tick.setTextColor(value.data);
                        tick.setText(picked ? "\u2713 " : "\u2610 ");
                        row.addView(tick);
                        TextView lineBox = new TextView(MainActivity.this);
                        lineBox.setTypeface(dialogFont);
                        lineBox.setTextSize(26);
                        lineBox.setGravity(android.view.Gravity.CENTER);
                        lineBox.setTextColor(boxTextValue.data);
                        lineBox.setBackgroundColor(boxValue.data);
                        lineBox.setMinWidth((int) (64 * density));
                        lineBox.setPadding(pad / 2, pad / 4, pad / 2,
                                pad / 4);
                        lineBox.setText(option.line);
                        SignAdapter.applySignFonts(lineBox);
                        LinearLayout.LayoutParams boxParams =
                                new LinearLayout.LayoutParams(
                                        ViewGroup.LayoutParams.WRAP_CONTENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT);
                        boxParams.setMarginEnd(pad);
                        lineBox.setLayoutParams(boxParams);
                        row.addView(lineBox);
                        LinearLayout texts = new LinearLayout(MainActivity.this);
                        texts.setOrientation(LinearLayout.VERTICAL);
                        texts.setLayoutParams(new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        boolean rtl = getResources().getConfiguration()
                                .getLayoutDirection()
                                == View.LAYOUT_DIRECTION_RTL;
                        String arrow = rtl ? " \u2190 " : " \u2192 ";
                        String route = "";
                        if (option.origin != null
                                && !option.origin.isEmpty()
                                && option.destination != null
                                && !option.destination.isEmpty()) {
                            boolean citiesDiffer =
                                    option.originCity != null
                                    && option.destinationCity != null
                                    && !option.originCity.equals(
                                            option.destinationCity);
                            route = localizedName(option.origin, null)
                                    + (citiesDiffer ? ", "
                                            + localizedName(
                                                    option.originCity, null)
                                            : "")
                                    + arrow
                                    + localizedName(option.destination,
                                            null)
                                    + (citiesDiffer ? ", "
                                            + localizedName(
                                                    option.destinationCity,
                                                    null)
                                            : "");
                        } else if (option.destination != null
                                && !option.destination.isEmpty()) {
                            route = getString(R.string.towards) + " "
                                    + localizedName(option.destination,
                                            null);
                        }
                        if (!route.isEmpty()) {
                            TextView routeView =
                                    new TextView(MainActivity.this);
                            routeView.setTypeface(dialogFont);
                            routeView.setTextSize(20);
                            routeView.setTextColor(value.data);
                            routeView.setText(route);
                            SignAdapter.applySignFonts(routeView);
                            texts.addView(routeView);
                        }
                        if (option.operator != null
                                && !option.operator.isEmpty()) {
                            TextView operatorView =
                                    new TextView(MainActivity.this);
                            operatorView.setTypeface(dialogFont);
                            operatorView.setTextSize(16);
                            operatorView.setTextColor(value.data);
                            operatorView.setAlpha(0.75f);
                            operatorView.setText(localizedName(
                                    option.operator, null));
                            SignAdapter.applySignFonts(operatorView);
                            texts.addView(operatorView);
                        }
                        row.addView(texts);
                        row.setAlpha(picked ? 1f : 0.85f);
                        return row;
                    }
                };
        lvLineOptions.setAdapter(lineOptionsAdapter);
        lvLineOptions.setOnItemClickListener((parent, view, position, id) -> {
            String line = lineOptions.get(position).line;
            if (!pickedLines.remove(line)) {
                pickedLines.add(line);
            }
            etLineNumber.setText(String.join(", ", pickedLines));
            lineOptionsAdapter.notifyDataSetChanged();
        });
        java.util.function.Consumer<String> loadStationLines = station -> {
            if (!StopSearch.isNumeric(station)) {
                showDialogError(tvStatus,
                        R.string.choose_station_from_list);
                return;
            }
            int generation = ++linesGeneration[0];
            pickedLines.clear();
            pickedLines.addAll(SignData.parseLinesInput(
                    etLineNumber.getText().toString()));
            TypedValue statusColor = new TypedValue();
            getTheme().resolveAttribute(
                    R.attr.signCardText, statusColor, true);
            tvStatus.setTextColor(statusColor.data);
            tvStatus.setText(R.string.loading_lines);
            SignAdapter.applySignFonts(tvStatus);
            tvStatus.setVisibility(View.VISIBLE);
            executor.execute(() -> {
                List<StationLines.Option> found = null;
                try {
                    found = StationLines.fetch(station);
                } catch (Exception ignored) {
                    // Honest error below; manual typing still works.
                }
                List<StationLines.Option> result = found;
                runOnUiThread(() -> {
                    if (generation != linesGeneration[0]
                            || !station.equals(etStationNumber.getText()
                            .toString().trim())) {
                        return;
                    }
                    if (result == null) {
                        lvLineOptions.setVisibility(View.GONE);
                        showDialogError(tvStatus,
                                R.string.lines_load_failed_manual);
                        return;
                    }
                    if (result.isEmpty()) {
                        lvLineOptions.setVisibility(View.GONE);
                        showDialogError(tvStatus,
                                R.string.no_lines_found_manual);
                        return;
                    }
                    lineOptions.clear();
                    lineOptions.addAll(result);
                    lineOptionsStation[0] = station;
                    lineOptionsAdapter.notifyDataSetChanged();
                    lvLineOptions.setVisibility(View.VISIBLE);
                    tvStatus.setText(R.string.choose_lines_hint);
                    SignAdapter.applySignFonts(tvStatus);
                    tvStatus.setVisibility(View.VISIBLE);
                });
            });
        };
        btnChooseLines.setOnClickListener(v -> loadStationLines.accept(
                etStationNumber.getText().toString().trim()));
        etLineNumber.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start,
                                          int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start,
                                      int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                // Ticks mirror the field, typed or picked alike.
                pickedLines.clear();
                pickedLines.addAll(SignData.parseLinesInput(
                        editable.toString()));
                lineOptionsAdapter.notifyDataSetChanged();
            }
        });

        List<StopSearch.Stop> suggestions = new ArrayList<>();
        // Direction of the typed line at each suggested stop, filled
        // in asynchronously; key is stop code + line.
        Map<String, String> directions = directionCache;
        boolean[] applyingSelection = {false};
        // Choosing a stop, from the suggestion row or from tapping
        // the pin on its map: fill the code, close the list.
        java.util.function.Consumer<StopSearch.Stop> selectStop = stop -> {
            applyingSelection[0] = true;
            etStationNumber.setText(stop.code);
            etStationNumber.setSelection(stop.code.length());
            applyingSelection[0] = false;
            lvSuggestions.setVisibility(View.GONE);
            tvStatus.setText(localizedName(stop.name, null) + (stop.city == null || stop.city.isEmpty() ? "" : " · " + localizedName(stop.city, null))); SignAdapter.applySignFonts(tvStatus);
            tvStatus.setVisibility(View.VISIBLE);
            // Show every line at this station for picking; the
            // line field above still accepts manual typing.
            loadStationLines.accept(stop.code);
        };
        ArrayAdapter<StopSearch.Stop> suggestionsAdapter =
                new ArrayAdapter<StopSearch.Stop>(this,
                        android.R.layout.simple_list_item_1, suggestions) {
                    @Override
                    public View getView(int position, View convertView,
                                        ViewGroup parent) {
                        StopSearch.Stop stop = getItem(position);
                        TypedValue value = new TypedValue();
                        getTheme().resolveAttribute(
                                R.attr.signCardText, value, true);
                        LinearLayout row = new LinearLayout(MainActivity.this);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                        int pad = (int) (10 * getResources()
                                .getDisplayMetrics().density);
                        row.setPadding(pad, pad / 2, pad, pad / 2);
                        LinearLayout texts = new LinearLayout(MainActivity.this);
                        texts.setOrientation(LinearLayout.VERTICAL);
                        texts.setLayoutParams(new LinearLayout.LayoutParams(
                                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                        TextView title = new TextView(MainActivity.this);
                        title.setTypeface(dialogFont);
                        title.setTextSize(20);
                        title.setTextColor(value.data);
                        title.setText(localizedName(stop.name, null)
                                + " · " + stop.code);
                        SignAdapter.applySignFonts(title);
                        texts.addView(title);
                        String sub = suggestionSubText(stop,
                                directions.get(stop.code + "|" + currentTypedLine(etLineNumber)));
                        if (!sub.isEmpty()) {
                            TextView subView = new TextView(MainActivity.this);
                            subView.setTypeface(dialogFont);
                            subView.setTextSize(16);
                            subView.setTextColor(value.data);
                            subView.setAlpha(0.75f);
                            subView.setText(sub);
                            SignAdapter.applySignFonts(subView);
                            texts.addView(subView);
                        }
                        row.addView(texts);
                        if (stop.hasLocation()) {
                            Button mapButton = new Button(MainActivity.this);
                            mapButton.setText(getString(R.string.map));
                            mapButton.setTypeface(dialogFont);
                            mapButton.setTextSize(16);
                            mapButton.setFocusable(false);
                            mapButton.setOnClickListener(v -> openStopMap(stop,
                                    () -> selectStop.accept(stop)));
                            row.addView(mapButton);
                        }
                        return row;
                    }
                };
        lvSuggestions.setAdapter(suggestionsAdapter);

        // Generation counter: stale search results never overwrite newer ones.
        int[] searchGeneration = {0};
        Runnable[] pendingSearch = {null};

        lvSuggestions.setOnItemClickListener((parent, view, position, id) ->
                selectStop.accept(suggestions.get(position)));

        // Full station map: browse the area, tap a station, and it
        // lands in the station field exactly like a suggestion tap.
        btnChooseOnMap.setOnClickListener(v -> openStationMap(
                currentTypedLine(etLineNumber),
                etStationNumber.getText().toString().trim(),
                selectStop));

        etStationNumber.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start,
                                          int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start,
                                      int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable editable) {
                if (applyingSelection[0]) {
                    return;
                }
                String query = editable.toString().trim();
                linesGeneration[0]++;
                lineOptions.clear();
                lineOptionsStation[0] = null;
                lvLineOptions.setVisibility(View.GONE);
                int generation = ++searchGeneration[0];
                if (pendingSearch[0] != null) {
                    handler.removeCallbacks(pendingSearch[0]);
                }
                // A plain number is a stop code typed directly: no search.
                if (query.length() < 2 || StopSearch.isNumeric(query)) {
                    lvSuggestions.setVisibility(View.GONE);
                    tvStatus.setVisibility(View.GONE);
                    return;
                }
                List<String> typedLines = SignData.parseLinesInput(
                        etLineNumber.getText().toString());
                String typedLine = typedLines.isEmpty()
                        ? "" : typedLines.get(0);
                pendingSearch[0] = () -> searchStops(query, typedLine,
                        generation, searchGeneration, suggestions,
                        suggestionsAdapter, lvSuggestions, tvStatus,
                        directions);
                // Short debounce so typing does not fire a search per letter.
                handler.postDelayed(pendingSearch[0], 350);
            }
        });

        btnDialogAdd.setOnClickListener(v -> {
            List<String> lines = SignData.parseLinesInput(
                    etLineNumber.getText().toString());
            String station = etStationNumber.getText().toString().trim();
            if (lines.isEmpty() || station.isEmpty()) {
                showDialogError(tvStatus, R.string.enter_line_and_station);
                return;
            }
            if (!StopSearch.isNumeric(station)) {
                showDialogError(tvStatus, R.string.choose_station_from_list);
                return;
            }
            // Show what was picked, line by line with its direction
            // at this station, before anything is added. Confirm
            // adds, change returns to this form as it stands, and
            // cancel-everything closes both dialogs. When the
            // options on hand are not this station's (typed by
            // hand, or the picker never loaded), load them first
            // so the summary shows real directions instead of
            // "unknown" or a previous station's.
            if (!station.equals(lineOptionsStation[0])) {
                tvStatus.setText(R.string.loading_lines);
                SignAdapter.applySignFonts(tvStatus);
                tvStatus.setVisibility(View.VISIBLE);
                executor.execute(() -> {
                    List<StationLines.Option> found = null;
                    try {
                        found = StationLines.fetch(station);
                    } catch (Exception ignored) {
                        // Summary still shows, direction unknown.
                    }
                    List<StationLines.Option> result = found;
                    runOnUiThread(() -> {
                        // Mark the attempt either way, so a failed
                        // load shows the summary once with unknown
                        // directions instead of retrying forever.
                        lineOptions.clear();
                        if (result != null) {
                            lineOptions.addAll(result);
                        }
                        lineOptionsStation[0] = station;
                        btnDialogAdd.performClick();
                    });
                });
                return;
            }
            showConfirmLines(lines, station, lineOptions,
                    () -> {
                        // Non-blocking: close at once and let the
                        // new sign load in the list, so arriving
                        // buses stay visible. Validation runs in
                        // the background; a failure lands as an
                        // error state on the sign itself.
                        SignData newSign = new SignData(lines, station);
                        signDataList.add(newSign);
                        saveData();
                        adapter.notifyDataSetChanged();
                        dialogHolder[0].dismiss();
                        validateAndRefresh(newSign);
                    },
                    () -> dialogHolder[0].dismiss());
        });

        // Sign frame around the form, like every other dialog.
        dialogHolder[0] = SignDialog.wrapTall(this, dialogView);
    }

    /**
     * Confirmation list: every picked line with the direction it
     * runs at this station (both, when the line stops here in
     * both directions), then confirm / change / cancel-all.
     * Change only closes this list, leaving the add form intact.
     */
    private void showConfirmLines(List<String> lines, String station,
                                  List<StationLines.Option> options,
                                  Runnable onConfirm,
                                  Runnable onCancelAll) {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (14 * density);
        Typeface font = SignAdapter.hebrewTypeface(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText(R.string.confirm_lines_title);
        title.setTextSize(26);
        title.setTypeface(font);
        title.setTextColor(SignDialog.color(this,
                R.attr.signCardTextSquare));
        title.setBackgroundColor(SignDialog.color(this,
                R.attr.signCardSecond));
        title.setPadding(pad, pad / 2, pad, pad / 2);
        SignAdapter.applySignFonts(title);
        layout.addView(title);
        android.widget.ScrollView scroll =
                new android.widget.ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        for (String line : lines) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, pad / 2, 0, pad / 2);
            TextView lineBox = new TextView(this);
            lineBox.setTypeface(font);
            lineBox.setTextSize(26);
            lineBox.setGravity(android.view.Gravity.CENTER);
            lineBox.setTextColor(SignDialog.color(this,
                    R.attr.signCardTextSquare));
            lineBox.setBackgroundColor(SignDialog.color(this,
                    R.attr.signCardSecond));
            lineBox.setMinWidth((int) (64 * density));
            lineBox.setPadding(pad / 2, pad / 4, pad / 2, pad / 4);
            lineBox.setText(line);
            SignAdapter.applySignFonts(lineBox);
            LinearLayout.LayoutParams boxParams =
                    new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
            boxParams.setMarginEnd(pad);
            lineBox.setLayoutParams(boxParams);
            row.addView(lineBox);
            TextView direction = new TextView(this);
            direction.setTypeface(font);
            direction.setTextSize(20);
            direction.setTextColor(SignDialog.color(this,
                    R.attr.signCardText));
            direction.setText(confirmDirectionText(line, options));
            SignAdapter.applySignFonts(direction);
            row.addView(direction);
            list.addView(row);
        }
        scroll.addView(list);
        // The list scrolls in the middle; the buttons below stay
        // fixed and visible however many lines were picked.
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        layout.addView(scroll);
        android.app.Dialog[] holder = new android.app.Dialog[1];
        Button confirm = new Button(this);
        confirm.setText(R.string.confirm_add_sign);
        confirm.setTypeface(font);
        confirm.setTextSize(28);
        confirm.setMinHeight((int) (76 * density));
        confirm.setTextColor(SignDialog.color(this,
                R.attr.signCardTextSquare));
        confirm.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(
                        SignDialog.color(this,
                                R.attr.signCardSecond)));
        SignAdapter.applySignFonts(confirm);
        confirm.setOnClickListener(v -> {
            holder[0].dismiss();
            onConfirm.run();
        });
        layout.addView(confirm);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button change = new Button(this);
        change.setText(R.string.change_selection);
        change.setTypeface(font);
        change.setTextSize(22);
        change.setMinHeight((int) (64 * density));
        change.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        SignAdapter.applySignFonts(change);
        change.setOnClickListener(v -> holder[0].dismiss());
        buttons.addView(change);
        Button cancelAll = new Button(this);
        cancelAll.setText(R.string.cancel_all);
        cancelAll.setTypeface(font);
        cancelAll.setTextSize(22);
        cancelAll.setMinHeight((int) (64 * density));
        cancelAll.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        SignAdapter.applySignFonts(cancelAll);
        cancelAll.setOnClickListener(v -> {
            holder[0].dismiss();
            onCancelAll.run();
        });
        buttons.addView(cancelAll);
        layout.addView(buttons);
        holder[0] = SignDialog.wrapTall(this, layout);
    }

    /** "Towards X" (both directions when both stop here). */
    private String confirmDirectionText(
            String line, List<StationLines.Option> options) {
        List<String> destinations =
                StationLines.destinationsFor(line, options);
        if (destinations.isEmpty()) {
            return getString(R.string.direction_unknown);
        }
        StringBuilder text = new StringBuilder();
        for (String destination : destinations) {
            if (text.length() > 0) {
                text.append("\n");
            }
            text.append(getString(R.string.towards)).append(' ')
                    .append(localizedName(destination, null));
        }
        return text.toString();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST
                && pendingLocationAction != null) {
            Runnable action = pendingLocationAction;
            pendingLocationAction = null;
            // Granted or refused, the map carries on either way.
            action.run();
        }
    }

    /**
     * Feeds the station map the "you are here" dot. Asks for the
     * coarse location permission once; a refusal (or no fix)
     * leaves the map exactly as it was, with a quiet note, and
     * never blocks choosing a station.
     */
    private void startMyLocation(TileMapView map, TextView info,
                                 android.app.Dialog[] holder,
                                 boolean[] userMoved,
                                 boolean[] centeredOnPreferred) {
        if (holder[0] == null || !holder[0].isShowing()) {
            return;
        }
        if (checkSelfPermission(Manifest.permission
                .ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            pendingLocationAction = () -> startMyLocation(map, info,
                    holder, userMoved, centeredOnPreferred);
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST);
            return;
        }
        LocationManager manager = (LocationManager)
                getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) {
            return;
        }
        boolean[] centeredOnMe = {false};
        LocationListener listener = location -> {
            if (holder[0] == null || !holder[0].isShowing()) {
                return;
            }
            map.setMyLocation(location.getLatitude(),
                    location.getLongitude(),
                    location.hasAccuracy()
                            ? location.getAccuracy() : 0f);
            if (!centeredOnMe[0] && !userMoved[0]
                    && !centeredOnPreferred[0]) {
                centeredOnMe[0] = true;
                map.zoomTo(location.getLatitude(),
                        location.getLongitude(), 16.0, false);
            }
        };
        boolean anyProvider = false;
        for (String provider : manager.getProviders(true)) {
            try {
                Location last = manager.getLastKnownLocation(provider);
                if (last != null) {
                    listener.onLocationChanged(last);
                }
                manager.requestLocationUpdates(provider, 5_000, 10f,
                        listener, Looper.getMainLooper());
                anyProvider = true;
            } catch (SecurityException | IllegalArgumentException e) {
                // Coarse permission cannot use every provider;
                // the ones it can use are enough for a dot.
            }
        }
        if (!anyProvider) {
            info.setText(R.string.location_off_hint);
            SignAdapter.applySignFonts(info);
        }
        holder[0].setOnDismissListener(d -> {
            try {
                manager.removeUpdates(listener);
            } catch (RuntimeException ignored) {
                // Nothing to remove is fine.
            }
        });
    }

    /** City · direction line under a suggested stop. */
    private String suggestionSubText(StopSearch.Stop stop, String direction) {
        StringBuilder sub = new StringBuilder();
        if (stop.city != null && !stop.city.isEmpty()) {
            sub.append(localizedName(stop.city, null));
        }
        // No street here: deriving it from the part after the slash
        // in the stop name was wrong and misleading, and a real
        // reverse lookup per suggestion would slow the search.
        if (direction != null && !direction.isEmpty()) {
            if (sub.length() > 0) {
                sub.append(" · ");
            }
            sub.append(getString(R.string.towards)).append(' ')
                    .append(direction);
        }
        return sub.toString();
    }

    /**
     * Small embedded map inside the app: OpenStreetMap tiles drawn
     * in code with the stop pinned, no key and no external site.
     * Drag to move, pinch or double-tap to zoom; tapping the pin
     * chooses the stop exactly like tapping its suggestion row.
     * The map is padded inside the card and clips to its bounds,
     * so it never spills past the card edges.
     */
    private void openStopMap(StopSearch.Stop stop, Runnable onPinTap) {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (12 * density);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(this);
        title.setText(localizedName(stop.name, null) + " · " + stop.code);
        title.setTextSize(20);
        title.setTypeface(SignAdapter.hebrewTypeface(this));
        title.setPadding(0, 0, 0, pad / 2);
        layout.addView(title);
        android.app.Dialog[] holder = new android.app.Dialog[1];
        TileMapView map = new TileMapView(this, stop.lat, stop.lon, () -> {
            holder[0].dismiss();
            if (onPinTap != null) {
                onPinTap.run();
            }
        });
        int mapPx = (int) (240 * density);
        LinearLayout.LayoutParams mapParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, mapPx);
        map.setLayoutParams(mapParams);
        android.graphics.drawable.GradientDrawable mapFrame =
                new android.graphics.drawable.GradientDrawable();
        mapFrame.setStroke((int) (3 * density),
                SignDialog.color(this, R.attr.signCardText));
        map.setBackground(mapFrame);
        map.setContentDescription(
                localizedName(stop.name, null) + " · " + stop.code);
        layout.addView(map);
        TextView hint = new TextView(this);
        hint.setText(R.string.map_hint);
        hint.setTypeface(SignAdapter.hebrewTypeface(this));
        hint.setTextSize(15);
        hint.setPadding(0, pad / 2, 0, pad / 2);
        SignAdapter.applySignFonts(hint);
        layout.addView(hint);
        Button close = new Button(this);
        close.setText(R.string.cancel);
        close.setTypeface(SignAdapter.hebrewTypeface(this));
        close.setOnClickListener(v -> holder[0].dismiss());
        layout.addView(close);
        holder[0] = SignDialog.wrap(this, layout);
    }

    private static StopSearch.Stop findStopByCode(
            List<StopSearch.Stop> stops, String code) {
        if (stops == null || code == null || code.isEmpty()) {
            return null;
        }
        for (StopSearch.Stop stop : stops) {
            if (code.equals(stop.code) && stop.hasLocation()) {
                return stop;
            }
        }
        return null;
    }

    /**
     * Where the full station map opens: the station already typed in
     * the add-sign dialog, else the first existing sign's station,
     * else null (the caller falls back to Jerusalem). No location
     * permission is involved.
     */
    private StopSearch.Stop preferredMapCenter(
            List<StopSearch.Stop> stops, String typedStationCode) {
        if (StopSearch.isNumeric(typedStationCode)) {
            StopSearch.Stop typed = findStopByCode(stops, typedStationCode);
            if (typed != null) {
                return typed;
            }
        }
        for (SignData sign : signDataList) {
            StopSearch.Stop stop = findStopByCode(stops, sign.stopCode);
            if (stop != null) {
                return stop;
            }
        }
        return null;
    }

    /**
     * Full station map: every station in the visible area, from the
     * same cached stop list the name search uses. Dragging or
     * zooming refreshes the markers; when too many stations are in
     * view they collapse into numbered clusters (tap one to zoom
     * in). Tapping a station shows its name, number and city (plus
     * the typed line's direction, fetched for that one station), and
     * the choose button fills the add-sign dialog's station field
     * exactly like tapping a search suggestion.
     */
    private void openStationMap(String typedLine, String typedStationCode,
                                java.util.function.Consumer<StopSearch.Stop>
                                        selectStop) {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (12 * density);
        Typeface font = SignAdapter.hebrewTypeface(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        layout.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(R.string.choose_on_map);
        title.setTextSize(22);
        title.setTypeface(font);
        title.setTextColor(SignDialog.color(this,
                R.attr.signCardTextSquare));
        title.setBackgroundColor(SignDialog.color(this,
                R.attr.signCardSecond));
        title.setPadding(pad, pad / 2, pad, pad / 2);
        SignAdapter.applySignFonts(title);
        layout.addView(title);

        TextView info = new TextView(this);
        info.setText(cachedStops == null
                ? R.string.loading_stops : R.string.map_station_hint);
        info.setTextSize(18);
        info.setTypeface(font);
        info.setTextColor(SignDialog.color(this, R.attr.signCardText));
        info.setMinLines(2);
        info.setPadding(0, pad / 2, 0, pad / 2);
        SignAdapter.applySignFonts(info);

        Button choose = new Button(this);
        choose.setText(R.string.choose_this_station);
        choose.setTypeface(font);
        choose.setTextSize(24);
        choose.setMinHeight((int) (72 * density));
        choose.setTextColor(SignDialog.color(this,
                R.attr.signCardTextSquare));
        choose.setBackgroundTintList(android.content.res.ColorStateList
                .valueOf(SignDialog.color(this, R.attr.signCardSecond)));
        choose.setEnabled(false);
        choose.setAlpha(0.45f);
        SignAdapter.applySignFonts(choose);

        android.app.Dialog[] holder = new android.app.Dialog[1];
        TileMapView[] mapHolder = new TileMapView[1];
        StopSearch.Stop[] selected = {null};
        List<StopSearch.Stop>[] allStops = new List[1];
        StationMapLogic.Bounds[] lastBounds = {null};
        boolean[] userMoved = {false};

        // Redraw the markers for the area now on screen, and keep
        // the hint line honest about what a tap will do.
        Runnable refreshMarkers = () -> {
            if (allStops[0] == null || lastBounds[0] == null
                    || mapHolder[0] == null) {
                return;
            }
            List<StationMapLogic.Marker> markers =
                    StationMapLogic.markers(allStops[0], lastBounds[0]);
            mapHolder[0].setMarkers(markers,
                    selected[0] == null ? null : selected[0].code);
            if (selected[0] == null) {
                boolean anyCluster = false;
                for (StationMapLogic.Marker marker : markers) {
                    anyCluster |= marker.isCluster();
                }
                info.setText(markers.isEmpty()
                        ? R.string.map_no_stations_here
                        : anyCluster ? R.string.map_cluster_hint
                        : R.string.map_station_hint);
                SignAdapter.applySignFonts(info);
            }
        };

        java.util.function.Consumer<StopSearch.Stop> selectFromMap = stop -> {
            selected[0] = stop;
            if (mapHolder[0] != null) {
                mapHolder[0].setSelectedStopCode(stop.code);
            }
            choose.setEnabled(true);
            choose.setAlpha(1f);
            String direction = typedLine.isEmpty() ? null
                    : directionCache.get(stop.code + "|" + typedLine);
            showMapSelection(info, stop, direction);
            if (!typedLine.isEmpty() && direction == null) {
                // Direction for this one tapped station only, the
                // same lazy fetch the suggestions use; a failure
                // just leaves name, number and city showing.
                directionExecutor.execute(() -> {
                    try {
                        ProviderResult result =
                                new CurlbusProvider().fetch(stop.code, typedLine);
                        for (Arrival arrival : result.arrivals) {
                            String dest = cleanDestination(localizedName(
                                    arrival.destination,
                                    arrival.destinationEn));
                            if (!dest.isEmpty()) {
                                directionCache.put(
                                        stop.code + "|" + typedLine, dest);
                                runOnUiThread(() -> {
                                    if (selected[0] == stop
                                            && holder[0] != null
                                            && holder[0].isShowing()) {
                                        showMapSelection(info, stop, dest);
                                    }
                                });
                                break;
                            }
                        }
                    } catch (Exception ignored) {
                        // Direction is a hint, never a blocker.
                    }
                });
            }
        };

        StopSearch.Stop preferred = preferredMapCenter(cachedStops,
                typedStationCode);
        boolean[] centeredOnPreferred = {preferred != null};
        double centerLat = preferred != null ? preferred.lat : 31.7683;
        double centerLon = preferred != null ? preferred.lon : 35.2137;
        TileMapView map = new TileMapView(this, centerLat, centerLon,
                preferred != null ? 16.0 : 15.0,
                new TileMapView.MapListener() {
                    @Override
                    public void onViewportChanged(
                            StationMapLogic.Bounds bounds, double zoom,
                            boolean userGesture) {
                        lastBounds[0] = bounds;
                        if (userGesture) {
                            userMoved[0] = true;
                        }
                        refreshMarkers.run();
                    }

                    @Override
                    public void onMarkerTap(StationMapLogic.Marker marker,
                                            double tapLat, double tapLon) {
                        if (!marker.isCluster()) {
                            selectFromMap.accept(marker.stop());
                        } else if (mapHolder[0].getZoomLevel()
                                < TileMapView.MAX_ZOOM - 0.5) {
                            mapHolder[0].zoomTo(marker.lat, marker.lon,
                                    Math.min(TileMapView.MAX_ZOOM,
                                            mapHolder[0].getZoomLevel()
                                                    + 1.5),
                                    true);
                        } else {
                            // Stops at nearly the same spot cannot
                            // separate any further; take the one
                            // nearest the tap.
                            StopSearch.Stop nearest =
                                    StationMapLogic.nearest(marker.stops,
                                            tapLat, tapLon);
                            if (nearest != null) {
                                selectFromMap.accept(nearest);
                            }
                        }
                    }
                });
        mapHolder[0] = map;
        // About half the screen, leaving room for the title, the
        // station line and the buttons even in landscape.
        int screenPx = getResources().getDisplayMetrics().heightPixels;
        int mapPx = Math.max((int) (150 * density),
                Math.min((int) (560 * density),
                        Math.min((int) (screenPx * 0.52f),
                                screenPx - (int) (260 * density))));
        map.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, mapPx));
        android.graphics.drawable.GradientDrawable mapFrame =
                new android.graphics.drawable.GradientDrawable();
        mapFrame.setStroke((int) (3 * density),
                SignDialog.color(this, R.attr.signCardText));
        map.setBackground(mapFrame);
        map.setContentDescription(getString(R.string.choose_on_map));
        layout.addView(map);
        layout.addView(info);
        layout.addView(choose);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button zoomOut = new Button(this);
        zoomOut.setText("−");
        zoomOut.setTextSize(22);
        zoomOut.setContentDescription(getString(R.string.zoom_out));
        zoomOut.setOnClickListener(v -> map.zoomByStep(-1));
        buttons.addView(zoomOut);
        Button zoomIn = new Button(this);
        zoomIn.setText("+");
        zoomIn.setTextSize(22);
        zoomIn.setContentDescription(getString(R.string.zoom_in));
        zoomIn.setOnClickListener(v -> map.zoomByStep(1));
        buttons.addView(zoomIn);
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(spacer);
        Button cancel = new Button(this);
        cancel.setText(R.string.cancel);
        cancel.setTypeface(font);
        SignAdapter.applySignFonts(cancel);
        cancel.setOnClickListener(v -> holder[0].dismiss());
        buttons.addView(cancel);
        layout.addView(buttons);

        choose.setOnClickListener(v -> {
            if (selected[0] != null) {
                holder[0].dismiss();
                selectStop.accept(selected[0]);
            }
        });

        holder[0] = SignDialog.wrap(this, layout);
        startMyLocation(map, info, holder, userMoved,
                centeredOnPreferred);

        // Stop list (cached after the first search, downloaded once
        // otherwise). Until it lands the map itself still moves.
        executor.execute(() -> {
            try {
                List<StopSearch.Stop> stops = loadStops();
                runOnUiThread(() -> {
                    if (holder[0] == null || !holder[0].isShowing()) {
                        return;
                    }
                    allStops[0] = stops;
                    StopSearch.Stop latePreferred = userMoved[0]
                            || centeredOnPreferred[0] ? null
                            : preferredMapCenter(stops, typedStationCode);
                    if (latePreferred != null) {
                        centeredOnPreferred[0] = true;
                        // Notifies the viewport, which draws markers.
                        map.zoomTo(latePreferred.lat, latePreferred.lon,
                                16.0, false);
                    } else {
                        refreshMarkers.run();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (holder[0] != null && holder[0].isShowing()
                            && selected[0] == null) {
                        info.setText(R.string.no_connection_search);
                        SignAdapter.applySignFonts(info);
                    }
                });
            }
        });
    }

    /** Name · number, then city · direction, for the tapped station. */
    private void showMapSelection(TextView info, StopSearch.Stop stop,
                                  String direction) {
        StringBuilder text = new StringBuilder()
                .append(localizedName(stop.name, null))
                .append(" · ").append(stop.code);
        String sub = suggestionSubText(stop, direction);
        if (!sub.isEmpty()) {
            text.append('\n').append(sub);
        }
        info.setText(text.toString());
        SignAdapter.applySignFonts(info);
    }

    private static String currentTypedLine(EditText field) {
        List<String> lines = SignData.parseLinesInput(
                field.getText().toString());
        return lines.isEmpty() ? "" : lines.get(0);
    }

    /** Clean destination: no /disembarking, no -city-#n codes. */
    static String cleanDestination(String dest) {
        if (dest == null) {
            return "";
        }
        String clean = dest.split("/")[0].trim();
        clean = clean.replaceAll("-[^-]*-#\\d+$", "")
                .replaceAll("-#\\d+$", "")
                .replaceAll("-\\d+$", "").trim();
        return clean;
    }

    /**
     * Fills in the direction (destination) of the typed line at each
     * suggested stop, so duplicate stop names can be told apart.
     * Best effort: a stop whose direction cannot be loaded simply
     * shows city and street.
     */
    private void enrichDirections(List<StopSearch.Stop> results, String line,
                                  Map<String, String> directions,
                                  ArrayAdapter<StopSearch.Stop> adapter) {
        if (line == null || line.isEmpty()) {
            return;
        }
        for (StopSearch.Stop stop : results) {
            String key = stop.code + "|" + line;
            if (directions.containsKey(key)) {
                continue; // cached: already shown, no wait
            }
            directionExecutor.execute(() -> {
                try {
                    ProviderResult result = new CurlbusProvider().fetch(stop.code, line);
                    for (Arrival arrival : result.arrivals) {
                        String dest = cleanDestination(localizedName(
                                arrival.destination, arrival.destinationEn));
                        if (!dest.isEmpty()) {
                            directions.put(key, dest);
                            runOnUiThread(adapter::notifyDataSetChanged);
                            break;
                        }
                    }
                    directions.putIfAbsent(key, "");
                } catch (Exception ignored) {
                    directions.putIfAbsent(key, "");
                    // Direction is a hint, never a blocker.
                }
            });
        }
    }

    /**
     * Sign-style thinking squares beside a status text while a stop
     * search runs. Returns a runnable that stops the animation.
     * A stale generation stops it on its own.
     */
    private Runnable startThinking(TextView statusView, int baseRes,
                                   int generation,
                                   int[] searchGeneration) {
        String base = getString(baseRes);
        String[] frames = {"\u25A0 \u25A1 \u25A1",
                "\u25A1 \u25A0 \u25A1", "\u25A1 \u25A1 \u25A0"};
        int[] frame = {0};
        boolean[] stopped = {false};
        Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (stopped[0] || generation != searchGeneration[0]) {
                return;
            }
            statusView.setText(frames[frame[0] % frames.length]
                    + "  " + base);
            SignAdapter.applySignFonts(statusView);
            frame[0]++;
            handler.postDelayed(tick[0], 280);
        };
        tick[0].run();
        return () -> {
            stopped[0] = true;
            handler.removeCallbacks(tick[0]);
        };
    }

    private void searchStops(String query, String typedLine, int generation,
                             int[] searchGeneration,
                             List<StopSearch.Stop> suggestions,
                             ArrayAdapter<StopSearch.Stop> adapter,
                             ListView listView, TextView statusView,
                             Map<String, String> directions) {
        // Thinking animation in sign style: three squares lighting
        // up in turn next to the searching text. It runs on the UI
        // handler only, so it never slows the search itself, and it
        // stops the moment results, no-results or an error land.
        Runnable stopThinking = startThinking(statusView,
                cachedStops == null
                        ? R.string.loading_stops : R.string.searching,
                generation, searchGeneration);
        statusView.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            try {
                List<StopSearch.Stop> stops = loadStops();
                List<StopSearch.Stop> results = StopSearch.search(stops, query);
                runOnUiThread(() -> {
                    stopThinking.run();
                    if (generation != searchGeneration[0]) {
                        return; // A newer query superseded this one.
                    }
                    suggestions.clear();
                    suggestions.addAll(results);
                    adapter.notifyDataSetChanged();
                    listView.setVisibility(results.isEmpty()
                            ? View.GONE : View.VISIBLE);
                    if (results.isEmpty()) {
                        statusView.setText(R.string.no_stops_found);
                        statusView.setVisibility(View.VISIBLE);
                    } else {
                        statusView.setVisibility(View.GONE);
                        enrichDirections(results, typedLine, directions,
                                adapter);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    stopThinking.run();
                    if (generation != searchGeneration[0]) {
                        return;
                    }
                    listView.setVisibility(View.GONE);
                    statusView.setText(R.string.no_connection_search);
                    statusView.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    /**
     * Full stop list from Open Bus, cached on disk. Fast paths:
     * a disk cache of any age is shown at once and refreshed in the
     * background when older than a week (stale-while-revalidate),
     * and a cold download fetches the four pages in parallel
     * instead of one after another (measured ~15s sequential,
     * ~4s parallel against the live API). Prefetched at launch.
     */
    private List<StopSearch.Stop> loadStops() throws Exception {
        if (cachedStops != null) {
            return cachedStops;
        }
        synchronized (this) {
            if (cachedStops != null) {
                return cachedStops;
            }
            File cacheFile = new File(getFilesDir(), "stops_cache.json");
            SharedPreferences prefs =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            long fetchedAt = safeLong(prefs, "StopsFetchedAt", 0);
            boolean fresh = System.currentTimeMillis() - fetchedAt
                    < 7L * 24 * 60 * 60 * 1000;
            if (cacheFile.exists()) {
                try {
                    String json = new String(Files.readAllBytes(
                            cacheFile.toPath()), StandardCharsets.UTF_8);
                    List<StopSearch.Stop> stops = StopSearch.parseStops(json);
                    boolean anyLocation = false;
                    for (StopSearch.Stop stop : stops) {
                        anyLocation |= stop.hasLocation();
                    }
                    if (!stops.isEmpty() && anyLocation) {
                        cachedStops = stops;
                        if (!fresh) {
                            // Show the cached stops now, refresh
                            // quietly for next time.
                            executor.execute(() -> {
                                try {
                                    refreshStops(cacheFile, prefs);
                                } catch (Exception ignored) {
                                }
                            });
                        }
                        return stops;
                    }
                } catch (Exception ignored) {
                    // Corrupt cache: fall through and download again.
                }
            }
            return refreshStops(cacheFile, prefs);
        }
    }

    /** Downloads all stop pages in parallel and rewrites the cache. */
    private List<StopSearch.Stop> refreshStops(File cacheFile,
            SharedPreferences prefs) throws Exception {
        // ~30k stops today: four 10k pages. Fetch them together;
        // pages past the end simply come back short or empty.
        int pages = 4;
        ExecutorService pool = Executors.newFixedThreadPool(pages);
        try {
            List<Future<List<StopSearch.Stop>>> futures = new ArrayList<>();
            for (int i = 0; i < pages; i++) {
                final int offset = i * StopSearch.PAGE_SIZE;
                Callable<List<StopSearch.Stop>> task = () ->
                        StopSearch.parseStops(
                                HttpJsonClient.get(StopSearch.pageUrl(offset)));
                futures.add(pool.submit(task));
            }
            List<StopSearch.Stop> all = new ArrayList<>();
            for (Future<List<StopSearch.Stop>> future : futures) {
                all.addAll(future.get());
            }
            List<StopSearch.Stop> stops = StopSearch.dedupe(all);
            if (stops.isEmpty()) {
                throw new IOException("Empty stop list");
            }
            StringBuilder cacheJson = new StringBuilder("[");
            boolean first = true;
            Gson gson = new Gson();
            for (StopSearch.Stop stop : stops) {
                if (!first) {
                    cacheJson.append(',');
                }
                first = false;
                cacheJson.append(gson.toJson(stop));
            }
            cacheJson.append(']');
            try {
                Files.write(cacheFile.toPath(),
                        cacheJson.toString().getBytes(StandardCharsets.UTF_8));
                prefs.edit().putLong("StopsFetchedAt",
                        System.currentTimeMillis()).apply();
            } catch (IOException ignored) {
                // Search still works this session without the disk cache.
            }
            cachedStops = stops;
            return stops;
        } finally {
            pool.shutdown();
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void validateAndRefresh(SignData sign) {
        sign.state = SignData.State.LOADING;
        sign.errorMessage = null;
        adapter.notifyDataSetChanged();
        ArrivalsProvider provider = liveProvider;
        try {
        executor.execute(() -> {
            String error = null;
            String failedLine = null;
            // Lines validate in parallel: at night each check can
            // take seconds on the timetable source, and sequential
            // checks multiplied that by the line count.
            java.util.List<java.util.concurrent.Future<String[]>> checks =
                    new java.util.ArrayList<>();
            ExecutorService checkPool = Executors.newFixedThreadPool(
                    Math.max(1, Math.min(4, sign.lines().size())));
            for (String line : sign.lines()) {
                checks.add(checkPool.submit(() -> new String[]{line,
                        provider.validate(sign.stopCode, line)}));
            }
            checkPool.shutdown();
            for (java.util.concurrent.Future<String[]> check : checks) {
                try {
                    String[] r = check.get();
                    if (r[1] != null && error == null) {
                        error = r[1];
                        failedLine = r[0];
                    }
                } catch (Exception ignored) {
                }
            }
            if (error == null
                    || error.startsWith(ArrivalsProvider.NETWORK_ERROR_PREFIX)) {
                // Verified, or could not verify (offline): load arrivals;
                // the sign shows its own loading/error state either way.
                preloadLastBus(sign);
                runOnUiThread(() -> refreshSign(sign));
            } else {
                final String message = getString(R.string.line_error,
                        failedLine, translateValidationError(error));
                runOnUiThread(() -> {
                    sign.state = SignData.State.ERROR;
                    sign.errorMessage = message;
                    adapter.notifyDataSetChanged();
                    try {
                        SignDialog.showMessage(this, null, message,
                                getString(android.R.string.ok), null, null);
                    } catch (RuntimeException ignored) {
                    }
                });
            }
        });
        } catch (RuntimeException ignored) {
        }
    }

    /** Drops last-bus cache entries from previous service days. */
    private void pruneStaleLastBusCache() {
        try {
            SharedPreferences prefs =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String today = LastBus.serviceDayStart(
                    System.currentTimeMillis(),
                    OpenBusProvider.ISRAEL).toLocalDate().toString();
            SharedPreferences.Editor editor = null;
            for (String key : prefs.getAll().keySet()) {
                if (key.startsWith("LastBus|") && !key.contains(today)) {
                    if (editor == null) {
                        editor = prefs.edit();
                    }
                    editor.remove(key);
                }
            }
            if (editor != null) {
                editor.apply();
            }
        } catch (RuntimeException ignored) {
        }
    }

    private final Runnable pendingSave = this::saveData;

    /** Coalesces the burst of saves when many signs finish together. */
    private void saveDataSoon() {
        handler.removeCallbacks(pendingSave);
        handler.postDelayed(pendingSave, 800);
    }

    private void saveData() {
        try {
            SharedPreferences prefs =
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String json = new Gson().toJson(
                    new ArrayList<>(signDataList));
            prefs.edit().putString(KEY_DATA_LIST, json).apply();
        } catch (RuntimeException ignored) {
            // Saving must never crash the board.
        }
    }

    /**
     * Loads saved signs, migrating the legacy format
     * ({@code LineNumber}/{@code Station}/hard-coded rows) in place so
     * existing users keep their signs.
     */
    private void loadData() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String json = safeString(prefs, KEY_DATA_LIST, null);
        signDataList = new ArrayList<>();
        if (json == null) {
            return;
        }
        try {
            Gson gson = new Gson();
            JsonArray array = JsonParser.parseString(json).getAsJsonArray();
            boolean migrated = false;
            for (JsonElement element : array) {
              try {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                SignData sign;
                if (obj.has("LineNumber") || obj.has("Station")) {
                    sign = new SignData(
                            getString(obj, "LineNumber"),
                            getString(obj, "Station"));
                    migrated = true;
                } else {
                    sign = gson.fromJson(obj, SignData.class);
                }
                if (sign == null || !sign.sanitize()) {
                    // One broken saved sign is dropped; the rest
                    // of the board still loads.
                    continue;
                }
                // Cached times from a previous launch show only while
                // still reliable; stale ones are dropped here so they
                // cannot resurface if the device clock moves.
                sign.arrivals = Freshness.visibleArrivals(sign,
                        System.currentTimeMillis());
                sign.state = sign.arrivals.isEmpty()
                        ? SignData.State.LOADING : SignData.State.READY;
                signDataList.add(sign);
              } catch (RuntimeException ignored) {
                // Skip this sign only.
              }
            }
            if (migrated) {
                saveData();
            }
        } catch (RuntimeException e) {
            // Corrupt saved data should not crash the app on launch.
            signDataList = new ArrayList<>();
        }
    }

    private static String getString(JsonObject obj, String key) {
        JsonElement value = obj.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : null;
    }

    /**
     * Provider validation messages are English; translate the two known
     * shapes so the dialog speaks the interface language. Anything else
     * is shown as-is.
     */
    private String translateValidationError(String error) {
        java.util.regex.Matcher stop = java.util.regex.Pattern
                .compile("^Stop (\\S+) was not found\\..*").matcher(error);
        if (stop.matches()) {
            return getString(R.string.stop_not_found, stop.group(1));
        }
        java.util.regex.Matcher line = java.util.regex.Pattern
                .compile("^Line (\\S+) does not stop at stop (\\S+)\\.$")
                .matcher(error);
        if (line.matches()) {
            return getString(R.string.line_does_not_stop,
                    line.group(1), line.group(2));
        }
        return error;
    }

}
