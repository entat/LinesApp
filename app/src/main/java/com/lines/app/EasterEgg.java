package com.lines.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Base64;


/**
 * Easter egg: ten taps on the app name and the duck shows up,
 * bouncing, spinning and singing. No emoji: the duck is drawn on
 * a canvas (white body, orange beak, the torn glowing sock on
 * its head under a sombrero), musical notes float up. Only the
 * X button on the opposite side of the screen sends it away:
 * tapping the duck, or tapping the app name again, just makes
 * it hop. The sound is the app owner's own voice clip, shipped
 * Base64-encoded in assets like the fonts (the push tooling
 * accepts text only) and decoded to cache at runtime; if that
 * ever fails, an original mariachi-flavoured riff generated in
 * code plays instead. No borrowed recording ships with the app.
 */
final class EasterEgg {

    private EasterEgg() {
    }

    private static DuckView activeDuck;
    private static Runnable activeDismiss;

    static void show(Activity activity) {
        // Already dancing: extra taps on the app name never dismiss
        // it, they just make it hop again.
        if (activeDuck != null && activeDuck.getParent() != null) {
            activeDuck.hop();
            return;
        }
        FrameLayout decor = (FrameLayout) activity.getWindow().getDecorView();
        DuckView duck = new DuckView(activity);
        duck.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        decor.addView(duck);
        activeDuck = duck;

        // The one and only way out: a clear X button on the
        // opposite side of the screen from the app name.
        TextView close = new TextView(activity);
        close.setText("\u2715");
        close.setTextSize(30);
        close.setTextColor(Color.WHITE);
        close.setGravity(android.view.Gravity.CENTER);
        close.setBackgroundColor(0xCCB3202C);
        int size = (int) (56 * activity.getResources()
                .getDisplayMetrics().density);
        FrameLayout.LayoutParams closeParams =
                new FrameLayout.LayoutParams(size, size);
        boolean rtl = decor.getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL;
        closeParams.gravity = android.view.Gravity.TOP
                | (rtl ? android.view.Gravity.LEFT
                        : android.view.Gravity.RIGHT);
        int margin = size / 3;
        closeParams.setMargins(margin, margin, margin, margin);
        close.setLayoutParams(closeParams);
        decor.addView(close);

        // The owner's own voice clip, looping while the duck
        // dances. If it cannot be decoded for any reason, the
        // generated riff takes over so the duck is never silent.
        VoiceClip voice = new VoiceClip();
        Melody music = new Melody();
        if (!voice.start(activity)) {
            music.start();
        }

        activeDismiss = () -> {
            voice.stop();
            music.stop();
            decor.removeView(duck);
            decor.removeView(close);
            activeDuck = null;
            activeDismiss = null;
        };
        close.setOnClickListener(v -> activeDismiss.run());
        // Tapping the duck itself does not dismiss it either.
        duck.setOnClickListener(v -> duck.hop());
    }

    /** The duck itself, drawn and animated on a canvas. */
    static final class DuckView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long start = System.currentTimeMillis();
        private long hopStartMillis;

        /** An extra-big hop, for taps that must not dismiss it. */
        void hop() {
            hopStartMillis = System.currentTimeMillis();
            postInvalidateOnAnimation();
        }

        DuckView(Context context) {
            super(context);
            setBackgroundColor(0xB3102030);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float t = (System.currentTimeMillis() - start) / 1000f;
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            // Bounce on the beat (two hops a second), sway and spin.
            float bounce = Math.abs((float) Math.sin(t * Math.PI * 2));
            float hopAge = (System.currentTimeMillis() - hopStartMillis)
                    / 1000f;
            float hop = hopAge < 0.6f
                    ? (float) Math.sin(hopAge / 0.6f * Math.PI) : 0f;
            float cy = h * 0.52f - bounce * h * 0.10f - hop * h * 0.14f;
            float sway = (float) Math.sin(t * Math.PI * 2) * w * 0.06f;
            float tilt = (float) Math.sin(t * Math.PI * 4) * 14f;
            float phrase = t % 2.24f;
            float spin = phrase < 0.45f
                    ? phrase / 0.45f * 360f : 0f;
            float scale = Math.min(w, h) / 340f;

            drawNotes(canvas, t, w, h);
            drawCaption(canvas, t, cx, h);

            canvas.save();
            canvas.translate(cx + sway, cy);
            canvas.rotate(tilt + spin);
            canvas.scale(scale, scale);
            drawDuck(canvas, t);
            canvas.restore();

            // Dances until the X button; nothing else dismisses it.
            postInvalidateOnAnimation();
        }

