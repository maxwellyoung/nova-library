package info.maxwellyoung.nova;

import java.util.List;
import java.util.Locale;

/**
 * Pure-Java layout, pagination, and hit-testing math for Koma's 4-workspace
 * experimental Dual-Screen Companion Presentation (simulator-tested; pending
 * physical AYN Thor hardware verification). Zero Android imports so all logic
 * is host-tested.
 *
 * Workspaces (zero duplication of top-screen hero):
 *   0. SHELF - Touch cartridge cover grid + system filter pills + filtered A-Z thumb rail.
 *   1. SAVES - Captured save/screenshot frames + Field Notes quick-tag pad + 3D case scrub.
 *   2. GUIDE - Live game/route metadata + bottom-display companion launchers (setLaunchDisplayId).
 *   3. DOCK  - Launcher brightness/volume sliders + honest telemetry + 7 skins + quick utilities.
 */
public final class DualScreenMath {
    public static final int TAB_SHELF = 0;
    public static final int TAB_SAVES = 1;
    public static final int TAB_GUIDE = 2;
    public static final int TAB_DOCK = 3;
    public static final int TAB_COUNT = 4;

    // Backwards-compatible aliases
    public static final int TAB_COMPANION = TAB_GUIDE;
    public static final int TAB_DECK = TAB_SHELF;
    public static final int TAB_JUMP = TAB_SAVES;
    public static final int TAB_WHEEL = TAB_GUIDE;
    public static final int TAB_SYSTEM = TAB_DOCK;
    public static final int TAB_SYSTEMS = TAB_SHELF;
    public static final int TAB_MONITOR = TAB_DOCK;

    public static final String[] TAB_LABELS = {"SHELF", "SAVES", "GUIDE", "DOCK"};
    public static final String ALPHA_BUCKETS = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    private DualScreenMath() {}

    /** Computes tab index [0..3] for a tap in the bottom dock bar, or -1 if outside. */
    public static int hitTab(float x, float y, float w, float h) {
        if (w <= 0f || h <= 0f) return -1;
        float pad = Math.max(20f, w * 0.032f);
        float dockH = Math.max(76f, h * 0.10f);
        float dockTop = h - pad - dockH;
        if (y < dockTop || y > h - pad || x < pad || x > w - pad) return -1;
        float usable = w - pad * 2f;
        int idx = (int) ((x - pad) / (usable / TAB_COUNT));
        return Math.max(0, Math.min(TAB_COUNT - 1, idx));
    }

    /** Number of cartridge cover tiles per row on the bottom Shelf touch grid. */
    public static int shelfGridCols(float w, float h) {
        if (w <= 0f || h <= 0f) return 4;
        float ratio = w / h;
        if (ratio >= 1.50f) return 5;
        if (ratio <= 0.90f) return 3;
        return 4;
    }

    /**
     * Lossless Shelf pagination math: reserves the last tile for a Next button only when
     * total > pageSize, advancing by (pageSize - 1) so no game is ever skipped.
     * Returns int[] { start, end, totalPages, clampedPage, perPage, hasNext (1/0) }.
     */
    public static int[] shelfPageRange(int total, int pageSize, int page) {
        int safeSize = Math.max(2, pageSize);
        if (total <= 0) return new int[] {0, 0, 1, 0, safeSize, 0};
        boolean hasNext = total > safeSize;
        int perPage = hasNext ? (safeSize - 1) : safeSize;
        int totalPages = Math.max(1, (total + perPage - 1) / perPage);
        int clamped = ((page % totalPages) + totalPages) % totalPages;
        int start = clamped * perPage;
        int end = Math.min(total, start + perPage);
        return new int[] {start, end, totalPages, clamped, perPage, hasNext ? 1 : 0};
    }

    /** Finds the best matching title index in a filtered list for an A-Z rail letter, or -1 if empty. */
    public static int findLetterIndex(List<String> titles, char letter) {
        if (titles == null || titles.isEmpty()) return -1;
        char target = Character.toUpperCase(letter);
        int exact = -1, nearest = -1, bestDist = 999;
        for (int i = 0; i < titles.size(); i++) {
            String t = titles.get(i);
            if (t == null || t.trim().isEmpty()) continue;
            char c0 = Character.toUpperCase(t.trim().charAt(0));
            if (target == '#') {
                if (c0 < 'A' || c0 > 'Z') { exact = i; break; }
            } else {
                if (c0 == target) { exact = i; break; }
                int d = Math.abs(c0 - target);
                if (d < bestDist) { bestDist = d; nearest = i; }
            }
        }
        return exact >= 0 ? exact : nearest;
    }

