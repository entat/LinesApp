package com.lines.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Reads the saved signs outside MainActivity (home-screen widget). */
final class SavedSigns {
    static final String PREFS_NAME = "AppPrefs";
    static final String KEY_DATA_LIST = "SignDataList";
    static final String KEY_THEME = "SelectedTheme_V2";

    private SavedSigns() {
    }

    static List<SignData> load(Context context) {
        List<SignData> signs = new ArrayList<>();
        try {
            SharedPreferences prefs = context.getSharedPreferences(
                    PREFS_NAME, Context.MODE_PRIVATE);
            String json = prefs.getString(KEY_DATA_LIST, null);
            if (json == null) {
                return signs;
            }
            Gson gson = new Gson();
            JsonArray array = JsonParser.parseString(json).getAsJsonArray();
            for (JsonElement element : array) {
                try {
                    if (!element.isJsonObject()) {
                        continue;
                    }
                    JsonObject obj = element.getAsJsonObject();
                    SignData sign;
                    if (obj.has("LineNumber") || obj.has("Station")) {
                        sign = new SignData(text(obj, "LineNumber"),
                                text(obj, "Station"));
                    } else {
                        sign = gson.fromJson(obj, SignData.class);
                    }
                    if (sign != null && sign.sanitize()) {
                        signs.add(sign);
                    }
                } catch (RuntimeException ignored) {
                    // Skip this sign only.
                }
            }
        } catch (RuntimeException ignored) {
            // Corrupt saved data must never crash the widget.
        }
        return signs;
    }

    private static String text(JsonObject obj, String key) {
        JsonElement value = obj.get(key);
        return value != null && value.isJsonPrimitive()
                ? value.getAsString() : null;
    }

    /** Stable identity of a sign, so reordering signs keeps the widget. */
    static String keyOf(SignData sign) {
        if (sign == null) {
            return "";
        }
        return sign.stopCode + "|" + String.join(",", sign.lines());
    }

    static SignData findByKey(List<SignData> signs, String key) {
        if (signs != null && key != null) {
            for (SignData sign : signs) {
                if (key.equals(keyOf(sign))) {
                    return sign;
                }
            }
        }
        return null;
    }
}
