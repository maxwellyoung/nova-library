package info.maxwellyoung.nova;

/**
 * Architectural hardware skins for Nova. Pure Java (no Android types) so every palette,
 * geometry token, focus style, and WCAG AA/AAA contrast ratio is unit-tested on the Mac.
 * Every skin defines its own material system: corner radii, focus indicator language,
 * procedural surface texture, and typography pairing (sans, monospace telemetry, editorial serif).
 */
public final class Themes {
    public static final int RING_GLOW = 0;      // OLED smooth halo ring
    public static final int RING_BRACKETS = 1;  // Precision corner viewfinder brackets (Braun / Field 01)
    public static final int RING_MAT = 2;       // Museum archival double-rule print mat
    public static final int RING_SHARP = 3;     // Crisp hard-edge hardware LCD frame
    public static final int RING_TALLY = 4;     // Broadcast monitor safe-area rule + tally pip (PVM)

    public static final int SURF_NONE = 0;
    public static final int SURF_PAPER = 1;     // Cotton rag archival grain
    public static final int SURF_GRID = 2;      // Transflective DMG dot-matrix pixel grid
    public static final int SURF_SCANLINE = 3;  // Trinitron PVM horizontal aperture grille
    public static final int SURF_GLASS = 4;     // Studio cobalt diagonal glass sheen

    public static final class Palette {
        public final String id, name, shortName, tagline, specLine;
        public final boolean light;
        public final int ground, ink, quiet, faint, slab, raised, border, borderStrong, focus, ok, warn, star, accent;
        public final int matInner, bevelColor;
        public final float cardRadius, tileRadius;
        public final int ringStyle, surfaceStyle;
        public final boolean monoMeta, serifTitles;

        public Palette(String id, String name, String shortName, String tagline, String specLine, boolean light,
                       int ground, int ink, int quiet, int faint,
                       int slab, int raised, int border, int borderStrong,
                       int focus, int ok, int warn, int star, int accent,
                       int matInner, int bevelColor,
                       float cardRadius, float tileRadius, int ringStyle, int surfaceStyle,
                       boolean monoMeta, boolean serifTitles) {
            this.id = id;
            this.name = name;
            this.shortName = shortName;
            this.tagline = tagline;
            this.specLine = specLine;
            this.light = light;
            this.ground = ground;
            this.ink = ink;
            this.quiet = quiet;
            this.faint = faint;
            this.slab = slab;
            this.raised = raised;
            this.border = border;
            this.borderStrong = borderStrong;
            this.focus = focus;
            this.ok = ok;
            this.warn = warn;
            this.star = star;
            this.accent = accent;
            this.matInner = matInner;
            this.bevelColor = bevelColor;
            this.cardRadius = cardRadius;
            this.tileRadius = tileRadius;
            this.ringStyle = ringStyle;
            this.surfaceStyle = surfaceStyle;
            this.monoMeta = monoMeta;
            this.serifTitles = serifTitles;
        }
    }

    public static final Palette NOIR = new Palette(
        "noir", "OLED Noir", "Noir", "True black razor glass",
        "Soft radius · Cover halo ring · True black OLED", false,
        0xFF000000, 0xFFF2F3F5, 0xFF9EA4AD, 0xFF888F99,
        0xFF0E1013, 0xFF1A1E24, 0x1EFFFFFF, 0x38FFFFFF,
        0xFFFFFFFF, 0xFF63CB88, 0xFFE6AC5A, 0xFFF0C66B, 0xFFFFFFFF,
        0x00000000, 0x00000000,
        12f, 14f, RING_GLOW, SURF_NONE, false, false
    );

    public static final Palette RAMS = new Palette(
        "rams", "Field 01", "Field 01", "Alabaster, orange brackets, clean sans",
        "Crisp industrial corners · Viewfinder brackets · Geometric sans", true,
        0xFFECE8E0, 0xFF171715, 0xFF474641, 0xFF53524C,
        0xFFE1DCD2, 0xFFD5CFC3, 0x26171715, 0x4D171715,
        0xFFD63C14, 0xFF176638, 0xFF833F03, 0xFF7B4D05, 0xFFB82E0A,
        0x00000000, 0x00000000,
        4f, 5f, RING_BRACKETS, SURF_PAPER, false, false
    );

    public static final Palette MIDNIGHT = new Palette(
        "midnight", "PS2 Midnight", "Midnight", "Cobalt studio bevel and ice glass",
        "Bevelled cobalt corners · Ice-cyan top lip · Studio glass sheen", false,
        0xFF060B17, 0xFFEBF2FF, 0xFF96ACD1, 0xFF869DC4,
        0xFF0E172B, 0xFF192846, 0x2C9AC8FF, 0x588AD0FF,
        0xFF7CC8FF, 0xFF66D49B, 0xFFF0B25E, 0xFFF4CE6A, 0xFF7CC8FF,
        0x00000000, 0x887CC8FF,
        6f, 8f, RING_GLOW, SURF_GLASS, false, false
    );

    public static final Palette PAPER = new Palette(
        "paper", "Archival Paper", "Archival", "Cotton rag, double print mat",
        "Editorial corners · Double graphite mat · Clean sans", true,
        0xFFF4F0E8, 0xFF181715, 0xFF4B4944, 0xFF57544E,
        0xFFE9E4D9, 0xFFDDD7C9, 0x24181715, 0x48181715,
        0xFF181715, 0xFF186A3B, 0xFF8E4A08, 0xFF7A4D05, 0xFF181715,
        0x52181715, 0x00000000,
        4f, 6f, RING_MAT, SURF_PAPER, false, false
    );

