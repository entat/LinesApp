package com.lines.app;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Every dialog in the app, drawn as a station sign instead of a
 * white system box: theme colours, the sign font, a thick frame
 * and sign-style buttons. One builder for messages, one for item
 * lists, and a wrapper for custom content (add-sign).
 */
final class SignDialog {

    interface ItemListener {
        void onItem(int which);
    }

    private SignDialog() {
    }

    static int color(Context context, int attr) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources()
                .getDisplayMetrics().density);
    }

    /** Root sign frame: theme background, thick theme border. */
    private static LinearLayout frame(Context context) {
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color(context, R.attr.signCardFirst));
        bg.setStroke(dp(context, 3), color(context, R.attr.signCardText));
        root.setBackground(bg);
        return root;
    }

    private static Dialog dialog(Context context, View content) {
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (context.getResources()
                    .getDisplayMetrics().widthPixels * 0.92f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    /** Title strip like the sign header: second colour, square text. */
    private static TextView titleBar(Context context, CharSequence title) {
        TextView view = new TextView(context);
        view.setText(title);
        view.setTextSize(26);
        view.setTypeface(SignAdapter.hebrewTypeface(context));
        view.setTextColor(color(context, R.attr.signCardTextSquare));
        view.setBackgroundColor(color(context, R.attr.signCardSecond));
        view.setPadding(dp(context, 18), dp(context, 12),
                dp(context, 18), dp(context, 12));
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        SignAdapter.applySignFonts(view);
        return view;
    }

    private static View divider(Context context) {
        View view = new View(context);
        view.setBackgroundColor(color(context, R.attr.signCardText));
        view.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 2)));
        return view;
    }

    private static TextView bodyText(Context context, CharSequence text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(20);
        view.setTypeface(SignAdapter.hebrewTypeface(context));
        view.setTextColor(color(context, R.attr.signCardText));
        view.setPadding(dp(context, 18), dp(context, 14),
                dp(context, 18), dp(context, 6));
        SignAdapter.applySignFonts(view);
        return view;
    }

    private static Button signButton(Context context, CharSequence label,
                                     boolean filled) {
        Button button = new Button(context);
        button.setText(label);
        button.setTextSize(20);
        button.setAllCaps(false);
        button.setTypeface(SignAdapter.hebrewTypeface(context));
        GradientDrawable bg = new GradientDrawable();
        if (filled) {
            bg.setColor(color(context, R.attr.signCardSecond));
            button.setTextColor(color(context, R.attr.signCardTextSquare));
        } else {
            bg.setColor(Color.TRANSPARENT);
            button.setTextColor(color(context, R.attr.signCardText));
        }
        bg.setStroke(dp(context, 2), color(context, R.attr.signCardText));
        button.setBackground(bg);
        button.setPadding(dp(context, 18), dp(context, 8),
                dp(context, 18), dp(context, 8));
        SignAdapter.applySignFonts(button);
        return button;
    }

    private static LinearLayout buttonRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        row.setPadding(dp(context, 14), dp(context, 10),
                dp(context, 14), dp(context, 14));
        return row;
    }

    /** Message dialog with up to two sign-style buttons. */
    static Dialog showMessage(Context context, CharSequence title,
                              CharSequence message,
                              CharSequence positiveLabel,
                              Runnable positiveAction,
                              CharSequence negativeLabel) {
        LinearLayout root = frame(context);
        if (title != null) {
            root.addView(titleBar(context, title));
            root.addView(divider(context));
        }
        if (message != null) {
            root.addView(bodyText(context, message));
        }
        Dialog dialog = dialog(context, root);
        LinearLayout row = buttonRow(context);
        if (negativeLabel != null) {
            Button negative = signButton(context, negativeLabel, false);
            negative.setOnClickListener(v -> dialog.dismiss());
            row.addView(negative);
        }
        if (positiveLabel != null) {
            Button positive = signButton(context, positiveLabel, true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginStart(dp(context, 10));
            positive.setLayoutParams(params);
            positive.setOnClickListener(v -> {
                dialog.dismiss();
                if (positiveAction != null) {
                    positiveAction.run();
                }
            });
            row.addView(positive);
        }
        root.addView(row);
        dialog.show();
        return dialog;
    }

    /**
     * Item list dialog. destructiveIndex marks one row (remove) in
     * red; pass -1 for none. onDismiss runs for every dismissal,
     * including item taps, matching the old AlertDialog behaviour
     * the direction prompt relies on.
     */
    static Dialog showItems(Context context, CharSequence title,
                            CharSequence message, CharSequence[] items,
                            int destructiveIndex, ItemListener listener,
                            CharSequence negativeLabel,
                            Runnable onDismiss) {
        LinearLayout root = frame(context);
        if (title != null) {
            root.addView(titleBar(context, title));
            root.addView(divider(context));
        }
        if (message != null) {
            root.addView(bodyText(context, message));
        }
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        Dialog dialog = dialog(context, root);
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                View line = divider(context);
                line.setAlpha(0.35f);
                list.addView(line);
            }
            TextView row = new TextView(context);
            row.setText(items[i]);
            row.setTextSize(22);
            row.setTypeface(SignAdapter.hebrewTypeface(context));
            row.setTextColor(i == destructiveIndex
                    ? Color.rgb(209, 0, 0)
                    : color(context, R.attr.signCardText));
            row.setPadding(dp(context, 18), dp(context, 14),
                    dp(context, 18), dp(context, 14));
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            TypedValue ripple = new TypedValue();
            context.getTheme().resolveAttribute(
                    android.R.attr.selectableItemBackground, ripple, true);
            row.setBackgroundResource(ripple.resourceId);
            row.setClickable(true);
            row.setFocusable(true);
            SignAdapter.applySignFonts(row);
            final int which = i;
            row.setOnClickListener(v -> {
                // Listener first: the direction prompt records its
                // answer there, and onDismiss must see it recorded.
                if (listener != null) {
                    listener.onItem(which);
                }
                dialog.dismiss();
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        root.addView(scroll);
        if (negativeLabel != null) {
            root.addView(divider(context));
            LinearLayout row = buttonRow(context);
            Button negative = signButton(context, negativeLabel, false);
            negative.setOnClickListener(v -> dialog.dismiss());
            row.addView(negative);
            root.addView(row);
        }
        if (onDismiss != null) {
            dialog.setOnDismissListener(d -> onDismiss.run());
        }
        dialog.show();
        return dialog;
    }

    /** Wraps custom content (add-sign) in the sign frame. */
    static Dialog wrap(Context context, View content) {
        LinearLayout root = frame(context);
        root.addView(content);
        Dialog dialog = dialog(context, root);
        dialog.show();
        return dialog;
    }

    /**
     * Tall sign sheet for the add-sign flow: a fixed height, so the
     * content's own layout decides what scrolls in the middle and
     * what stays fixed at the bottom. The window resizes for the
     * keyboard instead of covering the bottom bar.
     */
    static Dialog wrapTall(Context context, View content) {
        LinearLayout root = frame(context);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        Dialog dialog = dialog(context, root);
        Window window = dialog.getWindow();
        if (window != null) {
            int width = (int) (context.getResources()
                    .getDisplayMetrics().widthPixels * 0.94f);
            int height = (int) (context.getResources()
                    .getDisplayMetrics().heightPixels * 0.92f);
            window.setLayout(width, height);
            window.setSoftInputMode(
                    android.view.WindowManager.LayoutParams
                            .SOFT_INPUT_ADJUST_RESIZE);
        }
        dialog.show();
        return dialog;
    }
}
