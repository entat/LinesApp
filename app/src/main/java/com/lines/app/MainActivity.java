package com.lines.app;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String PREFS_NAME = "AppPrefs";
    private static final String KEY_THEME = "SelectedTheme_V2";
    private static final String KEY_DATA_LIST = "SignDataList";
    private static final String KEY_DEMO_DATA = "DemoData";
    private static final long REFRESH_INTERVAL_MS = 30_000;

    private List<SignData> signDataList;
    private SignAdapter adapter;
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final CompositeArrivalsProvider liveProvider = new CompositeArrivalsProvider();
    private final MockProvider mockProvider = new MockProvider();
    private boolean demoData;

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
        demoData = prefs.getBoolean(KEY_DEMO_DATA, false);

        setTheme(themeId);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        DrawerLayout drawerLayout = findViewById(R.id.drawer_layout);
        NavigationView navigationView = findViewById(R.id.navigation_view);
        MaterialToolbar topAppBar = findViewById(R.id.topAppBar);

        topAppBar.setNavigationOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.END));
        navigationView.getMenu().findItem(R.id.menu_demo_data).setChecked(demoData);

        navigationView.setNavigationItemSelectedListener(item -> {
            if (item.getItemId() == R.id.menu_themes) {
                showThemeSelectionDialog();
                drawerLayout.closeDrawer(GravityCompat.END);
                return true;
            }
            if (item.getItemId() == R.id.menu_demo_data) {
                demoData = !demoData;
                item.setChecked(demoData);
                prefs.edit().putBoolean(KEY_DEMO_DATA, demoData).apply();
                Toast.makeText(this,
                        demoData ? "Demo data on" : "Live data on",
                        Toast.LENGTH_SHORT).show();
                refreshAllSigns();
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
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refreshRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private ArrivalsProvider provider() {
        return demoData ? mockProvider : liveProvider;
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
        ArrivalsProvider provider = provider();
        executor.execute(() -> {
            try {
                ProviderResult result = provider.fetch(sign.stopCode, sign.lineNumber);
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

    @SuppressLint("NotifyDataSetChanged")
    private void showAddSignDialog() {
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_add_sign, null);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .create();

        EditText etLineNumber = dialogView.findViewById(R.id.etLineNumber);
        // The retro sign font has blank Hebrew glyphs, so a line suffix
        // like the alef in 39א would be invisible while typing. Use the
        // embedded Hebrew font for this field (digits render fine in it).
        etLineNumber.setTypeface(SignAdapter.hebrewTypeface(this));
        EditText etStationNumber = dialogView.findViewById(R.id.etStationNumber);
        Button btnDialogAdd = dialogView.findViewById(R.id.btnDialogAdd);

        btnDialogAdd.setOnClickListener(v -> {
            String line = SignData.normalizeLineNumber(etLineNumber.getText().toString());
            String station = etStationNumber.getText().toString().trim();
            if (line.isEmpty() || station.isEmpty()) {
                Toast.makeText(this, "Enter a line and a station number",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            btnDialogAdd.setEnabled(false);
            btnDialogAdd.setText("Checking…");
            ArrivalsProvider provider = provider();
            executor.execute(() -> {
                String error = provider.validate(station, line);
                runOnUiThread(() -> {
                    btnDialogAdd.setEnabled(true);
                    btnDialogAdd.setText(R.string.add);
                    if (error == null) {
                        addSign(line, station);
                        dialog.dismiss();
                    } else if (error.startsWith(ArrivalsProvider.NETWORK_ERROR_PREFIX)) {
                        // Could not verify (offline etc.): add anyway, the sign
                        // itself will show its loading/error state.
                        Toast.makeText(this,
                                "Couldn't verify right now — adding anyway",
                                Toast.LENGTH_LONG).show();
                        addSign(line, station);
                        dialog.dismiss();
                    } else {
                        Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                    }
                });
            });
        });

        dialog.show();
    }

    @SuppressLint("NotifyDataSetChanged")
    private void addSign(String line, String station) {
        SignData newSign = new SignData(line, station);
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
                if (sign == null || sign.lineNumber == null || sign.stopCode == null) {
                    continue;
                }
                sign.lineNumber = SignData.normalizeLineNumber(sign.lineNumber);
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
