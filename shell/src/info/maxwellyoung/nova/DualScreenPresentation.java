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
 * Native 4-surface secondary-display Presentation for dual-screen Android handhelds
 * (AYN Thor 1240x1080 bottom AMOLED, AYANEO Pocket DS, Retroid Dual Screen add-on).
 * Stays completely dormant on single-screen handhelds.
 *
 * Surfaces:
 * 0. DECK   - Live 3D case scrub/flip controller for the top display + Time Machine Polaroids + PLAY/FAV.
 * 1. JUMP   - Grouped console drawer + 120 Hz A-Z instant library scrubber strip.
 * 2. WHEEL  - Touch-spinnable physical vernier Roulette wheel synced to the top display.
 * 3. SYSTEM - Telemetry + 7-skin tactile faceplate switcher + button layout + Updates + 2026 Setup Hub.
 */
public final class DualScreenPresentation extends Presentation {
    public interface Listener {
        void onDualPlay(Catalogue.Game game);
        void onDualPlayState(Catalogue.Game game, int slot, boolean autoState);
        void onDualToggleFavourite(Catalogue.Game game);
        void onDualFlipCase();
        void onDualFlipPeek(float fraction);
        void onDualOpenSystem(String systemId);
        void onDualJumpLetter(char letter);
        void onDualOpenRoulette();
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

        private Themes.Palette theme = Themes.NOIR;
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
        private final RectF flipBtn = new RectF();
        private final RectF scrubArea = new RectF();
        private final RectF sysGridBounds = new RectF();
        private final RectF alphaStrip = new RectF();
        private final RectF wheelSpinBtn = new RectF();
        private final RectF skinBtn = new RectF();
        private final RectF swapBtn = new RectF();
        private final RectF clockBtn = new RectF();
        private final RectF updateBtn = new RectF();
        private final RectF setupBtn = new RectF();
        private final List<RectF> thumbHits = new ArrayList<>();
        private final List<RectF> skinSwatchHits = new ArrayList<>();
        private final List<String> sysIds = new ArrayList<>();

        private boolean scrubPointerActive = false;
        private boolean scrubbingCase = false;
        private float scrubStartX = 0f;
        private float lastScrubFrac = 0f;
        private char activeJumpLetter = 0;
        private int sysPage = 0;
        private int wheelPhase = 0;
        private float wheelDragLastX = 0f;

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
                // Synchronously clear previous game's artwork & hit targets so stale save slots can never be tapped
                coverBmp = null;
                thumbs = new ArrayList<>();
                thumbHits.clear();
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
                        decoded.add(new FrameThumb(key, b, f.source, f.isState, f.isAutoState, f.stateSlot));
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
            p.setColor(theme.accent);
            p.setAlpha(theme.light ? 180 : 120);
            c.drawRect(0f, 0f, w, 3f, p);
            p.setAlpha(255);
            float pad = Math.max(24f, w * 0.032f);
            float dockH = Math.max(76f, h * 0.10f);
            float dockTop = h - pad - dockH;
            float contentBottom = dockTop - 18f;

            drawTopStrip(c, pad, w - pad, pad + 26f);

            float bodyTop = pad + 52f;
            if (tab == DualScreenMath.TAB_DECK) {
                drawDeckTab(c, pad, bodyTop, w - pad, contentBottom);
            } else if (tab == DualScreenMath.TAB_JUMP) {
                drawJumpTab(c, pad, bodyTop, w - pad, contentBottom);
            } else if (tab == DualScreenMath.TAB_WHEEL) {
                drawWheelTab(c, pad, bodyTop, w - pad, contentBottom);
            } else {
                drawSystemTab(c, pad, bodyTop, w - pad, contentBottom);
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
            String sub = "KOMA DUAL STANDBY" + (batteryPct >= 0 ? (" · " + batteryPct + "%") : "");
            p.setTextSize(20f);
            p.setTypeface(mono);
            p.setColor(0xFF454C56);
            c.drawText(sub, w / 2f - p.measureText(sub) / 2f + dx, h / 2f + 44f + dy, p);
        }