    public static final Palette PVM = new Palette(
        "pvm", "PVM Broadcast", "PVM", "Trinitron grille, red tally",
        "Tight studio corners · Safe-area ticks & red tally · Aperture grille", false,
        0xFF0A0C0F, 0xFFEEEBE2, 0xFFA0A6AE, 0xFF8C929B,
        0xFF14171D, 0xFF1F242C, 0x22EEEBE2, 0x42E89B2D,
        0xFFE89B2D, 0xFF65CE8C, 0xFFEBAC4E, 0xFFF2C964, 0xFFE89B2D,
        0x00000000, 0x00000000,
        3f, 4f, RING_TALLY, SURF_SCANLINE, true, false
    );

    public static final Palette DMG = new Palette(
        "dmg", "Pocket DMG", "DMG", "Transflective dot-matrix LCD",
        "Hard square corners · Zero shadows · Dot-matrix LCD · Mono", true,
        0xFFC8D1A3, 0xFF131C10, 0xFF283621, 0xFF2E3D26,
        0xFFB9C491, 0xFFAAB681, 0x33131C10, 0x66131C10,
        0xFF131C10, 0xFF14421C, 0xFF5B2F04, 0xFF4D3304, 0xFF131C10,
        0x00000000, 0x00000000,
        2f, 2f, RING_SHARP, SURF_GRID, true, false
    );

    public static final Palette FAMICOM = new Palette(
        "famicom", "Famicom Lacquer", "Famicom", "Satin ivory, burgundy enamel, brass",
        "Satin ivory lacquer · Burgundy & antique brass double mat", true,
        0xFFF4EDE0, 0xFF231618, 0xFF533D41, 0xFF5D464A,
        0xFFEAE0CD, 0xFFDFD2BA, 0x2A7F1A2B, 0x5C7F1A2B,
        0xFF7F1A2B, 0xFF196439, 0xFF8A420C, 0xFF784D08, 0xFF7F1A2B,
        0xE8A8781E, 0x00000000,
        4f, 6f, RING_MAT, SURF_NONE, false, false
    );

    // Backwards-compatible aliases so existing tests and saved preferences resolve cleanly.
    public static final Palette OBSIDIAN = NOIR;
    public static final Palette STEALTH = NOIR;

    public static final Palette[] ALL = {NOIR, RAMS, MIDNIGHT, PAPER, PVM, DMG, FAMICOM};

    private Themes() {}

    public static Palette byId(String id) {
        if (id != null) {
            if ("obsidian".equals(id) || "stealth".equals(id)) return NOIR;
            for (Palette p : ALL) if (p.id.equals(id)) return p;
        }
        return NOIR;
    }

    public static Palette next(Palette cur) {
        return step(cur, 1);
    }

    public static Palette step(Palette cur, int dir) {
        int s = dir < 0 ? -1 : 1;
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i] == cur) return ALL[(i + s + ALL.length) % ALL.length];
        }
        return NOIR;
    }

    /** Matches Synth.java late-night curve (22:00..05:59). */
    public static boolean isNightHour(int hourOfDay) {
        return hourOfDay >= 22 || hourOfDay < 6;
    }

    /** Returns pure-#000 OLED Noir during late-night hours when autoNight is enabled and not manually overridden. */
    public static Palette effective(Palette preferred, boolean autoNight, int hourOfDay) {
        return effective(preferred, autoNight, hourOfDay, false);
    }

    public static Palette effective(Palette preferred, boolean autoNight, int hourOfDay, boolean manualOverride) {
        Palette base = preferred != null ? preferred : NOIR;
        return (autoNight && isNightHour(hourOfDay) && !manualOverride) ? NOIR : base;
    }

    /** Returns the next 06:00 boundary (ms) when overriding autoNight during night hours, else 0. */
    public static long nightOverrideUntil(long nowMs) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        int hourOfDay = c.get(java.util.Calendar.HOUR_OF_DAY);
        if (!isNightHour(hourOfDay)) return 0L;
        if (hourOfDay >= 22) c.add(java.util.Calendar.DAY_OF_YEAR, 1);
        c.set(java.util.Calendar.HOUR_OF_DAY, 6);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    /** Linear ARGB interpolation for smooth 180ms live skin morphing. */
    public static int mix(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f) return b;
        int aa = (a >>> 24) & 0xFF, ar = (a >>> 16) & 0xFF, ag = (a >>> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >>> 16) & 0xFF, bg = (b >>> 8) & 0xFF, bb = b & 0xFF;
        int oa = Math.round(aa + (ba - aa) * t);
        int or = Math.round(ar + (br - ar) * t);
        int og = Math.round(ag + (bg - ag) * t);
        int ob = Math.round(ab + (bb - ab) * t);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }

    /** WCAG relative contrast ratio between two opaque RGB colors. */
    public static double contrast(int fg, int bg) {
        double l1 = luminance(fg), l2 = luminance(bg);
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    private static double luminance(int rgb) {
        return 0.2126 * channel((rgb >>> 16) & 0xFF)
            + 0.7152 * channel((rgb >>> 8) & 0xFF)
            + 0.0722 * channel(rgb & 0xFF);
    }

    private static double channel(int c) {
        double s = c / 255.0;
        return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }
}
