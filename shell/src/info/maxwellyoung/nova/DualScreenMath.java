package info.maxwellyoung.nova;

/**
 * Pure-Java layout and hit-testing math for Koma's 4-surface Dual-Screen Companion OS
 * (AYN Thor 1240x1080 bottom AMOLED, AYANEO Pocket DS, Retroid Dual Screen add-on,
 * or USB-C secondary display). Zero Android imports so it is unit-tested on the host.
 */
public final class DualScreenMath {
    public static final int TAB_DECK = 0;
    public static final int TAB_JUMP = 1;
    public static final int TAB_WHEEL = 2;
    public static final int TAB_SYSTEM = 3;
    public static final int TAB_COUNT = 4;

    // Backwards-compatible aliases
    public static final int TAB_SYSTEMS = TAB_JUMP;
    public static final int TAB_MONITOR = TAB_SYSTEM;

    public static final String[] TAB_LABELS = {"DECK", "JUMP", "WHEEL", "SYSTEM"};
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

    /** Number of system tiles per row on the Jump console drawer for the given screen dimensions. */
    public static int systemGridCols(float w, float h) {
        if (w <= 0f || h <= 0f) return 3;
        float ratio = w / h;
        if (ratio >= 1.55f) return 4;
        if (ratio <= 0.92f) return 2;
        return 3;
    }

    /** Computes hit index inside the console grid, or -1 if outside / beyond count. */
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
        float cellH = Math.min(110f, (bottom - top - (maxRows - 1) * gap) / maxRows);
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

    /** Maps horizontal drag delta on the Deck case-scrub pad to normalized 3D peek fraction [0..1]. */
    public static float scrubPeekFraction(float dragDx, float padWidth) {
        if (padWidth <= 0f) return 0f;
        return Math.max(0f, Math.min(1f, Math.abs(dragDx) / (padWidth * 0.55f)));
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
