package info.maxwellyoung.nova;

import java.util.Locale;

/**
 * Pure-Java user preferences for Nova: clock format (12h/24h), 3-mode audio/haptics,
 * automatic OLED night skin, gyro foil/tilt, ambient cover glow, OLED sleep curtain timeout,
 * and battery readout style. Zero Android dependencies so formatting and cycling are unit-tested.
 */
public final class Prefs {
    public static final int AUDIO_ALL = 0;
    public static final int AUDIO_HAPTICS = 1;
    public static final int AUDIO_MUTED = 2;

    public static final int GLOW_VIVID = 0;
    public static final int GLOW_SUBTLE = 1;
    public static final int GLOW_OFF = 2;

    public static final int FILTER_ALL = 0;
    public static final int FILTER_READY = 1;
    public static final int FILTER_FAV = 2;
    public static final int FILTER_UNPLAYED = 3;
    public static final int FILTER_BEATEN = 4;

    public static final int SORT_AZ = 0;
    public static final int SORT_RECENT = 1;

    private static final int[] CURTAIN_STEPS = {45, 120, 0};
    private static final int[] BRIGHTNESS_STEPS = {0, 20, 40, 60, 80, 100};

    public static final String[] MOOD_PRESETS = {
        "Ten-minute adrenaline",
        "Dreamlike",
        "Tight mechanics",
        "Late-night chill",
        "Beautiful old menus"
    };

    public boolean clock24h = false;
    public int audioMode = AUDIO_ALL;
    public boolean autoNightSkin = false;
    public boolean gyroEnabled = true;
    public int ambientGlow = GLOW_VIVID;
    public int curtainSec = 45;
    public boolean showBatteryPct = true;
    public int brightnessPct = 0; // 0 = System, else 20..100%

    public boolean soundEnabled() { return audioMode == AUDIO_ALL; }

    public boolean hapticsEnabled() { return audioMode != AUDIO_MUTED; }

    public float glowFactor() {
        if (ambientGlow == GLOW_OFF) return 0f;
        if (ambientGlow == GLOW_SUBTLE) return 0.45f;
        return 1f;
    }

    public long curtainMs() {
        return curtainSec > 0 ? curtainSec * 1000L : 0L;
    }

    public String clockLabel() { return clock24h ? "24-hour" : "12-hour"; }

    public String audioLabel() {
        switch (audioMode) {
            case AUDIO_HAPTICS: return "Haptics only";
            case AUDIO_MUTED: return "Muted";
            default: return "Sound + haptics";
        }
    }

    public String audioShortLabel() {
        switch (audioMode) {
            case AUDIO_HAPTICS: return "Haptics";
            case AUDIO_MUTED: return "Muted";
            default: return "Sound";
        }
    }

    public String glowLabel() {
        switch (ambientGlow) {
            case GLOW_SUBTLE: return "Subtle";
            case GLOW_OFF: return "Off";
            default: return "Vivid";
        }
    }

    public String curtainLabel() {
        if (curtainSec <= 0) return "Off";
        if (curtainSec >= 60 && curtainSec % 60 == 0) return (curtainSec / 60) + " min";
        return curtainSec + "s";
    }

    public String batteryLabel() { return showBatteryPct ? "Icon + %" : "Icon only"; }

    public String brightnessLabel() { return brightnessPct <= 0 ? "System" : (brightnessPct + "%"); }

    public float brightnessFloat() {
        return brightnessPct <= 0 ? -1f : Math.max(0.08f, Math.min(1f, brightnessPct / 100f));
    }

    public static int normalizeBrightnessPct(int pct) {
        for (int s : BRIGHTNESS_STEPS) if (s == pct) return s;
        if (pct <= 0) return 0;
        if (pct < 30) return 20;
        if (pct < 50) return 40;
        if (pct < 70) return 60;
        if (pct < 90) return 80;
        return 100;
    }

