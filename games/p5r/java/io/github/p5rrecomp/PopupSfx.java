package io.github.p5rrecomp;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.util.Log;

/** The pop-up's own sounds, made from sine waves and noise when it first opens. */
final class PopupSfx {
    private static final int RATE = 22050;
    private static final AudioTrack[] TRACKS = new AudioTrack[8];
    private static boolean built = false;

    static void play(int id) {
        if (id < 0 || id >= TRACKS.length || !P5Feedback.isSfxEnabled()) return;
        try {
            build();
            AudioTrack t = TRACKS[id];
            if (t == null || t.getState() != AudioTrack.STATE_INITIALIZED) return;
            if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) t.stop();
            t.reloadStaticData();
            t.setVolume(P5Feedback.menuGain());
            t.play();
        } catch (Throwable e) {
            Log.w("P5R-STATS", "sound failed", e);
        }
    }

    private static synchronized void build() {
        if (built) return;
        built = true;
        for (int i = 0; i < TRACKS.length; i++) {
            short[] pcm = synth(i);
            AudioTrack t = new AudioTrack(
                    new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                    new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
                    pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
            t.write(pcm, 0, pcm.length);
            TRACKS[i] = t;
        }
    }

    static short[] synth(int id) {
        switch (id) {
            case PopupScene.SFX_OPEN: {
                // A rising rush of air, then a hard chord.
                float[] out = new float[samples(0.46f)];
                noise(out, 0f, 0.16f, 0.32f, 0.15f, 0.95f, false);
                for (float f : new float[] {293.66f, 349.23f, 440f, 659.25f})
                    tone(out, 0.12f, 0.34f, f, f, 0.16f, 9f, true);
                noise(out, 0.12f, 0.05f, 0.45f, 0.9f, 0.9f, true);
                return finish(out);
            }
            case PopupScene.SFX_MOVE: {
                float[] out = new float[samples(0.05f)];
                tone(out, 0f, 0.05f, 1500f, 950f, 0.34f, 80f, false);
                noise(out, 0f, 0.012f, 0.3f, 0.9f, 0.9f, true);
                return finish(out);
            }
            case PopupScene.SFX_PICK: {
                float[] out = new float[samples(0.13f)];
                tone(out, 0f, 0.06f, 880f, 880f, 0.3f, 40f, true);
                tone(out, 0.045f, 0.085f, 1318.5f, 1318.5f, 0.3f, 32f, true);
                return finish(out);
            }
            case PopupScene.SFX_TAB: {
                float[] out = new float[samples(0.2f)];
                noise(out, 0f, 0.17f, 0.45f, 0.95f, 0.2f, false);
                tone(out, 0.09f, 0.1f, 620f, 930f, 0.22f, 28f, true);
                return finish(out);
            }
            case PopupScene.SFX_STAMP: {
                // A heavy thud with a slap on top.
                float[] out = new float[samples(0.3f)];
                tone(out, 0f, 0.28f, 150f, 48f, 0.75f, 13f, false);
                noise(out, 0f, 0.07f, 0.6f, 0.5f, 0.3f, true);
                tone(out, 0.02f, 0.2f, 587.33f, 587.33f, 0.16f, 18f, true);
                return finish(out);
            }
            case PopupScene.SFX_CLOSE: {
                float[] out = new float[samples(0.18f)];
                noise(out, 0f, 0.16f, 0.35f, 0.9f, 0.12f, false);
                tone(out, 0f, 0.14f, 700f, 260f, 0.22f, 20f, false);
                return finish(out);
            }
            case PopupScene.SFX_SNAP: {
                // A camera shutter: two clicks.
                float[] out = new float[samples(0.18f)];
                noise(out, 0f, 0.03f, 0.7f, 0.8f, 0.8f, true);
                noise(out, 0.09f, 0.045f, 0.6f, 0.6f, 0.4f, true);
                tone(out, 0.09f, 0.08f, 2200f, 1600f, 0.12f, 45f, false);
                return finish(out);
            }
            default: {
                float[] out = new float[samples(0.14f)];
                tone(out, 0f, 0.06f, 220f, 200f, 0.35f, 20f, true);
                tone(out, 0.07f, 0.07f, 190f, 160f, 0.35f, 20f, true);
                return finish(out);
            }
        }
    }

    private static int samples(float seconds) {
        return (int) (RATE * seconds);
    }

    private static void tone(float[] out, float at, float length, float from, float to, float gain, float decay,
            boolean bright) {
        int start = samples(at), n = Math.min(samples(length), out.length - start);
        double phase = 0;
        for (int i = 0; i < n; i++) {
            float t = i / (float) RATE, k = i / (float) n;
            phase += 2 * Math.PI * (from + (to - from) * k) / RATE;
            double v = Math.sin(phase);
            if (bright) v += 0.35 * Math.sin(phase * 2) + 0.18 * Math.sin(phase * 3);
            float env = (float) Math.exp(-t * decay) * Math.min(1f, i / 30f) * Math.min(1f, (n - i) / 60f);
            out[start + i] += (float) v * gain * env;
        }
    }

    /** Filtered noise; the colour slides from dull (0) to sharp (1). A hit fades out, a rush swells. */
    private static void noise(float[] out, float at, float length, float gain, float from, float to,
            boolean hit) {
        int start = samples(at), n = Math.min(samples(length), out.length - start);
        long seed = 0x51A37B1DL + start;
        float low = 0f;
        for (int i = 0; i < n; i++) {
            float k = i / (float) n;
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            float raw = (seed >> 33) / (float) Integer.MAX_VALUE;
            float open = 0.03f + 0.9f * (from + (to - from) * k) * (from + (to - from) * k);
            low += (raw - low) * open;
            float env = hit ? (1f - k) * (1f - k) : (float) Math.sin(Math.PI * k);
            out[start + i] += low * gain * env;
        }
    }

    private static short[] finish(float[] in) {
        short[] out = new short[in.length];
        for (int i = 0; i < in.length; i++) out[i] = (short) Math.round(Math.tanh(in[i] * 0.8f) * 26000);
        return out;
    }
}
