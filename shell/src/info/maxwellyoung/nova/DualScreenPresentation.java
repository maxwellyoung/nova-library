package info.maxwellyoung.nova;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native 4-workspace secondary-display Presentation for dual-screen Android handhelds
 * (AYN Thor 1240x1080 bottom AMOLED, AYANEO Pocket DS, Retroid Dual Screen add-on).
 * Stays completely dormant on single-screen handhelds.
 *
 * Clean split of jobs (zero duplication of top-screen hero):
 * 0. SHELF     - Touch cartridge cover grid + system filter pills + A-Z thumb rail.
 * 1. SAVES     - Visual Memory Card slots (RetroArch) + Field Notes quick-tag pad + 3D case scrub.
 * 2. COMPANION - Per-system emulator hotkey legend + bottom-screen guide/RetroAchievements launchers.
 * 3. DOCK      - Live brightness/volume sliders + honest telemetry + 7 skins + quick utilities.
 */
public final class DualScreenPresentation extends Presentation {
    public interface Listener {
        void onDualPlay(Catalogue.Game game);
        void onDualPlayState(Catalogue.Game game, int slot, boolean autoState);
        void onDualSelectGame(Catalogue.Game game);
        void onDualToggleFavourite(Catalogue.Game game);
        void onDualFlipCase();
        void onDualFlipPeek(float fraction);
        void onDualOpenSystem(String systemId);
        void onDualJumpLetter(char letter);
        void onDualOpenRoulette();
        void onDualAppendNote(Catalogue.Game game, String tag);
        void onDualOpenCompanionUrl(String url);
        void onDualOpenDroidDeck();
        void onDualSetBrightness(int pct);
        void onDualSetVolume(int pct);
        int dualVolumePct();
        void onDualCycleSkin();
        void onDualSelectSkin(int index);
        void onDualToggleSwapAB();
        void onDualToggleDeskClock();
        void onDualCheckUpdates();
        void onDualOpenSetupHub();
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
        final String gameKey;
        final Bitmap bmp;
        final String label;
        final boolean isState;
        final boolean isAutoState;
        final int slot;

        FrameThumb(String gameKey, Bitmap bmp, String label, boolean isState, boolean isAutoState, int slot) {
            this.gameKey = gameKey;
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
        private static final String[] QUICK_TAGS = {"Boss ahead", "Need key", "Sidequest"};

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

        // Bounded cover cache for the touch cartridge shelf
        private final Map<String, Bitmap> tileCovers = new LinkedHashMap<String, Bitmap>(24, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                return size() > 24;
            }
        };
        private final List<String> loadingCovers = new ArrayList<>();

        private Themes.Palette theme = Themes.NOIR;
        private Library library;
        private Catalogue.Game focused;
        private boolean curtainActive;
        private int batteryPct = -1;
        private boolean charging;
        private int hwHz, hwTempTenths, hwChargeWatts;

        private int tab = DualScreenMath.TAB_SHELF;
        private String shelfFilter = "all";
        private int shelfPage = 0;
        private String loadedFrameKey = "";
        private List<FrameThumb> thumbs = new ArrayList<>();

        // Hit targets
        private final List<RectF> filterPillHits = new ArrayList<>();
        private final List<String> filterPillIds = new ArrayList<>();
        private final List<RectF> shelfTileHits = new ArrayList<>();
        private final List<Catalogue.Game> shelfTileGames = new ArrayList<>();
        private final RectF shelfNextBtn = new RectF();
        private final RectF alphaStrip = new RectF();

        private final RectF savesScrubArea = new RectF();
        private final List<RectF> thumbHits = new ArrayList<>();
        private final RectF standaloneLaunchBtn = new RectF();
        private final List<RectF> quickTagHits = new ArrayList<>();

        private final List<RectF> companionBtnHits = new ArrayList<>();
        private final List<Runnable> companionBtnActs = new ArrayList<>();

        private final RectF brightSlider = new RectF();
        private final RectF volSlider = new RectF();
        private final List<RectF> skinSwatchHits = new ArrayList<>();
        private final RectF clockBtn = new RectF();
        private final RectF swapBtn = new RectF();
        private final RectF setupBtn = new RectF();
        private final RectF updateBtn = new RectF();

        private boolean scrubPointerActive = false;
        private boolean scrubbingCase = false;
        private float scrubStartX = 0f;
        private float lastScrubFrac = 0f;
        private boolean draggingBright = false;
        private boolean draggingVol = false;
        private char activeJumpLetter = 0;

        CompanionView(Context ctx, Listener listener) {
            super(ctx);
            this.listener = listener;
        }

        void release() {
            loader.shutdownNow();
            tileCovers.clear();
            loadingCovers.clear();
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
                thumbs = new ArrayList<>();
                thumbHits.clear();
                loadThumbsFor(focused);
            }
            invalidate();
        }

