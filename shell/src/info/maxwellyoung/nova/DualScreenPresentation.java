package info.maxwellyoung.nova;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native secondary-display Presentation for dual-screen Android handhelds (AYN Thor 1240x1080
 * bottom AMOLED, AYANEO Pocket DS, Retroid Dual Screen add-on, or external display).
 * Stays completely dormant on single-screen handhelds. Renders a touch-first Deck, Systems Dock,
 * and live Hardware Monitor synced to the top screen's active skin and focused game.
 */
public final class DualScreenPresentation extends Presentation {
    public interface Listener {
        void onDualPlay(Catalogue.Game game);
        void onDualPlayState(Catalogue.Game game, int slot, boolean autoState);
        void onDualToggleFavourite(Catalogue.Game game);
        void onDualOpenSystem(String systemId);
        void onDualOpenRoulette();
        void onDualCycleSkin();
        void onDualSelectSkin(int index);
        void onDualToggleSwapAB();
        void onDualToggleDeskClock();
        Launcher.Readiness dualReadiness(Catalogue.Game game);
        boolean dualIsFavourite(Catalogue.Game game);
        String dualStoppingNote(Catalogue.Game game);
        List<File> dualStateDirs();
        List<File> dualScreenshotDirs();
        File dualBoxartDir();
        Prefs dualPrefs();
    }

    private final Listener listener;
    private CompanionView companionView;

