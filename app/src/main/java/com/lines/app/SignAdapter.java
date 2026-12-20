package com.lines.app;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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

        holder.blueSquare.setText(sign.lineNumber);
        holder.topWhite.setText(headerText(sign));

        TextView[] rows = {holder.row1, holder.row2, holder.row3, holder.row4, holder.row5};
        for (int i = 0; i < rows.length; i++) {
            if (sign.arrivals != null && i < sign.arrivals.size()) {
                rows[i].setText(arrivalText(sign.arrivals.get(i), now));
            } else if (i == 0 && (sign.arrivals == null || sign.arrivals.isEmpty())) {
                rows[i].setText(emptyText(sign));
            } else {
                rows[i].setText("");
            }
        }
        holder.status.setText(statusText(sign, now));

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

    private static String arrivalText(Arrival arrival, long now) {
        String time = TIME_FORMAT.format(
                Instant.ofEpochMilli(arrival.etaEpochMillis).atZone(ISRAEL));
        long minutes = Math.round((arrival.etaEpochMillis - now) / 60_000.0);
        StringBuilder sb = new StringBuilder(time);
        if (minutes <= 0) {
            sb.append("  ·  now");
        } else if (minutes < 60) {
            sb.append("  ·  in ").append(minutes).append(" min");
        }
        if (arrival.destination != null && !arrival.destination.isEmpty()) {
            sb.append("  ·  ").append(arrival.destination);
        }
        if (!arrival.live) {
            sb.append("  (timetable)");
        }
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
        TextView row1, row2, row3, row4, row5;
        TextView status;

        public SignViewHolder(@NonNull View itemView) {
            super(itemView);
            blueSquare = itemView.findViewById(R.id.blueSquare);
            topWhite = itemView.findViewById(R.id.top_white);
            row1 = itemView.findViewById(R.id.row1);
            row2 = itemView.findViewById(R.id.row2);
            row3 = itemView.findViewById(R.id.row3);
            row4 = itemView.findViewById(R.id.row4);
            row5 = itemView.findViewById(R.id.row5);
            status = itemView.findViewById(R.id.status);
        }
    }
}
