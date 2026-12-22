package com.lines.app;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Pick which saved sign this home-screen widget shows. */
public class SignWidgetConfigureActivity extends Activity {
    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        column.setPadding(pad, pad, pad, pad);
        scroll.addView(column);

        TextView title = new TextView(this);
        title.setText(R.string.widget_choose_sign);
        title.setTextSize(20);
        column.addView(title);

        List<SignData> signs = SavedSigns.load(this);
        if (signs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.widget_no_signs);
            empty.setTextSize(16);
            empty.setPadding(0, pad, 0, 0);
            column.addView(empty);
        }
        for (SignData sign : signs) {
            TextView option = new TextView(this);
            String station = sign.stopName == null ? "" : sign.stopName;
            option.setText(String.join(", ", sign.lines())
                    + " · " + station + " · " + sign.stopCode);
            option.setTextSize(18);
            option.setPadding(0, pad, 0, pad);
            option.setOnClickListener(v -> choose(sign));
            column.addView(option);
            View divider = new View(this);
            divider.setBackgroundColor(0xFF888888);
            column.addView(divider,
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        setContentView(scroll);
    }

    private void choose(SignData sign) {
        getSharedPreferences(SignWidgetProvider.WIDGET_PREFS, MODE_PRIVATE)
                .edit()
                .putString("sign_" + widgetId, SavedSigns.keyOf(sign))
                .apply();
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        new Thread(() -> SignWidgetProvider.updateOne(this, manager,
                widgetId)).start();
        Intent result = new Intent();
        result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        setResult(RESULT_OK, result);
        finish();
    }
}