        private void drawDuck(Canvas c, float t) {
            // Feet, kicking alternately.
            paint.setColor(0xFFF28C1E);
            float kick = (float) Math.sin(t * Math.PI * 4) * 10f;
            c.drawOval(new RectF(-52, 78 + kick, -8, 96 + kick), paint);
            c.drawOval(new RectF(8, 78 - kick, 52, 96 - kick), paint);

            // Tail.
            paint.setColor(0xFFF4F1E6);
            Path tail = new Path();
            tail.moveTo(-78, 6);
            tail.quadTo(-128, -34, -116, 18);
            tail.quadTo(-100, 34, -78, 30);
            tail.close();
            c.drawPath(tail, paint);

            // Body.
            c.drawOval(new RectF(-92, -34, 92, 88), paint);
            paint.setColor(0xFFE3DCC8);
            c.drawOval(new RectF(-60, 26, 66, 84), paint);

            // Wing, flapping like it is clapping along.
            float flap = (float) Math.sin(t * Math.PI * 4) * 26f;
            c.save();
            c.translate(-6, 6);
            c.rotate(-18 - flap);
            paint.setColor(0xFFFFFFFF);
            c.drawOval(new RectF(-58, -12, 34, 44), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4);
            paint.setColor(0xFFCFC7AE);
            c.drawOval(new RectF(-58, -12, 34, 44), paint);
            paint.setStyle(Paint.Style.FILL);
            c.restore();

            // Head.
            paint.setColor(0xFFFFFFFF);
            c.drawCircle(58, -66, 52, paint);

            // The torn glowing sock, worn as a hat.
            paint.setColor(0xFF39E6C3);
            Path sock = new Path();
            sock.moveTo(18, -102);
            sock.quadTo(30, -150, 66, -146);
            sock.quadTo(104, -142, 100, -104);
            sock.quadTo(96, -84, 76, -88);
            sock.quadTo(84, -70, 66, -76);
            sock.quadTo(46, -82, 40, -92);
            sock.quadTo(24, -88, 18, -102);
            sock.close();
            c.drawPath(sock, paint);
            paint.setColor(0xFF8FF7E2);
            c.drawCircle(52, -122, 7, paint);
            c.drawCircle(80, -112, 5, paint);
            paint.setColor(0xFF1FA98C);
            c.drawRect(16, -104, 102, -94, paint);

            drawSombrero(c, t);

            // Beak, opening and closing as it sings.
            float open = 6 + Math.abs((float) Math.sin(t * Math.PI * 3)) * 16;
            paint.setColor(0xFFF28C1E);
            Path upper = new Path();
            upper.moveTo(92, -78);
            upper.quadTo(146, -84, 150, -66);
            upper.quadTo(120, -54, 94, -58);
            upper.close();
            c.drawPath(upper, paint);
            Path lower = new Path();
            lower.moveTo(94, -56);
            lower.quadTo(126, -50, 142, -60 + open);
            lower.quadTo(118, -34 + open, 96, -44);
            lower.close();
            paint.setColor(0xFFD96F0A);
            c.drawPath(lower, paint);

            // Eye, happy and a little dizzy from spinning.
            paint.setColor(0xFF1B1B1B);
            c.drawCircle(72, -80, 7, paint);
            paint.setColor(Color.WHITE);
            c.drawCircle(74.5f, -82.5f, 2.6f, paint);
            paint.setColor(0xFFFFB3A7);
            c.drawCircle(48, -52, 10, paint);
        }

        /**
         * A proper sombrero over the glowing sock: wide straw brim
         * with a colourful woven band, tall crown, pom-poms around
         * the edge, bobbing and tilting as the duck dances. The
         * sock still peeks out underneath.
         */
        private void drawSombrero(Canvas c, float t) {
            float bob = (float) Math.sin(t * Math.PI * 4) * 4f;
            c.save();
            c.translate(58, -104 + bob);
            c.rotate(-8 + (float) Math.sin(t * Math.PI * 2) * 6f);

            // Crown.
            paint.setColor(0xFFF2C14E);
            Path crown = new Path();
            crown.moveTo(-44, 0);
            crown.quadTo(-40, -52, 0, -56);
            crown.quadTo(40, -52, 44, 0);
            crown.close();
            c.drawPath(crown, paint);
            paint.setColor(0xFFE0A93C);
            c.drawOval(new RectF(-30, -62, 30, -44), paint);

            // Woven band on the crown, with zigzag stitching.
            paint.setColor(0xFFC1272D);
            c.drawRect(-45, -18, 45, -2, paint);
            paint.setColor(0xFFFFD94D);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3);
            Path zigzag = new Path();
            for (int i = 0; i <= 8; i++) {
                float x = -40 + i * 10f;
                float y = (i % 2 == 0) ? -15 : -5;
                if (i == 0) {
                    zigzag.moveTo(x, y);
                } else {
                    zigzag.lineTo(x, y);
                }
            }
            c.drawPath(zigzag, paint);
            paint.setStyle(Paint.Style.FILL);

