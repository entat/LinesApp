package com.lines.app;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.view.LayoutInflater;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class SignAdapter extends RecyclerView.Adapter<SignAdapter.SignViewHolder> {

    public interface OnSignLongClickListener {
        void onSignLongClick(int position);
    }

    public interface OnSignClickListener {
        void onSignClick(int position);
    }

    public interface OnLastBusClickListener {
        void onLastBusClick(int position);
    }

    private static final ZoneId ISRAEL = ZoneId.of("Asia/Jerusalem");
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm", Locale.US);

    private static final Map<String, Typeface> hebrewTypefaces = new HashMap<>();

    private final OnSignLongClickListener longClickListener;
    private final OnSignClickListener clickListener;
    private OnLastBusClickListener lastBusClickListener;
    private final boolean hebrew;
    private final String language;
    private boolean largeText;
    List<SignData> signDataList;

    public SignAdapter(List<SignData> signDataList, boolean hebrew,
                       OnSignLongClickListener longClickListener,
                       OnSignClickListener clickListener) {
        this(signDataList, hebrew ? "he" : "en",
                longClickListener, clickListener);
    }

    public SignAdapter(List<SignData> signDataList, String language,
                       OnSignLongClickListener longClickListener,
                       OnSignClickListener clickListener) {
        this.signDataList = signDataList;
        this.language = language;
        this.hebrew = "he".equals(language);
        this.longClickListener = longClickListener;
        this.clickListener = clickListener;
    }

    /** Large-text setting: bigger sign rows, still one line each. */
    public void setLargeText(boolean largeText) {
        this.largeText = largeText;
    }

    public void setOnLastBusClickListener(OnLastBusClickListener listener) {
        this.lastBusClickListener = listener;
    }

    @NonNull
    @Override
    public SignViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.sign, parent, false);
        return new SignViewHolder(view);
    }

    @Override
    public int getItemCount() {
        return signDataList.size();
    }

    @Override
    public void onBindViewHolder(@NonNull SignViewHolder holder, int position) {
        SignData sign = signDataList.get(position);
        long now = System.currentTimeMillis();

        holder.blueSquare.setText(withSignFonts(headerLines(sign), holder.itemView.getContext()));
        holder.topWhite.setText(withSignFonts(headerText(sign, language), holder.itemView.getContext()));

        applyTextSizes(holder);

        // The orange dot-matrix font is far wider than the yellow sign
        // font, so only that theme lets the main row shrink below the
        // layout floor (26sp) instead of ellipsizing away "דקות".
        // Other themes keep the layout values untouched.
        TypedValue compact = new TypedValue();
        if (holder.itemView.getContext().getTheme().resolveAttribute(
                R.attr.signMainRowCompactText, compact, true)
                && compact.data != 0) {
            for (TextView main : holder.mainRows) {
                main.setEllipsize(null);
                main.setAutoSizeTextTypeUniformWithConfiguration(
                        14, largeText ? 52 : 44, 1,
                        TypedValue.COMPLEX_UNIT_SP);
            }
        }

        int normalColor = themeColor(holder.itemView.getContext(), R.attr.signCardText);
        int liveColor = themeColor(holder.itemView.getContext(), R.attr.signCardTextLine);
        // Only arrivals still reliable at this moment are shown; a
        // stale live prediction disappears instead of posing as a
        // time, even while a refresh is still in flight.
        java.util.List<Arrival> visible = Freshness.visibleArrivals(sign, now);
        int arrivalCount = Math.min(visible.size(), holder.mainRows.length);
        for (int i = 0; i < holder.mainRows.length; i++) {
            // Only as many rows as there are arrivals (max 5); unused rows
            // are GONE so the sign shrinks instead of showing empty cells.
            // With no arrivals, one message row stays visible.
            holder.rows[i].setVisibility(
                    i < arrivalCount || (i == 0 && arrivalCount == 0)
                            ? View.VISIBLE : View.GONE);
            if (i < arrivalCount) {
                Arrival arrival = visible.get(i);
                boolean live = isLiveFresh(sign, arrival, now);
                // Live rows stand out at full strength (green on the
                // yellow sign, the theme's full color on dot-matrix/LCD);
                // timetable and stale cached rows are dimmed but
                // readable. Cancelled trips are red, struck through.
                int rowColor = arrival.cancelled
                        ? cancelledColor(holder.itemView.getContext())
                        : live ? liveColor : normalColor;
                float rowAlpha = (live || arrival.cancelled) ? 1f
                        : dimmedAlpha(holder.itemView.getContext());
                holder.mainRows[i].setTextColor(rowColor);
                holder.subRows[i].setTextColor(rowColor);
                holder.mainRows[i].setAlpha(rowAlpha);
                holder.subRows[i].setAlpha(rowAlpha * 0.85f);
                int paintFlags = holder.mainRows[i].getPaintFlags();
                holder.mainRows[i].setPaintFlags(arrival.cancelled
                        ? paintFlags | Paint.STRIKE_THRU_TEXT_FLAG
                        : paintFlags & ~Paint.STRIKE_THRU_TEXT_FLAG);
                holder.subRows[i].setVisibility(View.VISIBLE);
                holder.mainRows[i].setText(withSignFonts(
                        arrivalMainText(arrival, now, sign.lines().size() > 1, language),
                        holder.itemView.getContext()));
                holder.subRows[i].setText(withSignFonts(
                        arrivalSubText(arrival, live, language),
                        holder.itemView.getContext()));
                // The marker is visual; screen readers still get the word.
                holder.subRows[i].setContentDescription(
                        arrivalSubText(arrival, live, language) + ", "
                                + (arrival.cancelled
                                ? ("he".equals(language) ? "בוטלה"
                                        : "es".equals(language) ? "cancelada"
                                        : "cancelled")
                                : live
                                ? ("he".equals(language) ? "חי"
                                        : "es".equals(language) ? "en vivo"
                                        : "live")
                                : ("he".equals(language) ? "לוח זמנים"
                                        : "es".equals(language) ? "horario"
                                        : "timetable")));
            } else if (i == 0 && arrivalCount == 0) {
                holder.mainRows[i].setTextColor(normalColor);
                holder.subRows[i].setTextColor(normalColor);
                holder.mainRows[i].setAlpha(1f);
                holder.subRows[i].setAlpha(1f);
                holder.mainRows[i].setText(withSignFonts(emptyText(sign, language), holder.itemView.getContext()));
                // Validation failures explain themselves on the sign.
                String detail = sign.state == SignData.State.ERROR
                        ? errorKindText(sign.errorKind, language)
                        + ("he".equals(language) ? " · הקש על השלט לנסות שוב"
                                : "es".equals(language)
                                ? " · Toca el cartel para reintentar"
                                : " · Tap the sign to retry")
                        : "";
                holder.subRows[i].setText(withSignFonts(detail,
                        holder.itemView.getContext()));
                holder.subRows[i].setVisibility(detail.isEmpty()
                        ? View.GONE : View.VISIBLE);
                // Gentle pulse while loading, inside the sign itself.
                if (sign.state == SignData.State.LOADING) {
                    final TextView loadingRow = holder.mainRows[i];
                    loadingRow.animate().alpha(0.35f)
                            .setDuration(550)
                            .withEndAction(() -> loadingRow.animate()
                                    .alpha(1f).setDuration(550).start())
                            .start();
                } else {
                    holder.mainRows[i].animate().cancel();
                    holder.mainRows[i].setAlpha(1f);
                }
            } else {
                holder.mainRows[i].setPaintFlags(holder.mainRows[i].getPaintFlags()
                        & ~Paint.STRIKE_THRU_TEXT_FLAG);
                holder.mainRows[i].setText("");
                holder.subRows[i].setText("");
            }
        }
        holder.status.setText(withSignFonts(statusText(sign, now, language), holder.itemView.getContext()));
        // Secondary/status lines follow the interface direction; the
        // destination itself stays as the data source names it.
        int direction = hebrew ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR;
        holder.status.setTextDirection(direction);
        for (TextView sub : holder.subRows) {
            sub.setTextDirection(direction);
        }
        // Visible last-bus chip on the sign itself. Its own click
        // listener consumes the tap, so it never also refreshes.
        holder.lastBusChip.setTypeface(
                hebrewTypeface(holder.itemView.getContext()));
        holder.lastBusChip.setText(withSignFonts(
                holder.itemView.getContext().getString(R.string.last_bus_chip),
                holder.itemView.getContext()));
        holder.lastBusChip.setTextDirection(direction);
        holder.lastBusChip.setOnClickListener(v -> {
            if (lastBusClickListener != null) {
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    lastBusClickListener.onLastBusClick(pos);
                }
            }
        });
        holder.lastBusDetails.setTypeface(
                hebrewTypeface(holder.itemView.getContext()));
        holder.lastBusDetails.setTextDirection(direction);
        if (sign.lastBusExpanded) {
            holder.lastBusDetails.setVisibility(View.VISIBLE);
            holder.lastBusDetails.setText(withSignFonts(
                    sign.lastBusText == null ? "" : sign.lastBusText,
                    holder.itemView.getContext()));
        } else {
            holder.lastBusDetails.setVisibility(View.GONE);
        }

        holder.itemView.setOnLongClickListener(v -> {
            if (longClickListener != null) {
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    longClickListener.onSignLongClick(pos);
                }
            }
            return true;
        });
        holder.itemView.setOnClickListener(v -> {
            if (clickListener != null) {
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    clickListener.onSignClick(pos);
                }
            }
        });
    }

    /** Blue square: one line, or all lines stacked when several. */
    static String headerLines(SignData sign) {
        StringBuilder sb = new StringBuilder();
        for (String line : sign.lines()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(bidiSafeLine(line));
        }
        return sb.toString();
    }

    /**
     * A line number with a Hebrew letter (39א) inside the left-to-right
     * main row gets bidi-reordered to the other end of the row. Forcing
     * a left-to-right embedding keeps it as 39א at the start, like
     * every other line.
     */
    static String bidiSafeLine(String line) {
        return "\u202A" + line + "\u202C";
    }

    /**
     * Regular or large sign text. Sizes are set on every bind because
     * holders are recycled and the setting can change at any time.
     * Rows grow with the text so nothing is clipped.
     */
    private void applyTextSizes(SignViewHolder holder) {
        float density = holder.itemView.getResources()
                .getDisplayMetrics().density;
        int rowHeight = Math.round((largeText ? 104 : 88) * density);
        for (int i = 0; i < holder.rows.length; i++) {
            android.view.ViewGroup.LayoutParams params =
                    holder.rows[i].getLayoutParams();
            if (params != null && params.height != rowHeight) {
                params.height = rowHeight;
                holder.rows[i].setLayoutParams(params);
            }
            holder.mainRows[i].setAutoSizeTextTypeUniformWithConfiguration(
                    largeText ? 30 : 26, largeText ? 52 : 44, 2,
                    TypedValue.COMPLEX_UNIT_SP);
            holder.subRows[i].setAutoSizeTextTypeUniformWithConfiguration(
                    largeText ? 18 : 15, largeText ? 26 : 22, 1,
                    TypedValue.COMPLEX_UNIT_SP);
        }
        holder.status.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                largeText ? 17 : 14);
        holder.lastBusChip.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                largeText ? 16 : 13);
        holder.lastBusDetails.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                largeText ? 19 : 16);
        holder.topWhite.setAutoSizeTextTypeUniformWithConfiguration(
                largeText ? 17 : 14, largeText ? 46 : 40, 2,
                TypedValue.COMPLEX_UNIT_SP);
    }

    private static String headerText(SignData sign, String language) {
        String prefix = "he".equals(language) ? "מס׳ "
                : "es".equals(language) ? "n.º " : "no. ";
        String name = NameTranslator.forLanguage(
                sign.stopName, sign.stopNameEn, language);
        if (name != null && !name.isEmpty()) {
            return name + "\n" + prefix + sign.stopCode;
        }
        return prefix + sign.stopCode;
    }

    /**
     * Main line of a sign row: big time + countdown, digits/Latin only so it
     * renders in the user's retro sign font.
     */
    static String arrivalMainText(Arrival arrival, long now, boolean showLine,
                                  boolean hebrew) {
        return arrivalMainText(arrival, now, showLine, hebrew ? "he" : "en");
    }

    static String arrivalMainText(Arrival arrival, long now, boolean showLine,
                                  String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        String time = TIME_FORMAT.format(
                Instant.ofEpochMilli(arrival.etaEpochMillis).atZone(ISRAEL));
        long minutes = Math.round((arrival.etaEpochMillis - now) / 60_000.0);
        // The header already names the line on a single-line sign, so only
        // repeat it in each row when several lines share the sign.
        String line = !showLine || arrival.lineNumber == null
                ? "" : bidiSafeLine(arrival.lineNumber) + " · ";
        if (minutes <= 0) {
            return line + time + (hebrew ? " · עכשיו"
                    : spanish ? " · ahora" : " · now");
        }
        return hebrew
                ? line + time + " · בעוד " + minutes + " דקות"
                : spanish ? line + time + " · en " + minutes + " min"
                : line + time + " · in " + minutes + " min";
    }

    /**
     * Secondary line of a sign row, smaller: destination and operator,
     * prefixed by a shape marker instead of a live/timetable word:
     * a solid dot for a live prediction, a hollow dot for a planned
     * timetable time. Shape plus the existing color/dimming keeps
     * the distinction clear in every theme and without relying on
     * color alone. Cancelled trips keep their word.
     */
    static String arrivalSubText(Arrival arrival, boolean live, boolean hebrew) {
        return arrivalSubText(arrival, live, hebrew ? "he" : "en");
    }

    static String arrivalSubText(Arrival arrival, boolean live, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        StringBuilder sb = new StringBuilder();
        sb.append(arrival.cancelled ? "✕ " : live ? "● " : "○ ");
        // Non-Hebrew interface: official English names from the feed
        // when present (Spanish translates their common words),
        // translated/transliterated Hebrew otherwise. The original
        // values stay untouched for direction filtering.
        String destination = Arrival.cleanDestination(NameTranslator.forLanguage(
                arrival.destination, arrival.destinationEn, language));
        if (destination != null) {
            sb.append(destination);
        }
        String operator = NameTranslator.forLanguage(
                arrival.operator, arrival.operatorEn, language);
        if (operator != null && !operator.trim().isEmpty()
                && !operator.trim().equals("-")) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(operator.trim());
        }
        if (arrival.cancelled) {
            if (sb.length() > 2) {
                sb.append(" · ");
            }
            sb.append(hebrew ? "בוטלה" : spanish ? "cancelada" : "cancelled");
        }
        return sb.toString();
    }

    /** What went wrong, in plain words, per failure kind. */
    static String errorKindText(ProviderException.Kind kind, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        if (kind == ProviderException.Kind.NETWORK) {
            return hebrew ? "בעיית אינטרנט"
                    : spanish ? "Problema de internet"
                    : "Internet problem";
        }
        if (kind == ProviderException.Kind.INVALID_STOP) {
            return hebrew ? "התחנה לא נמצאה"
                    : spanish ? "Parada no encontrada"
                    : "Stop not found";
        }
        return hebrew ? "מקור הנתונים לא זמין"
                : spanish ? "Fuente de datos no disponible"
                : "Data source unavailable";
    }

    private static String emptyText(SignData sign, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        switch (sign.state == null ? SignData.State.LOADING : sign.state) {
            case ERROR:
                // Say what failed; never dress a failed check up as
                // "no departures".
                return errorKindText(sign.errorKind, language);
            case EMPTY:
                // Only a conclusive check lands here. Night / Shabbat:
                // no departures is a normal state, not an error.
                return hebrew ? "אין נסיעות קרובות"
                        : spanish ? "Sin salidas próximas"
                        : "No upcoming departures";
            case LOADING:
            default:
                return hebrew ? "בודק…" : spanish ? "Comprobando…" : "Checking…";
        }
    }

    static String statusText(SignData sign, long now, boolean hebrew) {
        return statusText(sign, now, hebrew ? "he" : "en");
    }

    static String statusText(SignData sign, long now, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        switch (sign.state == null ? SignData.State.LOADING : sign.state) {
            case LOADING:
                String updating = hebrew ? "מעדכן…"
                        : spanish ? "Actualizando…" : "Updating…";
                return sign.lastUpdatedEpochMillis > 0
                        ? updating + " · " + freshness(sign, now, language)
                        : updating;
            case ERROR: {
                StringBuilder sb = new StringBuilder(errorKindText(
                        sign.errorKind, language));
                sb.append(" · ").append(hebrew
                        ? "הקש על השלט כדי לנסות שוב"
                        : spanish ? "Toca el cartel para reintentar"
                        : "Tap the sign to retry");
                if (Freshness.isClockUnreliable(
                        sign.lastUpdatedEpochMillis, now)) {
                    sb.append(" · ").append(hebrew
                            ? "בדוק את שעון המכשיר"
                            : spanish ? "Revisa el reloj del dispositivo"
                            : "Check the device clock");
                } else if (Freshness.oldestVisibleAgeMs(sign, now) >= 0) {
                    // Age of the oldest time still shown, so a partial
                    // failure cannot hide behind a fresh line's stamp.
                    sb.append(" · ").append(hebrew ? "הזמן הישן ביותר "
                            : spanish ? "Hora más antigua "
                            : "Oldest time shown ");
                    sb.append(ageText(Freshness.oldestVisibleAgeMs(sign, now),
                            language));
                } else if (sign.lastUpdatedEpochMillis > 0) {
                    sb.append(" · ").append(hebrew
                            ? "הנתון האחרון ישן מדי ולא מוצג · "
                            : spanish
                            ? "El último dato es demasiado antiguo y no se muestra · "
                            : "Last data too old to show · ");
                    sb.append(freshness(sign, now, language));
                }
                return sb.toString();
            }
            case EMPTY:
            case READY:
            default:
                StringBuilder sb = new StringBuilder();
                if (sign.scheduledOnly) {
                    sb.append(hebrew ? "לפי לוח הזמנים · "
                            : spanish ? "Según el horario · "
                            : "According to timetable · ");
                }
                sb.append(freshness(sign, now, language));
                return sb.toString();
        }
    }

    /**
     * A live prediction only counts as live while it is fresh. Cached rows
     * from an old fetch must not be
     * shown in the live accent color.
     */
    static boolean isLiveFresh(SignData sign, Arrival arrival, long now) {
        return arrival.live && !arrival.cancelled
                && Freshness.isDisplayable(sign, arrival, now);
    }

    private static int themeColor(Context context, int attr) {
        TypedValue value = new TypedValue();
        context.getTheme().resolveAttribute(attr, value, true);
        return value.data;
    }

    /** Timetable rows: clearly dimmer on dot-matrix/LCD, slightly on yellow. */
    private static float dimmedAlpha(Context context) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(R.attr.signFontFamily, value, true)
                && (value.resourceId == R.font.orange
                || value.resourceId == R.font.lcd)) {
            return 0.55f;
        }
        return 0.8f;
    }

    private static int cancelledColor(Context context) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(R.attr.signFontFamily, value, true)
                && value.resourceId == R.font.orange) {
            return 0xFFFF5252; // bright red, readable on the black theme
        }
        return 0xFFD10000;
    }

    /**
     * Hebrew display font matching the active sign theme: Karantina Bold
     * for the default yellow sign, DotMatrix Sans Bold for the orange
     * dot-matrix theme, Handjet Black for the LCD theme (see README
     * credits). Fonts are stored Base64-encoded in assets and decoded to
     * the cache dir on first use, subset to Latin + Hebrew.
     */
    static synchronized Typeface hebrewTypeface(Context context) {
        return loadTypeface(context, hebrewFontAsset(context));
    }

    /**
     * Karantina in every theme: the only embedded sign font whose
     * subset includes accented Latin (á, é, í, ó, ú, ñ…), which the
     * dot-matrix and LCD subsets lack, so Spanish accents are spanned
     * to it instead of falling back to a system font.
     */
    static synchronized Typeface accentTypeface(Context context) {
        return loadTypeface(context, "karantina_bold.ttf.b64");
    }

    private static synchronized Typeface loadTypeface(Context context,
                                                      String asset) {
        Typeface cached = hebrewTypefaces.get(asset);
        if (cached != null) {
            return cached;
        }
        Typeface typeface;
        try {
            String fileName = asset.replace(".b64", "");
            File fontFile = new File(context.getCacheDir(), fileName);
            long expected = expectedFontSize(asset);
            if (!fontFile.exists() || fontFile.length() != expected) {
                ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                try (InputStream in = context.getAssets().open(asset)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        encoded.write(buffer, 0, read);
                    }
                }
                try (FileOutputStream out = new FileOutputStream(fontFile)) {
                    out.write(Base64.getMimeDecoder().decode(encoded.toByteArray()));
                }
            }
            typeface = Typeface.createFromFile(fontFile);
        } catch (Exception e) {
            // Never leave Hebrew invisible: fall back to a system font.
            typeface = Typeface.create("sans-serif", Typeface.BOLD);
        }
        hebrewTypefaces.put(asset, typeface);
        return typeface;
    }

    private static String hebrewFontAsset(Context context) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(R.attr.signFontFamily, value, true)) {
            if (value.resourceId == R.font.orange) {
                return "dotmatrix_bold.ttf.b64";
            }
            if (value.resourceId == R.font.lcd) {
                return "handjet_black.ttf.b64";
            }
        }
        return "karantina_bold.ttf.b64";
    }

    private static long expectedFontSize(String asset) {
        switch (asset) {
            case "dotmatrix_bold.ttf.b64":
                return 40020;
            case "handjet_black.ttf.b64":
                return 29344;
            default:
                return 47652;
        }
    }

    /**
     * The retro sign fonts ship blank glyphs for Hebrew (present in the cmap
     * but with no outlines), so Android font fallback never kicks in and
     * Hebrew destinations/stop names render as empty space. Force Hebrew
     * runs to the embedded Karantina Bold, a hand-painted-signage style
     * Hebrew display font; Latin/digits keep the user's sign font.
     */
    static CharSequence withHebrewFont(String text, Typeface hebrewTypeface) {
        return spanRuns(text, hebrewTypeface, hebrewTypeface);
    }

    /**
     * Hebrew runs in the theme's Hebrew sign font, accented Latin
     * runs (Spanish) in Karantina; plain Latin/digits keep the
     * view's own sign font.
     */
    static CharSequence withSignFonts(String text, Context context) {
        if (text == null) {
            return "";
        }
        return spanRuns(text, hebrewTypeface(context),
                accentTypeface(context));
    }

    /** Re-span a TextView's current text (static labels/dialogs). */
    static void applySignFonts(TextView view) {
        view.setText(withSignFonts(view.getText().toString(),
                view.getContext()));
    }

    private static CharSequence spanRuns(String text, Typeface hebrewTypeface,
                                         Typeface accentTypeface) {
        SpannableString spanned = new SpannableString(text);
        int start = -1;
        int kind = 0; // 1 = Hebrew, 2 = accented Latin, 3 = live marker
        for (int i = 0; i <= text.length(); i++) {
            int k = 0;
            if (i < text.length()) {
                char c = text.charAt(i);
                if (c >= '\u0590' && c <= '\u05FF') {
                    k = 1;
                } else if (c >= '\u00C0' && c <= '\u00FF') {
                    k = 2;
                } else if (c == '●' || c == '○' || c == '✕') {
                    // Sign fonts may lack these glyphs; a system font
                    // guarantees the live/timetable marker is visible
                    // in every theme.
                    k = 3;
                }
            }
            if (k != kind) {
                if (kind != 0 && start >= 0) {
                    spanned.setSpan(new TypefaceSpan(kind == 1
                                    ? hebrewTypeface
                                    : kind == 2 ? accentTypeface
                                    : Typeface.create("sans-serif",
                                            Typeface.BOLD)),
                            start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (kind == 3 && text.charAt(start) == '●') {
                        // Solid live dot slightly larger than the
                        // hollow timetable dot, another non-color cue.
                        spanned.setSpan(
                                new android.text.style.RelativeSizeSpan(1.25f),
                                start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
                start = i;
                kind = k;
            }
        }
        return spanned;
    }

    private static String freshness(SignData sign, long now, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        if (sign.lastUpdatedEpochMillis <= 0) {
            return hebrew ? "עוד לא עודכן"
                    : spanish ? "Aún sin actualizar" : "Not updated yet";
        }
        return ageText(now - sign.lastUpdatedEpochMillis, language);
    }

    /** "Updated 5 minutes ago", with hours and days for old data. */
    static String ageText(long ageMs, String language) {
        boolean hebrew = "he".equals(language);
        boolean spanish = "es".equals(language);
        long seconds = Math.max(0, ageMs / 1000);
        if (seconds < 10) {
            return hebrew ? "עודכן עכשיו"
                    : spanish ? "Actualizado ahora" : "Updated just now";
        }
        if (seconds < 60) {
            return hebrew ? "עודכן לפני " + seconds + " שניות"
                    : spanish ? "Actualizado hace " + seconds + " segundos"
                    : "Updated " + seconds + " seconds ago";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            if (hebrew) {
                return minutes == 1 ? "עודכן לפני דקה"
                        : "עודכן לפני " + minutes + " דקות";
            }
            if (spanish) {
                return minutes == 1 ? "Actualizado hace un minuto"
                        : "Actualizado hace " + minutes + " minutos";
            }
            return minutes == 1 ? "Updated a minute ago"
                    : "Updated " + minutes + " minutes ago";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            if (hebrew) {
                return hours == 1 ? "עודכן לפני שעה"
                        : hours == 2 ? "עודכן לפני שעתיים"
                        : "עודכן לפני " + hours + " שעות";
            }
            if (spanish) {
                return hours == 1 ? "Actualizado hace una hora"
                        : "Actualizado hace " + hours + " horas";
            }
            return hours == 1 ? "Updated an hour ago"
                    : "Updated " + hours + " hours ago";
        }
        long days = hours / 24;
        if (hebrew) {
            return days == 1 ? "עודכן לפני יום"
                    : days == 2 ? "עודכן לפני יומיים"
                    : "עודכן לפני " + days + " ימים";
        }
        if (spanish) {
            return days == 1 ? "Actualizado hace un día"
                    : "Actualizado hace " + days + " días";
        }
        return days == 1 ? "Updated a day ago"
                : "Updated " + days + " days ago";
    }

    public static class SignViewHolder extends RecyclerView.ViewHolder {
        TextView blueSquare, topWhite;
        View[] rows;
        TextView[] mainRows;
        TextView[] subRows;
        TextView status;
        TextView lastBusChip;
        TextView lastBusDetails;

        public SignViewHolder(@NonNull View itemView) {
            super(itemView);
            blueSquare = itemView.findViewById(R.id.blueSquare);
            topWhite = itemView.findViewById(R.id.top_white);
            rows = new View[]{
                    itemView.findViewById(R.id.row1),
                    itemView.findViewById(R.id.row2),
                    itemView.findViewById(R.id.row3),
                    itemView.findViewById(R.id.row4),
                    itemView.findViewById(R.id.row5)};
            mainRows = new TextView[]{
                    itemView.findViewById(R.id.row1Main),
                    itemView.findViewById(R.id.row2Main),
                    itemView.findViewById(R.id.row3Main),
                    itemView.findViewById(R.id.row4Main),
                    itemView.findViewById(R.id.row5Main)};
            subRows = new TextView[]{
                    itemView.findViewById(R.id.row1Sub),
                    itemView.findViewById(R.id.row2Sub),
                    itemView.findViewById(R.id.row3Sub),
                    itemView.findViewById(R.id.row4Sub),
                    itemView.findViewById(R.id.row5Sub)};
            status = itemView.findViewById(R.id.status);
            lastBusChip = itemView.findViewById(R.id.lastBusChip);
            lastBusDetails = itemView.findViewById(R.id.lastBusDetails);
        }
    }
}
