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

    public static final int FACE_AUTO = 0;
    public static final int FACE_FLAP = 1;
    public static final int FACE_BRAUN = 2;
    public static final int FACE_PVM = 3;
    public static final int FACE_DMG = 4;
    public static final int FACE_SERIF = 5;
    public static final int FACE_MONOLITH = 6;
    public static final int FACE_COUNT = 7;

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
    public int curtainFace = FACE_AUTO;
    public boolean dockClock = false;
    public boolean showBatteryPct = true;
    public int brightnessPct = 0; // 0 = System, else 20..100%
    public boolean swapAB = false; // false = Xbox (south=A), true = Nintendo (east=A)

    public String buttonLayoutLabel() { return swapAB ? "Nintendo (B/A)" : "Xbox (A/B)"; }

    /**
     * Responsive logical width for a 960px tall design coordinate system across handheld aspect ratios:
     * 1:1 (RG Cube / Pocket DMG) -> 960, 4:3 (Retroid Nova / Mini) -> 1280,
     * 3:2 (Pocket Micro) -> 1440, 16:9 (Retroid Pocket 6 / AYN Thor / Odin 2) -> ~1706.7.
     */
    public static float logicalWidthForViewport(int pxW, int pxH) {
        if (pxW <= 0 || pxH <= 0) return 1280f;
        float w = 960f * (pxW / (float) pxH);
        return Math.max(960f, Math.min(2200f, w));
    }

    public static String aspectLabel(int pxW, int pxH) {
        if (pxW <= 0 || pxH <= 0) return "4:3";
        float r = pxW / (float) pxH;
        if (r < 1.12f) return "1:1";
        if (r < 1.24f) return "8:7";
        if (r < 1.42f) return "4:3";
        if (r < 1.62f) return "3:2";
        if (r < 1.92f) return "16:9";
        return "20:9";
    }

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

    public String curtainFaceLabel() {
        return curtainFace == FACE_AUTO ? "Auto (skin)" : curtainFaceName(curtainFace);
    }

    public int effectiveFace(String themeId) {
        int clamped = clampCurtainFace(curtainFace);
        if (clamped != FACE_AUTO) return clamped;
        if ("rams".equals(themeId)) return FACE_BRAUN;
        if ("pvm".equals(themeId)) return FACE_PVM;
        if ("dmg".equals(themeId)) return FACE_DMG;
        if ("paper".equals(themeId)) return FACE_SERIF;
        if ("midnight".equals(themeId)) return FACE_MONOLITH;
        return FACE_FLAP;
    }

    public static int clampCurtainFace(int face) {
        if (face < FACE_AUTO || face >= FACE_COUNT) return FACE_AUTO;
        return face;
    }

    public static int cycleCurtainFace(int cur, int dir) {
        int step = dir < 0 ? -1 : 1;
        return (clampCurtainFace(cur) + step + FACE_COUNT) % FACE_COUNT;
    }

    /** Steps only across the 6 concrete faces (1..6) when browsing live in full-screen Desk Clock. */
    public static int stepConcreteFace(int curResolved, int dir) {
        int base = (curResolved >= FACE_FLAP && curResolved < FACE_COUNT) ? (curResolved - 1) : 0;
        int n = FACE_COUNT - 1;
        int step = dir < 0 ? -1 : 1;
        return 1 + ((base + step + n) % n);
    }

    public static String curtainFaceName(int face) {
        switch (face) {
            case FACE_FLAP: return "Split-Flap";
            case FACE_BRAUN: return "Field 01 Dial";
            case FACE_PVM: return "PVM Timecode";
            case FACE_DMG: return "DMG Matrix";
            case FACE_SERIF: return "Minimal Sans";
            case FACE_MONOLITH: return "Midnight Monolith";
            default: return "Auto (skin)";
        }
    }

    public static String curtainFaceTagline(int resolvedFace) {
        switch (resolvedFace) {
            case FACE_BRAUN: return "Precision 60-tick dial with International Orange baton";
            case FACE_PVM: return "Studio broadcast clock, safe-area frame, crimson STBY tally";
            case FACE_DMG: return "Phosphor 5x7 dot-matrix digits and battery LED on #000";
            case FACE_SERIF: return "Quiet geometric sans numerals and hairline rule on #000";
            case FACE_MONOLITH: return "Ice-cyan hairline clock over breathing cobalt monoliths";
            default: return "Mechanical hinged split-flap cards on pure #000 OLED";
        }
    }

    // Verified >= 4.5:1 WCAG AA pure-#000 OLED Desk Clock text tokens (shared with LogicTests).
    public static final int CLOCK_FLAP_INK = 0xFFF2F3F5;
    public static final int CLOCK_FLAP_META = 0xFFB5BAC4;
    public static final int CLOCK_BRAUN_INK = 0xFFF0ECE4;
    public static final int CLOCK_BRAUN_META = 0xFFB8B3A8;
    public static final int CLOCK_PVM_INK = 0xFFF3B24D;
    public static final int CLOCK_PVM_STBY = 0xFFFF6B5E;
    public static final int CLOCK_DMG_INK = 0xFFAEC57A;
    public static final int CLOCK_SERIF_INK = 0xFFF4F0E8;
    public static final int CLOCK_SERIF_META = 0xFFD0CBC0;
    public static final int CLOCK_MONOLITH_INK = 0xFFEAF4FF;
    public static final int CLOCK_MONOLITH_META = 0xFF8FD0FF;
    public static final int CLOCK_WAKE_INK = 0xFFD0D4DC;

    /** Truthful physical media prefix for Desk Clock (CART, DISC, or LAST). */
    public static String mediaPrefix(String systemId) {
        if (systemId == null || systemId.isEmpty()) return "LAST";
        String s = systemId.toLowerCase(Locale.ROOT);
        if (s.equals("psx") || s.equals("ps1") || s.equals("ps2") || s.equals("gc") || s.equals("gamecube")
                || s.equals("wii") || s.equals("dc") || s.equals("dreamcast") || s.equals("psp")
                || s.equals("saturn") || s.equals("segacd") || s.equals("3do") || s.equals("pcecd")
                || s.equals("xbox") || s.equals("xbox360")) {
            return "DISC";
        }
        if (s.equals("snes") || s.equals("nes") || s.equals("n64") || s.equals("gb") || s.equals("gbc")
                || s.equals("gba") || s.equals("md") || s.equals("megadrive") || s.equals("genesis")
                || s.equals("sms") || s.equals("gg") || s.equals("pce") || s.equals("nds") || s.equals("3ds")
                || s.equals("switch") || s.equals("psvita") || s.equals("pico8")
                || s.equals("ngp") || s.equals("ws") || s.equals("lynx")) {
            return "CART";
        }
        return "LAST";
    }

    /** Formats real BatteryManager current (uA) and voltage (mV) into integer watts, or 0 if unavailable. */
    public static int computeChargeWatts(int microAmps, int milliVolts) {
        if (milliVolts <= 0 || microAmps == 0) return 0;
        double watts = (Math.abs((double) microAmps) / 1_000_000.0) * (milliVolts / 1000.0);
        int rounded = (int) Math.round(watts);
        return (rounded > 0 && rounded <= 120) ? rounded : 0;
    }

    /** Formats quiet hardware telemetry for Command Palette / Desk Clock charging strip. */
    public static String formatHwTelemetry(int hz, int tempTenthsC, int batteryPct, boolean charging, int watts) {
        StringBuilder sb = new StringBuilder();
        if (hz > 0) sb.append(hz).append("Hz");
        if (tempTenthsC > 0 && tempTenthsC < 1000) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(Math.round(tempTenthsC / 10f)).append("°C");
        }
        if (batteryPct >= 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(batteryPct).append('%');
            if (charging && watts > 0) sb.append(" · ").append(watts).append('W');
            else if (charging) sb.append(" · Chg");
        }
        return sb.toString();
    }

    /** Truthful hardware archive header for Box Back spec labels (CART, DISC, or ARCHIVE). */
    public static String archivePrefix(String systemId) {
        String p = mediaPrefix(systemId);
        return "LAST".equals(p) ? "ARCHIVE" : p;
    }

    public String batteryLabel() { return showBatteryPct ? "Icon + %" : "Icon only"; }

    public String brightnessLabel() { return brightnessPct <= 0 ? "System" : (brightnessPct + "%"); }

    public float brightnessFloat() {
        return brightnessPct <= 0 ? -1f : Math.max(0.08f, Math.min(1f, brightnessPct / 100f));
    }

    public static int clampBrightnessPct(int pct) {
        if (pct <= 0) return 0;
        return Math.min(100, pct);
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
