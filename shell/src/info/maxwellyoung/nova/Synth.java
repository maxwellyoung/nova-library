package info.maxwellyoung.nova;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Procedural hardware acoustics and material haptics, zero audio files or third-party libs.
 * Every voice is a tiny pre-synthesised 16-bit PCM buffer (~2–5 KB) played via AudioTrack
 * MODE_STATIC for sub-5ms latency. Respects Android silent mode and touch-feedback settings,
 * and softens high frequencies automatically after 22:00 for late-night handheld play.
 */
final class Synth {
    private static final int RATE = 24000;

    private final Context context;
    private final AudioManager audio;
    private final Vibrator vibrator;
    private final Map<String, short[]> voices = new HashMap<>();
    private final Map<String, AudioTrack> tracks = new HashMap<>();
    private static final float[] PENTATONIC = {1.000f, 1.122f, 1.260f, 1.498f, 1.682f};

    private boolean soundEnabled = true;
    private boolean hapticsEnabled = true;
    private boolean released;
    private long lastTickAt;
    private int scaleStep;

    Synth(Context context) {
        this.context = context.getApplicationContext();
        this.audio = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        this.vibrator = resolveVibrator(this.context);
        buildVoices();
    }

    @SuppressWarnings("deprecation")
    private static Vibrator resolveVibrator(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager vm = (VibratorManager) ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
    }

    boolean isEnabled() { return soundEnabled || hapticsEnabled; }

    void setEnabled(boolean on) {
        this.soundEnabled = on;
        this.hapticsEnabled = on;
    }

    void setMode(int audioMode) {
        int m = Prefs.clampAudioMode(audioMode);
        this.soundEnabled = (m == Prefs.AUDIO_ALL);
        this.hapticsEnabled = (m != Prefs.AUDIO_MUTED);
    }

    private void buildVoices() {
        // Console-tuned micro-ticks (25–55 ms, subtle hardware personality).
        voices.put("tick_default", tone(580, 440, 26, 0.14, 0));
        voices.put("tick_snes", marimba(480, 36, 0.15));          // warm wooden SPC pluck
        voices.put("tick_psx", chime(1240, 1860, 42, 0.11));      // glassy crystalline tick
        voices.put("tick_gbc", squareBlip(880, 1180, 24, 0.08));  // crisp 2-bit square blip
        voices.put("tick_gc", tone(660, 420, 28, 0.15, 0));       // snappy Nintendo pop
        voices.put("tick_dc", chime(1046, 1568, 34, 0.11));       // airy VMU chirp
        voices.put("tick_xbox", tone(240, 160, 36, 0.18, 0));     // warm sub-click

        // UI actions.
        voices.put("confirm", chime(680, 1020, 44, 0.14));
        voices.put("back", tone(460, 310, 32, 0.13, 0));
        voices.put("edge", tone(145, 95, 30, 0.16, 0));
        voices.put("launch", cartridgeSeat());
        voices.put("flip", whoosh(78, 0.11));
        voices.put("roulette", tone(920, 520, 18, 0.16, 0));
        voices.put("roulette_win", winChord());
    }

    /** Plays a console-signature navigation tick with gentle pentatonic climb on rapid glides. */
    void tick(String systemId) {
        hapticForSystem(systemId);
        long now = SystemClock.uptimeMillis();
        if (now - lastTickAt < 460L) {
            scaleStep = Math.min(4, scaleStep + 1);
        } else {
            scaleStep = 0;
        }
        lastTickAt = now;
        String voice = voiceForSystem(systemId);
        boolean bright = "tick_psx".equals(voice) || "tick_gbc".equals(voice) || "tick_dc".equals(voice);
        int step = bright ? Math.min(3, scaleStep) : scaleStep;
        playVoice(voice, PENTATONIC[step]);
    }

    void confirm() {
        scaleStep = 0;
        hapticConfirm();
        playVoice("confirm", 1f);
    }

    void back() {
        scaleStep = 0;
        hapticTick();
        playVoice("back", 1f);
    }

    void edge() {
        scaleStep = 0;
        hapticEdge();
        playVoice("edge", 1f);
    }

    void launch() {
        scaleStep = 0;
        hapticLaunch();
        playVoice("launch", 1f);
    }

    void flip() {
        scaleStep = 0;
        hapticFlip();
        playVoice("flip", 1f);
    }