    public static int cycleBrightnessPct(int cur, int dir) {
        int norm = normalizeBrightnessPct(cur);
        int idx = 0;
        for (int i = 0; i < BRIGHTNESS_STEPS.length; i++) {
            if (BRIGHTNESS_STEPS[i] == norm) { idx = i; break; }
        }
        int step = dir < 0 ? -1 : 1;
        return BRIGHTNESS_STEPS[(idx + step + BRIGHTNESS_STEPS.length) % BRIGHTNESS_STEPS.length];
    }

    /** Compact live status string shown next to Settings in the Command Palette. */
    public String summary() {
        return (clock24h ? "24h" : "12h") + " · " + audioShortLabel() + " · "
            + (curtainSec > 0 ? curtainLabel() + " curtain" : "No curtain");
    }

    public static int clampAudioMode(int mode) {
        if (mode < AUDIO_ALL || mode > AUDIO_MUTED) return AUDIO_ALL;
        return mode;
    }

    public static int clampAmbientGlow(int glow) {
        if (glow < GLOW_VIVID || glow > GLOW_OFF) return GLOW_VIVID;
        return glow;
    }

    public static int normalizeCurtainSec(int sec) {
        for (int s : CURTAIN_STEPS) if (s == sec) return s;
        return sec <= 0 ? 0 : (sec >= 90 ? 120 : 45);
    }

    public static int cycleAudioMode(int cur, int dir) {
        int step = dir < 0 ? -1 : 1;
        return (clampAudioMode(cur) + step + 3) % 3;
    }

    public static int cycleAmbientGlow(int cur, int dir) {
        int step = dir < 0 ? -1 : 1;
        return (clampAmbientGlow(cur) + step + 3) % 3;
    }

    public static int cycleCurtainSec(int cur, int dir) {
        int norm = normalizeCurtainSec(cur);
        int idx = 0;
        for (int i = 0; i < CURTAIN_STEPS.length; i++) {
            if (CURTAIN_STEPS[i] == norm) { idx = i; break; }
        }
        int step = dir < 0 ? -1 : 1;
        return CURTAIN_STEPS[(idx + step + CURTAIN_STEPS.length) % CURTAIN_STEPS.length];
    }

    /** Formats a 24-hour wall clock pair into crisp 12-hour ("8:52 PM") or 24-hour ("20:52") output. */
    public static String formatClock(int hour24, int minute, boolean clock24h) {
        int h = ((hour24 % 24) + 24) % 24;
        int m = ((minute % 60) + 60) % 60;
        if (clock24h) return String.format(Locale.ROOT, "%02d:%02d", h, m);
        int h12 = h % 12;
        if (h12 == 0) h12 = 12;
        return String.format(Locale.ROOT, "%d:%02d %s", h12, m, h < 12 ? "AM" : "PM");
    }

    /** Extracts a single quick-jump index character (A-Z or #) for long console lists. */
    public static String jumpLetter(String title) {
        if (title == null) return "#";
        String s = title.trim();
        if (s.regionMatches(true, 0, "the ", 0, 4) && s.length() > 4) s = s.substring(4).trim();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isLetter(ch)) return String.valueOf(Character.toUpperCase(ch));
            if (Character.isDigit(ch)) return "#";
        }
        return "#";
    }

    public static int cycleSysFilter(int cur) {
        return ((cur % 5) + 5 + 1) % 5;
    }

    public static String sysFilterLabel(int filter) {
        switch (filter) {
            case FILTER_READY: return "Ready";
            case FILTER_FAV: return "Favourites";
            case FILTER_UNPLAYED: return "Unplayed";
            case FILTER_BEATEN: return "Beaten";
            default: return "All";
        }
    }

    public static String sysSortLabel(int sort) {
        return sort == SORT_RECENT ? "Last played" : "A-Z";
    }

    /** Formats an away-session duration into a quiet 1-line wrap receipt, or null under 1 minute. */
    public static String formatSessionWrap(long durationMs) {
        if (durationMs < 60_000L) return null;
        long totalMin = Math.round(durationMs / 60_000.0);
        if (totalMin < 1L) return null;
        if (totalMin < 60L) return "+" + totalMin + "m just now";
        long h = totalMin / 60L;
        long m = totalMin % 60L;
        return m == 0L ? ("+" + h + "h just now") : ("+" + h + "h " + m + "m just now");
    }
}