        private void ensureTileCover(final Catalogue.Game g) {
            if (g == null) return;
            final String key = g.noteKey();
            if (tileCovers.containsKey(key) || loadingCovers.contains(key)) return;
            loadingCovers.add(key);
            final File boxartDir = listener.dualBoxartDir();
            final File artDir = library != null ? library.artDir() : null;
            loader.execute(() -> {
                Bitmap bmp = null;
                File cf = null;
                String artPath = g.boxArt();
                if (artPath != null && !artPath.isEmpty()) {
                    File cand = artPath.startsWith("/") ? new File(artPath)
                        : (artDir != null ? new File(artDir, artPath) : new File(artPath));
                    if (cand.isFile()) cf = cand;
                }
                if (cf == null) cf = ArtFetcher.existingCachedArt(boxartDir, g);
                if (cf != null && cf.isFile()) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 3;
                    bmp = BitmapFactory.decodeFile(cf.getPath(), o);
                }
                final Bitmap done = bmp;
                ui.post(() -> {
                    loadingCovers.remove(key);
                    if (done != null) {
                        tileCovers.put(key, done);
                        invalidate();
                    }
                });
            });
        }

        private void loadThumbsFor(final Catalogue.Game g) {
            if (g == null || g.isApp()) {
                loadedFrameKey = "";
                thumbs = new ArrayList<>();
                return;
            }
            final String key = g.noteKey();
            if (key.equals(loadedFrameKey)) return;
            loadedFrameKey = key;
            final List<File> stateDirs = listener.dualStateDirs();
            final List<File> shotDirs = listener.dualScreenshotDirs();
            loader.execute(() -> {
                List<String> names = new ArrayList<>();
                if (!g.file().isEmpty()) names.add(LastFrame.basename(g.file()));
                names.add(g.setTitle());
                List<LastFrame.Found> found = LastFrame.findAll(names, stateDirs, shotDirs, 4);
                final List<FrameThumb> decoded = new ArrayList<>();
                for (LastFrame.Found f : found) {
                    if (f.image == null || !f.image.isFile()) continue;
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    Bitmap b = BitmapFactory.decodeFile(f.image.getPath(), o);
                    if (b != null) {
                        decoded.add(new FrameThumb(key, b, f.source, f.isState, f.isAutoState, f.stateSlot));
                    }
                }
                ui.post(() -> {
                    if (key.equals(loadedFrameKey)) {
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
            p.setColor(theme.accent);
            p.setAlpha(theme.light ? 180 : 120);
            c.drawRect(0f, 0f, w, 3f, p);
            p.setAlpha(255);

            float pad = Math.max(22f, w * 0.030f);
            float dockH = Math.max(76f, h * 0.10f);
            float dockTop = h - pad - dockH;
            float contentBottom = dockTop - 16f;

            drawTopStrip(c, pad, w - pad, pad + 24f);

            float bodyTop = pad + 48f;
            if (tab == DualScreenMath.TAB_SHELF) {
                drawShelfTab(c, pad, bodyTop, w - pad, contentBottom);
            } else if (tab == DualScreenMath.TAB_SAVES) {
                drawSavesTab(c, pad, bodyTop, w - pad, contentBottom);
            } else if (tab == DualScreenMath.TAB_COMPANION) {
                drawCompanionTab(c, pad, bodyTop, w - pad, contentBottom);
            } else {
                drawDockTab(c, pad, bodyTop, w - pad, contentBottom);
            }

            drawBottomDock(c, pad, dockTop, w - pad, h - pad);
        }

        private void drawStandby(Canvas c, float w, float h) {
            c.drawColor(0xFF000000);
            long now = System.currentTimeMillis();
            clockDate.setTime(now);
            Prefs pr = listener.dualPrefs();
            String t = (pr != null && pr.clock24h ? fmt24 : fmt12).format(clockDate);
            float dx = DualScreenMath.standbyDriftX(now);
            float dy = DualScreenMath.standbyDriftY(now);
            p.setTypeface(monoBold);
            p.setTextSize(Math.min(96f, w * 0.12f));
            p.setColor(0xFF8C9099);
            c.drawText(t, w * 0.5f - p.measureText(t) / 2f + dx, h * 0.48f + dy, p);
            p.setTypeface(mono);
            p.setTextSize(20f);
            p.setColor(0xFF454952);
            String sub = "KOMA DUAL STANDBY" + (batteryPct >= 0 ? (" · " + batteryPct + "%") : "") + " · TAP TO WAKE";
            c.drawText(sub, w * 0.5f - p.measureText(sub) / 2f + dx, h * 0.58f + dy, p);
        }

        private void drawTopStrip(Canvas c, float left, float right, float y) {
            p.setTypeface(monoBold);
            p.setTextSize(17f);
            p.setColor(theme.accent);
            String brand = "KOMA";
            c.drawText(brand, left, y, p);
            float bx = left + p.measureText(brand) + 12f;
            p.setTypeface(mono);
            p.setColor(theme.quiet);
            String ctx = focused != null ? trim(focused.setTitle(), (right - left) * 0.48f) : theme.name.toUpperCase(Locale.ROOT);
            c.drawText("· " + ctx, bx, y, p);

            clockDate.setTime(System.currentTimeMillis());
            Prefs pr = listener.dualPrefs();
            String clk = (pr != null && pr.clock24h ? fmt24 : fmt12).format(clockDate);
            String rightTxt = (batteryPct >= 0 ? (batteryPct + "% · ") : "") + clk;
            c.drawText(rightTxt, right - p.measureText(rightTxt), y, p);
        }

        /** Workspace 0: SHELF - Touch cartridge cover grid + system filter pills + A-Z thumb rail. */
        private void drawShelfTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(12f, theme.tileRadius);
            filterPillHits.clear();
            filterPillIds.clear();
            shelfTileHits.clear();
            shelfTileGames.clear();
            shelfNextBtn.setEmpty();

            // 1. Filter pill bar: ALL, FAV, then top library systems
            float pillH = 44f;
            List<String> ids = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            ids.add("all"); labels.add("ALL");
            ids.add("fav"); labels.add("FAV");
            if (library != null) {
                for (String s : library.systems()) {
                    if (ids.size() >= 8) break;
                    ids.add(s);
                    labels.add(library.shortName(s).toUpperCase(Locale.ROOT));
                }
            }
            float px = left;
            p.setTypeface(monoBold);
            p.setTextSize(15f);
            for (int i = 0; i < ids.size(); i++) {
                String lbl = labels.get(i);
                float pw = Math.max(66f, p.measureText(lbl) + 26f);
                if (px + pw > right) break;
                RectF pill = new RectF(px, top, px + pw, top + pillH);
                boolean active = ids.get(i).equals(shelfFilter);
                p.setColor(active ? theme.accent : theme.slab);
                c.drawRoundRect(pill, pillH * 0.5f, pillH * 0.5f, p);
                if (!active) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.2f);
                    p.setColor(theme.border);
                    c.drawRoundRect(pill, pillH * 0.5f, pillH * 0.5f, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(active ? inkOn(theme.accent) : theme.ink);
                c.drawText(lbl, pill.centerX() - p.measureText(lbl) / 2f, pill.centerY() + 5.5f, p);
                filterPillHits.add(pill);
                filterPillIds.add(ids.get(i));
                px += pw + 8f;
            }

            // 2. Filtered games list
            List<Catalogue.Game> filtered = filteredShelfGames();
            float alphaH = 54f;
            float gridTop = top + pillH + 14f;
            float gridBottom = bottom - alphaH - 12f;

            int cols = DualScreenMath.shelfGridCols(right - left, gridBottom - gridTop);
            int rows = 2;
            int pageSize = cols * rows;
            int totalPages = Math.max(1, (int) Math.ceil(filtered.size() / (double) pageSize));
            if (shelfPage >= totalPages) shelfPage = 0;
            int start = shelfPage * pageSize;
            int end = Math.min(filtered.size(), start + pageSize);
            boolean hasMore = filtered.size() > pageSize;
            if (hasMore && (end - start) == pageSize) end = start + pageSize - 1;

            float gap = 12f;
            float cellW = (right - left - (cols - 1) * gap) / cols;
            float cellH = (gridBottom - gridTop - (rows - 1) * gap) / rows;
            String focusedKey = focused != null ? focused.noteKey() : "";

            for (int idx = start; idx < end; idx++) {
                int slot = idx - start;
                int col = slot % cols;
                int row = slot / cols;
                float cx = left + col * (cellW + gap);
                float cy = gridTop + row * (cellH + gap);
                RectF box = new RectF(cx, cy, cx + cellW, cy + cellH);
                Catalogue.Game g = filtered.get(idx);
                boolean isCur = g.noteKey().equals(focusedKey);
                fillSlab(c, box, r, isCur);
                ensureTileCover(g);
                Bitmap bmp = tileCovers.get(g.noteKey());
                float artH = Math.max(40f, cellH - 44f);
                RectF artRect = new RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.top + 8f + artH);
                if (bmp != null && !bmp.isRecycled()) {
                    drawCroppedBitmap(c, bmp, artRect);
                } else {
                    p.setColor(theme.ground);
                    c.drawRoundRect(artRect, 6f, 6f, p);
                    p.setTypeface(monoBold);
                    p.setTextSize(16f);
                    p.setColor(theme.quiet);
                    String sys = library != null ? library.shortName(g.systemId()).toUpperCase(Locale.ROOT) : g.systemId();
                    c.drawText(sys, artRect.centerX() - p.measureText(sys) / 2f, artRect.centerY() + 6f, p);
                }
                p.setTypeface(bold);
                p.setTextSize(15f);
                p.setColor(isCur ? theme.accent : theme.ink);
                c.drawText(trim(g.setTitle(), cellW - 16f), box.left + 8f, box.bottom - 12f, p);
                shelfTileHits.add(box);
                shelfTileGames.add(g);
            }

            if (hasMore) {
                int slot = pageSize - 1;
                float cx = left + (slot % cols) * (cellW + gap);
                float cy = gridTop + (slot / cols) * (cellH + gap);
                shelfNextBtn.set(cx, cy, cx + cellW, cy + cellH);
                fillSlab(c, shelfNextBtn, r, false);
                p.setTypeface(monoBold);
                p.setTextSize(16f);
                p.setColor(theme.accent);
                String nextLbl = "PAGE " + (shelfPage + 1) + "/" + totalPages + " ->";
                c.drawText(nextLbl, shelfNextBtn.centerX() - p.measureText(nextLbl) / 2f, shelfNextBtn.centerY() + 6f, p);
            }

            // 3. A-Z thumb jump rail
            alphaStrip.set(left, bottom - alphaH, right, bottom);
            fillSlab(c, alphaStrip, r, false);
            String buckets = DualScreenMath.ALPHA_BUCKETS;
            float step = alphaStrip.width() / buckets.length();
            p.setTypeface(monoBold);
            p.setTextSize(Math.min(18f, step * 0.72f));
            for (int i = 0; i < buckets.length(); i++) {
                char ch = buckets.charAt(i);
                float cx = alphaStrip.left + step * (i + 0.5f);
                boolean hit = ch == activeJumpLetter;
                if (hit) {
                    p.setColor(theme.accent);
                    c.drawCircle(cx, alphaStrip.centerY(), Math.min(20f, step * 0.52f), p);
                    p.setColor(inkOn(theme.accent));
                } else {
                    p.setColor(theme.quiet);
                }
                String s = String.valueOf(ch);
                c.drawText(s, cx - p.measureText(s) / 2f, alphaStrip.centerY() + 6f, p);
            }
        }

        private List<Catalogue.Game> filteredShelfGames() {
            List<Catalogue.Game> out = new ArrayList<>();
            if (library == null) return out;
            if ("all".equals(shelfFilter)) {
                out.addAll(library.allGames());
            } else if ("fav".equals(shelfFilter)) {
                for (Catalogue.Game g : library.allGames()) {
                    if (listener.dualIsFavourite(g)) out.add(g);
                }
            } else {
                out.addAll(library.games(shelfFilter));
            }
            return out;
        }

        /** Workspace 1: SAVES - Visual 2x2 Memory Card (RetroArch) + Field Notes quick-tag pad. */
        private void drawSavesTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            thumbHits.clear();
            quickTagHits.clear();
            standaloneLaunchBtn.setEmpty();

            boolean stateSupported = focused != null && DualScreenMath.supportsStateLaunch(focused.systemId());
            float notesH = 148f;
            float memBottom = bottom - notesH - 14f;
            savesScrubArea.set(left, top, right, memBottom);
            fillSlab(c, savesScrubArea, r, false);

            p.setTypeface(monoBold);
            p.setTextSize(15f);
            p.setColor(theme.quiet);
            String hdr = stateSupported
                ? "MEMORY CARD · TAP SAVE TO RESUME OR DRAG TO FLIP TOP CASE"
                : "STANDALONE EMULATOR · SAVES MANAGED IN-APP (DRAG TO FLIP CASE)";
            c.drawText(trim(hdr, savesScrubArea.width() - 32f), savesScrubArea.left + 18f, savesScrubArea.top + 30f, p);

            float gTop = savesScrubArea.top + 44f;
            float gBot = savesScrubArea.bottom - 14f;
            if (stateSupported) {
                int cols = 2, rows = 2;
                float gap = 12f;
                float cw = (savesScrubArea.width() - 36f - gap) / cols;
                float ch = (gBot - gTop - gap) / rows;
                for (int i = 0; i < 4; i++) {
                    float cx = savesScrubArea.left + 18f + (i % cols) * (cw + gap);
                    float cy = gTop + (i / cols) * (ch + gap);
                    RectF card = new RectF(cx, cy, cx + cw, cy + ch);
                    if (i < thumbs.size()) {
                        FrameThumb ft = thumbs.get(i);
                        p.setColor(theme.ground);
                        c.drawRoundRect(card, 10f, 10f, p);
                        RectF imgR = new RectF(card.left + 6f, card.top + 6f, card.right - 6f, card.bottom - 28f);
                        drawCroppedBitmap(c, ft.bmp, imgR);
                        p.setTypeface(monoBold);
                        p.setTextSize(14f);
                        p.setColor(theme.ink);
                        String lbl = (ft.isState ? "RESUME · " : "") + ft.label;
                        c.drawText(trim(lbl, cw - 16f), card.left + 10f, card.bottom - 9f, p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(1.2f);
                        p.setColor(theme.borderStrong);
                        c.drawRoundRect(card, 10f, 10f, p);
                        p.setStyle(Paint.Style.FILL);
                        thumbHits.add(card);
                    } else {
                        p.setColor(theme.ground);
                        c.drawRoundRect(card, 10f, 10f, p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(1.1f);
                        p.setColor(theme.border);
                        c.drawRoundRect(card, 10f, 10f, p);
                        p.setStyle(Paint.Style.FILL);
                        p.setTypeface(mono);
                        p.setTextSize(14f);
                        p.setColor(theme.quiet);
                        String empty = i == 0 ? "Auto slot empty" : ("Slot 0" + i + " empty");
                        c.drawText(empty, card.centerX() - p.measureText(empty) / 2f, card.centerY() + 5f, p);
                    }
                }
            } else {
                p.setTypeface(sans);
                p.setTextSize(20f);
                p.setColor(theme.ink);
                String msg = "This system runs in a standalone emulator, so Koma launches the game normally and leaves save slots to the emulator's own menu.";
                c.drawText(trim(msg, savesScrubArea.width() - 40f), savesScrubArea.left + 20f, gTop + 34f, p);
                standaloneLaunchBtn.set(savesScrubArea.left + 20f, gBot - 58f, savesScrubArea.left + 280f, gBot - 6f);
                p.setColor(theme.accent);
                c.drawRoundRect(standaloneLaunchBtn, 10f, 10f, p);
                p.setTypeface(bold);
                p.setTextSize(18f);
                p.setColor(inkOn(theme.accent));
                String l = "LAUNCH GAME";
                c.drawText(l, standaloneLaunchBtn.centerX() - p.measureText(l) / 2f, standaloneLaunchBtn.centerY() + 6f, p);
            }

            // Field Notes pad + 1-tap quick tags
            RectF noteBox = new RectF(left, bottom - notesH, right, bottom);
            fillSlab(c, noteBox, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(14f);
            p.setColor(theme.accent);
            c.drawText("FIELD NOTES · QUICK APPEND", noteBox.left + 18f, noteBox.top + 28f, p);

            String note = focused != null ? listener.dualStoppingNote(focused) : "";
            p.setTypeface(sans);
            p.setTextSize(19f);
            p.setColor(note.isEmpty() ? theme.quiet : theme.ink);
            c.drawText(trim(note.isEmpty() ? "No note yet. Tap a quick tag below or press X on top display." : note, noteBox.width() - 36f),
                noteBox.left + 18f, noteBox.top + 64f, p);

            float tagY = noteBox.bottom - 52f;
            float tagGap = 10f;
            float tagW = (noteBox.width() - 36f - tagGap * (QUICK_TAGS.length - 1)) / QUICK_TAGS.length;
            for (int i = 0; i < QUICK_TAGS.length; i++) {
                RectF tb = new RectF(noteBox.left + 18f + i * (tagW + tagGap), tagY,
                    noteBox.left + 18f + i * (tagW + tagGap) + tagW, noteBox.bottom - 12f);
                p.setColor(theme.raised);
                c.drawRoundRect(tb, 8f, 8f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f);
                p.setColor(theme.borderStrong);
                c.drawRoundRect(tb, 8f, 8f, p);
                p.setStyle(Paint.Style.FILL);
                p.setTypeface(monoBold);
                p.setTextSize(14f);
                p.setColor(theme.ink);
                String tLbl = "+ " + QUICK_TAGS[i];
                c.drawText(tLbl, tb.centerX() - p.measureText(tLbl) / 2f, tb.centerY() + 5f, p);
                quickTagHits.add(tb);
            }
        }

        /** Workspace 2: COMPANION - Per-system emulator hotkeys + bottom-display guide/RA launchers. */
        private void drawCompanionTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            companionBtnHits.clear();
            companionBtnActs.clear();

            String sysId = focused != null ? focused.systemId() : "snes";
            String sysLabel = (library != null && focused != null)
                ? library.longName(sysId).toUpperCase(Locale.ROOT)
                : sysId.toUpperCase(Locale.ROOT);
            DualScreenMath.HotkeyRow[] rows = DualScreenMath.systemHotkeys(sysId);

            float launchAreaH = 178f;
            RectF sheet = new RectF(left, top, right, bottom - launchAreaH - 14f);
            fillSlab(c, sheet, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(15f);
            p.setColor(theme.accent);
            c.drawText(sysLabel + " · CONTROLS & HOTKEYS", sheet.left + 20f, sheet.top + 32f, p);

            float rowTop = sheet.top + 48f;
            float rowH = Math.max(44f, (sheet.bottom - rowTop - 16f) / rows.length);
            for (int i = 0; i < rows.length; i++) {
                float ry = rowTop + i * rowH;
                if (i > 0) {
                    p.setColor(theme.border);
                    c.drawLine(sheet.left + 20f, ry, sheet.right - 20f, ry, p);
                }
                p.setTypeface(monoBold);
                p.setTextSize(17f);
                p.setColor(theme.ink);
                c.drawText(rows[i].combo, sheet.left + 20f, ry + rowH * 0.62f, p);

                p.setTypeface(sans);
                p.setTextSize(18f);
                p.setColor(theme.quiet);
                String act = trim(rows[i].action, sheet.width() * 0.56f);
                c.drawText(act, sheet.right - 20f - p.measureText(act), ry + rowH * 0.62f, p);
            }

            // Bottom-display companion launchers (stays open on bottom while game runs on top)
            final String qTitle = focused != null ? Uri.encode(focused.setTitle()) : "retro+gaming";
            String[] titles = {"Game Guide", "RetroAchievements", "Walkthrough", "DroidDeck"};
            String[] subs = {
                "Open guide on bottom screen",
                "Check trophy set on bottom",
                "Search boss & item notes",
                "Launch ARM64 Steam layer"
            };
            Runnable[] acts = {
                () -> listener.onDualOpenCompanionUrl("https://duckduckgo.com/?q=" + qTitle + "+walkthrough+guide"),
                () -> listener.onDualOpenCompanionUrl("https://retroachievements.org/searchresults.php?s=" + qTitle),
                () -> listener.onDualOpenCompanionUrl("https://gamefaqs.gamespot.com/search?game=" + qTitle),
                () -> listener.onDualOpenDroidDeck()
            };

            float lTop = bottom - launchAreaH;
            float gap = 12f;
            float bw = (right - left - gap) / 2f;
            float bh = (launchAreaH - gap) / 2f;
            for (int i = 0; i < 4; i++) {
                float bx = left + (i % 2) * (bw + gap);
                float by = lTop + (i / 2) * (bh + gap);
                RectF btn = new RectF(bx, by, bx + bw, by + bh);
                fillSlab(c, btn, r, false);
                p.setTypeface(bold);
                p.setTextSize(20f);
                p.setColor(theme.ink);
                c.drawText(titles[i], btn.left + 18f, btn.top + 34f, p);
                p.setTypeface(mono);
                p.setTextSize(14f);
                p.setColor(theme.quiet);
                c.drawText(trim(subs[i], bw - 36f), btn.left + 18f, btn.bottom - 16f, p);
                companionBtnHits.add(btn);
                companionBtnActs.add(acts[i]);
            }
        }

        /** Workspace 3: DOCK - Live Brightness & Volume sliders + honest telemetry + 7 skins + utilities. */
        private void drawDockTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            float gap = 12f;

            // 1. Brightness & Volume tactile sliders
            Prefs pr = listener.dualPrefs();
            int bPct = pr != null && pr.brightnessPct > 0 ? pr.brightnessPct : 75;
            int vPct = listener.dualVolumePct();
            float sH = 68f;
            float sW = (right - left - gap) / 2f;
            brightSlider.set(left, top, left + sW, top + sH);
            volSlider.set(left + sW + gap, top, right, top + sH);
            drawSlider(c, brightSlider, "BRIGHTNESS", bPct, r);
            drawSlider(c, volSlider, "VOLUME", vPct, r);

            // 2. Honest telemetry row (never invents 120 Hz if hwHz <= 0)
            float statTop = top + sH + 12f;
            float statH = 88f;
            float cardW = (right - left - gap * 2f) / 3f;
            String[] labels = {"REFRESH", "THERMAL", "POWER"};
            String[] vals = {
                (hwHz > 0 ? hwHz + " Hz" : "--"),
                (hwTempTenths > 0 ? String.format(Locale.US, "%.1f°C", hwTempTenths / 10f) : "--"),
                (batteryPct >= 0 ? (batteryPct + "%" + (charging && hwChargeWatts > 0 ? (" · " + hwChargeWatts + "W") : "")) : "--")
            };
            for (int i = 0; i < 3; i++) {
                RectF box = new RectF(left + i * (cardW + gap), statTop, left + i * (cardW + gap) + cardW, statTop + statH);
                fillSlab(c, box, r, false);
                p.setTypeface(monoBold);
                p.setTextSize(14f);
                p.setColor(theme.quiet);
                c.drawText(labels[i], box.left + 16f, box.top + 28f, p);
                p.setTypeface(monoBold);
                p.setTextSize(26f);
                p.setColor(i == 0 ? theme.accent : theme.ink);
                c.drawText(vals[i], box.left + 16f, box.top + 68f, p);
            }

            // 3. 7-skin tactile faceplate switcher
            float skinTop = statTop + statH + 12f;
            float skinH = 104f;
            RectF skinRow = new RectF(left, skinTop, right, skinTop + skinH);
            fillSlab(c, skinRow, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(14f);
            p.setColor(theme.quiet);
            c.drawText("FACEPLATE SKIN · " + theme.name.toUpperCase(Locale.ROOT), skinRow.left + 18f, skinRow.top + 28f, p);
            skinSwatchHits.clear();
            int nSkins = Themes.ALL.length;
            float swW = skinRow.width() - 36f;
            float step = swW / nSkins;
            float cy = skinRow.top + 68f;
            float rad = Math.min(22f, step * 0.32f);
            for (int i = 0; i < nSkins; i++) {
                Themes.Palette tp = Themes.ALL[i];
                float cx = skinRow.left + 18f + step * (i + 0.5f);
                skinSwatchHits.add(new RectF(cx - step * 0.46f, skinRow.top + 32f, cx + step * 0.46f, skinRow.bottom - 4f));
                boolean active = tp.id.equals(theme.id);
                if (active) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(3f);
                    p.setColor(theme.accent);
                    c.drawCircle(cx, cy, rad + 5f, p);
                    p.setStyle(Paint.Style.FILL);
                }
                p.setColor(tp.ground);
                c.drawCircle(cx, cy, rad, p);
                p.setColor(tp.accent);
                c.drawArc(new RectF(cx - rad, cy - rad, cx + rad, cy + rad), -45f, 180f, true, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.borderStrong);
                c.drawCircle(cx, cy, rad, p);
                p.setStyle(Paint.Style.FILL);
            }

            // 4. Compact 2x2 utilities
            float utilTop = skinTop + skinH + 12f;
            float btnW = (right - left - gap) / 2f;
            float btnH = Math.max(66f, (bottom - utilTop - gap) / 2f);
            clockBtn.set(left, utilTop, left + btnW, utilTop + btnH);
            swapBtn.set(left + btnW + gap, utilTop, right, utilTop + btnH);
            setupBtn.set(left, utilTop + btnH + gap, left + btnW, bottom);
            updateBtn.set(left + btnW + gap, utilTop + btnH + gap, right, bottom);

            drawUtilBtn(c, clockBtn, r, "OLED Desk Clock", "Pure #000 stand mode");
            drawUtilBtn(c, swapBtn, r, "Confirm Buttons", pr != null ? pr.buttonLayoutLabel() : "Xbox (A/B)");
            drawUtilBtn(c, setupBtn, r, "Emulator Setup", "DroidDeck & Obtainium");
            drawUtilBtn(c, updateBtn, r, "Check Updates", "GitHub + SHA-256");
        }

        private void drawSlider(Canvas c, RectF box, String label, int pct, float r) {
            fillSlab(c, box, r, false);
            float fillW = Math.max(0f, Math.min(box.width(), box.width() * (pct / 100f)));
            if (fillW > 2f) {
                p.setColor(theme.accent);
                p.setAlpha(theme.light ? 52 : 64);
                c.drawRoundRect(new RectF(box.left, box.top, box.left + fillW, box.bottom), r, r, p);
                p.setAlpha(255);
            }
            p.setTypeface(monoBold);
            p.setTextSize(14f);
            p.setColor(theme.quiet);
            c.drawText(label, box.left + 16f, box.top + 28f, p);
            p.setTypeface(monoBold);
            p.setTextSize(22f);
            p.setColor(theme.ink);
            String val = pct + "%";
            c.drawText(val, box.right - 16f - p.measureText(val), box.top + 44f, p);
        }

        private void drawUtilBtn(Canvas c, RectF box, float r, String title, String sub) {
            fillSlab(c, box, r, false);
            p.setTypeface(bold);
            p.setTextSize(19f);
            p.setColor(theme.ink);
            c.drawText(trim(title, box.width() - 28f), box.left + 16f, box.top + 30f, p);
            p.setTypeface(mono);
            p.setTextSize(14f);
            p.setColor(theme.quiet);
            c.drawText(trim(sub, box.width() - 28f), box.left + 16f, box.bottom - 14f, p);
        }

        private void drawBottomDock(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            RectF dock = new RectF(left, top, right, bottom);
            fillSlab(c, dock, r, false);
            float segW = dock.width() / DualScreenMath.TAB_COUNT;
            for (int i = 0; i < DualScreenMath.TAB_COUNT; i++) {
                RectF seg = new RectF(dock.left + i * segW + 6f, dock.top + 6f, dock.left + (i + 1) * segW - 6f, dock.bottom - 6f);
                boolean active = i == tab;
                if (active) {
                    p.setColor(theme.accent);
                    c.drawRoundRect(seg, Math.max(6f, r - 4f), Math.max(6f, r - 4f), p);
                }
                p.setTypeface(monoBold);
                p.setTextSize(16.5f);
                p.setColor(active ? inkOn(theme.accent) : theme.quiet);
                String lbl = DualScreenMath.TAB_LABELS[i];
                c.drawText(lbl, seg.centerX() - p.measureText(lbl) / 2f, seg.centerY() + 6f, p);
            }
        }

        private void fillSlab(Canvas c, RectF rect, float r, boolean accentBorder) {
            p.setColor(theme.slab);
            c.drawRoundRect(rect, r, r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(accentBorder ? 2.5f : 1.2f);
            p.setColor(accentBorder ? theme.accent : theme.border);
            c.drawRoundRect(rect, r, r, p);
            p.setStyle(Paint.Style.FILL);
        }

        private void drawCroppedBitmap(Canvas c, Bitmap bmp, RectF dst) {
            if (bmp == null || bmp.isRecycled()) return;
            float bw = bmp.getWidth(), bh = bmp.getHeight();
            if (bw <= 0 || bh <= 0) return;
            float scale = Math.max(dst.width() / bw, dst.height() / bh);
            float sw = dst.width() / scale, sh = dst.height() / scale;
            int sx = Math.max(0, (int) ((bw - sw) / 2f));
            int sy = Math.max(0, (int) ((bh - sh) / 2f));
            android.graphics.Rect src = new android.graphics.Rect(sx, sy, Math.min((int) bw, sx + (int) sw), Math.min((int) bh, sy + (int) sh));
            c.drawBitmap(bmp, src, dst, null);
        }

        private String trim(String s, float maxW) {
            if (s == null) return "";
            if (p.measureText(s) <= maxW) return s;
            String t = s;
            while (t.length() > 1 && p.measureText(t + "...") > maxW) t = t.substring(0, t.length() - 1);
            return t + "...";
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            float x = ev.getX(), y = ev.getY();
            int action = ev.getActionMasked();

            if (curtainActive) {
                if (action == MotionEvent.ACTION_UP) listener.onDualToggleDeskClock();
                return true;
            }

            // Dock sliders (brightness & volume) live drag
            if (tab == DualScreenMath.TAB_DOCK) {
                if (action == MotionEvent.ACTION_DOWN) {
                    if (brightSlider.contains(x, y)) {
                        draggingBright = true;
                        listener.onDualSetBrightness(Math.round(DualScreenMath.sliderFraction(x, brightSlider.left, brightSlider.right) * 100f));
                        return true;
                    }
                    if (volSlider.contains(x, y)) {
                        draggingVol = true;
                        listener.onDualSetVolume(Math.round(DualScreenMath.sliderFraction(x, volSlider.left, volSlider.right) * 100f));
                        return true;
                    }
                } else if (action == MotionEvent.ACTION_MOVE && (draggingBright || draggingVol)) {
                    if (draggingBright) {
                        listener.onDualSetBrightness(Math.round(DualScreenMath.sliderFraction(x, brightSlider.left, brightSlider.right) * 100f));
                    } else {
                        listener.onDualSetVolume(Math.round(DualScreenMath.sliderFraction(x, volSlider.left, volSlider.right) * 100f));
                    }
                    return true;
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (draggingBright || draggingVol) {
                        draggingBright = false;
                        draggingVol = false;
                        return true;
                    }
                }
            }

            // Shelf A-Z live scrub
            if (tab == DualScreenMath.TAB_SHELF && alphaStrip.contains(x, y)
                    && (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE)) {
                char ch = DualScreenMath.hitAlphaJump(x, alphaStrip.left, alphaStrip.right);
                if (ch != 0 && ch != activeJumpLetter) {
                    activeJumpLetter = ch;
                    listener.onDualJumpLetter(ch);
                    invalidate();
                }
                return true;
            }

            // Saves horizontal 3D case scrub
            if (tab == DualScreenMath.TAB_SAVES) {
                if (action == MotionEvent.ACTION_DOWN && savesScrubArea.contains(x, y)) {
                    scrubPointerActive = true;
                    scrubStartX = x;
                    scrubbingCase = false;
                    lastScrubFrac = 0f;
                    return true;
                } else if (action == MotionEvent.ACTION_MOVE && scrubPointerActive) {
                    float dx = x - scrubStartX;
                    if (Math.abs(dx) > 22f) {
                        scrubbingCase = true;
                        lastScrubFrac = DualScreenMath.scrubPeekFraction(dx, savesScrubArea.width());
                        listener.onDualFlipPeek(lastScrubFrac);
                    }
                    return true;
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    boolean wasActive = scrubPointerActive;
                    scrubPointerActive = false;
                    if (wasActive && scrubbingCase) {
                        scrubbingCase = false;
                        if (action == MotionEvent.ACTION_UP && lastScrubFrac > 0.35f) listener.onDualFlipCase();
                        else listener.onDualFlipPeek(0f);
                        return true;
                    }
                }
            }

            if (action == MotionEvent.ACTION_UP) {
                activeJumpLetter = 0;
                int hitTab = DualScreenMath.hitTab(x, y, getWidth(), getHeight());
                if (hitTab >= 0) {
                    tab = hitTab;
                    invalidate();
                    return true;
                }
                if (tab == DualScreenMath.TAB_SHELF) {
                    for (int i = 0; i < filterPillHits.size(); i++) {
                        if (filterPillHits.get(i).contains(x, y)) {
                            shelfFilter = filterPillIds.get(i);
                            shelfPage = 0;
                            invalidate();
                            return true;
                        }
                    }
                    for (int i = 0; i < shelfTileHits.size(); i++) {
                        if (shelfTileHits.get(i).contains(x, y)) {
                            listener.onDualSelectGame(shelfTileGames.get(i));
                            return true;
                        }
                    }
                    if (!shelfNextBtn.isEmpty() && shelfNextBtn.contains(x, y)) {
                        shelfPage++;
                        invalidate();
                        return true;
                    }
                } else if (tab == DualScreenMath.TAB_SAVES) {
                    if (focused != null) {
                        for (int i = 0; i < thumbHits.size() && i < thumbs.size(); i++) {
                            if (thumbHits.get(i).contains(x, y)) {
                                FrameThumb ft = thumbs.get(i);
                                if (!ft.gameKey.equals(focused.noteKey())) return true;
                                if (ft.isState && DualScreenMath.supportsStateLaunch(focused.systemId())) {
                                    listener.onDualPlayState(focused, ft.slot, ft.isAutoState);
                                } else {
                                    listener.onDualPlay(focused);
                                }
                                return true;
                            }
                        }
                        if (!standaloneLaunchBtn.isEmpty() && standaloneLaunchBtn.contains(x, y)) {
                            listener.onDualPlay(focused);
                            return true;
                        }
                        for (int i = 0; i < quickTagHits.size() && i < QUICK_TAGS.length; i++) {
                            if (quickTagHits.get(i).contains(x, y)) {
                                listener.onDualAppendNote(focused, QUICK_TAGS[i]);
                                return true;
                            }
                        }
                    }
                } else if (tab == DualScreenMath.TAB_COMPANION) {
                    for (int i = 0; i < companionBtnHits.size() && i < companionBtnActs.size(); i++) {
                        if (companionBtnHits.get(i).contains(x, y)) {
                            companionBtnActs.get(i).run();
                            return true;
                        }
                    }
                } else if (tab == DualScreenMath.TAB_DOCK) {
                    for (int i = 0; i < skinSwatchHits.size(); i++) {
                        if (skinSwatchHits.get(i).contains(x, y)) {
                            listener.onDualSelectSkin(i);
                            return true;
                        }
                    }
                    if (clockBtn.contains(x, y)) { listener.onDualToggleDeskClock(); return true; }
                    if (swapBtn.contains(x, y)) { listener.onDualToggleSwapAB(); return true; }
                    if (setupBtn.contains(x, y)) { listener.onDualOpenSetupHub(); return true; }
                    if (updateBtn.contains(x, y)) { listener.onDualCheckUpdates(); return true; }
                }
            }
            return true;
        }
    }
}