    void rouletteTick() {
        hapticTick();
        playVoice("roulette", 1f);
    }

    void rouletteWin() {
        scaleStep = 0;
        hapticLaunch();
        playVoice("roulette_win", 1f);
    }

    private static String voiceForSystem(String systemId) {
        if (systemId == null || systemId.isEmpty()) return "tick_default";
        switch (systemId.toLowerCase(Locale.ROOT)) {
            case "snes": case "nes": return "tick_snes";
            case "psx": case "ps2": case "psp": case "ps3": case "vita": return "tick_psx";
            case "gbc": case "gb": case "gba": return "tick_gbc";
            case "gc": case "n64": case "nds": case "n3ds": case "wii": case "switch": return "tick_gc";
            case "dreamcast": return "tick_dc";
            case "xbox": case "pc": return "tick_xbox";
            default: return "tick_default";
        }
    }

    private boolean canMakeSound() {
        if (released || !soundEnabled || audio == null) return false;
        int mode = audio.getRingerMode();
        if (mode == AudioManager.RINGER_MODE_SILENT) return false;
        return audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0;
    }

    private boolean canVibrate() {
        if (released || !hapticsEnabled || vibrator == null || !vibrator.hasVibrator()) return false;
        try {
            return Settings.System.getInt(context.getContentResolver(), "haptic_feedback_enabled", 1) != 0;
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static boolean isLateNight() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h >= 22 || h < 6;
    }

    private void playVoice(String key, float pitchRatio) {
        if (!canMakeSound()) return;
        short[] pcm = voices.get(key);
        if (pcm == null) return;
        try {
            AudioTrack track = tracks.get(key);
            if (track == null) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
                AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
                track = new AudioTrack(attrs, fmt, pcm.length * 2, AudioTrack.MODE_STATIC, AudioManager.AUDIO_SESSION_ID_GENERATE);
                if (track.getState() != AudioTrack.STATE_INITIALIZED) {
                    track.release();
                    return;
                }
                track.write(pcm, 0, pcm.length);
                tracks.put(key, track);
            }
            float gain = isLateNight() ? 0.55f : 0.92f;
            track.setVolume(gain);
            if (track.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) track.stop();
            track.reloadStaticData();
            track.setPlaybackRate(Math.round(RATE * Math.max(0.7f, Math.min(1.8f, pitchRatio))));
            track.play();
        } catch (RuntimeException ignored) {
            // Audio hardware unavailable or busy; never disrupt navigation.
        }
    }

