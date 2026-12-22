package com.lines.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;

import java.util.ArrayList;
import java.util.List;

/**
 * Fallback for launchers that limit or hide widgets: one app
 * shortcut per saved sign. Long-pressing the app icon shows them,
 * and launchers that support it let the user drag one onto the
 * home screen, where it opens that sign directly. Published
 * whenever the saved signs change; a launcher without shortcut
 * support simply ignores them.
 */
final class SignShortcuts {

    private SignShortcuts() {
    }

    static void publish(Context context, List<SignData> signs) {
        try {
            ShortcutManager manager = context.getSystemService(
                    ShortcutManager.class);
            if (manager == null || signs == null) {
                return;
            }
            int cap = Math.max(1, Math.min(4,
                    manager.getMaxShortcutCountPerActivity()));
            boolean hebrew = MainActivity.isHebrew(context);
            List<ShortcutInfo> shortcuts = new ArrayList<>();
            for (SignData sign : signs) {
                if (shortcuts.size() >= cap || sign.stopCode == null) {
                    break;
                }
                String lines = String.join(" ", sign.lines());
                String station = !hebrew && sign.stopNameEn != null
                        ? sign.stopNameEn : sign.stopName;
                String label = (lines.isEmpty() ? "" : lines + " · ")
                        + (station == null || station.isEmpty()
                                ? sign.stopCode : station);
                Intent open = new Intent(context, MainActivity.class)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(SignWidgetProvider.EXTRA_STOP_CODE,
                                sign.stopCode);
                shortcuts.add(new ShortcutInfo.Builder(context,
                        "sign_" + SavedSigns.keyOf(sign))
                        .setShortLabel(label)
                        .setLongLabel(label + " · " + sign.stopCode)
                        .setIcon(Icon.createWithResource(context,
                                R.mipmap.ic_launcher_img))
                        .setIntent(open)
                        .build());
            }
            manager.setDynamicShortcuts(shortcuts);
        } catch (RuntimeException ignored) {
            // Shortcuts are a fallback; never block the signs.
        }
    }
}