        private void drawTopStrip(Canvas c, float left, float right, float baseline) {
            p.setTypeface(monoBold);
            p.setTextSize(19f);
            p.setColor(theme.accent);
            c.drawText("KOMA DUAL", left, baseline, p);
            float nw = p.measureText("KOMA DUAL");
            p.setTypeface(mono);
            p.setColor(theme.quiet);
            c.drawText(" · " + theme.name.toUpperCase(Locale.ROOT), left + nw, baseline, p);

            clockDate.setTime(System.currentTimeMillis());
            Prefs pr = listener.dualPrefs();
            String clk = (pr != null && pr.clock24h ? fmt24 : fmt12).format(clockDate);
            String rightStr = (batteryPct >= 0 ? ((charging ? "CHG " : "") + batteryPct + "% · ") : "") + clk;
            p.setColor(theme.ink);
            c.drawText(rightStr, right - p.measureText(rightStr), baseline, p);

            p.setColor(theme.border);
            c.drawRect(left, baseline + 14f, right, baseline + 15.5f, p);
        }

        private void drawDeckTab(Canvas c, float left, float top, float right, float bottom) {
            playBtn.setEmpty();
            favBtn.setEmpty();
            flipBtn.setEmpty();
            thumbHits.clear();
            float r = Math.min(16f, theme.tileRadius);

            if (focused == null) {
                p.setTypeface(bold);
                p.setTextSize(28f);
                p.setColor(theme.quiet);
                String msg = "Pick a game on the top screen";
                c.drawText(msg, (left + right) / 2f - p.measureText(msg) / 2f, (top + bottom) / 2f, p);
                return;
            }

            // Top console card: Cover + Title + PLAY / FAV
            float headH = 156f;
            RectF card = new RectF(left, top, right, top + headH);
            fillSlab(c, card, r, false);

            float btnW = Math.min(196f, (right - left) * 0.24f);
            playBtn.set(right - 18f - btnW, top + 18f, right - 18f, top + 86f);
            p.setColor(theme.accent);
            c.drawRoundRect(playBtn, Math.min(12f, r), Math.min(12f, r), p);
            p.setTypeface(bold);
            p.setTextSize(25f);
            p.setColor(inkOn(theme.accent));
            String playTxt = "PLAY";
            c.drawText(playTxt, playBtn.centerX() - p.measureText(playTxt) / 2f, playBtn.centerY() + 9f, p);

            boolean isFav = listener.dualIsFavourite(focused);
            favBtn.set(right - 18f - btnW, top + 96f, right - 18f, top + headH - 16f);
            fillSlab(c, favBtn, Math.min(10f, r), isFav);
            p.setTypeface(bold);
            p.setTextSize(18f);
            p.setColor(isFav ? theme.star : theme.ink);
            String favTxt = isFav ? "★ FAVOURITE" : "☆ FAVOURITE";
            c.drawText(favTxt, favBtn.centerX() - p.measureText(favTxt) / 2f, favBtn.centerY() + 6f, p);

            float textLeft = left + 20f;
            if (coverBmp != null && !coverBmp.isRecycled()) {
                float ch = headH - 30f;
                float aspect = Math.max(0.62f, Math.min(1.45f, coverBmp.getWidth() / (float) Math.max(1, coverBmp.getHeight())));
                float cw = Math.min(142f, ch * aspect);
                RectF covRect = new RectF(left + 16f, top + 15f, left + 16f + cw, top + 15f + ch);
                c.drawBitmap(coverBmp, null, covRect, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.borderStrong);
                c.drawRoundRect(covRect, 6f, 6f, p);
                p.setStyle(Paint.Style.FILL);
                textLeft = covRect.right + 18f;
            }
            float textMax = playBtn.left - textLeft - 18f;
            p.setTypeface(monoBold);
            p.setTextSize(16f);
            p.setColor(theme.accent);
            c.drawText(trim(focused.systemName().toUpperCase(Locale.ROOT), textMax), textLeft, top + 36f, p);
            p.setTypeface(bold);
            p.setTextSize(32f);
            p.setColor(theme.ink);
            c.drawText(trim(focused.setTitle(), textMax), textLeft, top + 78f, p);
            Launcher.Readiness rd = listener.dualReadiness(focused);
            p.setTypeface(sans);
            p.setTextSize(19f);
            p.setColor(rd != null && rd.ready ? theme.ok : theme.warn);
            String rdStr = rd != null ? ((rd.ready ? "● Ready · " : "● ") + rd.reason) : "Checking route...";
            c.drawText(trim(rdStr, textMax), textLeft, top + 114f, p);

            // Interactive 3D Case Scrub & Time Machine Polaroid Stage
            float midTop = card.bottom + 16f;
            RectF mid = new RectF(left, midTop, right, bottom);
            scrubArea.set(mid);
            fillSlab(c, mid, r, scrubbingCase);

            p.setTypeface(monoBold);
            p.setTextSize(16f);
            p.setColor(theme.quiet);
            String secLabel = thumbs.isEmpty()
                ? "DRAG TO ROTATE TOP 3D CASE · NOTES"
                : "TIME MACHINE · TAP POLAROID OR DRAG TO FLIP TOP CASE";
            c.drawText(secLabel, mid.left + 20f, mid.top + 34f, p);

            flipBtn.set(mid.right - 178f, mid.top + 12f, mid.right - 16f, mid.top + 52f);
            fillSlab(c, flipBtn, 8f, true);
            p.setTypeface(monoBold);
            p.setTextSize(16f);
            p.setColor(theme.accent);
            String fLbl = "FLIP 3D CASE";
            c.drawText(fLbl, flipBtn.centerX() - p.measureText(fLbl) / 2f, flipBtn.centerY() + 6f, p);

            if (!thumbs.isEmpty()) {
                int n = Math.min(3, thumbs.size());
                float gap = 16f;
                float innerW = mid.width() - 40f - (n - 1) * gap;
                float tw = innerW / n;
                float thTop = mid.top + 62f;
                float thBot = mid.bottom - 18f;
                for (int i = 0; i < n; i++) {
                    FrameThumb ft = thumbs.get(i);
                    float tx = mid.left + 20f + i * (tw + gap);
                    RectF tile = new RectF(tx, thTop, tx + tw, thBot);
                    thumbHits.add(tile);
                    p.setColor(0xFFF4F0E8);
                    c.drawRoundRect(tile, 8f, 8f, p);
                    RectF imgRect = new RectF(tile.left + 10f, tile.top + 10f, tile.right - 10f, tile.bottom - 48f);
                    p.setColor(0xFF101216);
                    c.drawRect(imgRect, p);
                    if (ft.bmp != null && !ft.bmp.isRecycled()) {
                        c.drawBitmap(ft.bmp, null, imgRect, p);
                    }
                    p.setTypeface(monoBold);
                    p.setTextSize(15f);
                    p.setColor(ft.isState ? 0xFF181715 : 0xFF525660);
                    String cap = ft.isState ? ("▶ " + ft.label) : ft.label;
                    c.drawText(trim(cap, tile.width() - 20f), tile.left + 12f, tile.bottom - 16f, p);
                }
            } else {
                float y = mid.top + 86f;
                String note = listener.dualStoppingNote(focused);
                if (note != null && !note.isEmpty()) {
                    p.setTypeface(bold);
                    p.setTextSize(21f);
                    p.setColor(theme.accent);
                    c.drawText("Stopping note:", mid.left + 20f, y, p);
                    y += 30f;
                    p.setTypeface(sans);
                    p.setTextSize(21f);
                    p.setColor(theme.ink);
                    y = drawWrappedSimple(c, note, mid.left + 20f, y, mid.width() - 40f, 28f, 3);
                    y += 14f;
                }
                String desc = "Swipe left or right anywhere here to rotate the 3D game case on the top display, or save a RetroArch state to fill this filmstrip.";
                p.setTypeface(sans);
                p.setTextSize(20f);
                p.setColor(theme.quiet);
                drawWrappedSimple(c, desc, mid.left + 20f, y, mid.width() - 40f, 28f, 5);
            }
        }

