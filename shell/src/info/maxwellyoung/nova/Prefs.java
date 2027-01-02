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

    /** Saved ids are stable: 0 was "Auto" and 2..6 were retired faces; all of those now mean Last Frame. */
    public static final int FACE_FLAP = 1;
    public static final int FACE_FRAME = 7;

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
    public int curtainFace = FACE_FRAME;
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

    public String curtainFaceLabel() { return curtainFaceName(curtainFace); }

    public static int clampCurtainFace(int face) { return face == FACE_FLAP ? FACE_FLAP : FACE_FRAME; }

    /** Two faces, so stepping either way swaps them. */
    public static int cycleCurtainFace(int cur) {
        return clampCurtainFace(cur) == FACE_FLAP ? FACE_FRAME : FACE_FLAP;
    }

    public static String curtainFaceName(int face) {
        return clampCurtainFace(face) == FACE_FLAP ? "Split-Flap" : "Last Frame";
    }

    public static String curtainFaceTagline(int face) {
        return clampCurtainFace(face) == FACE_FLAP
            ? "Mechanical split-flap cards on black"
            : "The time, cut out of the last game you played";
    }

    private static final int NIGHT_DUSK = 21 * 60 + 30, NIGHT_FROM = 22 * 60, NIGHT_TO = 7 * 60, NIGHT_DAWN = 7 * 60 + 30;

    /** 0 by day, 1 from 22:00 to 07:00, with a half-hour fade on either side. */
    public static float clockNight(int minuteOfDay) {
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        if (m >= NIGHT_FROM || m < NIGHT_TO) return 1f;
        if (m >= NIGHT_DUSK) return (m - NIGHT_DUSK) / (float) (NIGHT_FROM - NIGHT_DUSK);
        if (m < NIGHT_DAWN) return 1f - (m - NIGHT_TO) / (float) (NIGHT_DAWN - NIGHT_TO);
        return 0f;
    }

    public static final float CLOCK_NIGHT_BRIGHTNESS = 0.02f;

    /** Window brightness while the clock is up: the usual level by day, near the panel's floor at night. */
    public static float clockBrightness(float usual, float night) {
        float n = Math.max(0f, Math.min(1f, night));
        return n <= 0f ? usual : Math.min(usual, usual + (CLOCK_NIGHT_BRIGHTNESS - usual) * n);
    }

    /** Hours over minutes, always two digits each, so the block never changes shape. */
    public static String[] clockLines(int hour24, int minute, boolean is24) {
        int h = is24 ? hour24 : (hour24 % 12 == 0 ? 12 : hour24 % 12);
        return new String[] {String.format(Locale.ROOT, "%02d", h), String.format(Locale.ROOT, "%02d", minute)};
    }

    /** Split-Flap cards: hour, minute, and the AM/PM printed on the hour leaf. A 12-hour clock drops the leading zero. */
    public static String[] flapCards(int hour24, int minute, boolean is24) {
        String[] two = clockLines(hour24, minute, is24);
        String hour = !is24 && two[0].charAt(0) == '0' ? two[0].substring(1) : two[0];
        return new String[] {hour, two[1], is24 ? "" : hour24 < 12 ? "AM" : "PM"};
    }

    /** Tone curve for the picture behind Last Frame: 256 input levels to output levels, never black, middle near half. */
    public static int[] clockTone(int[] hist, int total) {
        int lo = percentile(hist, total, 0.02f), mid = percentile(hist, total, 0.5f), hi = percentile(hist, total, 0.98f);
        float span = Math.max(48f, hi - lo);
        float at = Math.max(0.06f, Math.min(0.94f, (mid - lo) / span));
        float gamma = Math.max(0.45f, Math.min(1.35f, (float) (Math.log(0.46) / Math.log(at))));
        int[] out = new int[256];
        for (int i = 0; i < 256; i++) {
            float v = Math.max(0f, Math.min(1f, (i - lo) / span));
            out[i] = Math.round(255f * (CLOCK_TONE_FLOOR + (CLOCK_TONE_TOP - CLOCK_TONE_FLOOR) * (float) Math.pow(v, gamma)));
        }
        return out;
    }

    public static final float CLOCK_TONE_FLOOR = 0.38f, CLOCK_TONE_TOP = 0.9f;

    /** sRGB to OKLab, where a blend of two colours keeps its strength instead of passing through grey. */
    public static void toLab(int rgb, float[] out) {
        double r = linear(rgb >> 16 & 255), g = linear(rgb >> 8 & 255), b = linear(rgb & 255);
        double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b);
        double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b);
        double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b);
        out[0] = (float) (0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s);
        out[1] = (float) (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s);
        out[2] = (float) (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);
    }

    /** OKLab to opaque sRGB. grain is added in 8-bit steps before rounding, to hide banding. */
    public static int fromLab(float lab0, float a, float b, float grain) {
        double l = cube(lab0 + 0.3963377774 * a + 0.2158037573 * b), m = cube(lab0 - 0.1055613458 * a - 0.0638541728 * b),
            s = cube(lab0 - 0.0894841775 * a - 1.2914855480 * b);
        return 0xFF000000 | eight(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s, grain) << 16
            | eight(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s, grain) << 8
            | eight(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s, grain);
    }

    private static double cube(double v) { return v * v * v; }
    private static double linear(int v) { double c = v / 255.0; return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); }
    private static int eight(double v, float grain) {
        double c = v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
        return (int) Math.max(0, Math.min(255, Math.round(c * 255.0 + grain)));
    }

    /** The part of a frame worth showing, as {left, top, right, bottom} without its black bars. Null if it is all but blank. */
    public static int[] clockCrop(int[] luma, int w, int h) {
        int t = 0, b = h, l = 0, r = w;
        while (t < b && barRow(luma, w, t, 0, w)) t++;
        while (b > t && barRow(luma, w, b - 1, 0, w)) b--;
        while (l < r && barCol(luma, w, l, t, b)) l++;
        while (r > l && barCol(luma, w, r - 1, t, b)) r--;
        if ((long) (r - l) * (b - t) < (long) w * h * 4 / 10) return null;
        double sum = 0, sq = 0;
        for (int y = t; y < b; y++) for (int x = l; x < r; x++) { int v = luma[y * w + x]; sum += v; sq += (double) v * v; }
        double n = (double) (r - l) * (b - t), mean = sum / n;
        return Math.sqrt(Math.max(0, sq / n - mean * mean)) < 14.0 ? null : new int[] {l, t, r, b};
    }

    /** Left edge of the most eventful slice of a frame, `want` wide. The middle wins unless somewhere else is clearly busier. */
    public static int clockFocus(int[] luma, int w, int[] in, int want) {
        int span = in[2] - in[0];
        double[] sum = new double[span + 1];
        for (int x = 0; x < span; x++) {
            long e = 0;
            for (int y = in[1] + 1; y < in[3]; y++) {
                int i = y * w + in[0] + x;
                e += Math.abs(luma[i] - luma[i - w]) + (x > 0 ? Math.abs(luma[i] - luma[i - 1]) : 0);
            }
            sum[x + 1] = sum[x] + e;
        }
        int best = (span - want) / 2;
        double top = sum[best + want] - sum[best], slack = Math.max(1.0, (span - want) / 2.0);
        for (int x = 0; x + want <= span; x++) {
            double off = Math.abs(x - (span - want) / 2.0) / slack, score = (sum[x + want] - sum[x]) * (1.0 - 0.3 * off * off);
            if (score > top) { top = score; best = x; }
        }
        return in[0] + best;
    }

    private static boolean barRow(int[] luma, int w, int y, int from, int to) {
        int lit = 0;
        for (int x = from; x < to; x++) if (luma[y * w + x] > 18) lit++;
        return lit * 50 < to - from;
    }

    private static boolean barCol(int[] luma, int w, int x, int from, int to) {
        int lit = 0;
        for (int y = from; y < to; y++) if (luma[y * w + x] > 18) lit++;
        return lit * 50 < to - from;
    }

    private static int percentile(int[] hist, int total, float q) {
        long want = (long) (total * (double) q), seen = 0;
        for (int i = 0; i < hist.length; i++) { seen += hist[i]; if (seen > want) return i; }
        return hist.length - 1;
    }

    /** The line a button press reveals under the clock. Empty parts are left out. */
    public static String clockReveal(String date, String ampm, int batteryPct, boolean charging, String game) {
        StringBuilder sb = new StringBuilder(date);
        if (!ampm.isEmpty()) sb.append(", ").append(ampm);
        if (batteryPct >= 0) sb.append("  ·  ").append(batteryPct).append('%').append(charging ? " charging" : "");
        if (!game.isEmpty()) sb.append("  ·  ").append(game);
        return sb.toString();
    }

    // Clock text tokens, all at least 4.5:1 on #000 (checked in LogicTests).
    public static final int CLOCK_INK = 0xFFF2F3F5;
    public static final int CLOCK_META = 0xFFB5BAC4;
    public static final int CLOCK_EMBER_INK = 0xFFC9573A;
    /** Last Frame at night: big solid figures that should barely light the room, so they sit below text contrast on purpose. */
    public static final int CLOCK_EMBER = 0xFF6B2412;
    public static final int CLOCK_EMBER_FLAP = 0xFFB34A2F;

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
