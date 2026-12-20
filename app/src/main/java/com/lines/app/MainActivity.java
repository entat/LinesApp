package com.lines.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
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
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.navigation.NavigationView;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS_NAME = "AppPrefs";
    private static final String KEY_THEME = "SelectedTheme_V2";
    static final String KEY_LANGUAGE = "SelectedLanguage";
    static final String LANG_HEBREW = "he";
    static final String LANG_ENGLISH = "en";
    private static final String KEY_DATA_LIST = "SignDataList";
    private static final long REFRESH_INTERVAL_MS = 30_000;

    private List<SignData> signDataList;
    private SignAdapter adapter;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CompositeArrivalsProvider liveProvider = new CompositeArrivalsProvider();
    private volatile List<StopSearch.Stop> cachedStops;

    private TextView clockView;
    private final Runnable clockRunnable = new Runnable() {
        @Override
        public void run() {
            if (clockView != null) {
                java.time.LocalTime t = java.time.LocalTime.now(
                        java.time.ZoneId.of("Asia/Jerusalem"));
                clockView.setText(String.format(Locale.US, "%02d:%02d",
                        t.getHour(), t.getMinute()));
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
     * Interface language chosen in the drawer (Hebrew by default),
     * persisted in preferences and applied to every resource lookup,
     * which also flips the layout direction (RTL for Hebrew).
     */
    @Override
    protected void attachBaseContext(Context newBase) {
        String language = newBase.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_LANGUAGE, LANG_HEBREW);
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Configuration config = new Configuration(
                newBase.getResources().getConfiguration());
        config.setLocale(locale);
        config.setLayoutDirection(locale);
        super.attachBaseContext(newBase.createConfigurationContext(config));
    }

    static boolean isHebrew(Context context) {
        return LANG_HEBREW.equals(context.getSharedPreferences(
                PREFS_NAME, MODE_PRIVATE).getString(KEY_LANGUAGE, LANG_HEBREW));
    }

    @SuppressLint("NotifyDataSetChanged")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int themeId = prefs.getInt(KEY_THEME, R.style.Theme_Lines);

        setTheme(themeId);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        DrawerLayout drawerLayout = findViewById(R.id.drawer_layout);
        NavigationView navigationView = findViewById(R.id.navigation_view);
        MaterialToolbar topAppBar = findViewById(R.id.topAppBar);

        topAppBar.setNavigationOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.END));

        navigationView.setNavigationItemSelectedListener(item -> {
            if (item.getItemId() == R.id.menu_themes) {
                showThemeSelectionDialog();
                drawerLayout.closeDrawer(GravityCompat.END);
                return true;
            }
            if (item.getItemId() == R.id.menu_language) {
                showLanguageSelectionDialog();
                drawerLayout.closeDrawer(GravityCompat.END);
                return true;
            }
            return false;
        });

        Button btnAdd = findViewById(R.id.btnAdd);
        RecyclerView recyclerView = findViewById(R.id.recyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        loadData();

        adapter = new SignAdapter(signDataList, isHebrew(this),
                position -> {
                    SignData sign = signDataList.get(position);
                    AlertDialog.Builder builder = new AlertDialog.Builder(this)
                            .setTitle(R.string.remove_sign_title)
                            .setMessage(R.string.remove_sign_message)
                            .setPositiveButton(R.string.remove, (dialog, which) -> {
                                signDataList.remove(position);
                                saveData();
                                adapter.notifyDataSetChanged();
                            })
                            .setNegativeButton(R.string.cancel, null);
                    // Only offered when a line on this sign actually
                    // runs in more than one direction at this stop.
                    if (hasDirectionOptions(sign)) {
                        builder.setNeutralButton(R.string.choose_direction,
                                (dialog, which) -> {
                                    for (String line : sign.lines()) {
                                        sign.resetDirectionChoice(line);
                                    }
                                    saveData();
                                    maybePromptDirections(sign, true);
                                });
                    }
                    builder.show();
                },
                // Tap = manual refresh / retry after an error.
                position -> refreshSign(signDataList.get(position)));
        recyclerView.setAdapter(adapter);

        btnAdd.setOnClickListener(v -> showAddSignDialog());
        // Hebrew label in the theme's Hebrew sign font (the retro fonts
        // have blank Hebrew glyphs).
        btnAdd.setTypeface(SignAdapter.hebrewTypeface(this));
        btnAdd.setText(R.string.add_sign_button);
        clockView = findViewById(R.id.clock);
        TextView clockLabel = findViewById(R.id.clockLabel);
        clockLabel.setTypeface(SignAdapter.hebrewTypeface(this));
        clockLabel.setText(R.string.clock_label);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(v.getPaddingLeft(), systemBars.top,
                    v.getPaddingRight(), v.getPaddingBottom() + systemBars.bottom);
            return insets;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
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
    }

    private void refreshAllSigns() {
        for (SignData sign : signDataList) {
            refreshSign(sign);
        }
    }

    private boolean directionDialogShowing;

    private boolean hasDirectionOptions(SignData sign) {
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
            options[i + 1] = isHebrew(this) ? destinations.get(i)
                    : NameTranslator.toEnglish(destinations.get(i));
        }
        boolean[] answered = {false};
        directionDialogShowing = true;
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.direction_title, line))
                .setMessage(R.string.direction_message)
                .setItems(options, (dialog, which) -> {
                    answered[0] = true;
                    sign.chooseDirection(line,
                            which == 0 ? null : destinations.get(which - 1));
                    // Reflect the choice at once, then reload so the
                    // sign refills with arrivals in that direction.
                    sign.arrivals = sign.filterByDirection(sign.arrivals);
                    saveData();
                    adapter.notifyDataSetChanged();
                    refreshSign(sign);
                })
                .setNegativeButton(R.string.cancel, null)
                .setOnDismissListener(dialog -> {
                    directionDialogShowing = false;
                    if (!answered[0]) {
                        // Dismissed: all directions, and do not ask again.
                        sign.chooseDirection(line, null);
                        saveData();
                    }
                    maybePromptDirections(sign, force);
                })
                .show();
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshSign(SignData sign) {
        sign.state = SignData.State.LOADING;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        ArrivalsProvider provider = liveProvider;
        executor.execute(() -> {
            try {
                ProviderResult result = fetchAllLines(provider, sign);
                runOnUiThread(() -> {
                    sign.applyResult(result);
                    saveData();
                    adapter.notifyDataSetChanged();
                    maybePromptDirections(sign, false);
                });
            } catch (ProviderException e) {
                runOnUiThread(() -> {
                    // Keep showing the cached arrivals, if any, with an error state.
                    sign.state = SignData.State.ERROR;
                    sign.errorMessage = e.getMessage();
                    adapter.notifyDataSetChanged();
                });
            }
        });
    }

    /**
     * Fetches every line on the sign and merges arrivals by time.
     * Destinations are recorded before filtering, so the direction
     * choice can be offered exactly when a line serves this stop in
     * more than one direction; chosen directions then filter arrivals.
     */
    private ProviderResult fetchAllLines(ArrivalsProvider provider, SignData sign)
            throws ProviderException {
        List<ProviderResult> results = new ArrayList<>();
        ProviderException firstError = null;
        for (String line : sign.lines()) {
            try {
                ProviderResult result = provider.fetch(sign.stopCode, line);
                sign.availableDirections.put(line,
                        SignData.destinationsOf(result.arrivals, line));
                result.arrivals = sign.filterByDirection(result.arrivals);
                results.add(result);
            } catch (ProviderException e) {
                if (e.invalidStop) {
                    throw e;
                }
                if (firstError == null) {
                    firstError = e;
                }
            }
        }
        if (results.isEmpty() && firstError != null) {
            throw firstError;
        }
        return ProviderResult.merge(results);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void showAddSignDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_add_sign, null);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();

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
        for (TextView view : new TextView[]{tvTitle, etLineNumber,
                etStationNumber, tvStatus, btnDialogAdd}) {
            view.setTypeface(dialogFont);
        }

        List<StopSearch.Stop> suggestions = new ArrayList<>();
        ArrayAdapter<StopSearch.Stop> suggestionsAdapter =
                new ArrayAdapter<StopSearch.Stop>(this,
                        android.R.layout.simple_list_item_1, suggestions) {
                    @Override
                    public View getView(int position, View convertView,
                                        ViewGroup parent) {
                        TextView row = (TextView) super.getView(
                                position, convertView, parent);
                        StopSearch.Stop stop = getItem(position);
                        row.setTypeface(dialogFont);
                        row.setTextSize(20);
                        TypedValue value = new TypedValue();
                        getTheme().resolveAttribute(
                                R.attr.signCardText, value, true);
                        row.setTextColor(value.data);
                        boolean hebrewUi = isHebrew(MainActivity.this);
                        row.setText((hebrewUi ? stop.name
                                        : NameTranslator.toEnglish(stop.name))
                                + (stop.city == null || stop.city.isEmpty()
                                        ? "" : " · " + (hebrewUi ? stop.city
                                                : NameTranslator.toEnglish(stop.city)))
                                + " · " + stop.code);
                        return row;
                    }
                };
        lvSuggestions.setAdapter(suggestionsAdapter);

        // Generation counter: stale search results never overwrite newer ones.
        int[] searchGeneration = {0};
        boolean[] applyingSelection = {false};
        Runnable[] pendingSearch = {null};

        lvSuggestions.setOnItemClickListener((parent, view, position, id) -> {
            StopSearch.Stop stop = suggestions.get(position);
            applyingSelection[0] = true;
            etStationNumber.setText(stop.code);
            etStationNumber.setSelection(stop.code.length());
            applyingSelection[0] = false;
            lvSuggestions.setVisibility(View.GONE);
            boolean hebrewUi = isHebrew(this);
            tvStatus.setText((hebrewUi ? stop.name
                            : NameTranslator.toEnglish(stop.name))
                    + (stop.city == null || stop.city.isEmpty()
                            ? "" : " · " + (hebrewUi ? stop.city
                                    : NameTranslator.toEnglish(stop.city))));
            tvStatus.setVisibility(View.VISIBLE);
        });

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
                pendingSearch[0] = () -> searchStops(query, generation,
                        searchGeneration, suggestions, suggestionsAdapter,
                        lvSuggestions, tvStatus);
                // Short debounce so typing does not fire a search per letter.
                handler.postDelayed(pendingSearch[0], 350);
            }
        });

        btnDialogAdd.setOnClickListener(v -> {
            List<String> lines = SignData.parseLinesInput(
                    etLineNumber.getText().toString());
            String station = etStationNumber.getText().toString().trim();
            if (lines.isEmpty() || station.isEmpty()) {
                Toast.makeText(this, R.string.enter_line_and_station,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (!StopSearch.isNumeric(station)) {
                Toast.makeText(this, R.string.choose_station_from_list,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            // Non-blocking: close the dialog at once and let the new
            // sign load in the list, so arriving buses stay visible.
            // Validation runs in the background; a failure lands as an
            // error state on the sign itself (tap to retry, long-press
            // to delete) instead of blocking the screen.
            SignData newSign = new SignData(lines, station);
            signDataList.add(newSign);
            saveData();
            adapter.notifyDataSetChanged();
            dialog.dismiss();
            validateAndRefresh(newSign);
        });

        dialog.show();
    }

    private void searchStops(String query, int generation, int[] searchGeneration,
                             List<StopSearch.Stop> suggestions,
                             ArrayAdapter<StopSearch.Stop> adapter,
                             ListView listView, TextView statusView) {
        statusView.setText(cachedStops == null
                ? R.string.loading_stops : R.string.searching);
        statusView.setVisibility(View.VISIBLE);
        executor.execute(() -> {
            try {
                List<StopSearch.Stop> stops = loadStops();
                List<StopSearch.Stop> results = StopSearch.search(stops, query);
                runOnUiThread(() -> {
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
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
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
     * Full stop list, downloaded once from Open Bus (paged) and cached
     * on disk for a week; the API has no search-by-name filter, so
     * matching happens locally in {@link StopSearch#search}.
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
            long fetchedAt = prefs.getLong("StopsFetchedAt", 0);
            boolean fresh = System.currentTimeMillis() - fetchedAt
                    < 7L * 24 * 60 * 60 * 1000;
            if (fresh && cacheFile.exists()) {
                try {
                    String json = new String(Files.readAllBytes(
                            cacheFile.toPath()), StandardCharsets.UTF_8);
                    List<StopSearch.Stop> stops = StopSearch.parseStops(json);
                    if (!stops.isEmpty()) {
                        cachedStops = stops;
                        return stops;
                    }
                } catch (Exception ignored) {
                    // Corrupt cache: fall through and download again.
                }
            }
            List<StopSearch.Stop> all = new ArrayList<>();
            StringBuilder cacheJson = new StringBuilder("[");
            boolean first = true;
            for (int offset = 0; ; offset += StopSearch.PAGE_SIZE) {
                String page = HttpJsonClient.get(StopSearch.pageUrl(offset));
                List<StopSearch.Stop> pageStops = StopSearch.parseStops(page);
                all.addAll(pageStops);
                // Keep only code/name/city in the cache to stay small.
                for (StopSearch.Stop stop : pageStops) {
                    if (!first) {
                        cacheJson.append(',');
                    }
                    first = false;
                    cacheJson.append(new Gson().toJson(stop));
                }
                if (pageStops.size() < StopSearch.PAGE_SIZE) {
                    break;
                }
            }
            cacheJson.append(']');
            List<StopSearch.Stop> stops = StopSearch.dedupe(all);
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
        }
    }

    @SuppressLint("NotifyDataSetChanged")
    private void validateAndRefresh(SignData sign) {
        sign.state = SignData.State.LOADING;
        sign.errorMessage = null;
        adapter.notifyDataSetChanged();
        ArrivalsProvider provider = liveProvider;
        executor.execute(() -> {
            String error = null;
            String failedLine = null;
            for (String line : sign.lines()) {
                error = provider.validate(sign.stopCode, line);
                if (error != null) {
                    failedLine = line;
                    break;
                }
            }
            if (error == null
                    || error.startsWith(ArrivalsProvider.NETWORK_ERROR_PREFIX)) {
                // Verified, or could not verify (offline): load arrivals;
                // the sign shows its own loading/error state either way.
                runOnUiThread(() -> refreshSign(sign));
            } else {
                final String message = getString(R.string.line_error,
                        failedLine, translateValidationError(error));
                runOnUiThread(() -> {
                    sign.state = SignData.State.ERROR;
                    sign.errorMessage = message;
                    adapter.notifyDataSetChanged();
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void saveData() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String json = new Gson().toJson(signDataList);
        prefs.edit().putString(KEY_DATA_LIST, json).apply();
    }

    /**
     * Loads saved signs, migrating the legacy format
     * ({@code LineNumber}/{@code Station}/hard-coded rows) in place so
     * existing users keep their signs.
     */
    private void loadData() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String json = prefs.getString(KEY_DATA_LIST, null);
        signDataList = new ArrayList<>();
        if (json == null) {
            return;
        }
        try {
            Gson gson = new Gson();
            JsonArray array = JsonParser.parseString(json).getAsJsonArray();
            boolean migrated = false;
            for (JsonElement element : array) {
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
                if (sign == null || sign.stopCode == null
                        || (sign.lineNumber == null && sign.lineNumbers == null)) {
                    continue;
                }
                sign.lines();
                sign.stopCode = sign.stopCode.trim();
                if (sign.arrivals == null) {
                    sign.arrivals = new ArrayList<>();
                }
                sign.state = sign.arrivals.isEmpty()
                        ? SignData.State.LOADING : SignData.State.READY;
                signDataList.add(sign);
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

    private void showLanguageSelectionDialog() {
        // Language names always in their own language.
        String[] languages = {"עברית", "English"};
        String[] codes = {LANG_HEBREW, LANG_ENGLISH};
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int checkedItem = LANG_ENGLISH.equals(
                prefs.getString(KEY_LANGUAGE, LANG_HEBREW)) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle(R.string.select_language)
                .setSingleChoiceItems(languages, checkedItem, (dialog, which) -> {
                    prefs.edit().putString(KEY_LANGUAGE, codes[which]).apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showThemeSelectionDialog() {
        String[] themes = {getString(R.string.theme_default),
                getString(R.string.theme_orange), getString(R.string.theme_lcd)};
        int[] themeIds = {R.style.Theme_Lines, R.style.Theme_Lines_Orange, R.style.Theme_Lines_LCD};

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int currentThemeId = prefs.getInt(KEY_THEME, R.style.Theme_Lines);
        int checkedItem = 0;
        for (int i = 0; i < themeIds.length; i++) {
            if (themeIds[i] == currentThemeId) {
                checkedItem = i;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.select_theme)
                .setSingleChoiceItems(themes, checkedItem, (dialog, which) -> {
                    prefs.edit().putInt(KEY_THEME, themeIds[which]).apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