        private void drawJumpTab(Canvas c, float left, float top, float right, float bottom) {
            sysIds.clear();
            float r = Math.min(14f, theme.tileRadius);
            if (library != null) sysIds.addAll(library.systems());

            // Bottom A-Z 120 Hz Instant Jump Scrubber Strip
            float alphaH = 74f;
            alphaStrip.set(left, bottom - alphaH, right, bottom);
            fillSlab(c, alphaStrip, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(15f);
            float stepW = (alphaStrip.width() - 24f) / DualScreenMath.ALPHA_BUCKETS.length();
            for (int i = 0; i < DualScreenMath.ALPHA_BUCKETS.length(); i++) {
                char ch = DualScreenMath.ALPHA_BUCKETS.charAt(i);
                float cx = alphaStrip.left + 12f + stepW * (i + 0.5f);
                boolean hi = ch == activeJumpLetter;
                p.setColor(hi ? theme.accent : theme.quiet);
                String s = String.valueOf(ch);
                c.drawText(s, cx - p.measureText(s) / 2f, alphaStrip.centerY() + 6f, p);
            }

            // Grouped Console Drawer above the A-Z strip
            sysGridBounds.set(left, top, right, alphaStrip.top - 16f);
            if (sysIds.isEmpty()) return;

            int cols = DualScreenMath.systemGridCols(sysGridBounds.width(), sysGridBounds.height());
            float gap = 14f;
            int pageCap = cols * 4;
            boolean paged = sysIds.size() > pageCap;
            int itemsPerPage = paged ? (pageCap - 1) : pageCap;
            int totalPages = Math.max(1, (int) Math.ceil(sysIds.size() / (double) itemsPerPage));
            if (sysPage >= totalPages) sysPage = 0;
            int startIdx = sysPage * itemsPerPage;
            int endIdx = Math.min(sysIds.size(), startIdx + itemsPerPage);
            int visibleCount = (endIdx - startIdx) + (paged ? 1 : 0);
            int maxRows = Math.min((int) Math.ceil(visibleCount / (double) cols), 4);
            float cellW = (sysGridBounds.width() - (cols - 1) * gap) / cols;
            float cellH = Math.min(110f, (sysGridBounds.height() - (maxRows - 1) * gap) / maxRows);

            for (int slot = 0; slot < visibleCount; slot++) {
                int row = slot / cols, col = slot % cols;
                float cx = sysGridBounds.left + col * (cellW + gap);
                float cy = sysGridBounds.top + row * (cellH + gap);
                RectF cell = new RectF(cx, cy, cx + cellW, cy + cellH);
                if (paged && slot == visibleCount - 1) {
                    fillSlab(c, cell, r, true);
                    p.setTypeface(bold);
                    p.setTextSize(21f);
                    p.setColor(theme.accent);
                    c.drawText("MORE SYSTEMS", cell.left + 16f, cell.centerY() - 2f, p);
                    p.setTypeface(mono);
                    p.setTextSize(16f);
                    p.setColor(theme.quiet);
                    c.drawText("Page " + (sysPage + 1) + " / " + totalPages, cell.left + 16f, cell.centerY() + 24f, p);
                    continue;
                }
                String id = sysIds.get(startIdx + slot);
                boolean active = focused != null && id.equalsIgnoreCase(focused.systemId());
                fillSlab(c, cell, r, active);
                p.setTypeface(bold);
                p.setTextSize(22f);
                p.setColor(active ? theme.accent : theme.ink);
                String name = library != null ? library.shortName(id) : id.toUpperCase(Locale.ROOT);
                c.drawText(trim(name, cellW - 28f), cell.left + 16f, cell.centerY() - 2f, p);
                p.setTypeface(mono);
                p.setTextSize(16f);
                p.setColor(theme.quiet);
                int cnt = library != null ? library.browse(id).size() : 0;
                c.drawText(cnt + (cnt == 1 ? " game" : " games"), cell.left + 16f, cell.centerY() + 24f, p);
            }
        }

        private void drawWheelTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(16f, theme.tileRadius);
            RectF drum = new RectF(left, top, right, bottom - 110f);
            fillSlab(c, drum, r, false);

            // Physical vernier roulette drum ticks
            p.setTypeface(monoBold);
            p.setTextSize(17f);
            p.setColor(theme.quiet);
            String title = "MECHANICAL ROULETTE · FLICK OR TAP TO SPIN";
            c.drawText(title, drum.centerX() - p.measureText(title) / 2f, drum.top + 42f, p);

            float midY = drum.centerY() + 10f;
            p.setColor(theme.borderStrong);
            for (int i = -10; i <= 10; i++) {
                float tx = drum.centerX() + i * 34f;
                if (tx < drum.left + 32f || tx > drum.right - 32f) continue;
                boolean major = ((i + wheelPhase + 100) % 5) == 0;
                float hTick = i == 0 ? 64f : (major ? 48f : 26f);
                p.setColor(i == 0 ? theme.accent : theme.borderStrong);
                c.drawRect(tx - 1.5f, midY - hTick, tx + 1.5f, midY + hTick, p);
            }
            if (focused != null) {
                p.setTypeface(bold);
                p.setTextSize(30f);
                p.setColor(theme.ink);
                String cur = trim(focused.setTitle(), drum.width() - 60f);
                c.drawText(cur, drum.centerX() - p.measureText(cur) / 2f, drum.bottom - 34f, p);
            }

            wheelSpinBtn.set(left, drum.bottom + 18f, right, bottom);
            p.setColor(theme.accent);
            c.drawRoundRect(wheelSpinBtn, r, r, p);
            p.setTypeface(bold);
            p.setTextSize(26f);
            p.setColor(inkOn(theme.accent));
            String sLbl = "SPIN ROULETTE ON TOP DISPLAY";
            c.drawText(sLbl, wheelSpinBtn.centerX() - p.measureText(sLbl) / 2f, wheelSpinBtn.centerY() + 9f, p);
        }

