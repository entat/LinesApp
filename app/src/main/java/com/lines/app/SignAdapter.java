package com.lines.app;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.view.LayoutInflater;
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
import java.util.List;
import java.util.Locale;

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

    private static Typeface hebrewTypeface;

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

        holder.blueSquare.setText(withHebrewFont(sign.lineNumber, hebrewTypeface(holder.itemView.getContext())));
        holder.topWhite.setText(withHebrewFont(headerText(sign), hebrewTypeface(holder.itemView.getContext())));

        for (int i = 0; i < holder.mainRows.length; i++) {
            if (sign.arrivals != null && i < sign.arrivals.size()) {
                Arrival arrival = sign.arrivals.get(i);
                holder.mainRows[i].setText(arrivalMainText(arrival, now));
                holder.subRows[i].setText(withHebrewFont(arrivalSubText(arrival), hebrewTypeface(holder.itemView.getContext())));
            } else if (i == 0 && (sign.arrivals == null || sign.arrivals.isEmpty())) {
                holder.mainRows[i].setText(emptyText(sign));
                holder.subRows[i].setText("");
            } else {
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
    static String arrivalMainText(Arrival arrival, long now) {
        String time = TIME_FORMAT.format(
                Instant.ofEpochMilli(arrival.etaEpochMillis).atZone(ISRAEL));
        long minutes = Math.round((arrival.etaEpochMillis - now) / 60_000.0);
        if (minutes <= 0) {
            return time + "  ·  now";
        }
        return time + "  ·  in " + minutes + " min";
    }

    /**
     * Secondary line of a sign row, smaller: destination, operator and
     * whether the time is live or from the timetable.
     */
    static String arrivalSubText(Arrival arrival) {
        StringBuilder sb = new StringBuilder();
        String destination = Arrival.cleanDestination(arrival.destination);
        if (destination != null) {
            sb.append(destination);
        }
        if (arrival.operator != null && !arrival.operator.trim().isEmpty()
                && !arrival.operator.trim().equals("-")) {
            if (sb.length() > 0) {
                sb.append("  ·  ");
            }
            sb.append(arrival.operator.trim());
        }
        if (sb.length() > 0) {
            sb.append("  ·  ");
        }
        sb.append(arrival.live ? "live" : "timetable");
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

    private static String statusText(SignData sign, long now) {
        switch (sign.state) {
            case LOADING:
                return sign.lastUpdatedEpochMillis > 0
                        ? "Updating…  ·  " + freshness(sign, now)
                        : "Updating…";
            case ERROR:
                return "Tap sign to retry"
                        + (sign.lastUpdatedEpochMillis > 0
                        ? "  ·  last " + freshness(sign, now) : "");
            case EMPTY:
            case READY:
            default:
                StringBuilder sb = new StringBuilder();
                if (sign.scheduledOnly) {
                    sb.append("According to timetable  ·  ");
                }
                sb.append(freshness(sign, now));
                return sb.toString();
        }
    }

    /**
     * Karantina Bold, embedded for Hebrew (see README credits). The font is
     * stored Base64-encoded in assets (karantina_bold.ttf.b64) and decoded
     * to the cache dir on first use; SHA-256 of the decoded TTF is
     * b4dffccbbbd094e6bb1d3c5b116eee48b54bc4c6f4b308e2df706149d1255c11.
     */
    static synchronized Typeface hebrewTypeface(Context context) {
        if (hebrewTypeface == null) {
            try {
                File fontFile = new File(context.getCacheDir(), "karantina_bold.ttf");
                if (!fontFile.exists() || fontFile.length() != 47652) {
                    ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                    try (InputStream in = context.getAssets().open("karantina_bold.ttf.b64")) {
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
                hebrewTypeface = Typeface.createFromFile(fontFile);
            } catch (Exception e) {
                // Never leave Hebrew invisible: fall back to a system font.
                hebrewTypeface = Typeface.create("sans-serif", Typeface.BOLD);
            }
        }
        return hebrewTypeface;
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
            return "not updated yet";
        }
        long seconds = Math.max(0, (now - sign.lastUpdatedEpochMillis) / 1000);
        if (seconds < 10) {
            return "updated just now";
        }
        if (seconds < 60) {
            return "updated " + seconds + "s ago";
        }
        long minutes = seconds / 60;
        return "updated " + minutes + (minutes == 1 ? " min ago" : " mins ago");
    }

    public static class SignViewHolder extends RecyclerView.ViewHolder {
        TextView blueSquare, topWhite;
        TextView[] mainRows;
        TextView[] subRows;
        TextView status;

        public SignViewHolder(@NonNull View itemView) {
            super(itemView);
            blueSquare = itemView.findViewById(R.id.blueSquare);
            topWhite = itemView.findViewById(R.id.top_white);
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