            // Wide brim, curving up at the edges.
            paint.setColor(0xFFF7D117);
            Path brim = new Path();
            brim.moveTo(-118, -6);
            brim.quadTo(-70, 16, 0, 14);
            brim.quadTo(70, 16, 118, -6);
            brim.quadTo(70, -12, 0, -10);
            brim.quadTo(-70, -12, -118, -6);
            brim.close();
            c.drawPath(brim, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(4);
            paint.setColor(0xFFD96F0A);
            c.drawPath(brim, paint);
            // Woven rings on the brim.
            paint.setStrokeWidth(3);
            paint.setColor(0xFF2E9E5B);
            c.drawOval(new RectF(-96, -8, 96, 12), paint);
            paint.setColor(0xFFC1272D);
            c.drawOval(new RectF(-72, -7, 72, 10), paint);
            paint.setStyle(Paint.Style.FILL);

            // Pom-poms dancing around the brim edge.
            int[] pomColors = {0xFFC1272D, 0xFF2E9E5B, 0xFF2471A3,
                    0xFFFF7BAC, 0xFFFFD94D};
            for (int i = 0; i < 9; i++) {
                float x = -104 + i * 26f;
                float y = 6 + (float) Math.sin(t * Math.PI * 4 + i) * 4f
                        - Math.abs(i - 4) * 1.6f;
                paint.setColor(pomColors[i % pomColors.length]);
                c.drawCircle(x, y, 7, paint);
                paint.setColor(0x66000000);
                c.drawCircle(x + 2, y + 2, 3, paint);
            }
            c.restore();
        }

        private void drawNotes(Canvas c, float t, float w, float h) {
            paint.setColor(0xFFFFD94D);
            paint.setTextSize(54);
            String[] notes = {"♪", "♫", "♩", "♪", "♬"};
            for (int i = 0; i < notes.length; i++) {
                float phase = (t * 0.35f + i * 0.21f) % 1f;
                float x = w * (0.14f + 0.18f * i)
                        + (float) Math.sin(t * 3 + i) * 18;
                float y = h * (0.86f - phase * 0.62f);
                paint.setAlpha((int) (255 * (1 - phase)));
                c.drawText(notes[i], x, y, paint);
            }
            paint.setAlpha(255);
        }

        private void drawCaption(Canvas c, float t, float cx, float h) {
            // The shout lands on the last beat of each phrase.
            float beat = t % 2.24f;
            if (beat < 1.96f) {
                return;
            }
            float pop = Math.min(1f, (beat - 1.96f) / 0.10f);
            paint.setColor(0xFFF7D117);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            paint.setTextSize(84 * (0.6f + 0.4f * pop));
            c.save();
            c.rotate(-4, cx, h * 0.86f);
            c.drawText("THANK YOU!", cx, h * 0.86f, paint);
            c.restore();
            paint.setFakeBoldText(false);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    /**
     * The owner's own voice clip ("thank you", on repeat),
     * stored Base64-encoded in assets and decoded to the cache
     * directory on first use, exactly like the theme fonts.
     * Loops for as long as the duck dances; the X button stops
     * it. Returns false from {@link #start} if anything fails,
     * so the caller can fall back to the generated riff.
     */
    static final class VoiceClip {
        static final String ASSET = "my_sound.mp3.b64";
        private MediaPlayer player;

        boolean start(Context context) {
            try {
                File file = new File(context.getCacheDir(),
                        "my_sound.mp3");
                if (!file.exists() || file.length() == 0) {
                    StringBuilder encoded = new StringBuilder();
                    try (InputStream in = context.getAssets()
                            .open(ASSET)) {
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = in.read(buffer)) > 0) {
                            encoded.append(new String(buffer, 0,
                                    read, "UTF-8"));
                        }
                    }
                    byte[] decoded = Base64.getMimeDecoder()
                            .decode(encoded.toString());
                    try (FileOutputStream out =
                                 new FileOutputStream(file)) {
                        out.write(decoded);
                    }
                }
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(
                                AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build());
                player.setDataSource(file.getAbsolutePath());
                player.setLooping(true);
                player.prepare();
                player.start();
                return true;
            } catch (Exception e) {
                stop();
                return false;
            }
        }

