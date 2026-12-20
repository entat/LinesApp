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

    private static final ZoneId ISRAEL = ZoneId.of("Asia/Jerusalem");
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm", Locale.US);

    private static final Map<String, Typeface> hebrewTypefaces = new HashMap<>();

    private final OnSignLongClickListener longClickListener;
    private final OnSignClickListener clickListener;
    List<SignData> signDataList;

    public SignAdapter(List<SignData> signDataList,
                       OnSignLongClickListener longClickListener,
                       OnSignClickListener clickListener) {
        this.signDataList = signDataList;
        this.longClickListener = longClickListener;
        this.clickListener = clickListener;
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

        holder.blueSquare.setText(withHebrewFont(headerLines(sign), hebrewTypeface(holder.itemView.getContext())));
        holder.topWhite.setText(withHebrewFont(headerText(sign), hebrewTypeface(holder.itemView.getContext())));

        int normalColor = themeColor(holder.itemView.getContext(), R.attr.signCardText);
        int liveColor = themeColor(holder.itemView.getContext(), R.attr.signCardTextLine);
        int arrivalCount = sign.arrivals == null ? 0
                : Math.min(sign.arrivals.size(), holder.mainRows.length);
        for (int i = 0; i < holder.mainRows.length; i++) {
            // Only as many rows as there are arrivals (max 5); unused rows
            // are GONE so the sign shrinks instead of showing empty cells.
            // With no arrivals, one message row stays visible.
            holder.rows[i].setVisibility(
                    i < arrivalCount || (i == 0 && arrivalCount == 0)
                            ? View.VISIBLE : View.GONE);
            if (i < arrivalCount) {
                Arrival arrival = sign.arrivals.get(i);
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
                holder.mainRows[i].setText(withHebrewFont(
                        arrivalMainText(arrival, now, sign.lines().size() > 1),
                        hebrewTypeface(holder.itemView.getContext())));
                holder.subRows[i].setText(withHebrewFont(
                        arrivalSubText(arrival, live),
                        hebrewTypeface(holder.itemView.getContext())));
            } else if (i == 0 && arrivalCount == 0) {
                holder.mainRows[i].setTextColor(normalColor);
                holder.subRows[i].setTextColor(normalColor);
                holder.mainRows[i].setAlpha(1f);
                holder.subRows[i].setAlpha(1f);
                holder.mainRows[i].setText(emptyText(sign));
                holder.subRows[i].setText("");
                holder.subRows[i].setVisibility(View.GONE);
            } else {
                holder.mainRows[i].setPaintFlags(holder.mainRows[i].getPaintFlags()
                        & ~Paint.STRIKE_THRU_TEXT_FLAG);
                holder.mainRows[i].setText("");
                holder.subRows[i].setText("");
            }
        }
        holder.status.setText(withHebrewFont(statusText(sign, now), hebrewTypeface(holder.itemView.getContext())));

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
        return String.join("\n", sign.lines());
    }

    private static String headerText(SignData sign) {
        if (sign.stopName != null && !sign.stopName.isEmpty()) {
            return sign.stopName + "\nno. " + sign.stopCode;
        }
        return "no. " + sign.stopCode;
    }

    /**
     * Main line of a sign row: big time + countdown, digits/Latin only so it
     * renders in the user's retro sign font.
     */
    static String arrivalMainText(Arrival arrival, long now, boolean showLine) {
        String time = TIME_FORMAT.format(
                Instant.ofEpochMilli(arrival.etaEpochMillis).atZone(ISRAEL));
        long minutes = Math.round((arrival.etaEpochMillis - now) / 60_000.0);
        // The header already names the line on a single-line sign, so only
        // repeat it in each row when several lines share the sign.
        String line = !showLine || arrival.lineNumber == null
                ? "" : arrival.lineNumber + " · ";
        if (minutes <= 0) {
            return line + time + " · now";
        }
        return line + time + " · in " + minutes + " min";
    }

    /**
     * Secondary line of a sign row, smaller: destination, operator and
     * whether the time is live or from the timetable.
     */
    static String arrivalSubText(Arrival arrival, boolean live) {
        StringBuilder sb = new StringBuilder();
        String destination = Arrival.cleanDestination(arrival.destination);
        if (destination != null) {
            sb.append(destination);
        }
        if (arrival.operator != null && !arrival.operator.trim().isEmpty()
                && !arrival.operator.trim().equals("-")) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(arrival.operator.trim());
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        sb.append(arrival.cancelled ? "\u05d1\u05d5\u05d8\u05dc\u05d4"
                : live ? "live" : "timetable");
        return sb.toString();
    }

    private static String emptyText(SignData sign) {
        switch (sign.state) {
            case ERROR:
                return "Couldn't load arrivals";
            case EMPTY:
                // Night / Shabbat: no departures is a normal state, not an error.
                return "No upcoming departures";
            case LOADING:
            default:
                return "Loading…";
        }
    }

    static String statusText(SignData sign, long now) {
        switch (sign.state) {
            case LOADING:
                return sign.lastUpdatedEpochMillis > 0
                        ? "מעדכן… · " + freshness(sign, now)
                        : "מעדכן…";
            case ERROR:
                return "הקש על השלט כדי לנסות שוב"
                        + (sign.lastUpdatedEpochMillis > 0
                        ? " · עדכון אחרון " + freshness(sign, now) : "");
            case EMPTY:
            case READY:
            default:
                StringBuilder sb = new StringBuilder();
                if (sign.scheduledOnly) {
                    sb.append("לפי לוח הזמנים · ");
                }
                sb.append(freshness(sign, now));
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
                && sign.lastUpdatedEpochMillis > 0
                && now - sign.lastUpdatedEpochMillis < 3 * 60_000L;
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
        String asset = hebrewFontAsset(context);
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
        SpannableString spanned = new SpannableString(text);
        int start = -1;
        for (int i = 0; i <= text.length(); i++) {
            boolean hebrew = i < text.length()
                    && text.charAt(i) >= '\u0590' && text.charAt(i) <= '\u05FF';
            if (hebrew && start < 0) {
                start = i;
            } else if (!hebrew && start >= 0) {
                spanned.setSpan(new TypefaceSpan(hebrewTypeface), start, i,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                start = -1;
            }
        }
        return spanned;
    }

    private static String freshness(SignData sign, long now) {
        if (sign.lastUpdatedEpochMillis <= 0) {
            return "עוד לא עודכן";
        }
        long seconds = Math.max(0, (now - sign.lastUpdatedEpochMillis) / 1000);
        if (seconds < 10) {
            return "עודכן עכשיו";
        }
        if (seconds < 60) {
            return "עודכן לפני " + seconds + " שניות";
        }
        long minutes = seconds / 60;
        return minutes == 1 ? "עודכן לפני דקה"
                : "עודכן לפני " + minutes + " דקות";
    }

    public static class SignViewHolder extends RecyclerView.ViewHolder {
        TextView blueSquare, topWhite;
        View[] rows;
        TextView[] mainRows;
        TextView[] subRows;
        TextView status;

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
        }
    }
}
