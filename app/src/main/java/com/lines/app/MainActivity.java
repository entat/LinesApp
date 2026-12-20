package com.lines.app;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;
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
            return false;
        });

        Button btnAdd = findViewById(R.id.btnAdd);
        RecyclerView recyclerView = findViewById(R.id.recyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        loadData();

        adapter = new SignAdapter(signDataList,
                position -> new AlertDialog.Builder(this)
                        .setTitle("Sign Remove")
                        .setMessage("Remove this sign?")
                        .setPositiveButton("Remove", (dialog, which) -> {
                            signDataList.remove(position);
                            saveData();
                            adapter.notifyDataSetChanged();
                        })
                        .setNegativeButton("Cancel", null)
                        .show(),
                // Tap = manual refresh / retry after an error.
                position -> refreshSign(signDataList.get(position)));
        recyclerView.setAdapter(adapter);

        btnAdd.setOnClickListener(v -> showAddSignDialog());
        // Hebrew label in the theme's Hebrew sign font (the retro fonts
        // have blank Hebrew glyphs).
        btnAdd.setTypeface(SignAdapter.hebrewTypeface(this));
        btnAdd.setText("הוסף שלט חדש");
        clockView = findViewById(R.id.clock);
        TextView clockLabel = findViewById(R.id.clockLabel);
        clockLabel.setTypeface(SignAdapter.hebrewTypeface(this));
        clockLabel.setText("השעה עכשיו");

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

    /** Fetches every line on the sign and merges arrivals by time. */
    private ProviderResult fetchAllLines(ArrivalsProvider provider, SignData sign)
            throws ProviderException {
        List<ProviderResult> results = new ArrayList<>();
        ProviderException firstError = null;
        for (String line : sign.lines()) {
            try {
                results.add(provider.fetch(sign.stopCode, line));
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
                        row.setText(stop.name
                                + (stop.city == null || stop.city.isEmpty()
                                        ? "" : " · " + stop.city)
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
            tvStatus.setText(stop.name
                    + (stop.city == null || stop.city.isEmpty()
                            ? "" : " · " + stop.city));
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
                Toast.makeText(this, "Enter a line and a station number",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            if (!StopSearch.isNumeric(station)) {
                Toast.makeText(this, "בחר תחנה מהרשימה",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            btnDialogAdd.setEnabled(false);
            btnDialogAdd.setText("Checking…");
            ArrivalsProvider provider = liveProvider;
            executor.execute(() -> {
                String error = null;
                for (String line : lines) {
                    error = provider.validate(station, line);
                    if (error != null) {
                        if (!error.startsWith(
                                ArrivalsProvider.NETWORK_ERROR_PREFIX)) {
                            error = "קו " + line + ": " + error;
                        }
                        break;
                    }
                }
                final String validationError = error;
                runOnUiThread(() -> {
                    btnDialogAdd.setEnabled(true);
                    btnDialogAdd.setText(R.string.add);
                    if (validationError == null) {
                        addSign(lines, station);
                        dialog.dismiss();
                    } else if (validationError.startsWith(ArrivalsProvider.NETWORK_ERROR_PREFIX)) {
                        // Could not verify (offline etc.): add anyway, the sign
                        // itself will show its loading/error state.
                        Toast.makeText(this,
                                "Couldn't verify right now — adding anyway",
                                Toast.LENGTH_LONG).show();
                        addSign(lines, station);
                        dialog.dismiss();
                    } else {
                        Toast.makeText(this, validationError, Toast.LENGTH_LONG).show();
                    }
                });
            });
        });

        dialog.show();
    }

    private void searchStops(String query, int generation, int[] searchGeneration,
                             List<StopSearch.Stop> suggestions,
                             ArrayAdapter<StopSearch.Stop> adapter,
                             ListView listView, TextView statusView) {
        statusView.setText(cachedStops == null
                ? "טוען רשימת תחנות…" : "מחפש…");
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
                        statusView.setText("לא נמצאו תחנות בשם הזה");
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
                    statusView.setText("אין חיבור לחיפוש תחנות");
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
    private void addSign(List<String> lines, String station) {
        SignData newSign = new SignData(lines, station);
        signDataList.add(newSign);
        saveData();
        adapter.notifyDataSetChanged();
        refreshSign(newSign);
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

    private void showThemeSelectionDialog() {
        String[] themes = {"Default", "Orange", "LCD"};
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
                .setTitle("Select Theme")
                .setSingleChoiceItems(themes, checkedItem, (dialog, which) -> {
                    prefs.edit().putInt(KEY_THEME, themeIds[which]).apply();
                    dialog.dismiss();
                    recreate();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
