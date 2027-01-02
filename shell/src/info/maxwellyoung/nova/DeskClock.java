package info.maxwellyoung.nova;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/**
 * Draws the two sleep clock faces. Everything scales from the box it is given, so the Settings preview is the
 * real clock at a smaller size. Takes the time as arguments and keeps only what a minute change needs to animate,
 * which lets test/ClockSheet.java render any moment to a PNG.
 */
final class DeskClock {
    /** Last Frame: how long the old figure takes to roll out of the window. */
    static final long ROLL_MS = 820L, ROLL_LAG_MS = 70L, CHANGE_MS = ROLL_MS + 3 * ROLL_LAG_MS;
    /** Split-Flap: the fall, then the settle after the leaf lands. */
    static final long FALL_MS = 300L, SETTLE_MS = 130L, HOUR_LAG_MS = 110L;

    private static final int CARD_TOP = 0xFF1D1D1F, CARD_MID = 0xFF161618, CARD_LOW = 0xFF111113;
    private static final float BLOCK_ASPECT = 0.79f;
    private static final int FLAP_INK = 0xFFEFECE4;

    private final Typeface black = weight(900), bold = weight(700), light = weight(380), medium = weight(500);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.SUBPIXEL_TEXT_FLAG | Paint.DITHER_FLAG);
    private final Path path = new Path();
    private final Path[] glyphs = new Path[10];
    private final Matrix m = new Matrix(), place = new Matrix();
    private final Camera cam = new Camera();
    private final Rect bounds = new Rect();
    private final RectF block = new RectF(), card = new RectF(), leaf = new RectF();

    private Bitmap fill;
    private BitmapShader shader;
    private boolean pixels;
    private String[] shown, before;
    private final Bitmap[] leaves = new Bitmap[4];
    private final String[] leafKeys = new String[4];
    private float px = 1f;
    private long changedAt;

    private static Typeface weight(int w) {
        return Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), w, false);
    }

    /** The picture behind the numerals, already graded. Null falls back to plain ink. */
    void setFill(Bitmap graded, boolean smooth) {
        fill = graded;
        shader = graded == null ? null : new BitmapShader(graded, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        // Old consoles drew few, square pixels. Smoothing them turns a real frame into mush.
        pixels = shader != null && !smooth && graded.getWidth() <= 400;
        if (pixels) shader.setFilterMode(BitmapShader.FILTER_MODE_NEAREST);
    }

    /** Device pixels per unit of the canvas it draws on, so a printed leaf is as sharp as the card beside it. */
    void setPixelScale(float scale) { px = Math.max(0.25f, scale); }

    void reset() { shown = before = null; changedAt = 0L; }

    boolean moving(long now) { return before != null && now - changedAt < CHANGE_MS; }

    /** live: this is the full-screen clock, so a new minute animates. Previews just show the time. */
    void draw(Canvas c, RectF box, int face, int h24, int mn, boolean is24, float alpha, float night, long now, boolean live) {
        if (alpha <= 0.01f) return;
        boolean flap = Prefs.clampCurtainFace(face) == Prefs.FACE_FLAP;
        String[] t = flap ? Prefs.flapCards(h24, mn, is24) : Prefs.clockLines(h24, mn, is24);
        String[] old = null;
        long since = Long.MAX_VALUE;
        if (live) {
            if (shown != null && shown.length == t.length && !java.util.Arrays.equals(shown, t)) { before = shown; changedAt = now; }
            shown = t;
            if (before != null && (before.length != t.length || now - changedAt >= CHANGE_MS)) before = null;
            if (before != null) { old = before; since = now - changedAt; }
            else { java.util.Arrays.fill(leaves, null); java.util.Arrays.fill(leafKeys, null); }
        }
        int layer = alpha < 0.995f ? c.saveLayerAlpha(box, Math.round(255 * alpha)) : c.save();
        p.setFontFeatureSettings("tnum");
        if (flap) flap(c, box, t, old, since, night);
        else frame(c, box, t, old, since, night);
        p.setFontFeatureSettings(null);
        p.setLetterSpacing(0f);
        p.setAlpha(255);
        c.restoreToCount(layer);
    }

    // ---- Last Frame: the time as a window onto the last game played -------------------------------------------

    private void frame(Canvas c, RectF box, String[] t, String[] old, long since, float night) {
        p.setTypeface(black);
        p.setTextSize(1000f);
        p.getTextBounds("8", 0, 1, bounds);
        float adv = p.measureText("8") * 0.97f, gapEm = bounds.height() * 0.07f;
        float inkW = adv + bounds.width();
        float k = Math.min(box.height() * 0.9f / (bounds.height() * 2f + gapEm), box.width() * 0.84f / inkW);
        float w = inkW * k, lineH = bounds.height() * k, gap = gapEm * k, h = lineH * 2f + gap;
        block.set(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f);
        float left = block.left - bounds.left * k, drop = bounds.bottom * k;
        for (int line = 0; line < 2; line++) {
            float top = block.top + line * (lineH + gap), base = top + lineH - drop;
            for (int i = 0; i < 2; i++) {
                float x = left + i * adv * k;
                String now = t[line].substring(i, i + 1), was = old == null ? now : old[line].substring(i, i + 1);
                if (was.equals(now)) { numeral(c, now, x, base, k, night); continue; }
                // The picture holds still while the figures roll past it, the last figure first, as a counter turns.
                float roll = easeInOut((since - (3 - line * 2 - i) * ROLL_LAG_MS) / (float) ROLL_MS);
                float travel = lineH + gap;
                c.save();
                c.clipRect(box.left, top - 2f, box.right, top + lineH + 2f);
                numeral(c, was, x, base - travel * roll, k, night);
                numeral(c, now, x, base + travel * (1f - roll), k, night);
                c.restore();
            }
        }
    }

    private void numeral(Canvas c, String d, float x, float base, float k, float night) {
        int n = d.charAt(0) - '0';
        if (glyphs[n] == null) {
            p.setTextSize(1000f);
            p.getTextPath(d, 0, 1, 0f, 0f, path);
            // Variable fonts draw a 3 or an 8 as overlapping strokes. Merge them, or the night outline crosses itself.
            glyphs[n] = new Path();
            glyphs[n].op(path, new Path(), Path.Op.UNION);
        }
        place.setScale(k, k);
        place.postTranslate(x, base);
        glyphs[n].transform(place, path);
        if (night > 0f) {
            p.setColor(Prefs.CLOCK_EMBER);
            c.drawPath(path, p);
        }
        if (night < 1f) {
            if (shader != null) {
                float s = Math.max(block.width() / fill.getWidth(), block.height() / fill.getHeight());
                if (pixels && s > 1f) s = (float) Math.ceil(s); // whole pixels, so none is fatter than its neighbour
                m.setScale(s, s);
                m.postTranslate(block.centerX() - fill.getWidth() * s / 2f, block.centerY() - fill.getHeight() * s / 2f);
                shader.setLocalMatrix(m);
                p.setShader(shader);
            }
            p.setColor(Prefs.CLOCK_INK);
            // Dusk: the picture first warms to firelight, then sinks into the ember figures under it.
            if (night > 0f) p.setColorFilter(firelight(Math.min(1f, night * 1.5f)));
            p.setAlpha(Math.round(255 * (1f - night * night)));
            c.drawPath(path, p);
            p.setShader(null);
            p.setColorFilter(null);
        }
        p.setAlpha(255);
    }

    /** 0 leaves colour alone; 1 keeps only brightness, in ember. */
    private static ColorMatrixColorFilter firelight(float t) {
        float[] to = {0.62f, 0.24f, 0.13f}, lum = {0.2126f, 0.7152f, 0.0722f}, v = new float[20];
        for (int r = 0; r < 3; r++) for (int q = 0; q < 3; q++) v[r * 5 + q] = (r == q ? 1f - t : 0f) + t * to[r] * lum[q];
        v[18] = 1f;
        return new ColorMatrixColorFilter(v);
    }

    /**
     * A real frame, ready to cut numerals from: black bars trimmed, tones stretched, the middle lifted to about half
     * brightness and nothing left at black. Null when there is nothing to see (a fade, a loading screen).
     * Runs off the UI thread.
     */
    static Bitmap grade(Bitmap src) {
        int w = src.getWidth(), h = src.getHeight();
        int[] px = new int[w * h];
        src.getPixels(px, 0, w, 0, 0, w, h);
        int[] y = new int[px.length];
        for (int i = 0; i < px.length; i++) y[i] = luma(px[i]);
        int[] in = Prefs.clockCrop(y, w, h);
        if (in == null) return null;
        // The numerals make a tall block. Cut the picture to that shape around whatever has the most going on.
        int want = Math.round((in[3] - in[1]) * BLOCK_ASPECT);
        if (in[2] - in[0] > want) { in[0] = Prefs.clockFocus(y, w, in, want); in[2] = in[0] + want; }
        int cw = in[2] - in[0], ch = in[3] - in[1];
        int[] out = new int[cw * ch], hist = new int[256];
        for (int r = 0; r < ch; r++) for (int q = 0; q < cw; q++) hist[y[(r + in[1]) * w + q + in[0]]]++;
        int[] tone = Prefs.clockTone(hist, out.length);
        float[] cast = cast(px);
        for (int r = 0; r < ch; r++) {
            for (int q = 0; q < cw; q++) {
                int i = (r + in[1]) * w + q + in[0], v = px[i];
                // Scale colour with brightness. Shadows get the picture's own cast, so they glow instead of going grey.
                float k = tone[y[i]] / (float) Math.max(y[i], 40), add = tone[y[i]] - y[i] * k;
                out[r * cw + q] = Color.rgb(clamp(Color.red(v) * k + add * cast[0]), clamp(Color.green(v) * k + add * cast[1]),
                    clamp(Color.blue(v) * k + add * cast[2]));
            }
        }
        return Bitmap.createBitmap(out, cw, ch, Bitmap.Config.ARGB_8888);
    }

    /** The picture's overall colour as channel weights of average brightness 1, leaning on its vivid parts. */
    private static float[] cast(int[] px) {
        float r = 1f, g = 1f, b = 1f;
        float[] hsv = new float[3];
        for (int i = 0; i < px.length; i += 7) {
            Color.colorToHSV(px[i], hsv);
            float k = hsv[1] * hsv[2];
            r += Color.red(px[i]) * k; g += Color.green(px[i]) * k; b += Color.blue(px[i]) * k;
        }
        float l = 0.2126f * r + 0.7152f * g + 0.0722f * b, mix = 0.55f;
        return new float[] {1f - mix + mix * Math.min(2f, r / l), 1f - mix + mix * g / l, 1f - mix + mix * Math.min(2f, b / l)};
    }

    /**
     * Box art is all lettering and badges, which turn to scraps inside a numeral. Keep only its light: a few broad
     * pools of the cover's own colours, each where it sits on the cover.
     */
    static Bitmap wash(Bitmap art) {
        final int gw = 4, gh = 5, w = 200, h = 260;
        int aw = art.getWidth(), ah = art.getHeight();
        int[] px = new int[aw * ah];
        art.getPixels(px, 0, aw, 0, 0, aw, ah);
        float[] hsv = new float[3];
        float[][] cell = new float[gw * gh][4];
        for (int y = 0; y < ah; y += 2) {
            for (int x = 0; x < aw; x += 2) {
                int v = px[y * aw + x];
                Color.colorToHSV(v, hsv);
                // Vivid paint counts for far more than paper white and black ink, or every cover averages to grey.
                float k = 0.02f + hsv[1] * hsv[1] * hsv[2];
                float[] g = cell[Math.min(gh - 1, y * gh / ah) * gw + Math.min(gw - 1, x * gw / aw)];
                g[0] += Color.red(v) * k; g[1] += Color.green(v) * k; g[2] += Color.blue(v) * k; g[3] += k;
            }
        }
        for (float[] g : cell) {
            Color.colorToHSV(Color.rgb(clamp(g[0] / g[3]), clamp(g[1] / g[3]), clamp(g[2] / g[3])), hsv);
            hsv[1] = Math.min(0.92f, hsv[1] * 1.25f);
            hsv[2] = 0.5f + 0.45f * hsv[2];
            Prefs.toLab(Color.HSVToColor(hsv), g);
        }
        int[] out = new int[w * h];
        java.util.Random grain = new java.util.Random(7);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float fx = (x + 0.5f) / w * gw - 0.5f, fy = (y + 0.5f) / h * gh - 0.5f, n = 0f, cr = 0f, cg = 0f, cb = 0f;
                for (int j = 0; j < gh; j++) {
                    for (int i = 0; i < gw; i++) {
                        float d = (fx - i) * (fx - i) + (fy - j) * (fy - j), k = (float) Math.exp(-d * 0.9f);
                        cr += cell[j * gw + i][0] * k; cg += cell[j * gw + i][1] * k; cb += cell[j * gw + i][2] * k; n += k;
                    }
                }
                float e = grain.nextFloat() - 0.5f; // breaks up banding
                out[y * w + x] = Prefs.fromLab(cr / n, cg / n, cb / n, e);
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888);
    }

    private static int luma(int v) { return (Color.red(v) * 54 + Color.green(v) * 183 + Color.blue(v) * 19) >> 8; }
    private static int clamp(float v) { return v < 0f ? 0 : v > 255f ? 255 : Math.round(v); }

    // ---- Split-Flap: after Solari's Cifra 3. Two cards, bold hours, light minutes, no colon ---------------------

    private void flap(Canvas c, RectF box, String[] t, String[] old, long since, float night) {
        float u = Math.min(box.width() / 1280f, box.height() / 960f);
        float cw = 584f * u, ch = 640f * u, gap = 12f * u;
        float x = box.centerX() - cw - gap / 2f, y = box.centerY() - ch / 2f;
        float[] deg = new float[2];
        // Both cards at rest first, then whatever is moving: a falling leaf passes in front of its neighbour.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 2; i++) {
                card.set(x + i * (cw + gap), y, x + i * (cw + gap) + cw, y + ch);
                String now = t[i], was = old == null ? now : old[i], tag = i == 0 ? t[2] : "", oldTag = i == 0 && old != null ? old[2] : tag;
                if (pass == 0) {
                    long at = since == Long.MAX_VALUE ? since : since - (i == 0 ? HOUR_LAG_MS : 0L);
                    boolean turning = (!was.equals(now) || !oldTag.equals(tag)) && at < FALL_MS + SETTLE_MS;
                    deg[i] = turning ? leafAngle(at) : -1f;
                    stack(c, u, night);
                    half(c, now, tag, i, true, u, night, 0f);
                    half(c, turning ? was : now, turning ? oldTag : tag, i, false, u, night, turning ? shadow(deg[i]) : 0f);
                } else {
                    if (deg[i] >= 0f) turningLeaf(c, deg[i] < 90f ? was : now, deg[i] < 90f ? oldTag : tag, i, deg[i], u, night);
                    axle(c, u, night);
                }
            }
        }
    }

    /** 0 is standing, 180 is down. It falls the way a hinged leaf does, slow to start, then knocks once. */
    static float leafAngle(long ms) {
        if (ms <= 0L) return 0f;
        if (ms < FALL_MS) {
            float t = ms / (float) FALL_MS;
            return 180f * (0.12f * t + 0.88f * t * t * t);
        }
        float t = Math.min(1f, (ms - FALL_MS) / (float) SETTLE_MS);
        return 180f - 9f * (float) Math.sin(Math.PI * t) * (1f - t);
    }

    private static float shadow(float deg) { return deg <= 20f ? 0f : (float) Math.sin(Math.PI * Math.min(1f, (deg - 20f) / 160f)); }

    /** The leaves waiting behind: their edges show under the lower half. */
    private void stack(Canvas c, float u, float night) {
        float r = 11f * u;
        for (int i = 3; i >= 1; i--) {
            float in = (i * 2f - 1f) * u, dy = i * 6f * u;
            leaf.set(card.left + in, card.centerY(), card.right - in, card.bottom + dy);
            p.setColor(mix(i == 1 ? 0xFF19191B : i == 2 ? 0xFF131315 : 0xFF0D0D0E, 0xFF000000, night));
            c.drawRoundRect(leaf, r, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(0.6f, 1.2f * u));
            p.setColor(0xFF000000);
            c.drawRoundRect(leaf, r, r, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    /** One half of a card, flat on. */
    private void half(Canvas c, String s, String tag, int which, boolean top, float u, float night, float shade) {
        float r = 11f * u, slit = Math.max(1f, 2.5f * u), cy = card.centerY();
        c.save();
        if (top) c.clipRect(card.left, card.top, card.right, cy - slit / 2f);
        else c.clipRect(card.left, cy + slit / 2f, card.right, card.bottom);
        float y0 = top ? card.top : cy, y1 = top ? cy : card.bottom;
        int a = top ? CARD_TOP : CARD_LOW, b = top ? CARD_MID : CARD_MID;
        p.setShader(new LinearGradient(0, y0, 0, y1, mix(a, 0xFF000000, night), mix(b, 0xFF000000, night), Shader.TileMode.CLAMP));
        c.drawRoundRect(card, r, r, p);
        p.setShader(null);
        print(c, s, tag, which, u, night);
        // The upper leaf stands proud, so it throws a thin shadow over the top of the lower one.
        float reach = top ? 0f : (11f + 200f * shade) * u;
        if (!top && night < 1f) {
            int dark = Math.round((60 + 140 * shade) * (1f - night));
            p.setShader(new LinearGradient(0, cy, 0, cy + reach, dark << 24, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(card.left, cy, card.right, cy + reach, p);
            p.setShader(null);
        }
        if (top && night < 1f) {
            // Light from above catches the leaf's top edge.
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(0.8f, 1.6f * u));
            p.setShader(new LinearGradient(0, card.top, 0, card.top + r * 1.4f, Math.round(60 * (1f - night)) << 24 | 0xFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            leaf.set(card);
            leaf.inset(0.8f * u, 0.8f * u);
            c.drawRoundRect(leaf, r, r, p);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
        }
        c.restore();
    }

    private void print(Canvas c, String s, String tag, int which, float u, float night) {
        p.setTypeface(which == 0 ? bold : light);
        p.setLetterSpacing(-0.045f);
        p.setTextSize(1000f);
        // Hours sit against the seam from the left, minutes from the right, so the two read as one time. Every pair
        // stands where 00 would, so a 1 doesn't push its neighbour about, and a lone hour takes the units place.
        p.getTextBounds("00", 0, 2, bounds);
        float k = card.height() * 0.56f / bounds.height(), cap = bounds.height() * k, drop = bounds.bottom * k, seam = 44f * u;
        float x = which == 0 ? card.right - seam - bounds.right * k : card.left + seam - bounds.left * k;
        if (s.length() == 1) x += p.measureText("0") * k;
        p.setTextSize(1000f * k);
        p.setColor(mix(FLAP_INK, Prefs.CLOCK_EMBER_FLAP, night));
        c.drawText(s, x, card.centerY() + cap / 2f - drop, p);
        if (!tag.isEmpty()) {
            p.setTypeface(medium);
            p.setLetterSpacing(0.02f);
            p.setTextSize(34f * u);
            p.setAlpha(Math.round(255 * (1f - night))); // a button press shows it at night
            c.drawText(tag, card.left + 30f * u, card.top + 54f * u, p);
        }
        p.setLetterSpacing(0f);
    }

    private void turningLeaf(Canvas c, String s, String tag, int which, float deg, float u, float night) {
        boolean front = deg < 90f;
        cam.save();
        cam.setLocation(0f, 0f, -110f * Math.max(0.2f, u));
        cam.rotateX(front ? -deg : 180f - deg);
        cam.getMatrix(m);
        cam.restore();
        m.preTranslate(-card.centerX(), -card.centerY());
        m.postTranslate(card.centerX(), card.centerY());
        Bitmap print = leaf(s, tag, which, front, u, night);
        // The leaf turns away from the light on the way down and back into it as it lands.
        float away = (float) Math.sin(Math.toRadians(deg));
        int lit = 255 - Math.round((front ? 150 : deg > 165f ? 50 : 120) * away);
        p.setColor(0xFFFFFFFF);
        p.setColorFilter(new LightingColorFilter(Color.rgb(lit, lit, lit), 0));
        place.setScale(1f / px, 1f / px);
        place.postTranslate(card.left - 1f / px, (front ? card.top : card.centerY()) - 1f / px);
        c.save();
        c.concat(m);
        c.drawBitmap(print, place, p);
        c.restore();
        p.setColorFilter(null);
    }

    /** One side of a moving leaf, printed once per turn. Text and clips redrawn in perspective every frame are slow. */
    private Bitmap leaf(String s, String tag, int which, boolean front, float u, float night) {
        int i = which * 2 + (front ? 0 : 1);
        String key = s + '/' + tag + '/' + night + '/' + card.width() + '/' + px;
        if (!key.equals(leafKeys[i])) {
            // A clear pixel all round keeps the turning edges smooth.
            leaves[i] = Bitmap.createBitmap((int) Math.ceil(card.width() * px) + 2, (int) Math.ceil(card.height() / 2f * px) + 2, Bitmap.Config.ARGB_8888);
            Canvas to = new Canvas(leaves[i]);
            to.translate(1f, 1f);
            to.scale(px, px);
            to.translate(-card.left, front ? -card.top : -card.centerY());
            half(to, s, tag, which, front, u, night, 0f);
            leafKeys[i] = key;
        }
        return leaves[i];
    }

    /** The slit, and the notches where the leaves hang on the drum. */
    private void axle(Canvas c, float u, float night) {
        float cy = card.centerY(), nw = 9f * u, nh = 34f * u;
        p.setColor(0xFF000000);
        c.drawRect(card.left, cy - 1.5f * u, card.right, cy + 1.5f * u, p);
        c.drawRect(card.left, cy - nh / 2f, card.left + nw, cy + nh / 2f, p);
        c.drawRect(card.right - nw, cy - nh / 2f, card.right, cy + nh / 2f, p);
    }

    private static float easeInOut(float t) {
        float x = Math.max(0f, Math.min(1f, t));
        return x < 0.5f ? 4f * x * x * x : 1f - (float) Math.pow(-2f * x + 2f, 3) / 2f;
    }

    private static int mix(int a, int b, float t) {
        float s = Math.max(0f, Math.min(1f, t));
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * s),
            Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * s),
            Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * s));
    }
}