        private void drawSystemTab(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            float gap = 14f;
            float cardW = (right - left - gap * 2f) / 3f;
            float statH = 112f;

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
                p.setTextSize(15f);
                p.setColor(theme.quiet);
                c.drawText(labels[i], box.left + 18f, box.top + 32f, p);
                p.setTypeface(monoBold);
                p.setTextSize(30f);
                p.setColor(i == 0 ? theme.accent : theme.ink);
                c.drawText(vals[i], box.left + 18f, box.top + 84f, p);
            }

            // 7-skin tactile faceplate switcher
            float skinTop = top + statH + 16f;
            float skinRowH = 122f;
            skinBtn.set(left, skinTop, right, skinTop + skinRowH);
            fillSlab(c, skinBtn, r, false);
            p.setTypeface(monoBold);
            p.setTextSize(15f);
            p.setColor(theme.quiet);
            c.drawText("FACEPLATE SKIN · " + theme.name.toUpperCase(Locale.ROOT), skinBtn.left + 20f, skinBtn.top + 30f, p);
            skinSwatchHits.clear();
            int nSkins = Themes.ALL.length;
            float swAreaW = skinBtn.width() - 40f;
            float step = swAreaW / nSkins;
            float cy = skinBtn.top + 78f;
            float rad = Math.min(24f, step * 0.33f);
            for (int i = 0; i < nSkins; i++) {
                Themes.Palette tp = Themes.ALL[i];
                float cx = skinBtn.left + 20f + step * (i + 0.5f);
                skinSwatchHits.add(new RectF(cx - step * 0.46f, skinBtn.top + 36f, cx + step * 0.46f, skinBtn.bottom - 6f));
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
                p.setColor(tp.accent);
                c.drawArc(new RectF(cx - rad, cy - rad, cx + rad, cy + rad), -45f, 180f, true, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.borderStrong);
                c.drawCircle(cx, cy, rad, p);
                p.setStyle(Paint.Style.FILL);
            }

