package info.maxwellyoung.nova;

/**
 * Omarchy-style live hardware skins for Nova. Pure Java (no Android types) so palette logic and
 * color interpolation are tested on the Mac. Every theme maintains >=4.5:1 text contrast on its
 * ground and slab surfaces.
 */
public final class Themes {
    public static final class Palette {
        public final String id, name, tagline;
        public final boolean light;
        public final int ground, ink, quiet, faint, slab, raised, border, borderStrong, focus, ok, warn, star, accent;

        public Palette(String id, String name, String tagline, boolean light,
                       int ground, int ink, int quiet, int faint,
                       int slab, int raised, int border, int borderStrong,
                       int focus, int ok, int warn, int star, int accent) {
            this.id = id;
            this.name = name;
            this.tagline = tagline;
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
        }
    }

    public static final Palette OBSIDIAN = new Palette(
        "obsidian", "Obsidian", "Dark gallery glass", false,
        0xFF0A0B0D, 0xFFF0F1F2, 0xFFA8ACB2, 0xFF8E939C,
        0xFF17191C, 0xFF23262B, 0x1EFFFFFF, 0x38FFFFFF,
        0xFFF4F5F6, 0xFF6BCB8B, 0xFFE5AC5D, 0xFFF0C66B, 0xFFF4F5F6
    );

    public static final Palette PAPER = new Palette(
        "paper", "Analogue Paper", "Warm archival daylight", true,
        0xFFF2EFE9, 0xFF161719, 0xFF4A4D53, 0xFF575B62,
        0xFFE6E2D9, 0xFFDAD5CA, 0x22000000, 0x44000000,
        0xFF161719, 0xFF196B3B, 0xFF8F4C08, 0xFF7A4C05, 0xFF161719
    );

    public static final Palette DMG = new Palette(
        "dmg", "DMG Olive", "Dot-matrix LCD night", false,
        0xFF141A12, 0xFFD9E3BE, 0xFF9EB084, 0xFF8DA175,
        0xFF1E271B, 0xFF2A3626, 0x24D9E3BE, 0x48D9E3BE,
        0xFFE3EDC8, 0xFF8CD47E, 0xFFD9B266, 0xFFE6CA6E, 0xFFD9E3BE
    );

    public static final Palette FAMICOM = new Palette(
        "famicom", "Famicom Cream", "Warm ivory and burgundy", true,
        0xFFF4EDE0, 0xFF23191B, 0xFF554246, 0xFF5F4C50,
        0xFFE8DEC9, 0xFFDCD0B8, 0x2623191B, 0x487D1E2E,
        0xFF7D1E2E, 0xFF1B663A, 0xFF8A430D, 0xFF7A4E09, 0xFF7D1E2E
    );

    public static final Palette STEALTH = new Palette(
        "stealth", "OLED Stealth", "Pure #000 ground", false,
        0xFF000000, 0xFFEAECEF, 0xFF9DA2AA, 0xFF888D96,
        0xFF0E1012, 0xFF1A1D21, 0x1AFFFFFF, 0x34FFFFFF,
        0xFFFFFFFF, 0xFF5EC281, 0xFFE0A454, 0xFFEAC066, 0xFFFFFFFF
    );

    public static final Palette[] ALL = {OBSIDIAN, PAPER, DMG, FAMICOM, STEALTH};

    private Themes() {}

    public static Palette byId(String id) {
        if (id != null) {
            for (Palette p : ALL) if (p.id.equals(id)) return p;
        }
        return OBSIDIAN;
    }

    public static Palette next(Palette cur) {
        return step(cur, 1);
    }

    public static Palette step(Palette cur, int dir) {
        int s = dir < 0 ? -1 : 1;
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i] == cur) return ALL[(i + s + ALL.length) % ALL.length];
        }
        return OBSIDIAN;
    }

    /** Matches Synth.java late-night curve (22:00..05:59). */
    public static boolean isNightHour(int hourOfDay) {
        return hourOfDay >= 22 || hourOfDay < 6;
    }

    /** Returns pure-#000 OLED Stealth during late-night hours when autoNight is enabled. */
    public static Palette effective(Palette preferred, boolean autoNight, int hourOfDay) {
        Palette base = preferred != null ? preferred : OBSIDIAN;
        return autoNight && isNightHour(hourOfDay) ? STEALTH : base;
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

    private static double luminance(int c) {
        double r = lin(((c >>> 16) & 0xFF) / 255.0);
        double g = lin(((c >>> 8) & 0xFF) / 255.0);
        double b = lin((c & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double lin(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
}
