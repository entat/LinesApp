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
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * Easter egg: ten taps on the app name and the duck shows up,
 * bouncing, spinning and singing over an original little
 * mariachi-flavoured riff generated in code. No audio files, no
 * borrowed melody, no emoji: the duck is drawn on a canvas (white
 * body, orange beak, the torn glowing sock on its head), musical
 * notes float up, and a tap anywhere sends it away. It also leaves
 * on its own after a few seconds.
 */
final class EasterEgg {

    private EasterEgg() {
    }

    private static final long DURATION_MS = 9_000;

    static void show(Activity activity) {
        FrameLayout decor = (FrameLayout) activity.getWindow().getDecorView();
        DuckView duck = new DuckView(activity);
        duck.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        decor.addView(duck);

        Melody melody = new Melody();
        melody.start();

        Handler handler = new Handler(Looper.getMainLooper());
        Runnable dismiss = () -> {
            melody.stop();
            decor.removeView(duck);
        };
        duck.setOnClickListener(v -> {
            handler.removeCallbacks(dismiss);
            dismiss.run();
        });
        handler.postDelayed(dismiss, DURATION_MS);
    }

    /** The duck itself, drawn and animated on a canvas. */
    static final class DuckView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long start = System.currentTimeMillis();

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
            float cy = h * 0.52f - bounce * h * 0.10f;
            float sway = (float) Math.sin(t * Math.PI * 2) * w * 0.06f;
            float tilt = (float) Math.sin(t * Math.PI * 4) * 14f;
            float spin = (t % 2.25f) < 0.45f
                    ? (t % 2.25f) / 0.45f * 360f : 0f;
            float scale = Math.min(w, h) / 340f;

            drawNotes(canvas, t, w, h);
            drawCaption(canvas, t, cx, h);

            canvas.save();
            canvas.translate(cx + sway, cy);
            canvas.rotate(tilt + spin);
            canvas.scale(scale, scale);
            drawDuck(canvas, t);
            canvas.restore();

            if (t * 1000 < DURATION_MS) {
                postInvalidateOnAnimation();
            }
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
            float beat = t % 2.25f;
            if (beat < 1.55f) {
                return;
            }
            float pop = Math.min(1f, (beat - 1.55f) / 0.12f);
            paint.setColor(0xFFF7D117);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setFakeBoldText(true);
            paint.setTextSize(84 * (0.6f + 0.4f * pop));
            c.save();
            c.rotate(-4, cx, h * 0.86f);
            c.drawText("¡TEQUILA!", cx, h * 0.86f, paint);
            c.restore();
            paint.setFakeBoldText(false);
            paint.setTextAlign(Paint.Align.LEFT);
        }
    }

    /**
     * Original riff, synthesized sample by sample: a bright plucked
     * arpeggio phrase that ends on a shouted chord. Written for this
     * duck; it borrows nothing but the party mood.
     */
    static final class Melody {
        private volatile boolean playing;
        private Thread thread;
        private AudioTrack track;

        // {frequency Hz, beats}; 0 = rest. Two phrases, then repeat.
        private static final double[][] PHRASE = {
                {523.25, 0.5}, {659.25, 0.5}, {783.99, 0.5}, {1046.50, 0.5},
                {880.00, 0.5}, {783.99, 0.5}, {659.25, 1.0},
                {587.33, 0.5}, {739.99, 0.5}, {880.00, 0.5}, {1174.66, 0.5},
                {1046.50, 1.5}, {0, 0.5},
        };
        private static final double BEAT_SECONDS = 0.30;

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
                    for (double[] note : PHRASE) {
                        if (!playing) {
                            break;
                        }
                        writeNote(sampleRate, note[0],
                                note[1] * BEAT_SECONDS);
                    }
                }
            } finally {
                track.stop();
                track.release();
                track = null;
            }
        }

        private void writeNote(int sampleRate, double freq, double seconds) {
            int count = (int) (sampleRate * seconds);
            short[] samples = new short[count];
            for (int i = 0; i < count; i++) {
                double time = i / (double) sampleRate;
                double envelope = Math.exp(-3.0 * i / count)
                        * Math.min(1.0, i / (sampleRate * 0.01));
                double value = freq == 0 ? 0
                        : Math.sin(2 * Math.PI * freq * time) * 0.75
                        + Math.sin(2 * Math.PI * freq * 2 * time) * 0.25;
                samples[i] = (short) (value * envelope * 0.55 * Short.MAX_VALUE);
            }
            track.write(samples, 0, count);
        }
    }
}