    /** Number of system tiles per row (kept for compatibility). */
    public static int systemGridCols(float w, float h) {
        if (w <= 0f || h <= 0f) return 3;
        float ratio = w / h;
        if (ratio >= 1.55f) return 4;
        if (ratio <= 0.92f) return 2;
        return 3;
    }

    /** Computes hit index inside a uniform tile grid, or -1 if outside. */
    public static int hitSystemCell(float x, float y, float left, float top, float right, float bottom,
                                    int cols, int count, float gap) {
        if (count <= 0 || cols <= 0 || x < left || x > right || y < top || y > bottom) return -1;
        float cellW = (right - left - (cols - 1) * gap) / cols;
        if (cellW <= 0f) return -1;
        int col = (int) ((x - left) / (cellW + gap));
        if (col < 0 || col >= cols) return -1;
        float cx0 = left + col * (cellW + gap);
        if (x > cx0 + cellW) return -1;
        int visibleRows = Math.max(1, (int) Math.ceil(count / (double) cols));
        int maxRows = Math.min(visibleRows, 4);
        float cellH = Math.min(180f, (bottom - top - (maxRows - 1) * gap) / maxRows);
        if (cellH <= 0f) return -1;
        int row = (int) ((y - top) / (cellH + gap));
        if (row < 0 || row >= maxRows) return -1;
        float cy0 = top + row * (cellH + gap);
        if (y > cy0 + cellH) return -1;
        int idx = row * cols + col;
        return idx < count ? idx : -1;
    }

    /** Maps a horizontal touch inside the A-Z Quick-Jump scrubber strip to its character bucket. */
    public static char hitAlphaJump(float x, float left, float right) {
        if (right <= left) return 0;
        float t = Math.max(0f, Math.min(0.9999f, (x - left) / (right - left)));
        int idx = (int) (t * ALPHA_BUCKETS.length());
        return ALPHA_BUCKETS.charAt(Math.max(0, Math.min(ALPHA_BUCKETS.length() - 1, idx)));
    }

    /** Maps a horizontal touch along a brightness/volume slider to a normalized [0..1] fraction. */
    public static float sliderFraction(float x, float left, float right) {
        if (right <= left) return 0f;
        return Math.max(0f, Math.min(1f, (x - left) / (right - left)));
    }

    /** Maps horizontal drag delta on the Saves case-scrub pad to normalized 3D peek fraction [0..1]. */
    public static float scrubPeekFraction(float dragDx, float padWidth) {
        if (padWidth <= 0f) return 0f;
        return Math.max(0f, Math.min(1f, Math.abs(dragDx) / (padWidth * 0.55f)));
    }

    /** True for RetroArch-backed systems (where Koma reads state thumbnails from RetroArch/states). */
    public static boolean supportsStateLaunch(String systemId) {
        if (systemId == null) return false;
        String s = systemId.toLowerCase(Locale.ROOT);
        return s.equals("snes") || s.equals("nes") || s.equals("n64")
            || s.equals("gb") || s.equals("gbc") || s.equals("gba")
            || s.equals("megadrive") || s.equals("genesis") || s.equals("mastersystem")
            || s.equals("gamegear") || s.equals("pce") || s.equals("arcade")
            || s.equals("pico8") || s.equals("fba") || s.equals("mame");
    }

    /** Bounded OLED pixel drift offset for the secondary standby display (max +/- 18px). */
    public static float standbyDriftX(long wallMs) {
        double phase = (wallMs % 360_000L) / 360_000.0 * Math.PI * 2.0;
        return (float) (Math.sin(phase) * 18.0);
    }

    public static float standbyDriftY(long wallMs) {
        double phase = (wallMs % 240_000L) / 240_000.0 * Math.PI * 2.0;
        return (float) (Math.cos(phase) * 12.0);
    }
}