        void stop() {
            if (player != null) {
                try {
                    player.stop();
                } catch (IllegalStateException ignored) {
                    // Never started; releasing is enough.
                }
                player.release();
                player = null;
            }
        }
    }

    /**
     * Original mariachi-flavoured party riff, synthesized sample
     * by sample: a bright trumpet-style lead with a harmony third,
     * a bouncing bass line and chord stabs, ending each phrase on
     * a shouted chord where the caption pops. Written for this
     * duck in the same festive mood and rhythm as the classic,
     * without copying its melody.
     */
    static final class Melody {
        private volatile boolean playing;
        private Thread thread;
        private AudioTrack track;

        // Lead line, {frequency Hz, beats}; 0 = rest. One phrase
        // is eight beats; the last beat is the shout chord.
        static final double[][] PHRASE = {
                {698.46, 0.5}, {880.00, 0.5}, {1046.50, 0.5},
                {880.00, 0.5}, {698.46, 0.5}, {587.33, 0.5},
                {698.46, 1.0},
                {783.99, 0.5}, {1046.50, 0.5}, {1174.66, 0.5},
                {1046.50, 0.5}, {880.00, 0.5}, {698.46, 0.5},
                {0, 1.0},
        };
        // Bass line under the same eight beats, one note per beat.
        static final double[] BASS = {
                174.61, 174.61, 261.63, 174.61,
                196.00, 196.00, 261.63, 174.61};
        static final double BEAT_SECONDS = 0.28;
        static final double PHRASE_SECONDS = 8 * BEAT_SECONDS;

        void start() {
            playing = true;
            thread = new Thread(this::play, "duck-melody");
            thread.start();
        }

        void stop() {
            playing = false;
            if (track != null) {
                try {
                    track.pause();
                    track.flush();
                } catch (IllegalStateException ignored) {
                    // Already released; nothing to stop.
                }
            }
            if (thread != null) {
                thread.interrupt();
            }
        }

        private void play() {
            int sampleRate = 44100;
            int minBuffer = AudioTrack.getMinBufferSize(sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(sampleRate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(Math.max(minBuffer, sampleRate))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.play();
            try {
                while (playing) {
                    writePhrase(sampleRate);
                }
            } finally {
                track.stop();
                track.release();
                track = null;
            }
        }

        /** Renders one whole phrase, all voices mixed. */
        private void writePhrase(int sampleRate) {
            int count = (int) (sampleRate * PHRASE_SECONDS);
            short[] samples = new short[count];
            // Lead + harmony.
            double beat = 0;
            for (double[] note : PHRASE) {
                addNote(samples, sampleRate, note[0],
                        beat * BEAT_SECONDS, note[1] * BEAT_SECONDS,
                        0.42, true);
                if (note[0] > 0) {
                    // Harmony a major third up, quieter.
                    addNote(samples, sampleRate, note[0] * 1.2599,
                            beat * BEAT_SECONDS,
                            note[1] * BEAT_SECONDS, 0.16, true);
                }
                beat += note[1];
            }
            // Bouncing bass, two hits per beat.
            for (int i = 0; i < BASS.length; i++) {
                addNote(samples, sampleRate, BASS[i],
                        i * BEAT_SECONDS, BEAT_SECONDS * 0.45,
                        0.30, false);
                addNote(samples, sampleRate, BASS[i] * 2,
                        (i + 0.5) * BEAT_SECONDS, BEAT_SECONDS * 0.4,
                        0.18, false);
            }
            // Chord stabs on the off-beats, party style.
            double[] chord = {349.23, 440.00, 523.25};
            for (int i = 0; i < 7; i++) {
                for (double freq : chord) {
                    addNote(samples, sampleRate, freq,
                            (i + 0.5) * BEAT_SECONDS,
                            BEAT_SECONDS * 0.35, 0.10, true);
                }
            }
            // The shout: full chord on the last beat.
            double[] shout = {698.46, 880.00, 1046.50, 1396.91};
            for (double freq : shout) {
                addNote(samples, sampleRate, freq,
                        7 * BEAT_SECONDS, BEAT_SECONDS, 0.22, true);
            }
            if (playing) {
                track.write(samples, 0, count);
            }
        }

        private void addNote(short[] samples, int sampleRate,
                             double freq, double startSeconds,
                             double seconds, double volume,
                             boolean bright) {
            if (freq == 0) {
                return;
            }
            int start = (int) (sampleRate * startSeconds);
            int count = Math.min((int) (sampleRate * seconds),
                    samples.length - start);
            for (int i = 0; i < count; i++) {
                double time = i / (double) sampleRate;
                double envelope = Math.exp(-2.2 * i / count)
                        * Math.min(1.0, i / (sampleRate * 0.008));
                // Bright voices get trumpet-like harmonics.
                double value = Math.sin(2 * Math.PI * freq * time);
                if (bright) {
                    value += Math.sin(2 * Math.PI * freq * 2 * time)
                            * 0.45;
                    value += Math.sin(2 * Math.PI * freq * 3 * time)
                            * 0.20;
                    value /= 1.65;
                }
                int mixed = samples[start + i]
                        + (int) (value * envelope * volume
                                * Short.MAX_VALUE);
                samples[start + i] = (short) Math.max(Short.MIN_VALUE,
                        Math.min(Short.MAX_VALUE, mixed));
            }
        }
    }
}