    public DualScreenPresentation(Context outerContext, Display display, Listener listener) {
        super(outerContext, display);
        this.listener = listener;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        companionView = new CompanionView(getContext(), listener);
        setContentView(companionView);
        Window w = getWindow();
        if (w != null && w.getInsetsController() != null) {
            w.getInsetsController().hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            w.getInsetsController().setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    public void sync(Themes.Palette theme, Library library, Catalogue.Game focused,
                     boolean curtainActive, int batteryPct, boolean charging,
                     int hwHz, int hwTempTenths, int hwChargeWatts) {
        if (companionView != null) {
            companionView.sync(theme, library, focused, curtainActive,
                batteryPct, charging, hwHz, hwTempTenths, hwChargeWatts);
        }
    }

    public void release() {
        if (companionView != null) companionView.release();
    }

    private static final class FrameThumb {
        final Bitmap bmp;
        final String label;
        final boolean isState;
        final boolean isAutoState;
        final int slot;

        FrameThumb(Bitmap bmp, String label, boolean isState, boolean isAutoState, int slot) {
            this.bmp = bmp;
            this.label = label;
            this.isState = isState;
            this.isAutoState = isAutoState;
            this.slot = slot;
        }
    }

    private static int inkOn(int bg) {
        int r = (bg >> 16) & 0xFF, g = (bg >> 8) & 0xFF, b = bg & 0xFF;
        return (r * 299 + g * 587 + b * 114) > 145000 ? 0xFF0A0B0E : 0xFFFFFFFF;
    }

    private static final class CompanionView extends View {
        private final Listener listener;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Typeface sans = Typeface.create("sans-serif", Typeface.NORMAL);
        private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
        private final Typeface mono = Typeface.create("monospace", Typeface.NORMAL);
        private final Typeface monoBold = Typeface.create("monospace", Typeface.BOLD);
        private final Handler ui = new Handler(Looper.getMainLooper());
        private final ExecutorService loader = Executors.newSingleThreadExecutor();
        private final SimpleDateFormat fmt12 = new SimpleDateFormat("h:mm a", Locale.getDefault());
        private final SimpleDateFormat fmt24 = new SimpleDateFormat("HH:mm", Locale.getDefault());
        private final Date clockDate = new Date();

        private Themes.Palette theme = Themes.OBSIDIAN;
        private Library library;
        private Catalogue.Game focused;
        private boolean curtainActive;
        private int batteryPct = -1;
        private boolean charging;
        private int hwHz, hwTempTenths, hwChargeWatts;

        private int tab = DualScreenMath.TAB_DECK;
        private String loadedFrameKey = "";
        private Bitmap coverBmp;
        private List<FrameThumb> thumbs = new ArrayList<>();

        private final RectF playBtn = new RectF();
        private final RectF favBtn = new RectF();
        private final RectF skinBtn = new RectF();
        private final List<RectF> skinSwatchHits = new ArrayList<>();
        private final RectF swapBtn = new RectF();
        private final RectF clockBtn = new RectF();
        private final RectF rouletteBtn = new RectF();
        private final List<RectF> thumbHits = new ArrayList<>();
        private final RectF sysGridBounds = new RectF();
        private final List<String> sysIds = new ArrayList<>();

        CompanionView(Context ctx, Listener listener) {
            super(ctx);
            this.listener = listener;
        }

        void release() {
            loader.shutdownNow();
            coverBmp = null;
            thumbs.clear();
        }

        void sync(Themes.Palette theme, Library library, Catalogue.Game focused,
                  boolean curtainActive, int batteryPct, boolean charging,
                  int hwHz, int hwTempTenths, int hwChargeWatts) {
            if (theme != null) this.theme = theme;
            this.library = library;
            this.curtainActive = curtainActive;
            this.batteryPct = batteryPct;
            this.charging = charging;
            this.hwHz = hwHz;
            this.hwTempTenths = hwTempTenths;
            this.hwChargeWatts = hwChargeWatts;

            String prevKey = this.focused != null ? this.focused.noteKey() : "";
            this.focused = focused;
            String nextKey = focused != null ? focused.noteKey() : "";
            if (!nextKey.equals(prevKey)) {
                loadThumbsFor(focused);
            }
            invalidate();
        }

        private void loadThumbsFor(final Catalogue.Game g) {
            if (g == null || g.isApp()) {
                loadedFrameKey = "";
                coverBmp = null;
                thumbs = new ArrayList<>();
                return;
            }
            final String key = g.noteKey();
            if (key.equals(loadedFrameKey)) return;
            loadedFrameKey = key;
            final List<File> stateDirs = listener.dualStateDirs();
            final List<File> shotDirs = listener.dualScreenshotDirs();
            final File boxartDir = listener.dualBoxartDir();
            final File artDir = library != null ? library.artDir() : null;
            loader.execute(() -> {
                Bitmap decodedCover = null;
                File cf = null;
                String artPath = g.boxArt();
                if (artPath != null && !artPath.isEmpty()) {
                    File cand = artPath.startsWith("/") ? new File(artPath)
                        : (artDir != null ? new File(artDir, artPath) : new File(artPath));
                    if (cand.isFile()) cf = cand;
                }
                if (cf == null) cf = ArtFetcher.existingCachedArt(boxartDir, g);
                if (cf != null && cf.isFile()) {
                    BitmapFactory.Options co = new BitmapFactory.Options();
                    co.inSampleSize = 2;
                    decodedCover = BitmapFactory.decodeFile(cf.getPath(), co);
                }

                List<String> names = new ArrayList<>();
                if (!g.file().isEmpty()) names.add(LastFrame.basename(g.file()));
                names.add(g.setTitle());
                List<LastFrame.Found> found = LastFrame.findAll(names, stateDirs, shotDirs, 3);
                final List<FrameThumb> decoded = new ArrayList<>();
                for (LastFrame.Found f : found) {
                    if (f.image == null || !f.image.isFile()) continue;
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    Bitmap b = BitmapFactory.decodeFile(f.image.getPath(), o);
                    if (b != null) {
                        decoded.add(new FrameThumb(b, f.source, f.isState, f.isAutoState, f.stateSlot));
                    }
                }
                final Bitmap finalCover = decodedCover;
                ui.post(() -> {
                    if (key.equals(loadedFrameKey)) {
                        coverBmp = finalCover;
                        thumbs = decoded;
                        invalidate();
                    }
                });
            });
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0f || h <= 0f) return;

            if (curtainActive) {
                drawStandby(c, w, h);
                return;
            }

            c.drawColor(theme.ground);
            // Subtle skin-matched hairline along hinge edge
            p.setColor(theme.accent);
            p.setAlpha(theme.light ? 180 : 120);
            c.drawRect(0f, 0f, w, 3f, p);
            p.setAlpha(255);
            float pad = Math.max(24f, w * 0.032f);
            float dockH = Math.max(78f, h * 0.105f);
            float dockTop = h - pad - dockH;
            float contentBottom = dockTop - 20f;

            // Top micro-header: FLIPSIDE DUAL · Active Skin · Clock + Battery
            drawTopStrip(c, pad, w - pad, pad + 26f);

            float bodyTop = pad + 54f;
            if (tab == DualScreenMath.TAB_DECK) {
                drawDeckTab(c, pad, bodyTop, w - pad, contentBottom);
            } else if (tab == DualScreenMath.TAB_SYSTEMS) {
                drawSystemsTab(c, pad, bodyTop, w - pad, contentBottom);
            } else {
                drawMonitorTab(c, pad, bodyTop, w - pad, contentBottom);
            }

            drawBottomDock(c, pad, dockTop, w - pad, h - pad);
        }

        private void drawStandby(Canvas c, float w, float h) {
            c.drawColor(0xFF000000);
            long now = System.currentTimeMillis();
            float dx = DualScreenMath.standbyDriftX(now);
            float dy = DualScreenMath.standbyDriftY(now);
            clockDate.setTime(now);
            Prefs pr = listener.dualPrefs();
            String t = (pr != null && pr.clock24h ? fmt24 : fmt12).format(clockDate);
            p.setTextSize(Math.min(72f, w * 0.09f));
            p.setTypeface(monoBold);
            p.setColor(0xFF8892A0);
            c.drawText(t, w / 2f - p.measureText(t) / 2f + dx, h / 2f + dy, p);
            String sub = "DUAL OLED STANDBY" + (batteryPct >= 0 ? (" · " + batteryPct + "%") : "");
            p.setTextSize(20f);
            p.setTypeface(mono);
            p.setColor(0xFF454C56);
            c.drawText(sub, w / 2f - p.measureText(sub) / 2f + dx, h / 2f + 44f + dy, p);
        }

        private void drawTopStrip(Canvas c, float left, float right, float baseline) {
            p.setTypeface(monoBold);
            p.setTextSize(19f);
            p.setColor(theme.accent);
            c.drawText("FLIPSIDE DUAL", left, baseline, p);
            float nw = p.measureText("FLIPSIDE DUAL");
            p.setTypeface(mono);
            p.setColor(theme.quiet);
            c.drawText(" · " + theme.name.toUpperCase(Locale.ROOT), left + nw, baseline, p);

            clockDate.setTime(System.currentTimeMillis());
            Prefs pr = listener.dualPrefs();
            String clk = (pr != null && pr.clock24h ? fmt24 : fmt12).format(clockDate);
            String rightStr = (batteryPct >= 0 ? ((charging ? "⚡ " : "") + batteryPct + "% · ") : "") + clk;
            p.setColor(theme.ink);
            c.drawText(rightStr, right - p.measureText(rightStr), baseline, p);

            p.setColor(theme.border);
            c.drawRect(left, baseline + 14f, right, baseline + 15.5f, p);
        }

        private void drawDeckTab(Canvas c, float left, float top, float right, float bottom) {
            playBtn.setEmpty();
            favBtn.setEmpty();
            thumbHits.clear();
            float r = Math.min(16f, theme.tileRadius);

            if (focused == null) {
                p.setTypeface(bold);
                p.setTextSize(30f);
                p.setColor(theme.quiet);
                String msg = "Select a game on the top display";
                c.drawText(msg, (left + right) / 2f - p.measureText(msg) / 2f, (top + bottom) / 2f, p);
                return;
            }

            // Card 1: Focused Game Header + 1-tap PLAY & FAV
            float headH = 164f;
            RectF card = new RectF(left, top, right, top + headH);
            fillSlab(c, card, r, false);

            float btnW = Math.min(200f, (right - left) * 0.24f);
            playBtn.set(right - 20f - btnW, top + 20f, right - 20f, top + 92f);
            p.setColor(theme.accent);
            c.drawRoundRect(playBtn, Math.min(12f, r), Math.min(12f, r), p);
            p.setTypeface(bold);
            p.setTextSize(26f);
            p.setColor(inkOn(theme.accent));
            String playTxt = "PLAY";
            c.drawText(playTxt, playBtn.centerX() - p.measureText(playTxt) / 2f, playBtn.centerY() + 9f, p);

            boolean isFav = listener.dualIsFavourite(focused);
            favBtn.set(right - 20f - btnW, top + 104f, right - 20f, top + headH - 16f);
            fillSlab(c, favBtn, Math.min(10f, r), isFav);
            p.setTypeface(bold);
            p.setTextSize(19f);
            p.setColor(isFav ? theme.star : theme.ink);
            String favTxt = isFav ? "★ FAVOURITE" : "☆ FAVOURITE";
            c.drawText(favTxt, favBtn.centerX() - p.measureText(favTxt) / 2f, favBtn.centerY() + 7f, p);

            float textLeft = left + 22f;
            if (coverBmp != null && !coverBmp.isRecycled()) {
                float ch = headH - 32f;
                float aspect = Math.max(0.62f, Math.min(1.45f, coverBmp.getWidth() / (float) Math.max(1, coverBmp.getHeight())));
                float cw = Math.min(148f, ch * aspect);
                RectF covRect = new RectF(left + 18f, top + 16f, left + 18f + cw, top + 16f + ch);
                c.drawBitmap(coverBmp, null, covRect, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.borderStrong);
                c.drawRoundRect(covRect, 6f, 6f, p);
                p.setStyle(Paint.Style.FILL);
                textLeft = covRect.right + 20f;
            }
            float textMax = playBtn.left - textLeft - 20f;
            p.setTypeface(monoBold);
            p.setTextSize(17f);
            p.setColor(theme.accent);
            c.drawText(trim(focused.systemName().toUpperCase(Locale.ROOT), textMax), textLeft, top + 36f, p);

            p.setTypeface(bold);
            p.setTextSize(34f);
            p.setColor(theme.ink);
            c.drawText(trim(focused.setTitle(), textMax), textLeft, top + 82f, p);

            Launcher.Readiness rd = listener.dualReadiness(focused);
            p.setTypeface(sans);
            p.setTextSize(20f);
            p.setColor(rd != null && rd.ready ? theme.ok : theme.warn);
            String rdStr = rd != null ? ((rd.ready ? "● Ready · " : "● ") + rd.reason) : "Checking route…";
            c.drawText(trim(rdStr, textMax), textLeft, top + 120f, p);

            String meta = focused.get("developer");
            String genre = focused.get("genre");
            if (!genre.isEmpty()) meta = meta.isEmpty() ? genre : (meta + " · " + genre);
            if (library != null) {
                String hist = library.historyText(focused);
                if (!hist.isEmpty()) meta = meta.isEmpty() ? hist : (meta + " · " + hist);
            }
            if (!meta.isEmpty()) {
                p.setTypeface(mono);
                p.setTextSize(17f);
                p.setColor(theme.quiet);
                c.drawText(trim(meta, textMax), textLeft, top + 148f, p);
            }

            // Card 2: Time Machine Instant-Film Polaroids OR Stopping Note & Synopsis
            float midTop = card.bottom + 18f;
            RectF mid = new RectF(left, midTop, right, bottom);
            fillSlab(c, mid, r, false);

            p.setTypeface(monoBold);
            p.setTextSize(17f);
            p.setColor(theme.quiet);
            String secLabel = thumbs.isEmpty() ? "GAME DOSSIER & NOTES" : "TIME MACHINE · TAP POLAROID TO RESUME";
            c.drawText(secLabel, mid.left + 22f, mid.top + 34f, p);

            if (!thumbs.isEmpty()) {
                int n = Math.min(3, thumbs.size());
                float gap = 18f;
                float innerW = mid.width() - 44f - (n - 1) * gap;
                float tw = innerW / n;
                float thTop = mid.top + 52f;
                float thBot = mid.bottom - 22f;
                for (int i = 0; i < n; i++) {
                    FrameThumb ft = thumbs.get(i);
                    float tx = mid.left + 22f + i * (tw + gap);
                    RectF tile = new RectF(tx, thTop, tx + tw, thBot);
                    thumbHits.add(tile);
                    // Instant-film Polaroid frame (warm matte cream stock + dark ink caption strip)
                    p.setColor(0xFFF4F0E8);
                    c.drawRoundRect(tile, 8f, 8f, p);
                    RectF imgRect = new RectF(tile.left + 10f, tile.top + 10f, tile.right - 10f, tile.bottom - 52f);
                    p.setColor(0xFF101216);
                    c.drawRect(imgRect, p);
                    if (ft.bmp != null && !ft.bmp.isRecycled()) {
                        c.drawBitmap(ft.bmp, null, imgRect, p);
                    }
                    p.setTypeface(monoBold);
                    p.setTextSize(16f);
                    p.setColor(ft.isState ? 0xFF181715 : 0xFF525660);
                    String cap = ft.isState ? ("▶ " + ft.label) : ft.label;
                    c.drawText(trim(cap, tile.width() - 20f), tile.left + 12f, tile.bottom - 18f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(ft.isState ? 2f : 1.2f);
                    p.setColor(ft.isState ? theme.accent : 0x44181715);
                    c.drawRoundRect(tile, 8f, 8f, p);
                    p.setStyle(Paint.Style.FILL);
                }
            } else {
                float y = mid.top + 74f;
                String note = listener.dualStoppingNote(focused);
                if (note != null && !note.isEmpty()) {
                    p.setTypeface(bold);
                    p.setTextSize(22f);
                    p.setColor(theme.accent);
                    c.drawText("Stopping note:", mid.left + 22f, y, p);
                    y += 32f;
                    p.setTypeface(sans);
                    p.setTextSize(22f);
                    p.setColor(theme.ink);
                    y = drawWrappedSimple(c, note, mid.left + 22f, y, mid.width() - 44f, 30f, 3);
                    y += 18f;
                }
                String desc = focused.get("description");
                if (desc == null || desc.isEmpty()) desc = focused.get("summary");
                if (desc == null || desc.isEmpty()) {
                    desc = "Tap PLAY above to launch on the primary screen, or save a RetroArch state to populate Time Machine Polaroids right here.";
                }
                p.setTypeface(sans);
                p.setTextSize(21f);
                p.setColor(theme.quiet);
                drawWrappedSimple(c, desc, mid.left + 22f, y, mid.width() - 44f, 30f, 7);
            }
        }

        private void drawSystemsTab(Canvas c, float left, float top, float right, float bottom) {
            sysIds.clear();
            rouletteBtn.setEmpty();
            float r = Math.min(14f, theme.tileRadius);
            if (library != null) {
                sysIds.addAll(library.systems());
            }
            // Quick Roulette strip across top of Systems Dock
            rouletteBtn.set(left, top, right, top + 64f);
            fillSlab(c, rouletteBtn, r, true);
            p.setTypeface(bold);
            p.setTextSize(22f);
            p.setColor(theme.accent);
            String rTxt = "SPIN MECHANICAL ROULETTE ON TOP DISPLAY";
            c.drawText(rTxt, rouletteBtn.centerX() - p.measureText(rTxt) / 2f, rouletteBtn.centerY() + 8f, p);

            float gTop = rouletteBtn.bottom + 18f;
            sysGridBounds.set(left, gTop, right, bottom);
            if (sysIds.isEmpty()) return;

            int cols = DualScreenMath.systemGridCols(sysGridBounds.width(), sysGridBounds.height());
            float gap = 14f;
            int maxRows = Math.min((int) Math.ceil(sysIds.size() / (double) cols), 5);
            float cellW = (sysGridBounds.width() - (cols - 1) * gap) / cols;
            float cellH = Math.min(118f, (sysGridBounds.height() - (maxRows - 1) * gap) / maxRows);
            int maxShow = Math.min(sysIds.size(), cols * maxRows);

            for (int i = 0; i < maxShow; i++) {
                String id = sysIds.get(i);
                int row = i / cols, col = i % cols;
                float cx = sysGridBounds.left + col * (cellW + gap);
                float cy = sysGridBounds.top + row * (cellH + gap);
                RectF cell = new RectF(cx, cy, cx + cellW, cy + cellH);
                boolean active = focused != null && id.equalsIgnoreCase(focused.systemId());
                fillSlab(c, cell, r, active);
                p.setTypeface(bold);
                p.setTextSize(23f);
                p.setColor(active ? theme.accent : theme.ink);
                String name = library != null ? library.shortName(id) : id.toUpperCase(Locale.ROOT);
                c.drawText(trim(name, cellW - 28f), cell.left + 16f, cell.centerY() - 2f, p);
                p.setTypeface(mono);
                p.setTextSize(17f);
                p.setColor(theme.quiet);
                int cnt = library != null ? library.browse(id).size() : 0;
                c.drawText(cnt + (cnt == 1 ? " game" : " games"), cell.left + 16f, cell.centerY() + 26f, p);
            }
        }

        private void drawMonitorTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            float gap = 18f;
            float cardW = (right - left - gap * 2f) / 3f;
            float statH = 148f;

            String[] labels = {"REFRESH", "THERMAL", "POWER"};
            String[] vals = {
                (hwHz > 0 ? hwHz + " Hz" : "120 Hz"),
                (hwTempTenths > 0 ? String.format(Locale.US, "%.1f°C", hwTempTenths / 10f) : "--"),
                (batteryPct >= 0 ? (batteryPct + "%" + (charging && hwChargeWatts > 0 ? (" · " + hwChargeWatts + "W") : "")) : "--")
            };
            for (int i = 0; i < 3; i++) {
                RectF box = new RectF(left + i * (cardW + gap), top, left + i * (cardW + gap) + cardW, top + statH);
                fillSlab(c, box, r, false);
                p.setTypeface(monoBold);
                p.setTextSize(16f);
                p.setColor(theme.quiet);
                c.drawText(labels[i], box.left + 20f, box.top + 36f, p);
                p.setTypeface(monoBold);
                p.setTextSize(34f);
                p.setColor(i == 0 ? theme.accent : theme.ink);
                c.drawText(vals[i], box.left + 20f, box.top + 102f, p);
            }

            // Tactile 7-skin faceplate switcher + hardware action rows
            float btnTop = top + statH + 22f;
            float skinRowH = Math.min(138f, (bottom - btnTop - 32f) * 0.42f);
            float btnH = Math.min(104f, (bottom - btnTop - skinRowH - 32f) / 2f);
            Prefs pr = listener.dualPrefs();

            skinBtn.set(left, btnTop, right, btnTop + skinRowH);
            fillSlab(c, skinBtn, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(16f);
            p.setColor(theme.quiet);
            c.drawText("FACEPLATE SKIN · " + theme.name.toUpperCase(Locale.ROOT), skinBtn.left + 22f, skinBtn.top + 32f, p);
            skinSwatchHits.clear();
            int nSkins = Themes.ALL.length;
            float swAreaW = skinBtn.width() - 44f;
            float step = swAreaW / nSkins;
            float cy = skinBtn.top + 84f;
            float rad = Math.min(26f, step * 0.34f);
            for (int i = 0; i < nSkins; i++) {
                Themes.Palette tp = Themes.ALL[i];
                float cx = skinBtn.left + 22f + step * (i + 0.5f);
                RectF hit = new RectF(cx - step * 0.45f, skinBtn.top + 42f, cx + step * 0.45f, skinBtn.bottom - 8f);
                skinSwatchHits.add(hit);
                boolean active = tp.id.equals(theme.id);
                if (active) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3f);
                    p.setColor(theme.accent);
                    c.drawCircle(cx, cy, rad + 6f, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(tp.ground);
                c.drawCircle(cx, cy, rad, p);
                // Half-accent inlay matching the physical faceplate swatch
                p.setColor(tp.accent);
                c.drawArc(new RectF(cx - rad, cy - rad, cx + rad, cy + rad), -45f, 180f, true, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.borderStrong);
                c.drawCircle(cx, cy, rad, p);
                p.setStyle(Paint.Style.FILL);
            }

            swapBtn.set(left, skinBtn.bottom + 16f, right, skinBtn.bottom + 16f + btnH);
            drawActionRow(c, swapBtn, r, "Confirm Button Layout",
                pr != null ? pr.buttonLayoutLabel() : "Xbox (A/B)");

            clockBtn.set(left, swapBtn.bottom + 16f, right, swapBtn.bottom + 16f + btnH);
            drawActionRow(c, clockBtn, r, "Enter OLED Desk Clock", "Pure #000 stand mode on both displays");
        }

        private void drawActionRow(Canvas c, RectF box, float r, String title, String sub) {
            fillSlab(c, box, r, false);
            p.setTypeface(bold);
            p.setTextSize(25f);
            p.setColor(theme.ink);
            c.drawText(title, box.left + 24f, box.centerY() - 2f, p);
            p.setTypeface(sans);
            p.setTextSize(19f);
            p.setColor(theme.quiet);
            c.drawText(trim(sub, box.width() - 48f), box.left + 24f, box.centerY() + 28f, p);
        }

        private void drawBottomDock(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            float gap = 14f;
            float tw = (right - left - gap * (DualScreenMath.TAB_COUNT - 1)) / DualScreenMath.TAB_COUNT;
            for (int i = 0; i < DualScreenMath.TAB_COUNT; i++) {
                RectF t = new RectF(left + i * (tw + gap), top, left + i * (tw + gap) + tw, bottom);
                boolean on = tab == i;
                p.setColor(on ? theme.accent : theme.slab);
                c.drawRoundRect(t, r, r, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(on ? theme.accent : theme.border);
                c.drawRoundRect(t, r, r, p);
                p.setStyle(Paint.Style.FILL);
                p.setTypeface(monoBold);
                p.setTextSize(21f);
                p.setColor(on ? inkOn(theme.accent) : theme.quiet);
                String lbl = DualScreenMath.TAB_LABELS[i];
                c.drawText(lbl, t.centerX() - p.measureText(lbl) / 2f, t.centerY() + 8f, p);
            }
        }

        private void fillSlab(Canvas c, RectF box, float r, boolean highlight) {
            p.setColor(highlight ? theme.raised : theme.slab);
            c.drawRoundRect(box, r, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(highlight ? 1.8f : 1.2f);
            p.setColor(highlight ? theme.accent : theme.border);
            c.drawRoundRect(box, r, r, p);
            p.setStyle(Paint.Style.FILL);
        }

        private float drawWrappedSimple(Canvas c, String text, float x, float y, float maxW, float lineH, int maxLines) {
            String[] words = text.replace('\n', ' ').split("\\s+");
            StringBuilder line = new StringBuilder();
            int lines = 0;
            for (String w : words) {
                if (w.isEmpty()) continue;
                String cand = line.length() == 0 ? w : (line + " " + w);
                if (p.measureText(cand) <= maxW) {
                    line.setLength(0);
                    line.append(cand);
                } else {
                    c.drawText(line.toString(), x, y, p);
                    y += lineH;
                    lines++;
                    if (lines >= maxLines) return y;
                    line.setLength(0);
                    line.append(w);
                }
            }
            if (line.length() > 0 && lines < maxLines) {
                c.drawText(line.toString(), x, y, p);
                y += lineH;
            }
            return y;
        }

        private String trim(String s, float maxW) {
            if (s == null || maxW <= 0f) return "";
            if (p.measureText(s) <= maxW) return s;
            int n = s.length();
            while (n > 1 && p.measureText(s.substring(0, n) + "…") > maxW) n--;
            return s.substring(0, n) + "…";
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (ev.getAction() != MotionEvent.ACTION_UP) return true;
            float x = ev.getX(), y = ev.getY();
            if (curtainActive) {
                listener.onDualToggleDeskClock();
                return true;
            }
            int hitTab = DualScreenMath.hitTab(x, y, getWidth(), getHeight());
            if (hitTab >= 0) {
                tab = hitTab;
                invalidate();
                return true;
            }
            if (tab == DualScreenMath.TAB_DECK && focused != null) {
                if (playBtn.contains(x, y)) {
                    listener.onDualPlay(focused);
                    return true;
                }
                if (favBtn.contains(x, y)) {
                    listener.onDualToggleFavourite(focused);
                    invalidate();
                    return true;
                }
                for (int i = 0; i < thumbHits.size() && i < thumbs.size(); i++) {
                    if (thumbHits.get(i).contains(x, y)) {
                        FrameThumb ft = thumbs.get(i);
                        if (ft.isState) listener.onDualPlayState(focused, ft.slot, ft.isAutoState);
                        else listener.onDualPlay(focused);
                        return true;
                    }
                }
            } else if (tab == DualScreenMath.TAB_SYSTEMS) {
                if (rouletteBtn.contains(x, y)) {
                    listener.onDualOpenRoulette();
                    return true;
                }
                int cols = DualScreenMath.systemGridCols(sysGridBounds.width(), sysGridBounds.height());
                int idx = DualScreenMath.hitSystemCell(x, y, sysGridBounds.left, sysGridBounds.top,
                    sysGridBounds.right, sysGridBounds.bottom, cols, sysIds.size(), 14f);
                if (idx >= 0 && idx < sysIds.size()) {
                    listener.onDualOpenSystem(sysIds.get(idx));
                    return true;
                }
            } else if (tab == DualScreenMath.TAB_MONITOR) {
                for (int i = 0; i < skinSwatchHits.size(); i++) {
                    if (skinSwatchHits.get(i).contains(x, y)) {
                        listener.onDualSelectSkin(i);
                        return true;
                    }
                }
                if (skinBtn.contains(x, y)) {
                    listener.onDualCycleSkin();
                    return true;
                }
                if (swapBtn.contains(x, y)) {
                    listener.onDualToggleSwapAB();
                    invalidate();
                    return true;
                }
                if (clockBtn.contains(x, y)) {
                    listener.onDualToggleDeskClock();
                    return true;
                }
            }
            return true;
        }
    }
}