            // 2x2 Tactile Utility Deck (Buttons, Stand Clock, Self-Update, 2026 Setup Hub)
            float gridTop = skinBtn.bottom + 16f;
            float halfW = (right - left - gap) / 2f;
            float rowH = Math.min(92f, (bottom - gridTop - gap) / 2f);
            Prefs pr = listener.dualPrefs();

            swapBtn.set(left, gridTop, left + halfW, gridTop + rowH);
            drawCompactAction(c, swapBtn, r, "Confirm Buttons", pr != null ? pr.buttonLayoutLabel() : "Xbox (A/B)");

            clockBtn.set(left + halfW + gap, gridTop, right, gridTop + rowH);
            drawCompactAction(c, clockBtn, r, "OLED Desk Clock", "Pure #000 stand mode");

            updateBtn.set(left, gridTop + rowH + gap, left + halfW, gridTop + rowH * 2f + gap);
            drawCompactAction(c, updateBtn, r, "Check for Updates", "GitHub Releases + SHA-256");

            setupBtn.set(left + halfW + gap, gridTop + rowH + gap, right, gridTop + rowH * 2f + gap);
            drawCompactAction(c, setupBtn, r, "Emulator Setup", "DroidDeck, Eden, Azahar...");
        }

        private void drawCompactAction(Canvas c, RectF box, float r, String title, String sub) {
            fillSlab(c, box, r, false);
            p.setTypeface(bold);
            p.setTextSize(21f);
            p.setColor(theme.ink);
            c.drawText(trim(title, box.width() - 32f), box.left + 18f, box.centerY() - 2f, p);
            p.setTypeface(sans);
            p.setTextSize(16f);
            p.setColor(theme.quiet);
            c.drawText(trim(sub, box.width() - 32f), box.left + 18f, box.centerY() + 24f, p);
        }