    private void pulse(long[] timings, int[] amps) {
        if (!canVibrate()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26 && vibrator.hasAmplitudeControl()) {
                int[] scaled = amps;
                if (isLateNight()) {
                    scaled = new int[amps.length];
                    for (int i = 0; i < amps.length; i++) scaled[i] = Math.round(amps[i] * 0.65f);
                }
                vibrator.vibrate(VibrationEffect.createWaveform(timings, scaled, -1));
            } else if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(timings[timings.length - 1], VibrationEffect.DEFAULT_AMPLITUDE));
            }
        } catch (RuntimeException ignored) {
            // Ignore vibrator restrictions.
        }
    }

    private void hapticForSystem(String systemId) {
        if (systemId == null || systemId.isEmpty()) { hapticTick(); return; }
        switch (systemId.toLowerCase(Locale.ROOT)) {
            case "snes": case "nes":
                pulse(new long[] {0, 9}, new int[] {0, 74}); break;
            case "psx": case "ps2": case "psp": case "ps3": case "vita":
                pulse(new long[] {0, 5, 10, 4}, new int[] {0, 62, 0, 38}); break;
            case "gbc": case "gb": case "gba":
                pulse(new long[] {0, 6}, new int[] {0, 88}); break;
            case "gc": case "n64": case "nds": case "n3ds": case "wii": case "switch":
                pulse(new long[] {0, 8}, new int[] {0, 80}); break;
            case "dreamcast":
                pulse(new long[] {0, 7}, new int[] {0, 58}); break;
            case "xbox": case "pc":
                pulse(new long[] {0, 12}, new int[] {0, 96}); break;
            default:
                hapticTick(); break;
        }
    }

    private void hapticTick() { pulse(new long[] {0, 8}, new int[] {0, 68}); }
    private void hapticConfirm() { pulse(new long[] {0, 14}, new int[] {0, 125}); }
    private void hapticFlip() { pulse(new long[] {0, 10}, new int[] {0, 92}); }
    private void hapticEdge() { pulse(new long[] {0, 16}, new int[] {0, 52}); }
    private void hapticLaunch() { pulse(new long[] {0, 12, 26, 22}, new int[] {0, 96, 0, 185}); }

    void release() {
        released = true;
        for (AudioTrack t : tracks.values()) {
            try { t.release(); } catch (RuntimeException ignored) {}
        }
        tracks.clear();
    }

    // ------------------------------------------------------------------ PCM synthesisers

    private static short[] tone(double f0, double f1, int ms, double vol, int wave) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double freq = f0 + (f1 - f0) * t;
            phase += 2.0 * Math.PI * freq / RATE;
            double env = Math.min(1.0, i / 28.0) * Math.pow(1.0 - t, 2.2);
            double s = wave == 0 ? Math.sin(phase) : Math.signum(Math.sin(phase));
            out[i] = clamp(s * env * vol);
        }
        return out;
    }

    private static short[] marimba(double f0, int ms, double vol) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double sec = (double) i / RATE, t = (double) i / n;
            double env = Math.min(1.0, i / 22.0) * Math.exp(-t * 5.2);
            double s = Math.sin(2 * Math.PI * f0 * sec) * 0.78
                + Math.sin(2 * Math.PI * f0 * 3.98 * sec) * 0.22 * Math.exp(-t * 10.0);
            out[i] = clamp(s * env * vol);
        }
        return out;
    }

    private static short[] chime(double f1, double f2, int ms, double vol) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double sec = (double) i / RATE, t = (double) i / n;
            double env = Math.min(1.0, i / 20.0) * Math.exp(-t * 4.8);
            double s = Math.sin(2 * Math.PI * f1 * sec) * 0.65 + Math.sin(2 * Math.PI * f2 * sec) * 0.35;
            out[i] = clamp(s * env * vol);
        }
        return out;
    }

    private static short[] squareBlip(double f1, double f2, int ms, double vol) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        double phase = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double freq = t < 0.45 ? f1 : f2;
            phase += 2.0 * Math.PI * freq / RATE;
            double env = Math.min(1.0, i / 14.0) * (1.0 - t);
            // Softened square (fundamental + 3rd harmonic) so it sounds crisp, never harsh.
            double s = Math.sin(phase) * 0.78 + Math.sin(phase * 3.0) * 0.22;
            out[i] = clamp(s * env * vol);
        }
        return out;
    }

    private static short[] cartridgeSeat() {
        int n = RATE * 95 / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double sec = (double) i / RATE, t = (double) i / n;
            // Stage 1: warm low body thump; Stage 2 (~34 ms): crisp mechanical latch.
            double body = Math.sin(2 * Math.PI * (120 - 45 * t) * sec) * Math.exp(-t * 6.0) * 0.22;
            double latch = 0;
            if (sec > 0.032) {
                double ls = sec - 0.032;
                latch = (Math.sin(2 * Math.PI * 860 * ls) * 0.6 + Math.sin(2 * Math.PI * 1290 * ls) * 0.4)
                    * Math.exp(-ls * 52.0) * 0.16;
            }
            out[i] = clamp(body + latch);
        }
        return out;
    }

    private static short[] whoosh(int ms, double vol) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        int seed = 0x51A7;
        double lp = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            seed = seed * 1103515245 + 12345;
            double white = ((seed >> 16) & 0x7FFF) / 16384.0 - 1.0;
            double alpha = 0.08 + 0.18 * Math.sin(Math.PI * t);
            lp += (white - lp) * alpha;
            double env = Math.sin(Math.PI * t);
            out[i] = clamp(lp * env * vol);
        }
        return out;
    }

    private static short[] winChord() {
        int n = RATE * 140 / 1000;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            double sec = (double) i / RATE, t = (double) i / n;
            double env = Math.min(1.0, i / 28.0) * Math.exp(-t * 3.8);
            double s = Math.sin(2 * Math.PI * 523.25 * sec) * 0.45
                + Math.sin(2 * Math.PI * 659.25 * sec) * 0.32
                + Math.sin(2 * Math.PI * 783.99 * sec) * 0.23;
            out[i] = clamp(s * env * 0.18);
        }
        return out;
    }

    private static short clamp(double v) {
        int iv = (int) Math.round(v * 32767.0);
        return (short) Math.max(-32767, Math.min(32767, iv));
    }
}