        private void drawBottomDock(Canvas c, float left, float top, float right, float bottom) {
            float r = Math.min(14f, theme.tileRadius);
            float gap = 12f;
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
                p.setTextSize(19f);
                p.setColor(on ? inkOn(theme.accent) : theme.quiet);
                String lbl = DualScreenMath.TAB_LABELS[i];
                c.drawText(lbl, t.centerX() - p.measureText(lbl) / 2f, t.centerY() + 7f, p);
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
            while (n > 1 && p.measureText(s.substring(0, n) + "...") > maxW) n--;
            return s.substring(0, n) + "...";
        }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            float x = ev.getX(), y = ev.getY();
            int act = ev.getActionMasked();
            if (curtainActive) {
                if (act == MotionEvent.ACTION_UP) listener.onDualToggleDeskClock();
                return true;
            }

            // Live drag scrubbing on DECK to rotate the 3D case on the TOP display in real time!
            if (tab == DualScreenMath.TAB_DECK && focused != null) {
                if (act == MotionEvent.ACTION_DOWN) {
                    scrubPointerActive = scrubArea.contains(x, y) && !flipBtn.contains(x, y);
                    scrubbingCase = false;
                    scrubStartX = x;
                    lastScrubFrac = 0f;
                    return true;
                }
                if (act == MotionEvent.ACTION_MOVE && scrubPointerActive) {
                    float dx = x - scrubStartX;
                    if (Math.abs(dx) > 22f) {
                        scrubbingCase = true;
                        lastScrubFrac = DualScreenMath.scrubPeekFraction(dx, scrubArea.width());
                        listener.onDualFlipPeek(lastScrubFrac);
                        invalidate();
                    }
                    return true;
                }
                if ((act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) && scrubbingCase) {
                    boolean commitFlip = lastScrubFrac >= 0.45f;
                    scrubPointerActive = false;
                    scrubbingCase = false;
                    lastScrubFrac = 0f;
                    listener.onDualFlipPeek(0f);
                    if (commitFlip) listener.onDualFlipCase();
                    invalidate();
                    return true;
                }
                if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    scrubPointerActive = false;
                }
            }

            // Live tactile wheel rotation on WHEEL tab
            if (tab == DualScreenMath.TAB_WHEEL) {
                if (act == MotionEvent.ACTION_DOWN) {
                    wheelDragLastX = x;
                    return true;
                }
                if (act == MotionEvent.ACTION_MOVE && y < wheelSpinBtn.top) {
                    float dx = x - wheelDragLastX;
                    if (Math.abs(dx) >= 24f) {
                        wheelPhase = (wheelPhase + (dx > 0 ? 1 : -1) + 100) % 100;
                        wheelDragLastX = x;
                        invalidate();
                    }
                    return true;
                }
            }

            // Continuous A-Z scrubbing on JUMP strip
            if (tab == DualScreenMath.TAB_JUMP && (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE)
                && alphaStrip.contains(x, y)) {
                char letter = DualScreenMath.hitAlphaJump(x, alphaStrip.left + 12f, alphaStrip.right - 12f);
                if (letter != 0 && letter != activeJumpLetter) {
                    activeJumpLetter = letter;
                    listener.onDualJumpLetter(letter);
                    invalidate();
                }
                return true;
            }

            if (act != MotionEvent.ACTION_UP) return true;

            int hitTab = DualScreenMath.hitTab(x, y, getWidth(), getHeight());
            if (hitTab >= 0) {
                tab = hitTab;
                invalidate();
                return true;
            }

            if (tab == DualScreenMath.TAB_DECK && focused != null) {
                if (playBtn.contains(x, y)) { listener.onDualPlay(focused); return true; }
                if (favBtn.contains(x, y)) { listener.onDualToggleFavourite(focused); invalidate(); return true; }
                if (flipBtn.contains(x, y)) { listener.onDualFlipCase(); return true; }
                for (int i = 0; i < thumbHits.size() && i < thumbs.size(); i++) {
                    if (thumbHits.get(i).contains(x, y)) {
                        FrameThumb ft = thumbs.get(i);
                        // Guard against focus-change race: reject if focus moved away from this thumbnail's game
                        if (focused == null || !ft.gameKey.equals(focused.noteKey())) return true;
                        if (ft.isState) listener.onDualPlayState(focused, ft.slot, ft.isAutoState);
                        else listener.onDualPlay(focused);
                        return true;
                    }
                }
            } else if (tab == DualScreenMath.TAB_JUMP) {
                if (alphaStrip.contains(x, y)) {
                    char letter = DualScreenMath.hitAlphaJump(x, alphaStrip.left + 12f, alphaStrip.right - 12f);
                    if (letter != 0) {
                        activeJumpLetter = letter;
                        listener.onDualJumpLetter(letter);
                        invalidate();
                    }
                    return true;
                }
                int cols = DualScreenMath.systemGridCols(sysGridBounds.width(), sysGridBounds.height());
                int pageCap = cols * 4;
                boolean paged = sysIds.size() > pageCap;
                int itemsPerPage = paged ? (pageCap - 1) : pageCap;
                int totalPages = Math.max(1, (int) Math.ceil(sysIds.size() / (double) itemsPerPage));
                int startIdx = sysPage * itemsPerPage;
                int endIdx = Math.min(sysIds.size(), startIdx + itemsPerPage);
                int visibleCount = (endIdx - startIdx) + (paged ? 1 : 0);
                int slot = DualScreenMath.hitSystemCell(x, y, sysGridBounds.left, sysGridBounds.top,
                    sysGridBounds.right, sysGridBounds.bottom, cols, visibleCount, 14f);
                if (slot >= 0) {
                    if (paged && slot == visibleCount - 1) {
                        sysPage = (sysPage + 1) % totalPages;
                        invalidate();
                        return true;
                    }
                    int realIdx = startIdx + slot;
                    if (realIdx < sysIds.size()) {
                        listener.onDualOpenSystem(sysIds.get(realIdx));
                        return true;
                    }
                }
            } else if (tab == DualScreenMath.TAB_WHEEL) {
                if (wheelSpinBtn.contains(x, y) || y < wheelSpinBtn.top) {
                    wheelPhase = (wheelPhase + 7) % 100;
                    invalidate();
                    listener.onDualOpenRoulette();
                    return true;
                }
            } else if (tab == DualScreenMath.TAB_SYSTEM) {
                for (int i = 0; i < skinSwatchHits.size(); i++) {
                    if (skinSwatchHits.get(i).contains(x, y)) {
                        listener.onDualSelectSkin(i);
                        return true;
                    }
                }
                if (swapBtn.contains(x, y)) { listener.onDualToggleSwapAB(); invalidate(); return true; }
                if (clockBtn.contains(x, y)) { listener.onDualToggleDeskClock(); return true; }
                if (updateBtn.contains(x, y)) { listener.onDualCheckUpdates(); return true; }
                if (setupBtn.contains(x, y)) { listener.onDualOpenSetupHub(); return true; }
            }
            return true;
        }
    }
}
