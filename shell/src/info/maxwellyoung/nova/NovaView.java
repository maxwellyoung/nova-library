package info.maxwellyoung.nova;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Every screen is drawn here on one Canvas, in 1280x960 design units scaled to the panel.
 * Supports live hardware skins (Themes), procedural console acoustics & material haptics (Synth),
 * 3D box flipping with real RetroArch last-frame thumbnails & local manuals (LastFrame),
 * gyro specular foil sheen & velocity-tilted covers, mechanical Roulette, 1-tap note chips,
 * and an Omarchy-style global Command Palette (L1+R1 / R2).
 */
public final class NovaView extends View {
    public interface Host {
        void play(Catalogue.Game g);
        void playWithState(Catalogue.Game g, int stateSlot, boolean autoState);
        void openPackage(String pkg);
        Launcher.Readiness readiness(Catalogue.Game g);
        void recheckReadiness(Catalogue.Game g);
        Shelves shelves();
        Notebook notebook(String edition);
        SaveCopies saveCopies();
        void background(Runnable work);
        /** False until every game's readiness has been checked (it runs off the UI thread). */
        boolean readinessKnown();
        Synth synth();
        void saveThemeId(String id);
        Themes.Palette preferredTheme();
        Prefs prefs();
        void savePrefs();
        void openFileAccessSettings();
        void openHomeSettings();
        boolean isDefaultHome();
        String defaultHomeLabel();
        Parked parked();
        Beaten beaten();
        SessionTags sessionTags();
        Overrides overrides();
        List<AutoScan.RouteOption> routesForSystem(String sysId);
        boolean isAppInstalled(String pkg);
        File manualsDir();
        List<File> stateDirs();
        List<File> screenshotDirs();
        File posterDir();
        File boxartDir();
        boolean isFetchingArt();
        void fetchMissingArt(List<Catalogue.Game> games);
        void stopFetchingArt();
        void onFocusChanged(Catalogue.Game focused, boolean curtainActive);
        StorageAudit.Report scanStorage();
        void checkForUpdates();
        void openExternalUrl(String url);
        void exportObtainiumPack();
        void clearArtCache();
        void relaunchNormalFromSafeMode();
        boolean isSafeMode();
        String safeModeSummary();
    }

    static final float H = 960f;
    private float W = 1280f;

    private void updateLogicalWidth(int pxW, int pxH) {
        float next = Prefs.logicalWidthForViewport(pxW, pxH);
        if (Math.abs(next - W) > 0.5f) {
            W = next;
            statusHit.set(W - 320, 26, W - 48, 88);
            ringSnap = true;
        }
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) updateLogicalWidth(w, h);
    }

    enum Kind { HOME, SYSTEM, DETAILS, APPS, NOTICE, ALL, COLLECTIONS, LIST, PICKER, KEYBOARD, NOTES, SAVES, PALETTE, ROULETTE, STORAGE, HOTKEYS, SETTINGS, PLAYLOG, SETUP_HUB, SAFE_MODE }

    /** What the on-screen keyboard edits. done() returns true to close the keyboard, false to keep the draft open. */
    interface KeyTarget {
        void changed(String text);
        boolean done(String text);
    }

    static final class Screen {
        final Kind kind;
        final String system;
        final Catalogue.Game game;
        final String title, body;
        int focus;
        String focusId;
        int listBase;
        boolean followFocus = true;
        float scroll;
        float scrollAnim = Float.NaN;
        float tileScroll, tileAnim = Float.NaN;
        int rowMemo;
        Query query;          // ALL
        String list;          // LIST
        boolean editing;      // LIST
        int sysFilter;        // SYSTEM quick-filter (Prefs.FILTER_*)
        int sysSort;          // SYSTEM quick-sort (Prefs.SORT_*)
        StringBuilder input;  // KEYBOARD
        KeyTarget target;     // KEYBOARD
        String prompt;        // KEYBOARD
        String placeholder;   // KEYBOARD
        int limit = 40;       // KEYBOARD
        boolean shift;        // KEYBOARD
        boolean capsLock;     // KEYBOARD
        boolean quickChips;   // KEYBOARD: 1-tap Goodnight Bookmark chips for notes
        String[] customChips; // KEYBOARD: optional 1-tap preset chips (e.g. Mood shelves)
        boolean chipInstant;  // KEYBOARD: true when tapping a chip immediately submits done()
        final Map<String, String> checks = new HashMap<>(); // SAVES

        Screen(Kind kind, String system, Catalogue.Game game, String title, String body) {
            this.kind = kind;
            this.system = system;
            this.game = game;
            this.title = title;
            this.body = body;
        }
    }

    /** One focusable thing on screen: target layout rect, visual hit rect, actions and game. */
    static final class Node {
        final Focus.Item item;
        final RectF hit;
        final Runnable select, secondary;
        final boolean instantTap;
        Catalogue.Game game;
        String systemHint; // for console-signature acoustic tick

        Node(Focus.Item item, RectF hit, Runnable select, Runnable secondary, boolean instantTap) {
            this.item = item;
            this.hit = hit;
            this.select = select;
            this.secondary = secondary;
            this.instantTap = instantTap;
        }

        Node game(Catalogue.Game g) {
            game = g;
            if (g != null) systemHint = g.systemId();
            return this;
        }

        Node sys(String id) {
            systemHint = id;
            return this;
        }
    }

    /** Cached real memory artifacts (up to 5 timeline frames) for the back of a flipped 3D box. */
    private static final class BackInfo {
        final List<Bitmap> frames = new ArrayList<>();
        final List<String> frameSources = new ArrayList<>();
        final List<Boolean> frameIsState = new ArrayList<>();
        final List<Boolean> frameAutoState = new ArrayList<>();
        final List<Integer> frameSlots = new ArrayList<>();
        String manual;
    }

    private final Host host;
    private Library library;
    private final List<Screen> stack = new ArrayList<>();
    private final List<Node> nodes = new ArrayList<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Path clip = new Path();
    private final Camera cam = new Camera();
    private final Matrix mat = new Matrix();
    private final LruCache<String, Bitmap> art = new LruCache<String, Bitmap>(56 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final Typeface sans = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 400, false);
    private final Typeface medium = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 500, false);
    private final Typeface bold = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 600, false);
    private final Typeface heavy = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 700, false);
    private final Typeface mono = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL);
    private final Typeface monoBold = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
    private final Typeface serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD);
    private float scale = 1, ox, oy;
    private long enteredAt;
    private int enterDir;
    private String toast;
    private long toastAt, toastUntil;

    // Live hardware skin state (180ms smooth ARGB morph) + procedural surface micro-textures.
    private Themes.Palette theme = Themes.NOIR, prevTheme = Themes.NOIR;
    private long themeAt;
    private int scrimGround = 0;
    private LinearGradient scrimHome, scrimList;
    private final BitmapShader paperGrain, dmgGrid, scanlineGrid;
    private final LinearGradient glassSheen = new LinearGradient(0, 0, W * 0.76f, H * 0.66f,
        new int[] {0x32529FFF, 0x12529FFF, 0x00529FFF}, new float[] {0f, 0.44f, 1f}, Shader.TileMode.CLAMP);
    private final Paint texturePaint = new Paint();
    private final LinearGradient maskLeft = new LinearGradient(0, 0, 68, 0, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP);
    private final LinearGradient maskLeftLight = new LinearGradient(0, 0, 34, 0, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP);
    private final LinearGradient maskRight = new LinearGradient(W - 76, 0, W, 0, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
    private final LinearGradient maskRightLight = new LinearGradient(W - 34, 0, W, 0, 0x00000000, 0xFF000000, Shader.TileMode.CLAMP);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bookmarkPath = new Path();
    private final Path boltPath = new Path();
    private final SimpleDateFormat noteFmt = new SimpleDateFormat("d MMM HH:mm", Locale.getDefault());
    private final SimpleDateFormat noteFmt12 = new SimpleDateFormat("d MMM h:mm a", Locale.getDefault());
    private final Calendar clockCal = Calendar.getInstance();
    private long clockMinute = -1;
    private boolean clock24hUsed;
    private String clockStr = "";

    // Covers & flipped-box LastFrame memory cache (decoded off UI thread).
    private final ExecutorService decoder = Executors.newFixedThreadPool(2);
    private final Set<String> decoding = new HashSet<>(), failed = new HashSet<>();
    private final Map<String, Long> landedAt = new HashMap<>();
    private final Map<String, float[]> shape = new HashMap<>();
    private final Map<String, Integer> coverAccent = new HashMap<>();
    private final Map<String, BackInfo> backCache = new HashMap<>();
    private final Set<String> backLoading = new HashSet<>();

    // Motion, 3D flip, velocity lean, launch bloom, and gyro foil tilt.
    static final float TAU = 0.055f;
    private long lastFrame;
    private boolean moving, wasMoving;
    private float dt;
    private final RectF ringCur = new RectF(), ringTarget = new RectF();
    private float ringRadius;
    private boolean ringWanted, ringFill, ringSnap = true;
    private final Map<String, Float> lift = new HashMap<>(), widths = new HashMap<>();
    private String ambientKey, ambientPrevKey;
    private long ambientAt;
    private String flipKey, launchKey;
    private long launchBloomAt;
    private float flipTarget, flipAnim, flipPeek;
    private int backFrameIdx;
    private long lastInputAt = SystemClock.uptimeMillis();
    private float curtainAlpha;
    private boolean curtainPreview;
    private int curtainBrowseFace;
    private long curtainLegendUntil;
    private long curtainSavedAt;
    private String prevFlapText = "";
    private String flapFromText = "";
    private long flapChangedAt;
    private static final float[] MONOLITH_BASE_H = {0.36f, 0.58f, 0.82f, 0.50f, 1.0f, 0.68f, 0.90f, 0.48f, 0.34f};
    private final RectF monoTowerRect = new RectF();
    private final RectF curtainFullBox = new RectF();
    private final Runnable curtainCheck = this::invalidate;
    private final Runnable clockTick = this::invalidate;
    private int cachedHistCount = -1;
    private Catalogue.Game cachedLastPlayed;
    private final SimpleDateFormat clockDateFmt = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
    private final Date clockDateBuf = new Date();

    private void scheduleClockTick(long delayMs) {
        removeCallbacks(clockTick);
        if (!destroyed && delayMs > 0L) postDelayed(clockTick, delayMs);
    }

    public void wake() {
        lastInputAt = SystemClock.uptimeMillis();
        curtainPreview = false;
        curtainBrowseFace = 0;
        curtainLegendUntil = 0L;
        curtainSavedAt = 0L;
        prevFlapText = "";
        flapFromText = "";
        flapChangedAt = 0L;
        removeCallbacks(curtainCheck);
        removeCallbacks(clockTick);
        long ms = host.prefs() != null ? host.prefs().curtainMs() : 45_000L;
        if (ms > 0L) postDelayed(curtainCheck, ms + 250L);
        if (curtainAlpha > 0.01f) {
            curtainAlpha = 0f;
            invalidate();
        }
    }

    /** Called when Android delivers CATEGORY_HOME to Nova (Home button or Recents Clear All). */
    public void onHomeIntent() {
        wake();
        while (stack.size() > 1) {
            stack.remove(stack.size() - 1);
        }
        ringSnap = true;
        invalidate();
    }

    /** Companion secondary-display hooks (experimental dual-screen Presentation). */
    public void selectGameFromCompanion(Catalogue.Game target, boolean allowFlip) {
        if (library == null || target == null) return;
        wake();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        List<Catalogue.Game> row = activeHomeDeck().games;
        for (int i = 0; i < row.size(); i++) {
            if (row.get(i).noteKey().equals(target.noteKey())) {
                Screen home = stack.get(0);
                if (home.focus == i) {
                    if (allowFlip) toggleFlip();
                } else {
                    home.focus = i;
                    home.focusId = null;
                    home.followFocus = true;
                    clearFlip();
                    tickSound(target.systemId());
                    invalidate();
                }
                return;
            }
        }
        // Game is outside the Continue deck: open its System view and resolve focus by canonical game ID
        // (matching drawSystem's ready-first partitioned layout instead of raw alphabetical index).
        Screen sys = new Screen(Kind.SYSTEM, target.systemId(), null, null, null);
        Catalogue.Game canon = library.canonical(target);
        sys.focusId = "g:" + (canon != null ? canon : target).editionId();
        sys.followFocus = true;
        tickSound(target.systemId());
        push(sys);
    }

    public void openSystemFromCompanion(String sysId) {
        if (library == null || sysId == null) return;
        wake();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        confirmSound();
        push(new Screen(Kind.SYSTEM, sysId, null, null, null));
    }

    public void openRouletteFromCompanion() {
        wake();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        openRoulette();
    }

    public void toggleDeskClockFromCompanion() {
        if (isCurtainActive()) wake();
        else enterDeskClock();
    }

    public void flipFromCompanion() {
        wake();
        toggleFlip();
    }

    public void flipPeekFromCompanion(float fraction) {
        wake();
        setFlipPeek(fraction);
    }

    public void jumpLetterFromCompanion(char letter) {
        if (library == null) return;
        wake();
        while (stack.size() > 1) stack.remove(stack.size() - 1);
        List<Catalogue.Game> row = activeHomeDeck().games;
        if (row.isEmpty()) return;
        char target = Character.toUpperCase(letter);
        int exact = -1, nearest = -1, bestDist = 999;
        for (int i = 0; i < row.size(); i++) {
            String t = row.get(i).setTitle();
            if (t == null || t.isEmpty()) continue;
            char c0 = Character.toUpperCase(t.charAt(0));
            if (target == '#') {
                if (c0 < 'A' || c0 > 'Z') { exact = i; break; }
            } else {
                if (c0 == target) { exact = i; break; }
                int d = Math.abs(c0 - target);
                if (d < bestDist) { bestDist = d; nearest = i; }
            }
        }
        int best = exact >= 0 ? exact : nearest;
        if (best >= 0) {
            Screen home = stack.get(0);
            home.focus = best;
            home.focusId = null;
            home.followFocus = true;
            tickSound(row.get(best).systemId());
            invalidate();
        }
    }

    public void openSetupHub() {
        wake();
        if (!stack.isEmpty() && stack.get(stack.size() - 1).kind == Kind.SETUP_HUB) return;
        push(new Screen(Kind.SETUP_HUB, null, null, null, null));
    }

    public void openSafeMode() {
        stack.clear();
        stack.add(new Screen(Kind.SAFE_MODE, null, null, null, null));
        invalidate();
    }

    public void toggleFavouriteGame(Catalogue.Game g) {
        if (g == null || library == null || host.shelves() == null) return;
        try {
            String msg = host.shelves().toggleFavourite(g.editionId(), g.setTitle());
            confirmSound();
            say(msg);
            invalidate();
        } catch (java.io.IOException e) {
            say("Could not update favourite: " + e.getMessage());
        }
    }

    /** Instant full-screen OLED Desk Clock stand mode (from Settings X or Command Palette). */
    public void enterDeskClock() {
        long now = SystemClock.uptimeMillis();
        curtainPreview = true;
        curtainBrowseFace = host.prefs() != null ? host.prefs().effectiveFace(theme.id) : Prefs.FACE_FLAP;
        curtainAlpha = 1f;
        curtainLegendUntil = now + 6000L;
        curtainSavedAt = 0L;
        prevFlapText = "";
        flapFromText = "";
        flapChangedAt = 0L;
        confirmSound();
        invalidate();
    }

    public boolean isDeskClockBrowse() {
        return curtainPreview;
    }

    /** Temporarily browses all 6 hardware clock faces in manual Desk Clock without overwriting Auto (skin). */
    public void stepCurtainFace(int dir) {
        if (!curtainPreview) return;
        int cur = curtainBrowseFace > 0
            ? curtainBrowseFace
            : (host.prefs() != null ? host.prefs().effectiveFace(theme.id) : Prefs.FACE_FLAP);
        curtainBrowseFace = Prefs.stepConcreteFace(cur, dir);
        curtainLegendUntil = SystemClock.uptimeMillis() + 4500L;
        curtainSavedAt = 0L;
        prevFlapText = "";
        flapFromText = "";
        flapChangedAt = 0L;
        tickSound(null);
        invalidate();
    }

    /** Explicitly saves the currently browsed Desk Clock face as the default preference when user presses A. */
    public void commitCurtainFace() {
        Prefs pr = host.prefs();
        if (!curtainPreview || pr == null || curtainBrowseFace <= 0) return;
        pr.curtainFace = curtainBrowseFace;
        host.savePrefs();
        long now = SystemClock.uptimeMillis();
        curtainSavedAt = now;
        curtainLegendUntil = now + 3500L;
        confirmSound();
        invalidate();
    }

    public boolean isCurtainActive() {
        return curtainPreview || curtainAlpha > 0.25f;
    }

    /** Analog Hall-effect L2 half-squeeze peeks around the physical box spine in real time. */
    public void setFlipPeek(float fraction) {
        float clamped = Math.max(0f, Math.min(1f, fraction));
        if (flipTarget > 0.5f) {
            flipPeek = 0f;
            return;
        }
        if (clamped > 0.01f) {
            Catalogue.Game g = flippableGame();
            if (g != null) {
                flipKey = g.editionId();
                ensureBackLoaded(g);
            }
        }
        if (Math.abs(clamped - flipPeek) > 0.005f || (clamped == 0f && flipPeek != 0f)) {
            flipPeek = clamped;
            invalidate();
        }
    }
    private float tiltX, tiltY, lastTiltDrawX, lastTiltDrawY;
    private float prevHomeScroll = Float.NaN, shelfLean;
    private float homeScrollVel, tileScrollVel;
    private float edgeBounce, edgeBounceVel;
    private float orbitX, orbitY, orbitTargetX, orbitTargetY;
    private final float[] springOut = new float[2];

    /** Right analog stick smoothly orbits the flipped 3D case in your hands. */
    public void setOrbitStick(float rx, float ry) {
        float dead = 0.14f;
        float nx = Math.abs(rx) > dead ? Math.max(-1f, Math.min(1f, rx)) : 0f;
        float ny = Math.abs(ry) > dead ? Math.max(-1f, Math.min(1f, ry)) : 0f;
        if (Math.abs(nx - orbitTargetX) > 0.02f || Math.abs(ny - orbitTargetY) > 0.02f) {
            orbitTargetX = nx;
            orbitTargetY = ny;
            if (flipAnim > 0.45f) invalidate();
        }
    }

    /** Critically-damped harmonic spring step (zero per-frame heap allocations). */
    private float stepSpring(float cur, float target, float vel, float stiffness, float damping, float eps) {
        if (Float.isNaN(cur)) {
            springOut[0] = target;
            springOut[1] = 0f;
            return target;
        }
        float disp = cur - target;
        if (Math.abs(disp) < eps && Math.abs(vel) < eps * 4f) {
            springOut[0] = target;
            springOut[1] = 0f;
            return target;
        }
        float acc = -stiffness * disp - damping * vel;
        vel += acc * dt;
        cur += vel * dt;
        moving = true;
        springOut[0] = cur;
        springOut[1] = vel;
        return cur;
    }

    // Mechanical Roulette state.
    private final Random rng = new Random();
    private List<Catalogue.Game> roulettePool = new ArrayList<>();
    private int rouletteMode = 0; // 0 = All ready, 1 = Your rotation, 2 = Quick hit (10m), 3 = Deep session
    private int rouletteIdx;
    private boolean rouletteSpinning;
    private int rouletteTicksLeft;
    private long rouletteNextTickAt;
    private float rouletteStepMs;
    private long rouletteLockedAt;

    // Quick-jump alphabet HUD state for long console/search lists.
    private String hudLetter = "";
    private long hudUntil;
    private long lastListMoveAt;
    private int listMoveStreak;

    // Handheld state shown in the pinned status cluster.
    private int battery = -1;
    private boolean charging;
    private final RectF statusHit = new RectF(W - 320, 26, W - 48, 88);
    private final RectF homeHeaderHit = new RectF(48, 26, 480, 88);
    private int homeDeckIdx;
    private boolean touchOrbiting;

    // The game Nova just came back from.
    private String returnedEdition;
    private long returnedDurationMs;
    private boolean returnedFocusPending;

    // Touch tracking.
    private float touchDownX, touchDownY, touchLastX;
    private boolean touchDragging, touchActive;
    private int touchZone;
    private float homeMaxScroll, tileMaxScroll;
    private float lastScrollDrawn, lastTileDrawn;
    private volatile boolean destroyed;
    private final Runnable blink = this::invalidate;

    public NovaView(Context c, Host host) {
        super(c);
        this.host = host;
        maskPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        paperGrain = buildPaperGrain();
        dmgGrid = buildDmgGrid();
        scanlineGrid = buildScanlineGrid();
        setFocusable(true);
        setFocusableInTouchMode(true);
        stack.add(new Screen(Kind.HOME, null, null, null, null));
    }

    /** Tiny 32x32 procedural cotton-paper grain tile (zero image assets). */
    private static BitmapShader buildPaperGrain() {
        Bitmap b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
        int seed = 0x1A2B3C;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                seed = seed * 1103515245 + 12345;
                int v = (seed >>> 24) & 0xFF;
                int a = v > 150 ? 9 : v < 85 ? 7 : 0;
                int col = v > 150 ? 0x000000 : 0xFFFFFF;
                b.setPixel(x, y, (a << 24) | col);
            }
        }
        return new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    /** Tiny 4x4 procedural 1989 Game Boy LCD dot-matrix pixel grid (zero image assets). */
    private static BitmapShader buildDmgGrid() {
        Bitmap b = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                b.setPixel(x, y, (x == 0 || y == 0) ? 0x16000000 : 0x00000000);
            }
        }
        return new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    /** Ultra-fine 4x3 Trinitron PVM horizontal aperture grille shader (zero image assets). */
    private static BitmapShader buildScanlineGrid() {
        Bitmap b = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 3; y++) {
            for (int x = 0; x < 4; x++) {
                b.setPixel(x, y, y == 0 ? 0x1D000000 : (y == 1 && x == 0 ? 0x0AFFFFFF : 0x00000000));
            }
        }
        return new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    /** Triggers a snappy 120ms tactile cover zoom-bloom right as Android launches the game. */
    private void playWithBloom(Catalogue.Game g) {
        launchKey = g.editionId();
        launchBloomAt = SystemClock.uptimeMillis();
        invalidate();
        host.play(g);
    }

    public boolean isNotice() { return !stack.isEmpty() && top().kind == Kind.NOTICE; }

    public void shutdown() {
        destroyed = true;
        removeCallbacks(blink);
        removeCallbacks(curtainCheck);
        removeCallbacks(clockTick);
        decoder.shutdownNow();
    }

    public void setTheme(Themes.Palette next, boolean animate) {
        if (next == null) return;
        if (!animate) {
            prevTheme = theme = next;
            themeAt = 0;
        } else if (next != theme) {
            prevTheme = theme;
            theme = next;
            themeAt = SystemClock.uptimeMillis();
        }
        invalidate();
    }

    public Themes.Palette currentTheme() { return theme; }

    /** Live gyro tilt in [-1, 1] for subtle physical parallax and specular foil sheen. */
    public void setTilt(float tx, float ty) {
        tiltX = tx;
        tiltY = ty;
        if (isCurtainActive()) return;
        if (Math.abs(tiltX - lastTiltDrawX) > 0.03f || Math.abs(tiltY - lastTiltDrawY) > 0.03f) {
            Screen s = top();
            if (s.kind == Kind.HOME || s.kind == Kind.DETAILS || s.kind == Kind.ROULETTE || s.kind == Kind.SETTINGS) {
                lastTiltDrawX = tiltX;
                lastTiltDrawY = tiltY;
                invalidate();
            }
        }
    }

    /** Physical shake while Roulette is open spins the wheel again. */
    public void onShake() {
        if (top().kind == Kind.ROULETTE && !rouletteSpinning) {
            spinRoulette();
        }
    }

    public void setLibrary(Library lib) {
        this.library = lib;
        failed.clear();
        backCache.clear();
        invalidate();
    }

    /** Clears negative/shape art caches after on-device box art fetching finishes. */
    public void clearArtCache() {
        failed.clear();
        shape.clear();
        invalidate();
    }

    private int hwHz, hwTempTenths, hwChargeWatts;

    public void setBattery(int percent, boolean charging) {
        if (percent == battery && charging == this.charging) return;
        this.battery = percent;
        this.charging = charging;
        invalidate();
    }

    public void setHardwareTelemetry(int hz, int tempTenthsC, int chargeWatts) {
        if (hz == hwHz && tempTenthsC == hwTempTenths && chargeWatts == hwChargeWatts) return;
        hwHz = hz;
        hwTempTenths = tempTenthsC;
        hwChargeWatts = chargeWatts;
        if (!isCurtainActive() || charging) invalidate();
    }

    public void returned(String edition) {
        returned(edition, 0L);
    }

    public void returned(String edition, long durationMs) {
        returnedEdition = edition;
        returnedDurationMs = Math.max(0L, durationMs);
        returnedFocusPending = true;
        homeDeckIdx = 0; // always land back on Continue so the returned game is front and center
        clearFlip();
        invalidate();
    }

    public void notice(String title, String body) {
        stack.clear();
        stack.add(new Screen(Kind.NOTICE, null, null, title, body));
        transition(0);
    }

    public void home() {
        stack.clear();
        stack.add(new Screen(Kind.HOME, null, null, null, null));
        transition(0);
    }

    private void clearFlip() {
        flipTarget = 0f;
        flipAnim = 0f;
        flipKey = null;
    }

    private void transition(int dir) {
        removeCallbacks(blink);
        clearFlip();
        stale = true;
        touchActive = false;
        touchDragging = false;
        touchZone = 0;
        enteredAt = SystemClock.uptimeMillis();
        enterDir = dir;
        ringSnap = true;
        edgeDx = edgeDy = 0;
        invalidate();
    }

    public void say(String message) {
        long now = SystemClock.uptimeMillis();
        toast = message;
        toastAt = now;
        toastUntil = now + 3200;
        invalidate();
        postDelayed(this::invalidate, 3300);
    }

    Screen top() { return stack.get(stack.size() - 1); }

    void push(Screen s) {
        stack.add(s);
        transition(1);
    }

    // ------------------------------------------------------------------ live theme colors

    private float themeT() {
        if (theme == prevTheme || themeAt == 0) return 1f;
        float t = Math.min(1f, (SystemClock.uptimeMillis() - themeAt) / 180f);
        if (t < 1f) moving = true;
        return t;
    }

    private int cGround() { return Themes.mix(prevTheme.ground, theme.ground, themeT()); }
    private int cInk() { return Themes.mix(prevTheme.ink, theme.ink, themeT()); }
    private int cQuiet() { return Themes.mix(prevTheme.quiet, theme.quiet, themeT()); }
    private int cFaint() { return Themes.mix(prevTheme.faint, theme.faint, themeT()); }
    private int cSlab() { return Themes.mix(prevTheme.slab, theme.slab, themeT()); }
    private int cRaised() { return Themes.mix(prevTheme.raised, theme.raised, themeT()); }
    private int cBorder() { return Themes.mix(prevTheme.border, theme.border, themeT()); }
    private int cBorderStrong() { return Themes.mix(prevTheme.borderStrong, theme.borderStrong, themeT()); }
    private int cFocus() { return Themes.mix(prevTheme.focus, theme.focus, themeT()); }
    private int cOk() { return Themes.mix(prevTheme.ok, theme.ok, themeT()); }
    private int cWarn() { return Themes.mix(prevTheme.warn, theme.warn, themeT()); }
    private int cStar() { return Themes.mix(prevTheme.star, theme.star, themeT()); }
    private int cAccent() { return Themes.mix(prevTheme.accent, theme.accent, themeT()); }
    private int cMatInner() { return Themes.mix(prevTheme.matInner, theme.matInner, themeT()); }
    private int cBevel() { return Themes.mix(prevTheme.bevelColor, theme.bevelColor, themeT()); }
    private int cOnAccent() {
        int bg = cAccent();
        int r = (bg >> 16) & 0xFF, g = (bg >> 8) & 0xFF, b = bg & 0xFF;
        return (r * 299 + g * 587 + b * 114) > 145000 ? 0xFF0A0B0E : 0xFFFFFFFF;
    }

    private void ensureScrims(int ground) {
        if (ground == scrimGround && scrimHome != null) return;
        scrimGround = ground;
        int rgb = ground & 0x00FFFFFF;
        // Anchor top header band so status clock, battery %, and shelf eyebrow stay >= 5.5:1 over vivid washes.
        scrimHome = new LinearGradient(0, 0, 0, H * 0.84f,
            new int[] {0xE4000000 | rgb, 0x9C000000 | rgb, 0x2E000000 | rgb, 0xCC000000 | rgb, ground},
            new float[] {0f, 0.15f, 0.34f, 0.60f, 1f}, Shader.TileMode.CLAMP);
        scrimList = new LinearGradient(0, 0, 0, H * 0.72f,
            new int[] {0xD4000000 | rgb, 0x84000000 | rgb, 0xDF000000 | rgb, ground},
            new float[] {0f, 0.18f, 0.56f, 1f}, Shader.TileMode.CLAMP);
    }

    // ------------------------------------------------------------------ input

    private boolean stale;
    private int edgeDx, edgeDy;

    public void clearEdge() {
        edgeDx = edgeDy = 0;
    }

    public void move(int dx, int dy) {
        if (stale) return;
        Screen s = top();
        if (s.kind == Kind.ROULETTE) return;
        // While a 3D box is flipped with multiple captured frames, D-pad Left/Right scrubs the Polaroid save timeline.
        if (flipTarget > 0.5f && dx != 0 && dy == 0) {
            Catalogue.Game fg = flippableGame();
            if (fg != null) {
                BackInfo info = backCache.get(fg.noteKey());
                if (info != null && info.frames.size() > 1) {
                    int n = info.frames.size();
                    backFrameIdx = (backFrameIdx + (dx > 0 ? 1 : n - 1)) % n;
                    tickSound(fg.systemId());
                    invalidate();
                    return;
                }
            }
        }
        s.followFocus = true;
        if (s.kind == Kind.LIST && s.editing && dx != 0) {
            reorder(s, dx);
            return;
        }
        if (s.kind == Kind.SETTINGS && dx != 0 && dy == 0) {
            stepSetting(s.focus, dx > 0 ? 1 : -1);
            return;
        }
        if (s.kind == Kind.HOME && dy < 0 && dx == 0 && library != null) {
            HomeDeck curDeck = activeHomeDeck();
            if (s.focus < curDeck.games.size() && homeDecks().size() > 1) {
                cycleHomeDeck(s);
                return;
            }
        }
        List<Focus.Item> items = new ArrayList<>(nodes.size());
        for (Node n : nodes) items.add(n.item);
        int next = Focus.move(items, s.focus, dx, dy);
        if (next >= 0 && next != s.focus) {
            s.focus = next;
            s.focusId = nodes.get(next).item.id;
            edgeDx = edgeDy = 0;
            clearFlip();
            if (s.kind == Kind.HOME && returnedDurationMs > 0L) returnedDurationMs = 0L;
            tickSound(nodes.get(next).systemHint);
            if ((s.kind == Kind.SYSTEM || s.kind == Kind.ALL || s.kind == Kind.LIST) && dy != 0) {
                long now = SystemClock.uptimeMillis();
                listMoveStreak = (now - lastListMoveAt < 260L) ? listMoveStreak + 1 : 1;
                lastListMoveAt = now;
                Catalogue.Game fg = nodes.get(next).game;
                if (listMoveStreak >= 3 && fg != null) {
                    hudLetter = Prefs.jumpLetter(fg.setTitle());
                    hudUntil = now + 720L;
                }
            }
            invalidate();
        } else if (edgeDx != dx || edgeDy != dy) {
            edgeDx = dx;
            edgeDy = dy;
            if (s.kind == Kind.HOME && dx != 0 && dy == 0) {
                edgeBounceVel = dx < 0 ? 340f : -340f;
                invalidate();
            }
            edgeSound();
        }
    }

    private void tickSound(String systemId) {
        Synth sy = host.synth();
        if (sy != null) sy.tick(systemId);
        else performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void confirmSound() {
        Synth sy = host.synth();
        if (sy != null) sy.confirm();
        else {
            performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            playSoundEffect(SoundEffectConstants.CLICK);
        }
    }

    private void backSound() {
        Synth sy = host.synth();
        if (sy != null) sy.back();
        else performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void edgeSound() {
        Synth sy = host.synth();
        if (sy != null) sy.edge();
        else performHapticFeedback(HapticFeedbackConstants.REJECT);
    }

    public void page(int dir) {
        Screen s = top();
        if (stale) return;
        if (s.kind == Kind.HOME && library != null && !nodes.isEmpty()) {
            int rowSize = activeHomeDeck().games.size();
            int total = nodes.size();
            int next = s.focus;
            if (dir > 0) {
                if (s.focus < rowSize) {
                    int firstConsole = rowSize + 2;
                    next = Math.min(total - 1, firstConsole < total ? firstConsole : rowSize);
                } else {
                    next = Math.min(total - 1, s.focus + 3);
                }
            } else if (dir < 0) {
                if (s.focus >= rowSize) {
                    if (s.focus <= rowSize + 2 && rowSize > 0) {
                        next = Math.max(0, Math.min(s.rowMemo, rowSize - 1));
                    } else {
                        next = Math.max(rowSize, s.focus - 3);
                    }
                } else if (s.focus > 0) {
                    next = 0;
                }
            }
            if (next != s.focus && next >= 0 && next < total) {
                s.followFocus = true;
                s.focus = next;
                s.focusId = nodes.get(next).item.id;
                clearFlip();
                if (returnedDurationMs > 0L) returnedDurationMs = 0L;
                tickSound(nodes.get(next).systemHint);
                invalidate();
            } else {
                edgeSound();
            }
            return;
        }
        if ((s.kind != Kind.SYSTEM && s.kind != Kind.ALL && s.kind != Kind.LIST && s.kind != Kind.SETUP_HUB) || nodes.size() <= s.listBase) return;
        s.followFocus = true;
        int min = s.listBase, max = nodes.size() - 1;
        int next;
        if (s.focus < min) {
            if (dir <= 0) {
                edgeSound();
                return;
            }
            next = min;
        } else {
            next = Math.max(min, Math.min(max, s.focus + dir * 8));
        }
        if (next != s.focus) {
            s.focus = next;
            s.focusId = nodes.get(s.focus).item.id;
            tickSound(nodes.get(s.focus).systemHint);
            Catalogue.Game fg = nodes.get(s.focus).game;
            if (fg != null) {
                hudLetter = Prefs.jumpLetter(fg.setTitle());
                hudUntil = SystemClock.uptimeMillis() + 760L;
            }
            invalidate();
        } else {
            edgeSound();
        }
    }

    public void select() {
        if (stale) return;
        Screen s = top();
        if (s.kind == Kind.ROULETTE) {
            if (!rouletteSpinning && !roulettePool.isEmpty()) {
                Catalogue.Game g = roulettePool.get(rouletteIdx % roulettePool.size());
                Catalogue.Game play = library != null ? library.playableDisc(g, host) : g;
                if (play != null) host.play(play);
            }
            return;
        }
        s.followFocus = true;
        if (s.focus >= 0 && s.focus < nodes.size() && nodes.get(s.focus).select != null) {
            // 3D Box Back Time Machine: pressing A while flipped on a RetroArch save-state Polaroid resumes that slot.
            if (flipTarget > 0.5f && flipAnim > 0.7f && (s.kind == Kind.HOME || s.kind == Kind.DETAILS)) {
                Catalogue.Game fg = s.kind == Kind.DETAILS ? s.game : nodes.get(s.focus).game;
                if (fg != null && fg.editionId().equals(flipKey)) {
                    BackInfo bi = backCache.get(fg.noteKey());
                    if (bi != null && !bi.frames.isEmpty()) {
                        int fi = Math.max(0, Math.min(backFrameIdx, bi.frames.size() - 1));
                        if (fi < bi.frameIsState.size() && bi.frameIsState.get(fi)) {
                            Catalogue.Game play = library != null ? library.playableDisc(fg, host) : fg;
                            if (play != null) {
                                confirmSound();
                                host.playWithState(play, bi.frameSlots.get(fi), bi.frameAutoState.get(fi));
                                return;
                            }
                        }
                    }
                }
            }
            confirmSound();
            nodes.get(s.focus).select.run();
        }
    }

    /** X button: Details on Home/Apps, Quick-Play on System/All lists, Spin Again on Roulette. */
    public void details() {
        if (stale) return;
        Screen s = top();
        if (s.kind == Kind.ROULETTE) {
            spinRoulette();
            return;
        }
        if (s.focus >= 0 && s.focus < nodes.size() && nodes.get(s.focus).secondary != null) {
            confirmSound();
            nodes.get(s.focus).secondary.run();
        }
    }

    /** Y button: favourite toggle everywhere; toggles Rotation/All scope on Roulette. */
    public void favourite() {
        if (stale || library == null) return;
        Screen s = top();
        if (s.kind == Kind.ROULETTE) {
            rouletteMode = nextRouletteMode(rouletteMode);
            rebuildRoulettePool();
            spinRoulette();
            return;
        }
        if (s.kind == Kind.STORAGE) {
            loadStorage(true);
            say("Rescanning storage");
            return;
        }
        if (s.kind == Kind.APPS) {
            List<Catalogue.Game> apps = installedApps();
            if (s.focus >= 0 && s.focus < apps.size()) {
                Catalogue.Game app = apps.get(s.focus);
                boolean wasPinned = host.shelves().isPinned(app.editionId());
                if (keep(() -> host.shelves().togglePin(app.editionId(), app.displayTitle()))) {
                    confirmSound();
                    say(wasPinned ? "Unpinned from Home" : "Pinned " + app.displayTitle() + " to Home");
                }
            }
            return;
        }
        Catalogue.Game g = s.kind == Kind.DETAILS || s.kind == Kind.PICKER ? s.game
            : s.focus >= 0 && s.focus < nodes.size() ? nodes.get(s.focus).game : null;
        if (g == null) return;
        boolean was = library.isFavourite(g, host.shelves());
        if (keep(() -> toggleFavouriteSet(g))) {
            confirmSound();
            say(was ? "Removed from Favourites" : "Added to Favourites");
        }
    }

    /** L2: flips the focused cover 180° in 3D to show its real Last Frame, stopping note, and pamphlet. */
    public void toggleFlip() {
        if (stale || library == null) return;
        Catalogue.Game g = flippableGame();
        if (g == null) return;
        if (flipTarget > 0.5f) {
            flipTarget = 0f;
            backFrameIdx = 0;
        } else {
            flipKey = g.editionId();
            flipTarget = 1f;
            backFrameIdx = 0;
            ensureBackLoaded(g);
        }
        Synth sy = host.synth();
        if (sy != null) sy.flip();
        invalidate();
    }

    private Catalogue.Game flippableGame() {
        Screen s = top();
        if (s.kind == Kind.DETAILS) return s.game;
        if (s.kind == Kind.HOME && s.focus >= 0 && s.focus < nodes.size()) return nodes.get(s.focus).game;
        return null;
    }

    /** Select button: Roulette on Home, Sort toggle on System lists, Command Palette elsewhere. */
    public void selectButton() {
        if (stale || library == null) return;
        Screen s = top();
        if (s.kind == Kind.KEYBOARD) return;
        if (s.kind == Kind.ROULETTE) {
            spinRoulette();
        } else if (s.kind == Kind.HOME) {
            openRoulette();
        } else if (s.kind == Kind.SYSTEM) {
            s.sysSort = (s.sysSort == Prefs.SORT_AZ) ? Prefs.SORT_RECENT : Prefs.SORT_AZ;
            s.focus = 0;
            s.focusId = null;
            s.scroll = 0;
            confirmSound();
            invalidate();
        } else {
            togglePalette();
        }
    }

    /** L1 + R1 chord or R2: toggles the global Omarchy-style Command Palette. */
    public void togglePalette() {
        if (stale || library == null) return;
        Screen s = top();
        if (s.kind == Kind.KEYBOARD) return;
        if (s.kind == Kind.PALETTE) {
            back();
            return;
        }
        confirmSound();
        push(new Screen(Kind.PALETTE, null, null, null, null));
    }

    private void openRoulette() {
        if (library == null) return;
        rouletteMode = 1; // start on Your rotation if >=2 ready, else fall back cleanly to All ready
        rebuildRoulettePool();
        if (roulettePool.isEmpty()) {
            say("No ready games found yet.");
            return;
        }
        if (top().kind == Kind.PALETTE) stack.remove(stack.size() - 1);
        push(new Screen(Kind.ROULETTE, null, null, null, null));
        spinRoulette();
    }

    private int nextRouletteMode(int cur) {
        for (int step = 1; step <= 4; step++) {
            int cand = (cur + step) % 4;
            if (!poolForMode(cand).isEmpty()) return cand;
        }
        return 0;
    }

    private List<Catalogue.Game> poolForMode(int mode) {
        List<Catalogue.Game> all = new ArrayList<>();
        List<Catalogue.Game> rot = new ArrayList<>();
        List<Catalogue.Game> quick = new ArrayList<>();
        List<Catalogue.Game> deep = new ArrayList<>();
        Shelves sh = host.shelves();
        Set<String> rotIds = new HashSet<>();
        for (Shelves.Entry e : sh.rotation) rotIds.add(e.edition);
        for (Catalogue.Game g : library.allGames()) {
            if (!library.anyReady(g, host)) continue;
            all.add(g);
            for (Catalogue.Game d : library.discs(g)) {
                if (rotIds.contains(d.editionId())) { rot.add(g); break; }
            }
            int explicit = host.sessionTags() != null ? host.sessionTags().get(g.noteKey()) : SessionTags.NONE;
            int pace = explicit == SessionTags.QUICK_5 || explicit == SessionTags.MID_20 ? 1
                : explicit == SessionTags.EVENING ? 2 : Catalogue.sessionPace(g);
            if (pace == 1) quick.add(g);
            else if (pace == 2) deep.add(g);
        }
        if (mode == 1) return rot.size() >= 2 ? rot : Collections.emptyList();
        if (mode == 2) return quick;
        if (mode == 3) return deep;
        return all;
    }

    private static String rouletteModeLabel(int mode) {
        if (mode == 1) return "Your rotation";
        if (mode == 2) return "Quick hit (10m)";
        if (mode == 3) return "Deep session";
        return "All ready";
    }

    private void rebuildRoulettePool() {
        List<Catalogue.Game> chosen = poolForMode(rouletteMode);
        if (chosen.isEmpty() && rouletteMode != 0) {
            rouletteMode = 0;
            chosen = poolForMode(0);
        }
        roulettePool = chosen;
    }

    private void spinRoulette() {
        if (roulettePool.isEmpty()) return;
        if (roulettePool.size() == 1) {
            rouletteIdx = 0;
            rouletteSpinning = false;
            Synth sy = host.synth();
            if (sy != null) sy.rouletteWin();
            invalidate();
            return;
        }
        Collections.shuffle(roulettePool, rng);
        rouletteIdx = 0;
        rouletteSpinning = true;
        rouletteTicksLeft = 18 + rng.nextInt(8);
        rouletteStepMs = 42f;
        rouletteNextTickAt = SystemClock.uptimeMillis() + (long) rouletteStepMs;
        Synth sy = host.synth();
        if (sy != null) sy.rouletteTick();
        invalidate();
    }

    private String toggleFavouriteSet(Catalogue.Game g) throws java.io.IOException {
        Shelves sh = host.shelves();
        boolean was = library != null && library.isFavourite(g, sh);
        List<String> ids = new ArrayList<>();
        if (library != null) for (Catalogue.Game d : library.discs(g)) ids.add(d.editionId());
        else ids.add(g.editionId());
        Catalogue.Game canon = library != null ? library.canonical(g) : g;
        return sh.setFavouriteSet(ids, canon.editionId(), g.setTitle(), !was);
    }

    public void toggleShift() {
        Screen s = top();
        if (s.kind != Kind.KEYBOARD) return;
        if (!s.shift && !s.capsLock) s.shift = true;
        else if (s.shift && !s.capsLock) s.capsLock = true;
        else { s.shift = false; s.capsLock = false; }
        tickSound(null);
        invalidate();
    }

    public void start() {
        Screen s = top();
        if (s.kind == Kind.KEYBOARD) {
            confirmSound();
            finishTyping(s);
            return;
        }
        if (s.kind == Kind.ROULETTE && !rouletteSpinning && !roulettePool.isEmpty()) {
            Catalogue.Game g = roulettePool.get(rouletteIdx % roulettePool.size());
            stack.remove(stack.size() - 1);
            details(g);
            return;
        }
        if (s.kind == Kind.SYSTEM) {
            s.sysFilter = Prefs.cycleSysFilter(s.sysFilter);
            s.focus = 0;
            s.focusId = null;
            s.scroll = 0;
            confirmSound();
            invalidate();
            return;
        }
        Catalogue.Game g = returnedGame();
        if (g == null || library == null) return;
        Catalogue.Game shown = s.kind == Kind.DETAILS ? s.game : s.kind == Kind.HOME && s.focus >= 0 && s.focus < nodes.size() ? nodes.get(s.focus).game : null;
        if (!isReturned(shown)) return;
        confirmSound();
        writeNote(g);
    }

    private Catalogue.Game returnedGame() {
        return returnedEdition == null || library == null ? null : library.byEdition(returnedEdition);
    }

    private boolean isReturned(Catalogue.Game g) {
        Catalogue.Game r = returnedGame();
        return r != null && g != null && r.noteKey().equals(g.noteKey());
    }

    private void writeNote(final Catalogue.Game g) {
        final Notebook nb = host.notebook(g.noteKey());
        keyboard("Where did you stop in " + g.setTitle() + "?", "Type where you stopped…", "", Notebook.TEXT_LIMIT, true, true, new KeyTarget() {
            @Override public void changed(String t) {}
            @Override public boolean done(String t) {
                if (keep(() -> nb.add(t, System.currentTimeMillis()))) {
                    if (isReturned(g)) returnedEdition = null;
                    say("Saved. Home shows it next time.");
                    return true;
                }
                return false;
            }
        });
    }

    public boolean type(char ch) {
        Screen s = top();
        if (s.kind != Kind.KEYBOARD) return false;
        if (ch == '\b') {
            if (s.input.length() > 0) s.input.setLength(s.input.length() - 1);
            tickSound(null);
        } else if (ch >= ' ' && s.input.length() < s.limit) {
            char out = (s.shift || s.capsLock) && Character.isLetter(ch) ? Character.toUpperCase(ch) : ch;
            s.input.append(out);
            if (s.shift && !s.capsLock && Character.isLetter(ch)) s.shift = false;
        }
        s.target.changed(s.input.toString());
        invalidate();
        return true;
    }

    private void appendQuickChip(Screen s, String chip) {
        if (s.input.length() == 0) {
            s.input.append(chip).append(" — ");
            s.shift = false;
        } else {
            String cur = s.input.toString().trim();
            String add = cur.endsWith("—") || cur.endsWith("-") ? " " + chip : " · " + chip;
            if (s.input.length() + add.length() <= s.limit) s.input.append(add);
        }
        s.target.changed(s.input.toString());
        invalidate();
    }

    public boolean typing() { return top().kind == Kind.KEYBOARD; }

    interface Edit {
        String run() throws java.io.IOException;
    }

    boolean keep(Edit e) {
        try {
            String why = e.run();
            if (why != null) {
                say(why);
                return false;
            }
            invalidate();
            return true;
        } catch (java.io.IOException ex) {
            say("Couldn't save: " + ex.getMessage() + ". Nothing changed on disk.");
            return false;
        }
    }

    private void keyboard(String prompt, String placeholder, String initial, boolean startShifted, KeyTarget target) {
        keyboard(prompt, placeholder, initial, 40, startShifted, false, target);
    }

    private void keyboard(String prompt, String placeholder, String initial, int limit, boolean startShifted, boolean quickChips, KeyTarget target) {
        Screen k = new Screen(Kind.KEYBOARD, null, null, null, null);
        k.limit = limit;
        k.prompt = prompt;
        k.placeholder = placeholder;
        k.input = new StringBuilder(initial == null ? "" : initial);
        k.target = target;
        k.quickChips = quickChips;
        k.shift = startShifted && k.input.length() == 0;
        k.focus = (quickChips ? QUICK_CHIPS.length : 0) + 10; // start on 'q'
        push(k);
    }

    private void keyboardWithPresets(String prompt, String placeholder, String[] presets, KeyTarget target) {
        Screen k = new Screen(Kind.KEYBOARD, null, null, null, null);
        k.limit = 40;
        k.prompt = prompt;
        k.placeholder = placeholder;
        k.input = new StringBuilder();
        k.target = target;
        k.quickChips = true;
        k.customChips = presets;
        k.chipInstant = true;
        k.shift = true;
        k.focus = 0; // start right on the first 1-tap mood preset chip
        push(k);
    }

    private void finishTyping(Screen k) {
        if (k.target.done(k.input.toString())) {
            stack.remove(k);
            transition(-1);
        }
    }

    public boolean back() {
        if (flipTarget > 0.5f) {
            toggleFlip();
            return true;
        }
        if (stack.size() <= 1) return false;
        stack.remove(stack.size() - 1);
        backSound();
        transition(-1);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (isCurtainActive()) {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) wake();
            return true;
        }
        wake();
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            boolean blocked = stale || scale <= 0 || (enterDir != 0 && SystemClock.uptimeMillis() - enteredAt < 170);
            touchActive = !blocked;
            if (!touchActive) return true;
        } else if (!touchActive) {
            return true;
        }
        if (stale || scale <= 0) {
            touchActive = false;
            return true;
        }
        float x = (ev.getX() - ox) / scale, y = (ev.getY() - oy) / scale;
        Screen s = top();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = touchLastX = x;
                touchDownY = y;
                touchDragging = false;
                touchOrbiting = flipAnim > 0.5f && (s.kind == Kind.HOME || s.kind == Kind.DETAILS);
                touchZone = (!touchOrbiting && s.kind == Kind.HOME) ? (y >= 100 && y <= 490 ? 1 : y >= 700 && y <= 860 ? 2 : 0) : 0;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (touchOrbiting) {
                    if (!touchDragging && Math.hypot(x - touchDownX, y - touchDownY) > 12) touchDragging = true;
                    if (touchDragging) {
                        orbitTargetX = Math.max(-1f, Math.min(1f, (x - touchDownX) / 140f));
                        orbitTargetY = Math.max(-1f, Math.min(1f, (y - touchDownY) / 140f));
                        invalidate();
                    }
                    return true;
                }
                if (touchZone != 0) {
                    float dx = x - touchLastX;
                    if (!touchDragging && Math.abs(x - touchDownX) > 18) touchDragging = true;
                    if (touchDragging) {
                        s.followFocus = false;
                        if (touchZone == 1) {
                            s.scroll = Math.max(0, Math.min(homeMaxScroll, s.scroll - dx));
                            s.scrollAnim = s.scroll;
                        } else if (touchZone == 2) {
                            s.tileScroll = Math.max(0, Math.min(tileMaxScroll, s.tileScroll - dx));
                            s.tileAnim = s.tileScroll;
                        }
                        invalidate();
                    }
                    touchLastX = x;
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (touchOrbiting) {
                    orbitTargetX = orbitTargetY = 0f;
                    if (!touchDragging && Math.hypot(x - touchDownX, y - touchDownY) < 32) {
                        handleTap(s, x, y);
                    }
                    touchOrbiting = false;
                    touchActive = false;
                    touchDragging = false;
                    touchZone = 0;
                    invalidate();
                    return true;
                }
                if (touchDragging && s.kind == Kind.HOME) {
                    focusVisibleInZone(s, touchZone);
                    invalidate();
                } else if (!touchDragging && Math.hypot(x - touchDownX, y - touchDownY) < 32) {
                    handleTap(s, x, y);
                }
                touchActive = false;
                touchDragging = false;
                touchZone = 0;
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (touchOrbiting) {
                    orbitTargetX = orbitTargetY = 0f;
                    invalidate();
                }
                touchOrbiting = false;
                touchActive = false;
                touchDragging = false;
                touchZone = 0;
                return true;
            default:
                return super.onTouchEvent(ev);
        }
    }

    private void focusVisibleInZone(Screen s, int zone) {
        int best = -1;
        float bestDist = Float.MAX_VALUE;
        float shift = zone == 1 ? (lastScrollDrawn - s.scroll) : (lastTileDrawn - s.tileScroll);
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (n.hit == null) continue;
            boolean inZone = zone == 1 ? n.hit.bottom <= 500 : n.hit.top >= 680;
            if (!inZone) continue;
            float left = n.hit.left + shift, right = n.hit.right + shift;
            if (right < 80 || left > W - 80) continue;
            float dist = Math.abs((left + right) / 2f - W * 0.42f);
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        if (best >= 0) {
            s.focus = best;
            s.focusId = nodes.get(best).item.id;
            clearFlip();
        }
    }

    private void openSettings() {
        Screen s = top();
        if (s.kind == Kind.SETTINGS) {
            back();
            return;
        }
        if (s.kind == Kind.PALETTE && stack.size() > 1) stack.remove(stack.size() - 1);
        confirmSound();
        push(new Screen(Kind.SETTINGS, null, null, null, null));
    }

    private void handleTap(Screen s, float x, float y) {
        if (s.kind != Kind.KEYBOARD && s.kind != Kind.SAFE_MODE && !host.isSafeMode() && statusHit.contains(x, y)) {
            openSettings();
            return;
        }
        if (s.kind == Kind.HOME && library != null && homeHeaderHit.contains(x, y) && homeDecks().size() > 1) {
            cycleHomeDeck(s);
            return;
        }
        for (int i = 0; i < nodes.size(); i++) {
            Node n = nodes.get(i);
            if (n.hit != null && n.hit.contains(x, y)) {
                s.followFocus = true;
                if (s.focus == i || n.instantTap) {
                    s.focus = i;
                    s.focusId = n.item.id;
                    if (n.select != null) {
                        confirmSound();
                        n.select.run();
                    }
                } else {
                    s.focus = i;
                    s.focusId = n.item.id;
                    clearFlip();
                    tickSound(n.systemHint);
                }
                invalidate();
                return;
            }
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        dt = wasMoving ? Math.min(0.05f, (now - lastFrame) / 1000f) : 1 / 120f;
        lastFrame = now;
        moving = false;
        ringWanted = false;

        float desiredFlip = flipTarget > 0.5f ? 1f : flipPeek * 0.34f;
        flipAnim = ease(flipAnim, desiredFlip, 0.004f);
        float targetOX = flipAnim > 0.5f ? orbitTargetX : 0f;
        float targetOY = flipAnim > 0.5f ? orbitTargetY : 0f;
        orbitX = ease(orbitX, targetOX, 0.006f);
        orbitY = ease(orbitY, targetOY, 0.006f);

        if (getWidth() > 0 && getHeight() > 0) updateLogicalWidth(getWidth(), getHeight());
        scale = Math.min(getWidth() / W, getHeight() / H);
        ox = (getWidth() - W * scale) / 2;
        oy = (getHeight() - H * scale) / 2;
        Screen s = top();
        // Opaque pure-#000 standby short-circuit: never redraw covered shell or hidden Settings previews.
        long idleMs = host.prefs() != null ? host.prefs().curtainMs() : 45_000L;
        boolean allowCurtain = idleMs > 0L && s.kind == Kind.HOME && flipTarget < 0.5f && flipPeek < 0.02f && toastUntil <= now;
        boolean wantCurtain = curtainPreview || (allowCurtain && (now - lastInputAt) >= idleMs);
        if (wantCurtain && curtainAlpha >= 0.999f) {
            c.drawColor(0xFF000000);
            c.save();
            c.translate(ox, oy);
            c.scale(scale, scale);
            drawOledCurtain(c, s, now);
            c.restore();
            syncFocusReport(s);
            wasMoving = moving;
            if (moving) postInvalidateOnAnimation();
            return;
        }

        int ground = cGround();
        ensureScrims(ground);
        c.drawColor(ground);
        c.save();
        c.translate(ox, oy);
        c.scale(scale, scale);

        drawScreenAmbient(c, s);
        drawSurfaceTexture(c, s);

        float t = Math.min(1f, (now - enteredAt) / 170f);
        float e = 1 - (1 - t) * (1 - t) * (1 - t);
        int layer = -1;
        if (t < 1 && enterDir != 0) {
            layer = c.saveLayerAlpha(0, 0, W, H, (int) (255 * (0.15f + 0.85f * e)));
            c.translate(enterDir * 24 * (1 - e), 0);
            moving = true;
        }
        nodes.clear();
        p.setAlpha(255);
        switch (s.kind) {
            case HOME: drawHome(c, s); break;
            case SYSTEM: drawSystem(c, s); break;
            case DETAILS: drawDetails(c, s); break;
            case APPS: drawApps(c, s); break;
            case NOTICE: drawNotice(c, s); break;
            case ALL: drawAll(c, s); break;
            case COLLECTIONS: drawCollections(c, s); break;
            case LIST: drawListScreen(c, s); break;
            case PICKER: drawPicker(c, s); break;
            case KEYBOARD: drawKeyboard(c, s); break;
            case NOTES: drawNotes(c, s); break;
            case SAVES: drawSaves(c, s); break;
            case PALETTE: drawPalette(c, s); break;
            case ROULETTE: drawRoulette(c, s, now); break;
            case STORAGE: drawStorage(c, s); break;
            case HOTKEYS: drawHotkeys(c, s); break;
            case SETUP_HUB: drawSetupHub(c, s); break;
            case SAFE_MODE: drawSafeMode(c, s); break;
            case SETTINGS: drawSettings(c, s); break;
            case PLAYLOG: drawPlayLog(c, s); break;
        }
        stale = false;
        if (fixFocus(s)) {
            moving = true;
            ringWanted = false;
        }
        if (ringWanted && !ringFill) drawRing(c);
        if (layer >= 0) c.restoreToCount(layer);

        drawStatusCluster(c);
        drawToast(c, now);
        drawOledCurtain(c, s, now);
        c.restore();
        syncFocusReport(s);
        if (!ringWanted) ringSnap = true;
        wasMoving = moving;
        if (moving) postInvalidateOnAnimation();
    }

    private void drawScreenAmbient(Canvas c, Screen s) {
        if (library == null) return;
        Catalogue.Game g = null;
        boolean subtle = false;
        if (s.kind == Kind.ROULETTE && !roulettePool.isEmpty()) {
            g = roulettePool.get(rouletteIdx % roulettePool.size());
        } else if (s.kind == Kind.PALETTE && stack.size() > 1) {
            drawScreenAmbient(c, stack.get(stack.size() - 2));
            return;
        } else if (s.kind == Kind.HOME) {
            List<Catalogue.Game> row = activeHomeDeck().games;
            boolean onRow = s.focus < row.size();
            int idx = row.isEmpty() ? -1 : Math.min(onRow ? s.focus : s.rowMemo, row.size() - 1);
            if (idx >= 0) g = row.get(idx);
        } else if (s.kind == Kind.DETAILS || s.kind == Kind.NOTES || s.kind == Kind.SAVES || s.kind == Kind.PICKER) {
            g = s.game;
            subtle = s.kind != Kind.DETAILS;
        } else if (s.kind == Kind.SYSTEM || s.kind == Kind.ALL || s.kind == Kind.LIST) {
            if (!stale && s.focus >= 0 && s.focus < nodes.size()) g = nodes.get(s.focus).game;
            if (g == null && s.kind == Kind.SYSTEM) {
                List<Catalogue.Game> list = library.browse(s.system);
                if (!list.isEmpty()) g = list.get(0);
            } else if (g == null && s.kind == Kind.ALL && s.query != null) {
                List<Catalogue.Game> found = results(s.query);
                if (!found.isEmpty()) g = found.get(0);
            }
            subtle = true;
        }
        if (g != null || ambientKey != null) drawAmbient(c, g, subtle);
    }

    private boolean fixFocus(Screen s) {
        if (nodes.isEmpty()) return false;
        if (s.focusId != null && s.focus < nodes.size() && s.focusId.equals(nodes.get(s.focus).item.id)) return false;
        if (s.focusId != null) {
            for (int i = 0; i < nodes.size(); i++) {
                if (nodes.get(i).item.id.equals(s.focusId)) {
                    s.focus = i;
                    return true;
                }
            }
        }
        int clamped = Math.max(0, Math.min(s.focus, nodes.size() - 1));
        boolean changed = clamped != s.focus;
        s.focus = clamped;
        s.focusId = nodes.get(clamped).item.id;
        return changed;
    }

    private float ease(float cur, float target, float eps) {
        if (Float.isNaN(cur)) return target;
        float v = cur + (target - cur) * (1 - (float) Math.exp(-dt / TAU));
        if (Math.abs(target - v) <= eps) return target;
        moving = true;
        return v;
    }

    private void focusRing(Canvas c, RectF box, float radius, boolean on) {
        if (!on) return;
        boolean compact = Math.min(box.width(), box.height()) <= 92f;
        float pad = theme.ringStyle == Themes.RING_MAT ? (compact ? 4.2f : 7f) : (compact ? 2.4f : 4f);
        ringTarget.set(box.left - pad, box.top - pad, box.right + pad, box.bottom + pad);
        ringRadius = radius + (theme.ringStyle == Themes.RING_SHARP ? 0f : pad * 0.7f);
        ringWanted = true;
        ringFill = false;
    }

    private void stepRing() {
        if (ringSnap) {
            ringCur.set(ringTarget);
            ringSnap = false;
            return;
        }
        ringCur.set(ease(ringCur.left, ringTarget.left, 0.35f), ease(ringCur.top, ringTarget.top, 0.35f),
            ease(ringCur.right, ringTarget.right, 0.35f), ease(ringCur.bottom, ringTarget.bottom, 0.35f));
    }

    private void drawSurfaceTexture(Canvas c, Screen s) {
        if (theme.surfaceStyle == Themes.SURF_GRID) {
            boolean quiet = s.kind != Kind.HOME && s.kind != Kind.SETTINGS && s.kind != Kind.ROULETTE;
            texturePaint.setAlpha(quiet ? 145 : 255);
            texturePaint.setShader(dmgGrid);
            c.drawRect(0, 0, W, H, texturePaint);
            texturePaint.setShader(null);
            texturePaint.setAlpha(255);
        } else if (theme.surfaceStyle == Themes.SURF_PAPER) {
            texturePaint.setShader(paperGrain);
            c.drawRect(0, 0, W, H, texturePaint);
            texturePaint.setShader(null);
        } else if (theme.surfaceStyle == Themes.SURF_SCANLINE) {
            texturePaint.setShader(scanlineGrid);
            c.drawRect(0, 0, W, H, texturePaint);
            texturePaint.setShader(null);
        } else if (theme.surfaceStyle == Themes.SURF_GLASS) {
            texturePaint.setShader(glassSheen);
            c.drawRect(0, 0, W, H, texturePaint);
            texturePaint.setShader(null);
        }
    }

    private float capRadius() {
        return theme.ringStyle == Themes.RING_SHARP ? 2f
            : (theme.ringStyle == Themes.RING_BRACKETS || theme.ringStyle == Themes.RING_TALLY) ? 4f
            : Math.min(14f, theme.tileRadius);
    }

    private float tallyReserve(boolean on) {
        return (on && theme.ringStyle == Themes.RING_TALLY) ? 20f : 0f;
    }

    private void drawRing(Canvas c) {
        stepRing();
        boolean compact = Math.min(ringCur.width(), ringCur.height()) <= 96f;
        p.setStyle(Paint.Style.STROKE);
        p.setColor(cFocus());
        if (theme.ringStyle == Themes.RING_BRACKETS) {
            // Precision corner viewfinder brackets (Braun / Field 01).
            float leg = Math.min(compact ? 11f : 22f, Math.min(ringCur.width(), ringCur.height()) * 0.24f);
            float pad = compact ? 0.5f : 2f;
            float l = ringCur.left - pad, t = ringCur.top - pad, ri = ringCur.right + pad, b = ringCur.bottom + pad;
            p.setStrokeWidth(compact ? 2.6f : 3.4f);
            p.setStrokeCap(Paint.Cap.SQUARE);
            c.drawLine(l, t + leg, l, t, p);
            c.drawLine(l, t, l + leg, t, p);
            c.drawLine(ri - leg, t, ri, t, p);
            c.drawLine(ri, t, ri, t + leg, p);
            c.drawLine(l, b - leg, l, b, p);
            c.drawLine(l, b, l + leg, b, p);
            c.drawLine(ri - leg, b, ri, b, p);
            c.drawLine(ri, b - leg, ri, b, p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        if (theme.ringStyle == Themes.RING_MAT) {
            // Museum archival double-rule frame with clean breathing room around the artwork.
            p.setStrokeWidth(compact ? 2.0f : 2.4f);
            c.drawRoundRect(ringCur, ringRadius, ringRadius, p);
            float inset = compact ? 2.6f : 4.4f;
            RectF inner = new RectF(ringCur.left + inset, ringCur.top + inset, ringCur.right - inset, ringCur.bottom - inset);
            int mi = cMatInner();
            p.setStrokeWidth(theme.surfaceStyle == Themes.SURF_NONE ? (compact ? 1.5f : 2.0f) : 1.15f);
            p.setColor((mi >>> 24) > 8 ? mi : cBorderStrong());
            c.drawRoundRect(inner, Math.max(1.5f, ringRadius - inset * 0.8f), Math.max(1.5f, ringRadius - inset * 0.8f), p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        if (theme.ringStyle == Themes.RING_TALLY) {
            // Broadcast studio monitor safe-area frame with distinct crimson ON-AIR tally LED.
            p.setStrokeWidth(compact ? 2.0f : 2.5f);
            c.drawRoundRect(ringCur, ringRadius, ringRadius, p);
            float my = ringCur.centerY();
            float tickOut = compact ? 2.2f : 5f;
            p.setStrokeWidth(compact ? 2.0f : 2.5f);
            c.drawLine(ringCur.left - tickOut, my, ringCur.left + 3.5f, my, p);
            c.drawLine(ringCur.right - 3.5f, my, ringCur.right + tickOut, my, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFE8322A);
            p.setShadowLayer(compact ? 6f : 11f, 0, 0, 0xCCE8322A);
            c.drawCircle(ringCur.right - 1f, ringCur.top + 1f, compact ? 3.6f : 4.8f, p);
            p.clearShadowLayer();
            return;
        }
        if (theme.ringStyle == Themes.RING_SHARP) {
            // Crisp hard-edge hardware LCD cursor (zero soft glow).
            p.setStrokeWidth(compact ? 2.4f : 3.2f);
            c.drawRoundRect(ringCur, 2f, 2f, p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        // Default OLED Glass ring with soft cover-tinted halo (only on game-cover screens, plus bevel highlight on Midnight).
        p.setStrokeWidth(compact ? 2.4f : 3.2f);
        int bv = cBevel();
        if (!theme.light) {
            int aura = (bv >>> 24) > 12 ? 0x7A7CC8FF : 0x48FFFFFF;
            Screen curScreen = stack.isEmpty() ? null : stack.get(stack.size() - 1);
            boolean coverScreen = curScreen != null && (curScreen.kind == Kind.HOME || curScreen.kind == Kind.SYSTEM
                || curScreen.kind == Kind.ROULETTE);
            if (coverScreen && (bv >>> 24) <= 12 && ambientKey != null && coverAccent.containsKey(ambientKey)) {
                aura = (0x78 << 24) | (coverAccent.get(ambientKey) & 0x00FFFFFF);
            }
            if (!(curScreen != null && curScreen.kind == Kind.DETAILS)) {
                p.setShadowLayer(compact ? 10 : 16, 0, 0, aura);
            }
        }
        c.drawRoundRect(ringCur, ringRadius, ringRadius, p);
        p.clearShadowLayer();
        if ((bv >>> 24) > 12) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(bv);
            c.drawRect(ringCur.left + ringRadius, ringCur.top + 1.6f, ringCur.right - ringRadius, ringCur.top + 2.9f, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private void focusFill(Canvas c, RectF box, int color) {
        float tr = Math.min(11f, theme.tileRadius);
        ringTarget.set(box);
        ringRadius = tr;
        ringWanted = true;
        ringFill = true;
        stepRing();
        p.setColor(color);
        c.drawRoundRect(ringCur, tr, tr, p);
        int bv = cBevel();
        if ((bv >>> 24) > 12) {
            p.setColor(bv);
            c.drawRect(ringCur.left + tr, ringCur.top + 1f, ringCur.right - tr, ringCur.top + 2.5f, p);
        }
        p.setStyle(Paint.Style.STROKE);
        if (theme.ringStyle == Themes.RING_BRACKETS) {
            // Subtle structural border + signature 4-corner viewfinder brackets on every row.
            p.setStrokeWidth(1.1f);
            p.setColor(cBorder());
            c.drawRoundRect(ringCur, tr, tr, p);
            float leg = 9f;
            float l = ringCur.left + 1.5f, t = ringCur.top + 1.5f, ri = ringCur.right - 1.5f, b = ringCur.bottom - 1.5f;
            p.setStrokeWidth(2.6f);
            p.setStrokeCap(Paint.Cap.SQUARE);
            p.setColor(cFocus());
            c.drawLine(l, t + leg, l, t, p);
            c.drawLine(l, t, l + leg, t, p);
            c.drawLine(ri - leg, t, ri, t, p);
            c.drawLine(ri, t, ri, t + leg, p);
            c.drawLine(l, b - leg, l, b, p);
            c.drawLine(l, b, l + leg, b, p);
            c.drawLine(ri - leg, b, ri, b, p);
            c.drawLine(ri, b - leg, ri, b, p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        if (theme.ringStyle == Themes.RING_TALLY) {
            // Broadcast safe-area frame + midpoint ticks + crimson ON-AIR tally pip.
            p.setStrokeWidth(1.8f);
            p.setColor(cFocus());
            c.drawRoundRect(ringCur, tr, tr, p);
            float my = ringCur.centerY();
            c.drawLine(ringCur.left - 3f, my, ringCur.left + 3.5f, my, p);
            c.drawLine(ringCur.right - 3.5f, my, ringCur.right + 3f, my, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFE8322A);
            c.drawCircle(ringCur.right - 14f, my, 4.0f, p);
            return;
        }
        if (theme.ringStyle == Themes.RING_SHARP || theme.ringStyle == Themes.RING_MAT) {
            p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 2.4f : 1.8f);
            p.setColor(cFocus());
            c.drawRoundRect(ringCur, tr, tr, p);
            if (theme.ringStyle == Themes.RING_MAT) {
                RectF inner = new RectF(ringCur.left + 3.4f, ringCur.top + 3.4f, ringCur.right - 3.4f, ringCur.bottom - 3.4f);
                int mi = cMatInner();
                p.setStrokeWidth(theme.surfaceStyle == Themes.SURF_NONE ? 1.6f : 1.05f);
                p.setColor((mi >>> 24) > 8 ? mi : cBorderStrong());
                c.drawRoundRect(inner, Math.max(1.5f, tr - 2.8f), Math.max(1.5f, tr - 2.8f), p);
            }
            p.setStyle(Paint.Style.FILL);
            return;
        }
        // RING_GLOW (OLED Noir & PS2 Midnight): crisp perimeter ring echoing Home focus + subtle left accent.
        p.setStrokeWidth(1.6f);
        p.setColor(((bv >>> 24) > 12 ? 0xCC : 0xB8) << 24 | (cFocus() & 0x00FFFFFF));
        c.drawRoundRect(ringCur, tr, tr, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(cFocus());
        c.drawRoundRect(new RectF(ringCur.left + 4, ringCur.top + 11, ringCur.left + 7.5f, ringCur.bottom - 11),
            Math.min(2f, tr), Math.min(2f, tr), p);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, boolean strong, float maxW) {
        p.setTypeface(strong ? bold : sans);
        p.setTextSize(size);
        p.setColor(color);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(fit(s, maxW), x, y, p);
    }

    private String fit(String s, float maxW) {
        if (s == null) return "";
        if (maxW <= 0 || p.measureText(s) <= maxW) return s;
        int n = p.breakText(s, true, maxW - p.measureText("…"), null);
        return s.substring(0, Math.max(0, n)).trim() + "…";
    }

    private String fitTail(String s, float maxW) {
        if (s == null) return "";
        if (maxW <= 0 || p.measureText(s) <= maxW) return s;
        int n = p.breakText(s, false, maxW - p.measureText("…"), null);
        return "…" + s.substring(Math.max(0, s.length() - n));
    }

    private float para(Canvas c, String s, float x, float y, float size, int color, float maxW, int maxLines) {
        p.setTypeface(sans);
        return drawWrapped(c, s, x, y, size, color, maxW, maxLines);
    }

    private float drawWrapped(Canvas c, String s, float x, float y, float size, int color, float maxW, int maxLines) {
        p.setTextSize(size);
        p.setColor(color);
        int lines = 0;
        for (String block : s.split("\n")) {
            String rest = block;
            while (!rest.isEmpty() && lines < maxLines) {
                int n = p.breakText(rest, true, maxW, null);
                if (n < rest.length()) {
                    int sp = rest.lastIndexOf(' ', n);
                    if (sp > 0) n = sp;
                }
                String line = rest.substring(0, n).trim();
                rest = rest.substring(n).trim();
                if (lines == maxLines - 1 && !rest.isEmpty()) line = fit(line + " " + rest, maxW);
                c.drawText(line, x, y, p);
                y += size * 1.35f;
                lines++;
            }
        }
        return y;
    }

    private void header(Canvas c, String left) { header(c, left, null); }

    private void header(Canvas c, String left, String systemMark) {
        float x = 64;
        if (systemMark != null && !systemMark.isEmpty()) {
            p.setColor(cQuiet());
            if (PlatformMarks.draw(c, systemMark, x, 50, 30, 22, 0f, p)) x += 40;
        }
        if (left != null && !left.isEmpty()) {
            p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.05f);
            metaText(c, left.toUpperCase(Locale.ROOT), x, 68, 20, cQuiet(), true, 820 - x);
            p.setLetterSpacing(0f);
        }
    }

    private String refreshClock() {
        boolean is24 = host.prefs() != null && host.prefs().clock24h;
        long min = System.currentTimeMillis() / 60000L;
        if (min != clockMinute || is24 != clock24hUsed) {
            clockMinute = min;
            clock24hUsed = is24;
            clockCal.setTimeInMillis(min * 60000L);
            clockStr = Prefs.formatClock(clockCal.get(Calendar.HOUR_OF_DAY), clockCal.get(Calendar.MINUTE), is24);
        }
        return clockStr;
    }

    /** Draws a crisp monochrome vector lightning bolt centered at (cx, cy) with height h. */
    private void drawBolt(Canvas c, float cx, float cy, float h, int color, int alpha) {
        float w = h * 0.58f;
        float top = cy - h * 0.5f, bot = cy + h * 0.5f;
        boltPath.reset();
        boltPath.moveTo(cx + w * 0.14f, top);
        boltPath.lineTo(cx - w * 0.48f, cy + h * 0.06f);
        boltPath.lineTo(cx - w * 0.02f, cy + h * 0.06f);
        boltPath.lineTo(cx - w * 0.16f, bot);
        boltPath.lineTo(cx + w * 0.48f, cy - h * 0.06f);
        boltPath.lineTo(cx + w * 0.02f, cy - h * 0.06f);
        boltPath.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha(alpha);
        c.drawPath(boltPath, p);
        p.setAlpha(255);
    }

    private void drawStatusCluster(Canvas c) {
        float x = W - 64;
        boolean showPct = host.prefs() == null || host.prefs().showBatteryPct;
        p.setFontFeatureSettings("tnum");
        if (battery >= 0) {
            int tint = battery < 20 && !charging ? cWarn() : cQuiet();
            float bw = 38, bh = 18, by = 68 - 16;
            r.set(x - bw, by, x, by + bh);
            float batR = Math.min(4.5f, theme.cardRadius);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.8f);
            p.setColor(tint);
            c.drawRoundRect(r, batR, batR, p);
            p.setStyle(Paint.Style.FILL);
            c.drawRoundRect(new RectF(x + 2, by + 5.5f, x + 4.5f, by + bh - 5.5f), 1, 1, p);
            float fillW = Math.max(2, (bw - 7) * battery / 100f);
            c.drawRoundRect(new RectF(r.left + 3.5f, r.top + 3.5f, r.left + 3.5f + fillW, r.bottom - 3.5f), Math.min(2f, batR), Math.min(2f, batR), p);
            if (showPct) {
                String pct = battery + "%";
                p.setTextSize(theme.monoMeta ? 18.4f : 20f);
                p.setTypeface(theme.monoMeta ? mono : medium);
                x -= bw + 11 + p.measureText(pct);
                p.setColor(tint);
                c.drawText(pct, x, 68, p);
                if (charging) {
                    drawBolt(c, x - 11f, by + bh * 0.5f, 15f, tint, 255);
                    x -= 22f;
                }
                x -= 24;
            } else {
                x -= bw + (charging ? 26 : 20);
                if (charging) {
                    drawBolt(c, x + 10f, by + bh * 0.5f, 15f, tint, 255);
                    x -= 12;
                }
            }
        }
        String clk = refreshClock();
        p.setTextSize(theme.monoMeta ? 19.5f : 21f);
        p.setTypeface(theme.monoMeta ? monoBold : bold);
        p.setColor(cInk());
        c.drawText(clk, x - p.measureText(clk), 68, p);
        p.setFontFeatureSettings(null);
    }

    private void titleText(Canvas c, String s, float x, float y, float size, int color, float maxW) {
        p.setTextSize(size);
        p.setTypeface(theme.serifTitles ? serifBold : heavy);
        p.setColor(color);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(maxW > 0 ? fit(s, maxW) : s, x, y, p);
    }

    private void metaText(Canvas c, String s, float x, float y, float size, int color, boolean isBold, float maxW) {
        p.setTextSize(theme.monoMeta ? size * 0.92f : size);
        p.setTypeface(theme.monoMeta ? (isBold ? monoBold : mono) : (isBold ? bold : sans));
        p.setColor(color);
        p.setTextAlign(Paint.Align.LEFT);
        c.drawText(maxW > 0 ? fit(s, maxW) : s, x, y, p);
    }

    private void hints(Canvas c, String... pairs) {
        float x = 64, y = H - 38;
        int capBg = theme.light ? 0x10000000 : 0x14FFFFFF;
        int capStroke = theme.light ? 0x55000000 : 0x66A8ACB2;
        float capR = capRadius();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String key = pairs[i], label = pairs[i + 1];
            p.setTextSize(theme.monoMeta ? 14.5f : 15.5f);
            p.setTypeface(theme.monoMeta ? monoBold : heavy);
            float kw = key.length() == 1 ? 28 : p.measureText(key) + 18;
            RectF cap = new RectF(x, y - 21, x + kw, y + 7);
            p.setColor(capBg);
            c.drawRoundRect(cap, capR, capR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(capStroke);
            c.drawRoundRect(cap, capR, capR, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(theme.monoMeta ? 14.5f : 15.5f);
            p.setTypeface(theme.monoMeta ? monoBold : heavy);
            p.setColor(cInk());
            c.drawText(key, cap.centerX() - p.measureText(key) / 2, y - 2, p);
            p.setTextSize(theme.monoMeta ? 17.5f : 19f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            p.setColor(cQuiet());
            c.drawText(label, cap.right + 10, y, p);
            x = cap.right + 10 + p.measureText(label) + 28;
        }
    }

    private float drawDot(Canvas c, float x, float baselineY, int dotColor) {
        p.setColor(dotColor);
        c.drawCircle(x + 5, baselineY - 7, 4.8f, p);
        return x + 18;
    }

    private void drawTileGlyph(Canvas c, String id, float x, float y, float size, int color) {
        p.setColor(color);
        if ("@all".equals(id)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.6f);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawCircle(x + size * 0.42f, y + size * 0.42f, size * 0.30f, p);
            c.drawLine(x + size * 0.64f, y + size * 0.64f, x + size * 0.88f, y + size * 0.88f, p);
            p.setStyle(Paint.Style.FILL);
        } else if ("@collections".equals(id)) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f);
            p.setStrokeJoin(Paint.Join.ROUND);
            bookmarkPath.reset();
            bookmarkPath.moveTo(x + size * 0.22f, y + size * 0.12f);
            bookmarkPath.lineTo(x + size * 0.78f, y + size * 0.12f);
            bookmarkPath.lineTo(x + size * 0.78f, y + size * 0.88f);
            bookmarkPath.lineTo(x + size * 0.50f, y + size * 0.68f);
            bookmarkPath.lineTo(x + size * 0.22f, y + size * 0.88f);
            bookmarkPath.close();
            c.drawPath(bookmarkPath, p);
            p.setStyle(Paint.Style.FILL);
        } else if ("@apps".equals(id)) {
            float cell = size * 0.34f, gap = size * 0.14f, x0 = x + size * 0.08f, y0 = y + size * 0.08f;
            for (int rIdx = 0; rIdx < 2; rIdx++) {
                for (int cIdx = 0; cIdx < 2; cIdx++) {
                    float cx = x0 + cIdx * (cell + gap), cy = y0 + rIdx * (cell + gap);
                    c.drawRoundRect(new RectF(cx, cy, cx + cell, cy + cell), 2.5f, 2.5f, p);
                }
            }
        } else {
            PlatformMarks.draw(c, id, x, y, size * 1.45f, size, 0f, p);
        }
    }

    // ------------------------------------------------------------------ artwork, 3D box flip & gyro foil

    private static final int WASH = -1;

    private File resolveArtFile(Catalogue.Game g) {
        String path = g.boxArt();
        if (path != null && !path.isEmpty() && library != null) {
            File declared = path.startsWith("/") ? new File(path) : new File(library.artDir(), path);
            if (declared.isFile()) return declared;
        }
        File fetched = ArtFetcher.existingCachedArt(host.boxartDir(), g);
        if (fetched != null) return fetched;
        if (path != null && !path.isEmpty() && library != null) {
            return path.startsWith("/") ? new File(path) : new File(library.artDir(), path);
        }
        return null;
    }

    /** Extracts a tasteful mid-vibrant chromatic accent from a decoded cover (runs off UI thread). */
    private static int extractAccent(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0) return 0xFFFFFFFF;
        float[] hsv = new float[3];
        float bestScore = -1f;
        int bestColor = 0xFFEAECEF;
        int sx = Math.max(1, w / 16), sy = Math.max(1, h / 16);
        for (int y = sy / 2; y < h; y += sy) {
            for (int x = sx / 2; x < w; x += sx) {
                int px = b.getPixel(x, y);
                Color.colorToHSV(px, hsv);
                // Prefer vivid chromatic hues, avoiding washed-out greys or near-blacks.
                if (hsv[1] < 0.25f || hsv[2] < 0.25f) continue;
                float score = hsv[1] * 1.4f + hsv[2] * 0.6f;
                if (score > bestScore) {
                    bestScore = score;
                    hsv[1] = Math.min(0.75f, Math.max(0.45f, hsv[1]));
                    hsv[2] = Math.min(0.95f, Math.max(0.76f, hsv[2]));
                    bestColor = Color.HSVToColor(hsv);
                }
            }
        }
        return bestColor;
    }

    private Bitmap cover(Catalogue.Game g, int targetW) {
        if (library == null || g.isApp()) return null;
        final int bucket = targetW == WASH ? 64 : Math.max(128, ((targetW + 127) / 128) * 128);
        final String artTag = g.boxArt().isEmpty() ? "auto" : g.boxArt();
        final String key = g.editionId() + "|" + artTag + "@" + (targetW == WASH ? "wash2" : bucket);
        lastKey = key;
        Bitmap b = art.get(key);
        if (b != null || failed.contains(key) || !decoding.add(key)) return b;
        final int want = bucket;
        final boolean wash = targetW == WASH;
        decoder.execute(() -> {
            final File f = resolveArtFile(g);
            Bitmap out = null;
            int accent = 0;
            if (f != null && f.isFile()) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(f.getPath(), o);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= want) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                out = BitmapFactory.decodeFile(f.getPath(), o);
                if (out != null && !wash) accent = extractAccent(out);
                if (out != null && wash) {
                    int th = Math.max(8, 12 * out.getHeight() / Math.max(1, out.getWidth()));
                    Bitmap tiny = Bitmap.createScaledBitmap(out, 12, th, true);
                    Bitmap mid = Bitmap.createScaledBitmap(tiny, 40, Math.max(24, 40 * th / 12), true);
                    out = Bitmap.createScaledBitmap(mid, 256, Math.max(160, 256 * mid.getHeight() / 40), true);
                }
            }
            final Bitmap done = out;
            final int doneAccent = accent;
            post(() -> {
                if (destroyed) return;
                decoding.remove(key);
                if (done == null) {
                    failed.add(key);
                    android.util.Log.w("Nova", "cover not decoded: " + f);
                } else {
                    art.put(key, done);
                    landedAt.put(key, SystemClock.uptimeMillis());
                    if (!wash) {
                        shape.put(g.editionId(), new float[] {done.getWidth(), done.getHeight()});
                        if (doneAccent != 0) coverAccent.put(g.editionId(), doneAccent);
                    }
                }
                invalidate();
            });
        });
        return null;
    }

    private String lastKey;
    private String lastReportedFocusId = "";
    private boolean lastReportedCurtain;

    private void syncFocusReport(Screen s) {
        boolean curt = isCurtainActive();
        Catalogue.Game g = null;
        if (s != null) {
            if (s.kind == Kind.DETAILS && s.game != null) g = s.game;
            else if (s.kind == Kind.ROULETTE && !roulettePool.isEmpty()) g = roulettePool.get(rouletteIdx % roulettePool.size());
            else if (s.focus >= 0 && s.focus < nodes.size()) g = nodes.get(s.focus).game;
        }
        String gid = g != null ? g.editionId() : "";
        if (curt != lastReportedCurtain || !gid.equals(lastReportedFocusId)) {
            lastReportedCurtain = curt;
            lastReportedFocusId = gid;
            host.onFocusChanged(g, curt);
        }
    }

    private float landed() {
        Long at = landedAt.get(lastKey);
        if (at == null) return 1;
        float t = (SystemClock.uptimeMillis() - at) / 150f;
        if (t >= 1) {
            landedAt.remove(lastKey);
            return 1;
        }
        moving = true;
        return t;
    }

    private float rawAspect(Catalogue.Game g) {
        float[] wh = shape.get(g.editionId());
        if (wh == null && library != null && !g.isApp() && decoding.add("shape:" + g.editionId())) {
            final String id = g.editionId();
            decoder.execute(() -> {
                final File f = resolveArtFile(g);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                if (f != null && f.isFile()) BitmapFactory.decodeFile(f.getPath(), o);
                final float[] got = o.outWidth > 0 ? new float[] {o.outWidth, o.outHeight} : new float[] {3, 4};
                post(() -> {
                    if (destroyed) return;
                    decoding.remove("shape:" + id);
                    if (!shape.containsKey(id)) shape.put(id, got);
                    invalidate();
                });
            });
        }
        return wh == null || wh[1] <= 0 ? 0.75f : wh[0] / wh[1];
    }

    private float aspect(Catalogue.Game g) {
        return Math.max(0.62f, Math.min(2.2f, rawAspect(g)));
    }

    /** Loads real RetroArch last-frame thumbnail & optional local pamphlet off the UI thread. */
    private void ensureBackLoaded(final Catalogue.Game g) {
        final String key = g.noteKey();
        if (backCache.containsKey(key) || !backLoading.add(key)) return;
        final List<String> bases = new ArrayList<>();
        if (library != null) {
            for (Catalogue.Game d : library.discs(g)) {
                String b = LastFrame.basename(d.file());
                if (!b.isEmpty()) bases.add(b);
            }
        }
        if (bases.isEmpty()) {
            String b = LastFrame.basename(g.file());
            if (!b.isEmpty()) bases.add(b);
        }
        final List<File> states = host.stateDirs();
        final List<File> shots = host.screenshotDirs();
        final File manuals = host.manualsDir();
        final String romPath = g.file();
        final String title = g.setTitle();
        decoder.execute(() -> {
            BackInfo info = new BackInfo();
            List<LastFrame.Found> foundList = LastFrame.findAll(bases, states, shots, 5);
            for (LastFrame.Found found : foundList) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(found.image.getPath(), o);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= 480) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap bmp = BitmapFactory.decodeFile(found.image.getPath(), o);
                if (bmp != null) {
                    info.frames.add(bmp);
                    info.frameSources.add(found.source);
                    info.frameIsState.add(found.isState);
                    info.frameAutoState.add(found.isAutoState);
                    info.frameSlots.add(found.stateSlot);
                }
            }
            info.manual = LastFrame.readManual(manuals, key, romPath, title);
            post(() -> {
                if (destroyed) return;
                backLoading.remove(key);
                backCache.put(key, info);
                invalidate();
            });
        });
    }

    private static final int[] SYSTEM_TINTS = {0xFF344464, 0xFF56374B, 0xFF355444, 0xFF5A4830, 0xFF3B3D58, 0xFF563632, 0xFF2E4E56};

    private void drawCard(Canvas c, Catalogue.Game g, RectF box, float radius, int alpha) {
        int bandFill;
        int bandInk;
        if (theme.ringStyle == Themes.RING_SHARP) {
            // Preserve Pocket DMG's monochrome four-green LCD palette on no-art cartridge cards.
            bandFill = cInk();
            bandInk = cGround();
        } else if (theme.light) {
            bandFill = cRaised();
            bandInk = cInk();
        } else {
            bandFill = SYSTEM_TINTS[(g.systemId().hashCode() & 0x7FFFFFFF) % SYSTEM_TINTS.length];
            bandInk = 0xFFF0F1F2;
        }
        String mediaKind = g.isApp() ? "APP" : Prefs.archivePrefix(g.systemId());
        String sysLabel = g.isApp() ? "ANDROID" : (library != null ? library.shortName(g.systemId()).toUpperCase(Locale.ROOT) : g.systemId().toUpperCase(Locale.ROOT));

        // Base physical casing body
        p.setColor(cSlab());
        p.setAlpha(alpha);
        c.drawRoundRect(box, radius, radius, p);

        if ("DISC".equals(mediaKind)) {
            // Optical jewel-case / DVD spine layout: left vertical console spine + subtle disc hub watermark.
            float spineW = Math.max(24f, Math.min(34f, box.width() * 0.13f));
            p.setColor(bandFill);
            p.setAlpha(alpha);
            c.save();
            c.clipRect(box.left, box.top, box.left + spineW, box.bottom);
            c.drawRoundRect(box, radius, radius, p);
            c.restore();
            // Spine seam divider
            p.setColor(cBorderStrong());
            p.setAlpha(alpha);
            c.drawRect(box.left + spineW, box.top + 4f, box.left + spineW + 1.2f, box.bottom - 4f, p);
            // Subtle concentric optical disc watermark in lower-right quadrant
            float discR = Math.min(box.width(), box.height()) * 0.24f;
            float dcx = box.right - discR * 0.65f, dcy = box.bottom - discR * 0.65f;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f);
            p.setColor(cBorderStrong());
            p.setAlpha(Math.round(alpha * 0.55f));
            c.save();
            clip.reset();
            clip.addRoundRect(box, radius, radius, Path.Direction.CW);
            c.clipPath(clip);
            c.drawCircle(dcx, dcy, discR, p);
            c.drawCircle(dcx, dcy, discR * 0.34f, p);
            c.drawCircle(dcx, dcy, discR * 0.14f, p);
            c.restore();
            p.setStyle(Paint.Style.FILL);
            // System badge + crisp edition title to the right of the spine
            float tx = box.left + spineW + 14f;
            float tw = box.right - tx - 14f;
            p.setAlpha(alpha);
            metaText(c, sysLabel, tx, box.top + 30f, 13.5f, cQuiet(), true, tw);
            p.setColor(cBorder());
            p.setAlpha(alpha);
            c.drawRect(tx, box.top + 40f, box.right - 14f, box.top + 41.2f, p);
            float size = Math.max(19f, Math.min(29f, tw / 7.5f));
            p.setTypeface(theme.serifTitles ? serifBold : heavy);
            p.setAlpha(alpha);
            drawWrapped(c, g.setTitle(), tx, box.top + 48f + size, size, cInk(), tw, 5);
            String rel = g.get("release");
            String yr = (rel != null && rel.length() >= 4) ? rel.substring(0, 4) : "";
            metaText(c, yr.isEmpty() ? "OPTICAL DISC" : ("DISC · " + yr), tx, box.bottom - 14f, 11.5f, cFaint(), true, tw);
        } else {
            // Tactile physical cartridge / app card: molded grip ribs + recessed sticker label plaque.
            float bandH = Math.min(52f, box.height() * 0.17f);
            p.setColor(bandFill);
            p.setAlpha(alpha);
            c.save();
            c.clipRect(box.left, box.top, box.right, box.top + bandH);
            c.drawRoundRect(box, radius, radius, p);
            c.restore();
            if ("CART".equals(mediaKind)) {
                // Molded cartridge top grip ribs (classic SNES / GB / N64 industrial detail)
                p.setColor(bandInk);
                p.setAlpha(Math.round(alpha * 0.22f));
                for (int ri = 0; ri < 3; ri++) {
                    float ry = box.top + 7f + ri * 4.2f;
                    c.drawRect(box.right - 46f, ry, box.right - 14f, ry + 1.5f, p);
                }
            }
            if ("famicom".equals(theme.id)) {
                p.setColor(0xBB7F1A2B);
                p.setAlpha(alpha);
                c.drawRect(box.left + 8f, box.top + bandH - 3f, box.right - 8f, box.top + bandH - 1.2f, p);
                p.setColor(cMatInner());
                p.setAlpha(alpha);
                c.drawRect(box.left + 8f, box.top + bandH - 0.2f, box.right - 8f, box.top + bandH + 1f, p);
            }
            p.setAlpha(alpha);
            metaText(c, sysLabel, box.left + 16f, box.top + bandH - 15f, 14.5f, bandInk, true, box.width() - 68f);
            // Recessed label sticker plaque inside cartridge shell
            RectF sticker = new RectF(box.left + 12f, box.top + bandH + 10f, box.right - 12f, box.bottom - 12f);
            float sr = Math.max(2f, radius - 4f);
            p.setColor(theme.light ? cGround() : cGround());
            p.setAlpha(Math.round(alpha * (theme.ringStyle == Themes.RING_SHARP ? 0.55f : 0.42f)));
            c.drawRoundRect(sticker, sr, sr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.0f);
            p.setColor(cBorder());
            p.setAlpha(alpha);
            c.drawRoundRect(sticker, sr, sr, p);
            p.setStyle(Paint.Style.FILL);
            float size = Math.max(19f, Math.min(30f, sticker.width() / 7.8f));
            p.setTypeface(theme.serifTitles ? serifBold : heavy);
            p.setAlpha(alpha);
            drawWrapped(c, g.setTitle(), sticker.left + 12f, sticker.top + size + 12f, size, cInk(), sticker.width() - 24f, 5);
            String rel = g.get("release");
            String yr = (rel != null && rel.length() >= 4) ? rel.substring(0, 4) : "";
            String foot = "APP".equals(mediaKind) ? "ANDROID APP" : (yr.isEmpty() ? (mediaKind + " · " + sysLabel) : (mediaKind + " · " + yr));
            metaText(c, foot, sticker.left + 12f, sticker.bottom - 12f, 11.5f, cFaint(), true, sticker.width() - 24f);
        }

        // Outer shell border
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 1.5f : 1.1f);
        p.setColor(cBorder());
        p.setAlpha(alpha);
        c.drawRoundRect(box, radius, radius, p);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    private RectF drawCover(Canvas c, Catalogue.Game g, RectF box, boolean centerX) {
        return drawCover(c, g, box, centerX, false, false);
    }

    private RectF drawCover(Canvas c, Catalogue.Game g, RectF box, boolean centerX, boolean allowFoil, boolean allowFlip) {
        float a = Math.max(0.4f, Math.min(3.0f, rawAspect(g)));
        float w = Math.min(box.width(), box.height() * a), h = w / a;
        float left = centerX ? box.centerX() - w / 2 : box.left;
        RectF fit = new RectF(left, box.top, left + w, box.top + h);
        float cr = theme.cardRadius;
        p.setColor(cGround());
        if (theme.ringStyle != Themes.RING_SHARP) {
            p.setShadowLayer(24, allowFoil ? -tiltX * 5 : 0, 12 + (allowFoil ? -tiltY * 3 : 0), theme.light ? 0x36000000 : 0x9A000000);
        }
        c.drawRoundRect(fit, cr, cr, p);
        p.clearShadowLayer();
        boolean flipped = allowFlip && g.editionId().equals(flipKey) && flipAnim > 0.004f;
        if (flipped) {
            drawFlippedCover(c, g, fit, cr, (int) (w * scale), 1f, allowFoil);
        } else {
            drawArt(c, g, fit, cr, (int) (w * scale), 1f, true);
            if (allowFoil) drawFoilSheen(c, g, fit, cr);
        }
        return fit;
    }

    /** True 3D perspective flip with extruded physical case thickness, showing Last Frame & note on the back. */
    private void drawFlippedCover(Canvas c, Catalogue.Game g, RectF rect, float radius, int decodeW, float opacity, boolean foil) {
        float angle = flipAnim * 180f;
        boolean backSide = angle > 90f;
        float rotY = backSide ? angle - 180f : angle;
        float sinA = (float) Math.sin(Math.toRadians(angle));

        // Console-authentic extruded physical spine edge while turning through 3D space.
        if (sinA > 0.08f) {
            String sid = g.systemId();
            float maxThick;
            int spineColor;
            if ("psx".equals(sid) || "dreamcast".equals(sid) || "saturn".equals(sid)) {
                maxThick = 9.5f;
                spineColor = theme.light ? 0xFFB8BDC4 : 0xFFDDE2E8; // jewel-case acrylic hinge
            } else if ("ps2".equals(sid) || "gc".equals(sid) || "wii".equals(sid) || "psp".equals(sid)) {
                maxThick = 13f;
                spineColor = 0xFF282E38; // glossy DVD keep-case spine
            } else if ("gbc".equals(sid) || "gb".equals(sid) || "gba".equals(sid) || "nds".equals(sid)) {
                maxThick = 10f;
                spineColor = 0xFF475046; // compact handheld cartridge edge
            } else {
                maxThick = 14f;
                spineColor = 0xFF565B64; // matte home-console cartridge shell
            }
            float thick = maxThick * sinA;
            c.save();
            cam.save();
            cam.setLocation(0, 0, -16);
            cam.rotateY(rotY);
            cam.getMatrix(mat);
            cam.restore();
            mat.preTranslate(-rect.centerX(), -rect.centerY());
            mat.postTranslate(rect.centerX() + (backSide ? -thick : thick), rect.centerY());
            c.concat(mat);
            p.setColor(spineColor);
            c.drawRoundRect(rect, radius, radius, p);
            c.restore();
        }

        c.save();
        cam.save();
        cam.setLocation(0, 0, -16);
        cam.rotateY(rotY + (backSide ? orbitX * 26f : 0f));
        if (backSide && Math.abs(orbitY) > 0.01f) cam.rotateX(-orbitY * 18f);
        cam.getMatrix(mat);
        cam.restore();
        mat.preTranslate(-rect.centerX(), -rect.centerY());
        mat.postTranslate(rect.centerX(), rect.centerY());
        c.concat(mat);

        if (backSide) {
            drawBoxBack(c, g, rect, radius);
            if (Math.hypot(orbitX, orbitY) > 0.06f) {
                float sx = rect.centerX() + orbitX * rect.width() * 0.55f;
                float sy = rect.centerY() + orbitY * rect.height() * 0.45f;
                float span = rect.width() * 0.5f;
                clip.reset();
                clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                p.setShader(new LinearGradient(sx - span, sy - span * 0.6f, sx + span, sy + span * 0.6f,
                    new int[] {0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                c.drawRect(rect, p);
                p.setShader(null);
                c.restore();
            }
        } else {
            drawArt(c, g, rect, radius, decodeW, opacity, true);
            if (foil) drawFoilSheen(c, g, rect, radius);
        }

        float shade = sinA * 0.42f;
        if (shade > 0.02f) {
            p.setColor(0xFF000000);
            p.setAlpha((int) (255 * shade));
            c.drawRoundRect(rect, radius, radius, p);
            p.setAlpha(255);
        }
        c.restore();
    }

    /** Back of a physical memory cartridge/case: real RetroArch last frame, stopping note, pamphlet & specs. */
    private void drawBoxBack(Canvas c, Catalogue.Game g, RectF rect, float radius) {
        p.setColor(cSlab());
        c.drawRoundRect(rect, radius, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(cBorderStrong());
        c.drawRoundRect(rect, radius, radius, p);
        p.setStyle(Paint.Style.FILL);

        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);

        float pad = 16, x = rect.left + pad, mw = rect.width() - pad * 2, y = rect.top + pad;
        float boxR = Math.min(8f, theme.cardRadius);
        p.setColor(cQuiet());
        float hx = x;
        if (PlatformMarks.draw(c, g.systemId(), hx, y, 22, 16, 0f, p)) hx += 28;
        metaText(c, library != null ? library.shortName(g.systemId()).toUpperCase(Locale.ROOT) : g.systemId(), hx, y + 14, 16f, cQuiet(), true, mw - (hx - x));
        y += 28;

        BackInfo info = backCache.get(g.noteKey());
        if (info == null) ensureBackLoaded(g);

        if (info != null && !info.frames.isEmpty()) {
            // Native-aspect instant Polaroid print around real RetroArch / capture frames (zero stretch, zero HUD crop).
            int fCount = info.frames.size();
            int fIdx = Math.max(0, Math.min(backFrameIdx, fCount - 1));
            Bitmap activeFrame = info.frames.get(fIdx);
            String activeSrc = info.frameSources.get(fIdx);
            float innerW = mw - 12f;
            int bwPx = Math.max(1, activeFrame.getWidth());
            int bhPx = Math.max(1, activeFrame.getHeight());
            float fh = Math.min(rect.height() * 0.43f, innerW * bhPx / (float) bwPx);
            RectF polaroid = new RectF(x, y, x + mw, y + fh + 38f);
            p.setColor(theme.light ? 0xFFFBF8F2 : 0xFF23272F);
            c.drawRoundRect(polaroid, boxR, boxR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 1.5f : 1.15f);
            p.setColor(theme.light ? cBorderStrong() : 0x48FFFFFF);
            c.drawRoundRect(polaroid, boxR, boxR, p);
            p.setStyle(Paint.Style.FILL);
            RectF well = new RectF(polaroid.left + 6f, polaroid.top + 6f, polaroid.right - 6f, polaroid.top + 6f + fh);
            p.setColor(0xFF0A0B0D);
            c.drawRoundRect(well, Math.max(1f, boxR - 2f), Math.max(1f, boxR - 2f), p);
            // Fit full frame proportionally inside well (pillarboxed cleanly on wide landscape boxes).
            float drawW = Math.min(well.width(), well.height() * bwPx / (float) bhPx);
            float drawH = drawW * bhPx / (float) bwPx;
            RectF fr = new RectF(well.centerX() - drawW / 2f, well.centerY() - drawH / 2f,
                well.centerX() + drawW / 2f, well.centerY() + drawH / 2f);
            p.setAlpha(255);
            Path fp = new Path();
            fp.addRoundRect(well, Math.max(1f, boxR - 2f), Math.max(1f, boxR - 2f), Path.Direction.CW);
            c.save();
            c.clipPath(fp);
            c.drawBitmap(activeFrame, null, fr, p);
            c.restore();
            float capY = well.bottom + 24f;
            boolean isStateFrame = fIdx < info.frameIsState.size() && info.frameIsState.get(fIdx);
            String capBase = fCount > 1 ? (fIdx + 1) + "/" + fCount + " · " + activeSrc : activeSrc;
            String cap = capBase != null ? capBase : (isStateFrame ? "Save state" : "Captured frame");
            metaText(c, cap, well.left, capY, 15f, isStateFrame ? cOk() : cQuiet(), isStateFrame, mw - (fCount > 1 ? 66 : 16));
            if (fCount > 1) {
                float dx0 = polaroid.right - 8f - (fCount - 1) * 9f - 3f;
                for (int di = 0; di < fCount; di++) {
                    p.setColor(di == fIdx ? cFocus() : cFaint());
                    c.drawCircle(dx0 + di * 9f, capY - 4f, di == fIdx ? 2.8f : 1.8f, p);
                }
            }
            y = polaroid.bottom + 14f;
        } else {
            // Truthful hardware cartridge / disc archive label tailored to the active skin.
            String dev = join(g.get("developer"), g.get("genre"));
            String sizeStr = formatBytes(g.get("x-size-bytes"));
            String route = g.routeLabel();
            String specLine = join(route, sizeStr);
            float specH = (!dev.isEmpty() && !specLine.isEmpty()) ? Math.min(114f, rect.height() * 0.37f) : 76f;
            RectF spec = new RectF(x, y, x + mw, y + specH);
            p.setColor(cRaised());
            c.drawRoundRect(spec, boxR, boxR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 1.5f : 1.1f);
            p.setColor(cBorderStrong());
            c.drawRoundRect(spec, boxR, boxR, p);
            p.setStyle(Paint.Style.FILL);
            if (theme.ringStyle == Themes.RING_SHARP || theme.ringStyle == Themes.RING_BRACKETS) {
                // Machined corner registration pins.
                p.setColor(theme.ringStyle == Themes.RING_BRACKETS ? cFocus() : cFaint());
                float pin = 6f;
                c.drawCircle(spec.left + pin, spec.top + pin, 1.8f, p);
                c.drawCircle(spec.right - pin, spec.top + pin, 1.8f, p);
                c.drawCircle(spec.left + pin, spec.bottom - pin, 1.8f, p);
                c.drawCircle(spec.right - pin, spec.bottom - pin, 1.8f, p);
            } else if ("famicom".equals(theme.id)) {
                // Famicom burgundy + antique brass cartridge top rule.
                p.setColor(0xBB7F1A2B);
                c.drawRect(spec.left + 8f, spec.top + 6f, spec.right - 8f, spec.top + 7.6f, p);
                p.setColor(cMatInner());
                c.drawRect(spec.left + 8f, spec.top + 8.6f, spec.right - 8f, spec.top + 9.8f, p);
            } else if (theme.ringStyle == Themes.RING_TALLY) {
                p.setColor(0xFFE8322A);
                c.drawCircle(spec.right - 10f, spec.top + 11f, 2.8f, p);
            }
            String sysCode = (library != null ? library.shortName(g.systemId()) : g.systemId()).toUpperCase(Locale.ROOT);
            String rel = g.get("release");
            String year = (rel != null && rel.length() >= 4) ? rel.substring(0, 4) : rel;
            String mediaKind = Prefs.archivePrefix(g.systemId());
            String archiveHdr = mediaKind + " · " + sysCode + (year != null && !year.isEmpty() ? (" · " + year) : "");
            metaText(c, archiveHdr, spec.left + 12f, spec.top + 24f, 14f, cFaint(), true, spec.width() - 28f);
            float sy = spec.top + 48f;
            if (!dev.isEmpty()) sy = para(c, dev, spec.left + 12, sy, 16f, cInk(), spec.width() - 24, 2);
            if (!specLine.isEmpty() && sy < spec.bottom - 8) {
                p.setTypeface(theme.monoMeta ? mono : sans);
                drawWrapped(c, specLine, spec.left + 12, sy + 2, theme.monoMeta ? 14.5f : 15.5f, cQuiet(), spec.width() - 24, 2);
            }
            y = spec.bottom + 14f;
        }

        // Stopping note slip or optional local pamphlet text.
        Notebook.Note stop = host.notebook(g.noteKey()).stopping();
        if (stop != null && y < rect.bottom - 44) {
            metaText(c, "STOPPING NOTE", x, y + 12, 14f, cQuiet(), true, mw);
            y = para(c, stop.text.replace('\n', ' '), x, y + 32, 16.5f, cInk(), mw, Math.max(1, (int) ((rect.bottom - 40 - y) / 22)));
        } else if (info != null && info.manual != null && y < rect.bottom - 44) {
            metaText(c, "FIELD MANUAL", x, y + 12, 14f, cQuiet(), true, mw);
            y = para(c, info.manual, x, y + 32, 16f, cInk(), mw, Math.max(1, (int) ((rect.bottom - 40 - y) / 22)));
        } else if (y < rect.bottom - 44) {
            para(c, "No note yet. Press Start after play.", x, y + 16, 16f, cFaint(), mw, 2);
        }

        // Bottom completion double-bordered archival stamp or real play-time & session footer.
        Beaten.Stamp beatenStamp = host.beaten() != null ? host.beaten().get(g.editionId()) : null;
        long playMs = library != null ? library.totalPlayMs(g) : 0L;
        int runs = library != null ? library.starts(g) : 0;
        String tagShort = host.sessionTags() != null ? SessionTags.shortLabel(host.sessionTags().get(g.noteKey())) : "";
        if (beatenStamp != null) {
            String bLine = "★ BEATEN · " + Beaten.formatDate(beatenStamp.beatenAtMs)
                + (playMs >= 60_000L ? " · " + History.formatPlayTime(playMs) : "");
            RectF stamp = new RectF(x, rect.bottom - 38f, x + mw, rect.bottom - 6f);
            float sr = Math.min(4f, boxR);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.4f);
            p.setColor(cOk());
            c.drawRoundRect(stamp, sr, sr, p);
            p.setStrokeWidth(0.8f);
            c.drawRoundRect(new RectF(stamp.left + 2.8f, stamp.top + 2.8f, stamp.right - 2.8f, stamp.bottom - 2.8f),
                Math.max(0f, sr - 1.5f), Math.max(0f, sr - 1.5f), p);
            p.setStyle(Paint.Style.FILL);
            metaText(c, bLine, stamp.left + 10f, stamp.bottom - 9f, 14.5f, cOk(), true, mw - 20f);
        } else {
            StringBuilder fb = new StringBuilder();
            if (playMs >= 60_000L) {
                fb.append(History.formatPlayTime(playMs));
                if (runs > 0) fb.append(" · ").append(runs).append(runs == 1 ? " start" : " starts");
            } else {
                fb.append(library.historyText(g));
            }
            if (!tagShort.isEmpty()) fb.append(" · ").append(tagShort);
            metaText(c, fb.toString(), x, rect.bottom - 14, 15.5f, cQuiet(), false, mw);
        }
        c.restore();
    }

    private static String formatBytes(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        try {
            long b = Long.parseLong(raw.trim());
            if (b <= 0) return "";
            if (b >= 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f GB", b / (1024.0 * 1024.0 * 1024.0));
            if (b >= 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB", b / (1024.0 * 1024.0));
            return (b / 1024L) + " KB";
        } catch (NumberFormatException e) {
            return "";
        }
    }

    /** Material-matched diagonal specular foil sheen driven by handheld tilt. */
    private void drawFoilSheen(Canvas c, Catalogue.Game g, RectF rect, float radius) {
        if (host.prefs() != null && !host.prefs().gyroEnabled) return;
        String sys = g.systemId().toLowerCase(Locale.ROOT);
        // Glossy jewel-case / laminate eras shimmer crisper than matte cardboard boxes.
        int peakAlpha = (sys.equals("psx") || sys.equals("dreamcast")) ? 44
            : (sys.equals("ps2") || sys.equals("gc") || sys.equals("xbox") || sys.equals("psp")) ? 34 : 22;
        float cx = rect.centerX() + tiltX * rect.width() * 0.55f;
        float cy = rect.centerY() + tiltY * rect.height() * 0.45f;
        float span = rect.width() * 0.55f;
        LinearGradient sheen = new LinearGradient(
            cx - span, cy - span * 0.65f, cx + span, cy + span * 0.65f,
            new int[] {0x00FFFFFF, (peakAlpha << 24) | 0x00FFFFFF, 0x00FFFFFF},
            new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
        clip.reset();
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        p.setShader(sheen);
        c.drawRect(rect, p);
        p.setShader(null);
        c.restore();
    }

    private void drawArt(Canvas c, Catalogue.Game g, RectF rect, float radius, int decodeW, float opacity, boolean rim) {
        Bitmap b = cover(g, decodeW);
        float f = b == null ? 0 : landed();
        if (b == null) {
            drawCard(c, g, rect, radius, (int) (255 * opacity));
        } else {
            if (f < 1f) {
                // Solid matte surface behind fading artwork (never text placeholder bleed-through).
                p.setColor(cSlab());
                p.setAlpha((int) (255 * opacity));
                c.drawRoundRect(rect, radius, radius, p);
                p.setAlpha(255);
            }
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            p.setAlpha((int) (255 * f * opacity));
            c.drawBitmap(b, null, rect, p);
            p.setAlpha(255);
            c.restore();
        }
        if (rim) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.25f);
            p.setColor(theme.light ? 0x28000000 : 0x2EFFFFFF);
            c.drawRoundRect(rect, radius, radius, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private void drawAmbient(Canvas c, Catalogue.Game g, boolean subtle) {
        // Light paper, alabaster, satin lacquer, and transflective LCD skins stay stain-free.
        if (theme.light) return;
        float glow = host.prefs() != null ? host.prefs().glowFactor() : 1f;
        if (glow <= 0.01f) return;
        String key = g == null ? null : g.editionId();
        if (key != null && !key.equals(ambientKey)) {
            ambientPrevKey = ambientKey;
            ambientKey = key;
            ambientAt = SystemClock.uptimeMillis();
        }
        float t = Math.min(1f, (SystemClock.uptimeMillis() - ambientAt) / 340f);
        if (t < 1) moving = true;
        float maxAlpha = (subtle ? 68f : 108f) * glow;
        if (ambientPrevKey != null && library != null && t < 1) washWith(c, library.byEdition(ambientPrevKey), (1 - t) * maxAlpha);
        if (g != null) washWith(c, g, t * maxAlpha);
        p.setShader(subtle ? scrimList : scrimHome);
        c.drawRect(0, 0, W, H, p);
        p.setShader(null);
    }

    /** Subtle OLED chromatic reflection cast directly onto the shelf beneath the focused box. */
    private void drawFloorGlow(Canvas c, Catalogue.Game g, RectF box, float liftFrac) {
        if (theme.light || liftFrac <= 0.04f) return;
        float glow = host.prefs() != null ? host.prefs().glowFactor() : 1f;
        if (glow <= 0.01f) return;
        Integer acc = coverAccent.get(g.editionId());
        if (acc == null) return;
        float peak = "noir".equals(theme.id) ? 74f : 86f;
        int alpha = Math.round(peak * liftFrac * glow);
        if (alpha < 3) return;
        int rgb = acc & 0x00FFFFFF;
        float rx = Math.max(96f, box.width() * 0.72f);
        float ry = 26f;
        float cx = box.centerX(), cy = box.bottom + 5f;
        c.save();
        c.translate(cx, cy);
        c.scale(1f, ry / rx);
        p.setShader(new RadialGradient(0f, 0f, rx,
            new int[] {(alpha << 24) | rgb, ((alpha * 2 / 5) << 24) | rgb, 0x00000000},
            new float[] {0f, 0.52f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(0f, 0f, rx, p);
        p.setShader(null);
        c.restore();
    }

    private void washWith(Canvas c, Catalogue.Game g, float alpha) {
        if (g == null || alpha < 1) return;
        Bitmap b = cover(g, WASH);
        if (b == null) return;
        float s = Math.max(W / b.getWidth(), H / b.getHeight());
        float w = b.getWidth() * s, h = b.getHeight() * s;
        r.set((W - w) / 2, (H - h) / 2 - H * 0.14f, (W + w) / 2, (H + h) / 2 - H * 0.14f);
        p.setAlpha((int) Math.min(255, alpha));
        c.drawBitmap(b, null, r, p);
        p.setAlpha(255);
    }

    private void applyHorizontalMask(Canvas c, float top, float bottom, boolean left, boolean right) {
        if (left) {
            if (theme.light) {
                maskPaint.setShader(maskLeftLight);
                c.drawRect(0, top, 34, bottom, maskPaint);
            } else {
                maskPaint.setShader(maskLeft);
                c.drawRect(0, top, 68, bottom, maskPaint);
            }
            maskPaint.setShader(null);
        }
        if (right) {
            if (theme.light) {
                maskPaint.setShader(maskRightLight);
                c.drawRect(W - 34, top, W, bottom, maskPaint);
            } else {
                maskPaint.setShader(maskRight);
                c.drawRect(W - 76, top, W, bottom, maskPaint);
            }
            maskPaint.setShader(null);
        }
    }

    // ------------------------------------------------------------------ Home

    private static final class HomeDeck {
        final String title;
        final List<Catalogue.Game> games;
        HomeDeck(String title, List<Catalogue.Game> games) {
            this.title = title;
            this.games = games;
        }
    }

    private List<Catalogue.Game> resolveDeckEntries(List<Shelves.Entry> entries) {
        List<Catalogue.Game> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Shelves.Entry e : entries) {
            Catalogue.Game g = library.byEdition(e.edition);
            if (g != null && !g.isApp() && seen.add(g.noteKey())) out.add(g);
            if (out.size() >= 12) break;
        }
        return out;
    }

    private List<HomeDeck> homeDecks() {
        List<HomeDeck> decks = new ArrayList<>();
        if (library == null) return decks;
        decks.add(new HomeDeck(library.hasHistory() ? "Continue" : "Picked for Home", library.continueRow(10)));
        Shelves sh = host.shelves();
        if (sh != null && sh.unreadable == null) {
            List<Catalogue.Game> favs = resolveDeckEntries(sh.favourites);
            if (!favs.isEmpty()) decks.add(new HomeDeck("Favourites", favs));
            List<Catalogue.Game> rot = resolveDeckEntries(sh.rotation);
            if (!rot.isEmpty()) decks.add(new HomeDeck("Your rotation", rot));
            for (Shelves.Shelf shelf : sh.shelves) {
                List<Catalogue.Game> sg = resolveDeckEntries(shelf.members);
                if (!sg.isEmpty()) decks.add(new HomeDeck(shelf.name, sg));
            }
        }
        return decks;
    }

    private HomeDeck activeHomeDeck() {
        List<HomeDeck> decks = homeDecks();
        if (decks.isEmpty()) return new HomeDeck("Continue", Collections.emptyList());
        if (homeDeckIdx < 0 || homeDeckIdx >= decks.size()) homeDeckIdx = 0;
        return decks.get(homeDeckIdx);
    }

    private void cycleHomeDeck(Screen s) {
        List<HomeDeck> decks = homeDecks();
        if (decks.size() <= 1) return;
        homeDeckIdx = (homeDeckIdx + 1) % decks.size();
        s.focus = 0;
        s.focusId = null;
        s.rowMemo = 0;
        s.followFocus = true;
        s.scroll = 0;
        s.scrollAnim = 0;
        homeScrollVel = 0f;
        edgeBounceVel = -160f;
        clearFlip();
        confirmSound();
        invalidate();
    }

    private void drawHome(Canvas c, Screen s) {
        if (library == null) {
            header(c, "Koma");
            return;
        }
        List<HomeDeck> decks = homeDecks();
        HomeDeck deck = activeHomeDeck();
        List<Catalogue.Game> row = deck.games;
        if (returnedFocusPending && returnedEdition != null) {
            for (int i = 0; i < row.size(); i++) {
                if (isReturned(row.get(i))) {
                    s.focus = i;
                    s.focusId = null;
                    s.followFocus = true;
                }
            }
            returnedFocusPending = false;
        }
        boolean onRow = s.focus < row.size();
        if (onRow) s.rowMemo = s.focus;
        int captionIdx = row.isEmpty() ? -1 : Math.min(onRow ? s.focus : s.rowMemo, row.size() - 1);
        Catalogue.Game focusGame = captionIdx >= 0 ? row.get(captionIdx) : null;

        String shelfTitle = deck.title;
        String shelfUpper = shelfTitle.toUpperCase(Locale.ROOT);
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.05f);
        metaText(c, shelfUpper, 64, 68, 20, cQuiet(), true, 500);
        p.setLetterSpacing(0f);
        p.setTextSize(theme.monoMeta ? 18.4f : 20f);
        p.setTypeface(theme.monoMeta ? monoBold : bold);
        float hdrX = 64 + p.measureText(shelfUpper) * (theme.monoMeta ? 1.08f : 1.05f) + 18;
        if (row.size() > 1 && captionIdx >= 0) {
            p.setFontFeatureSettings("tnum");
            String cnt = (captionIdx + 1) + " / " + row.size();
            metaText(c, cnt, hdrX, 68, 19, cQuiet(), false, 120);
            p.setTextSize(theme.monoMeta ? 17.5f : 19f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            hdrX += p.measureText(cnt) + 14;
            p.setFontFeatureSettings(null);
        }
        if (decks.size() > 1) {
            text(c, "▲", hdrX, 66, 13, cFaint(), true, 24);
        }

        // Sequential layout using animated widths guarantees x=64 flush AND uniform 26px gaps.
        // Calm museum-horizon height curve preserves every console's exact physical box aspect ratio
        // while keeping tall portrait cases and wide landscape boxes visually balanced on one shelf.
        float maxH = 326, gap = 26, top = 114, baseLine = top + maxH;
        float[] xs = new float[row.size()], ws = new float[row.size()], hs = new float[row.size()], ls = new float[row.size()];
        float[] targetXs = new float[row.size()], targetWs = new float[row.size()];
        float acc = 0, targetAcc = 0;
        for (int i = 0; i < row.size(); i++) {
            Catalogue.Game g = row.get(i);
            String wk = g.editionId();
            boolean on = onRow && s.focus == i;
            float l = ease(lift.containsKey(wk) ? lift.get(wk) : 0, on ? 1 : 0, 0.01f);
            lift.put(wk, l);
            ls[i] = l;
            float a = aspect(g);
            float ht = maxH * Math.min(1f, Math.max(0.84f, (float) Math.pow(1.06f / a, 0.28)));
            float wt = ht * a;
            float baseW = ease(widths.containsKey(wk) ? widths.get(wk) : wt, wt, 0.3f);
            widths.put(wk, baseW);
            float k = 0.935f + 0.065f * l;
            float targetK = on ? 1f : 0.935f;
            ws[i] = baseW * k;
            hs[i] = ws[i] / a;
            xs[i] = acc;
            acc += ws[i] + gap;
            targetWs[i] = baseW * targetK;
            targetXs[i] = targetAcc;
            targetAcc += targetWs[i] + gap;
        }
        homeMaxScroll = Math.max(0, targetAcc - gap - (W - 128));
        if (onRow && !row.isEmpty() && s.followFocus) {
            float peekL = s.focus > 0 ? 120 : 0, peekR = s.focus < row.size() - 1 ? 140 : 0;
            if (targetXs[s.focus] - s.scroll < peekL) s.scroll = targetXs[s.focus] - peekL;
            if (targetXs[s.focus] + targetWs[s.focus] - s.scroll > W - 128 - peekR) s.scroll = targetXs[s.focus] + targetWs[s.focus] - (W - 128 - peekR);
            s.scroll = Math.max(0, Math.min(homeMaxScroll, s.scroll));
        }
        s.scrollAnim = stepSpring(s.scrollAnim, s.scroll, homeScrollVel, 280f, 32f, 0.35f);
        homeScrollVel = springOut[1];
        edgeBounce = stepSpring(edgeBounce, 0f, edgeBounceVel, 420f, 28f, 0.25f);
        edgeBounceVel = springOut[1];
        float vel = Float.isNaN(prevHomeScroll) ? 0f : (s.scrollAnim - prevHomeScroll) / Math.max(dt, 0.006f);
        prevHomeScroll = s.scrollAnim;
        float targetLean = Math.max(-4.5f, Math.min(4.5f, vel * 0.0028f));
        shelfLean = ease(shelfLean, targetLean, 0.05f);
        lastScrollDrawn = s.scrollAnim;
        Shelves sh = host.shelves();

        boolean fadeRowL = s.scrollAnim > 4, fadeRowR = acc - gap - s.scrollAnim > W - 70;
        int rowLayer = (fadeRowL || fadeRowR) ? c.saveLayer(0, top - 28, W, baseLine + 34, null) : -1;
        boolean gyroOn = host.prefs() == null || host.prefs().gyroEnabled;
        float cr = theme.cardRadius;
        for (int i = 0; i < row.size(); i++) {
            final Catalogue.Game g = row.get(i);
            boolean on = onRow && s.focus == i;
            float l = ls[i];
            float tx = 64 + targetXs[i] - s.scroll;
            float x = 64 + xs[i] - s.scrollAnim + (onRow ? edgeBounce : 0f);
            float pxOff = (on && gyroOn) ? tiltX * 3.5f : 0f, pyOff = (on && gyroOn) ? tiltY * 2.5f : 0f;
            float thTarget = targetWs[i] / aspect(g);
            float bloom = 0f;
            float bloomT = -1f;
            if (g.editionId().equals(launchKey) && launchBloomAt > 0) {
                float bt = (SystemClock.uptimeMillis() - launchBloomAt) / 140f;
                if (bt < 1f) {
                    bloom = (float) Math.sin(bt * Math.PI) * 0.05f;
                    bloomT = bt;
                    moving = true;
                } else {
                    launchKey = null;
                }
            }
            float bxW = ws[i] * (1f + bloom), bxH = hs[i] * (1f + bloom);
            RectF box = new RectF(x + pxOff - (bxW - ws[i]) / 2f, baseLine - bxH - 10 * l + pyOff,
                x + ws[i] + pxOff + (bxW - ws[i]) / 2f, baseLine - 10 * l + pyOff);
            nodes.add(new Node(new Focus.Item(g.editionId(), tx, baseLine - thTarget, tx + targetWs[i], baseLine),
                new RectF(box),
                () -> {
                    Catalogue.Game play = library.playableDisc(g, host);
                    if (play != null) playWithBloom(play);
                    else details(g);
                }, () -> details(g), false).game(g));
            if (on && x + ws[i] > 0 && x < W) {
                focusRing(c, new RectF(tx + pxOff, baseLine - thTarget - 10 + pyOff, tx + targetWs[i] + pxOff, baseLine - 10 + pyOff), cr, true);
            }
            if (x > W + 40 || x + ws[i] < -40) continue;

            if (l > 0.04f) drawFloorGlow(c, g, box, l);

            boolean applyLean = Math.abs(shelfLean) > 0.15f && !(on && flipAnim > 0.01f);
            if (applyLean) {
                c.save();
                cam.save();
                cam.setLocation(0, 0, -24);
                cam.rotateY(shelfLean);
                cam.getMatrix(mat);
                cam.restore();
                mat.preTranslate(-box.centerX(), -box.centerY());
                mat.postTranslate(box.centerX(), box.centerY());
                c.concat(mat);
            }

            p.setColor(cGround());
            int shColor = theme.light ? (l > 0.1f ? 0x36000000 : 0x1D000000) : (l > 0.1f ? 0xC8000000 : 0x70000000);
            if (theme.ringStyle != Themes.RING_SHARP) {
                p.setShadowLayer(12 + 20 * l, (on && gyroOn) ? -tiltX * 5 : 0, 6 + 10 * l, shColor);
            }
            c.drawRoundRect(box, cr, cr, p);
            p.clearShadowLayer();

            // Keep light/LCD secondary artwork at full opacity so ground tones never bleed through and veil covers.
            float opacity = theme.light ? 1f : (onRow ? 0.68f + 0.32f * l : 0.78f);
            boolean isFlipped = on && g.editionId().equals(flipKey) && flipAnim > 0.004f;
            if (isFlipped) {
                drawFlippedCover(c, g, box, cr, (int) (ws[i] * scale), opacity, true);
            } else {
                drawArt(c, g, box, cr, (int) (ws[i] * scale), opacity, true);
                if (on) drawFoilSheen(c, g, box, cr);
                if (bloomT >= 0f) {
                    float sx = box.left + (box.width() + box.height() * 0.5f) * bloomT - box.height() * 0.25f;
                    int flashA = Math.round(90f * (float) Math.sin(bloomT * Math.PI));
                    clip.reset();
                    clip.addRoundRect(box, cr, cr, Path.Direction.CW);
                    c.save();
                    c.clipPath(clip);
                    p.setShader(new LinearGradient(sx - 64, box.top, sx + 64, box.bottom,
                        new int[] {0x00FFFFFF, (flashA << 24) | 0x00FFFFFF, 0x00FFFFFF},
                        new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                    c.drawRect(box, p);
                    p.setShader(null);
                    c.restore();
                }
                boolean fav = library.isFavourite(g, sh);
                if (fav) {
                    float favR = theme.ringStyle == Themes.RING_SHARP ? 2f : 13f;
                    RectF badge = new RectF(box.right - 36, box.top + 10, box.right - 10, box.top + 36);
                    p.setColor(0xCC0A0B0D);
                    c.drawRoundRect(badge, favR, favR, p);
                    p.setTextSize(16);
                    p.setTypeface(bold);
                    // Bright warm gold against the dark scrim guarantees >10:1 contrast on light & dark skins alike.
                    p.setColor(0xFFF2C964);
                    c.drawText("★", badge.centerX() - p.measureText("★") / 2, badge.top + 19, p);
                }
                int discs = library.discs(g).size();
                if (discs > 1) {
                    String dl = discs + " discs";
                    p.setTextSize(theme.monoMeta ? 13f : 14f);
                    p.setTypeface(theme.monoMeta ? monoBold : bold);
                    float dw = p.measureText(dl) + 18;
                    float discR = theme.ringStyle == Themes.RING_SHARP ? 2f : Math.min(8f, theme.cardRadius);
                    RectF dp = new RectF(box.right - dw - 10, box.bottom - 32, box.right - 10, box.bottom - 10);
                    p.setColor(0xCC0A0B0D);
                    c.drawRoundRect(dp, discR, discR, p);
                    p.setColor(0xFFF0F1F2);
                    c.drawText(dl, dp.left + 9, dp.top + 16, p);
                }
            }
            if (applyLean) c.restore();
        }
        if (rowLayer >= 0) {
            applyHorizontalMask(c, top - 28, baseLine + 34, fadeRowL, fadeRowR);
            c.restoreToCount(rowLayer);
        }
        if (row.isEmpty()) text(c, "Nothing here yet: open a game from the Library.", 64, 280, 26, cQuiet(), false, 1000);

        float cy = baseLine + 56;
        if (focusGame != null) {
            Catalogue.Game g = focusGame;
            Catalogue.Game playable = library.playableDisc(g, host);
            Launcher.Readiness rd = host.readiness(playable != null ? playable : g);
            boolean unknown = !host.readinessKnown();

            p.setLetterSpacing(theme.serifTitles ? -0.01f : -0.024f);
            titleText(c, g.setTitle(), 64, cy, theme.serifTitles ? 42 : 40, onRow ? cInk() : cQuiet(), W - 128);
            p.setLetterSpacing(0f);
            float mx = 64, my = cy + 38;
            p.setColor(cQuiet());
            if (PlatformMarks.draw(c, g.systemId(), mx, my - 18, 26, 20, 0f, p)) mx += 34;
            String meta = library.shortName(g.systemId()) + library.lastLine(g);
            metaText(c, meta, mx, my, 21, cQuiet(), false, W - mx - 280);
            p.setTextSize(theme.monoMeta ? 19.3f : 21f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            float dotX = mx + p.measureText(fit(meta, W - mx - 280)) + 20;
            if (rd.ready) {
                float lx = drawDot(c, dotX, my, cOk());
                metaText(c, "Ready", lx, my, 20, cQuiet(), false, 160);
            } else if (!unknown) {
                float lx = drawDot(c, dotX, my, cWarn());
                metaText(c, "Can't start here: " + rd.reason, lx, my, 20, cWarn(), false, W - lx - 64);
            }

            float ny = my + 30;
            float noteR = Math.min(10f, theme.tileRadius);
            Notebook.Note stop = host.notebook(g.noteKey()).stopping();
            if (stop != null) {
                String line = "Stopped: " + stop.text.replace('\n', ' ');
                p.setTextSize(21);
                p.setTypeface(medium);
                float nw = Math.min(W - 128, p.measureText(line) + 46);
                RectF card = new RectF(64, ny, 64 + nw, ny + 44);
                p.setColor(cSlab());
                c.drawRoundRect(card, noteR, noteR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f);
                p.setColor(cBorder());
                c.drawRoundRect(card, noteR, noteR, p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(cAccent());
                c.drawRoundRect(new RectF(card.left + 4, card.top + 9, card.left + 7.5f, card.bottom - 9), Math.min(2f, noteR), Math.min(2f, noteR), p);
                text(c, line, card.left + 20, card.top + 29, 21, cInk(), false, nw - 32);
                ny += 54;
            }
            if (onRow && isReturned(g)) {
                String wrap = Prefs.formatSessionWrap(returnedDurationMs);
                if (wrap != null) {
                    String action = stop != null ? "Edit note" : "Add stopping note";
                    p.setTextSize(theme.monoMeta ? 19.5f * 0.92f : 19.5f);
                    p.setTypeface(theme.monoMeta ? monoBold : bold);
                    float wWrap = p.measureText(wrap);
                    p.setTypeface(theme.monoMeta ? mono : sans);
                    float wAct = p.measureText(action);
                    p.setTextSize(theme.monoMeta ? 14.5f : 15.5f);
                    p.setTypeface(theme.monoMeta ? monoBold : heavy);
                    float kwStart = p.measureText("Start") + 18f;
                    float pillW = Math.min(W - 128, 34 + wWrap + 18 + kwStart + 10 + wAct + 18);
                    RectF pill = new RectF(64, ny, 64 + pillW, ny + 40);
                    p.setColor(cSlab());
                    c.drawRoundRect(pill, noteR, noteR, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.2f);
                    p.setColor(cBorderStrong());
                    c.drawRoundRect(pill, noteR, noteR, p);
                    p.setStyle(Paint.Style.FILL);
                    float wx = drawDot(c, pill.left + 16, pill.top + 27, cOk());
                    metaText(c, wrap, wx, pill.top + 27, 19.5f, cInk(), true, 260);
                    float kx = keyCap(c, "Start", wx + wWrap + 18, pill.top + 27);
                    metaText(c, action, kx + 10, pill.top + 27, 19.5f, cQuiet(), false, 260);
                } else {
                    float kx = keyCap(c, "Start", 64, ny + 22);
                    text(c, "Write where you stopped", kx + 10, ny + 22, 21, cInk(), false, 600);
                }
            }
        }

        // Hairline architectural rule separating the hero shelf from the Library dock.
        int matDiv = cMatInner();
        if (theme.ringStyle == Themes.RING_MAT && theme.surfaceStyle == Themes.SURF_NONE && (matDiv >>> 24) > 12) {
            p.setColor(0xAA7F1A2B);
            c.drawRect(64, 665.2f, W - 64, 667.2f, p);
            p.setColor(matDiv);
            c.drawRect(64, 668.2f, W - 64, 669.8f, p);
        } else {
            p.setColor(cBorder());
            c.drawRect(64, 666, W - 64, 667.2f, p);
        }

        // Library row.
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "LIBRARY", 64, 704, 18.5f, cQuiet(), true, 400);
        p.setLetterSpacing(0f);
        List<String> ids = new ArrayList<>();
        ids.add("@all");
        ids.add("@collections");
        ids.addAll(library.systems());
        ids.add("@apps");
        float tw = 192, th = 114, tg = 16, ty = 724;
        tileMaxScroll = Math.max(0, ids.size() * (tw + tg) - tg - (W - 128));
        int base = row.size();
        int sFocus = s.focus >= base ? s.focus - base : -1;
        if (s.followFocus) {
            if (sFocus < 0) s.tileScroll = 0;
            if (sFocus >= 0) {
                float fx = sFocus * (tw + tg);
                float peekL = sFocus > 0 ? 100 : 0, peekR = sFocus < ids.size() - 1 ? 120 : 0;
                if (fx - s.tileScroll < peekL) s.tileScroll = Math.max(0, fx - peekL);
                if (fx + tw - s.tileScroll > W - 128 - peekR) s.tileScroll = fx + tw - (W - 128 - peekR);
                s.tileScroll = Math.max(0, Math.min(tileMaxScroll, s.tileScroll));
            }
        }
        s.tileAnim = stepSpring(s.tileAnim, s.tileScroll, tileScrollVel, 280f, 32f, 0.35f);
        tileScrollVel = springOut[1];
        lastTileDrawn = s.tileAnim;
        boolean known = host.readinessKnown();

        float tileTotalW = ids.size() * (tw + tg) - tg;
        boolean fadeTileL = s.tileAnim > 4, fadeTileR = tileTotalW - s.tileAnim > W - 70;
        int tileLayer = (fadeTileL || fadeTileR) ? c.saveLayer(0, ty - 16, W, ty + th + 12, null) : -1;
        for (int i = 0; i < ids.size(); i++) {
            final String id = ids.get(i);
            float txT = 64 + i * (tw + tg) - s.tileScroll, x = 64 + i * (tw + tg) - s.tileAnim + (onRow ? 0f : edgeBounce);
            boolean focused = s.focus == base + i;
            String tk = "tile:" + id;
            float tl = ease(lift.containsKey(tk) ? lift.get(tk) : 0, focused ? 1 : 0, 0.01f);
            lift.put(tk, tl);

            Runnable open;
            String name, sub;
            int subColor = cQuiet();
            if (id.equals("@all")) {
                open = () -> {
                    Screen a = new Screen(Kind.ALL, null, null, null, null);
                    a.query = new Query();
                    push(a);
                };
                name = "All games";
                sub = "Search · filter";
            } else if (id.equals("@collections")) {
                open = () -> push(new Screen(Kind.COLLECTIONS, null, null, null, null));
                name = "Collections";
                sub = sh.unreadable != null ? "Unreadable"
                    : !sh.shelves.isEmpty() ? sh.shelves.size() + (sh.shelves.size() == 1 ? " shelf" : " shelves")
                    : !sh.favourites.isEmpty() ? sh.favourites.size() + (sh.favourites.size() == 1 ? " favourite" : " favourites")
                    : "Shelves · pins";
            } else if (id.equals("@apps")) {
                open = () -> push(new Screen(Kind.APPS, null, null, null, null));
                name = "Apps";
                int ac = installedApps().size();
                sub = ac + (ac == 1 ? " app" : " apps");
            } else {
                open = () -> push(new Screen(Kind.SYSTEM, id, null, null, null));
                name = library.shortName(id);
                int count = library.browse(id).size();
                if (!known) {
                    sub = count + (count == 1 ? " game" : " games");
                    subColor = cFaint();
                } else {
                    int ready = library.readyCount(id, host);
                    sub = ready == count ? count + " ready" : ready + " of " + count + " ready";
                    if (ready == 0) subColor = cFaint();
                }
            }
            RectF box = new RectF(x, ty - 4 * tl, x + tw, ty + th - 4 * tl);
            float tr = theme.tileRadius;
            nodes.add(new Node(new Focus.Item(id, txT, ty, txT + tw, ty + th), new RectF(box), open, null, false)
                .sys(id.startsWith("@") ? null : id));
            if (focused && x + tw > 0 && x < W) focusRing(c, new RectF(txT, ty - 4, txT + tw, ty + th - 4), tr, true);
            if (x > W + 20 || x + tw < -20) continue;

            p.setColor(focused ? cRaised() : cSlab());
            c.drawRoundRect(box, tr, tr, p);
            int bv = cBevel();
            if ((bv >>> 24) > 12) {
                // Studio cobalt bevelled glass top lip (smoothly interpolated across skin transitions).
                int lipA = focused ? (bv >>> 24) : Math.max(0x38, (bv >>> 24) / 2);
                p.setColor((lipA << 24) | (bv & 0x00FFFFFF));
                c.drawRect(box.left + tr, box.top + 1, box.right - tr, box.top + 2.5f, p);
            } else if (focused && theme.ringStyle != Themes.RING_SHARP) {
                // Subtle top-edge studio sheen on active library tile.
                p.setColor(theme.light ? 0x22FFFFFF : 0x26FFFFFF);
                c.drawRect(box.left + tr, box.top + 1, box.right - tr, box.top + 2.2f, p);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 1.5f : 1.25f);
            p.setColor(focused ? cBorderStrong() : cBorder());
            c.drawRoundRect(box, tr, tr, p);
            p.setStyle(Paint.Style.FILL);

            drawTileGlyph(c, id, box.left + 18, box.top + 16, 24, focused ? cInk() : cQuiet());
            p.setLetterSpacing(-0.015f);
            text(c, name, box.left + 18, box.top + 72, 23, cInk(), true, tw - 36);
            p.setLetterSpacing(0f);
            p.setFontFeatureSettings("tnum");
            metaText(c, sub, box.left + 18, box.top + 98, 17, focused ? cQuiet() : subColor, false, tw - 36);
            p.setFontFeatureSettings(null);
        }
        if (tileLayer >= 0) {
            applyHorizontalMask(c, ty - 16, ty + th + 12, fadeTileL, fadeTileR);
            c.restoreToCount(tileLayer);
        }

        if (onRow && focusGame != null) {
            boolean canPlay = library.anyReady(focusGame, host);
            boolean isFav = library.isFavourite(focusGame, sh);
            BackInfo bi = flipTarget > 0.5f ? backCache.get(focusGame.noteKey()) : null;
            int fi = bi != null && !bi.frameIsState.isEmpty() ? Math.max(0, Math.min(backFrameIdx, bi.frameIsState.size() - 1)) : -1;
            boolean canResumeState = canPlay && fi >= 0 && bi.frameIsState.get(fi);
            hints(c, "A", canResumeState ? "Resume" : (canPlay ? "Play" : "Details"), "X", "Details", "Y", isFav ? "Unfavourite" : "Favourite",
                "L2", flipTarget > 0.5f ? "Front" : "Flip", "Select", "Roulette", "R2", "Palette");
        } else {
            hints(c, "A", "Open", "Select", "Roulette", "R2", "Palette");
        }
    }

    private float keyCap(Canvas c, String key, float x, float y) {
        p.setTextSize(theme.monoMeta ? 14.5f : 15.5f);
        p.setTypeface(theme.monoMeta ? monoBold : heavy);
        float kw = key.length() == 1 ? 28 : p.measureText(key) + 18;
        float cr = capRadius();
        RectF cap = new RectF(x, y - 21, x + kw, y + 7);
        p.setColor(theme.light ? 0x12000000 : 0x1CFFFFFF);
        c.drawRoundRect(cap, cr, cr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.6f);
        p.setColor(cInk());
        c.drawRoundRect(cap, cr, cr, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(cInk());
        c.drawText(key, cap.centerX() - p.measureText(key) / 2, y - 2, p);
        return cap.right;
    }

    // ------------------------------------------------------------------ Command Palette (Omarchy-style)

    private void drawPalette(Canvas c, Screen s) {
        // Backdrop veil tinted from the active skin's ground so olive LCD or ivory never washes in beige.
        int veil = theme.light ? (0xA8000000 | (cGround() & 0x00FFFFFF)) : 0xB8050608;
        p.setColor(veil);
        c.drawRect(0, 0, W, H, p);

        float pw = 880, px = (W - pw) / 2f, py = 110, ph = H - 200;
        float pr = theme.ringStyle == Themes.RING_SHARP ? 2f : Math.min(16f, theme.tileRadius + 2f);
        RectF card = new RectF(px, py, px + pw, py + ph);
        p.setColor(cSlab());
        if (theme.ringStyle != Themes.RING_SHARP) {
            p.setShadowLayer(36, 0, 16, theme.light ? 0x3A000000 : 0xCC000000);
        }
        c.drawRoundRect(card, pr, pr, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 2f : 1.5f);
        p.setColor(theme.ringStyle == Themes.RING_SHARP ? cFocus() : cBorderStrong());
        c.drawRoundRect(card, pr, pr, p);
        p.setStyle(Paint.Style.FILL);

        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "KOMA COMMAND PALETTE", px + 28, py + 44, 17, cQuiet(), true, pw * 0.50f);
        p.setLetterSpacing(0f);
        String hwStrip = Prefs.formatHwTelemetry(hwHz, hwTempTenths, -1, false, 0);
        if (charging && hwChargeWatts > 0) {
            hwStrip = hwStrip.isEmpty() ? (hwChargeWatts + "W") : (hwStrip + " · " + hwChargeWatts + "W");
        }
        if (!hwStrip.isEmpty()) {
            p.setFontFeatureSettings("tnum");
            p.setTextSize(14.5f);
            p.setTypeface(theme.monoMeta ? mono : medium);
            float hwW = p.measureText(hwStrip);
            metaText(c, hwStrip, px + pw - 28f - hwW, py + 44, 14.5f, cFaint(), false, pw * 0.45f);
            p.setFontFeatureSettings(null);
        }
        p.setColor(cBorder());
        c.drawRect(px + 20, py + 58, px + pw - 20, py + 59.2f, p);

        List<String> titles = new ArrayList<>();
        List<String> subs = new ArrayList<>();
        List<String> icons = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();

        // 1. Live skin switcher + Settings (+ 1-tap Default Home fix if another launcher owns Home/Clear All)
        if (!host.isDefaultHome()) {
            String curHome = host.defaultHomeLabel();
            titles.add("Set Koma as Default Home");
            subs.add("Currently " + curHome + " · stops Clear All returning there");
            icons.add("@settings");
            acts.add(() -> {
                stack.remove(stack.size() - 1);
                host.openHomeSettings();
            });
        }
        titles.add("Skin: " + theme.name);
        subs.add("Cycles live · " + theme.tagline);
        icons.add("@skin");
        acts.add(() -> {
            Themes.Palette next = Themes.next(theme);
            host.saveThemeId(next.id);
            say("Skin: " + next.name);
        });
        titles.add("Settings");
        subs.add(host.prefs() != null ? host.prefs().summary() : "Clock, acoustics, OLED & Home app");
        icons.add("@settings");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.SETTINGS, null, null, null, null));
        });
        long allPlayMs = library.history().totalAllPlayMs();
        titles.add("Play Log");
        subs.add(allPlayMs >= 60_000L
            ? History.formatPlayTime(allPlayMs) + " tracked · Most played & recent"
            : "Most played games & recent sessions");
        icons.add("@playlog");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.PLAYLOG, null, null, null, null));
        });

        // 2. Mechanical Roulette & OLED Desk Clock
        titles.add("Pick a game for me");
        subs.add("Mechanical Roulette over ready games");
        icons.add("@roulette");
        acts.add(this::openRoulette);
        int deskFace = host.prefs() != null ? host.prefs().effectiveFace(theme.id) : Prefs.FACE_FLAP;
        titles.add("Desk clock");
        subs.add(Prefs.curtainFaceName(deskFace) + " · Pure black OLED stand mode");
        icons.add("@clock");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            enterDeskClock();
        });
        titles.add("Save shelf poster");
        subs.add("Export 1280x960 shelf poster to Pictures/Nova");
        icons.add("@playlog");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            exportSharePoster();
        });
        if (library != null) {
            boolean fetching = host.isFetchingArt();
            titles.add(fetching ? "Stop box art fetch" : "Fetch missing box art");
            subs.add(fetching
                ? "Libretro download running · press A to cancel"
                : "Downloads missing covers from Libretro");
            icons.add("@storage");
            acts.add(() -> {
                stack.remove(stack.size() - 1);
                if (host.isFetchingArt()) {
                    host.stopFetchingArt();
                } else {
                    List<Catalogue.Game> all = new ArrayList<>();
                    for (String sysId : library.systems()) all.addAll(library.browse(sysId));
                    host.fetchMissingArt(all);
                }
            });
        }

        // 3. Flip focused cover (if Home or Details is beneath)
        if (stack.size() > 1) {
            Screen under = stack.get(stack.size() - 2);
            if (under.kind == Kind.HOME || under.kind == Kind.DETAILS) {
                titles.add("Flip focused box in 3D");
                subs.add("Last RetroArch frame, note & specs");
                icons.add("@flip");
                acts.add(() -> {
                    stack.remove(stack.size() - 1);
                    transition(-1);
                    stale = false;
                    post(this::toggleFlip);
                });
            }
        }

        // 4. Storage, Emulator Setup, Self-Update & Hotkeys
        titles.add("Emulator & Tool Setup");
        subs.add("Upstream project links + Obtainium pack export");
        icons.add("@apps");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.SETUP_HUB, null, null, null, null));
        });
        titles.add("Check for updates");
        subs.add("GitHub Releases with SHA-256 verification");
        icons.add("@settings");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            host.checkForUpdates();
        });
        titles.add("Storage");
        subs.add(storageReport != null
            ? StorageAudit.formatBytes(storageReport.freeBytes) + " free · ROMs, saves & leftovers"
            : "Capacity, ROMs, saves & old frontends");
        icons.add("@storage");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            loadStorage(true);
            push(new Screen(Kind.STORAGE, null, null, null, null));
        });
        titles.add("Hotkeys");
        subs.add("Unified Select chord across emulators");
        icons.add("@hotkeys");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.HOTKEYS, null, null, null, null));
        });

        // 6. Core jumps
        titles.add("Search all games");
        subs.add("Filter by console, readiness, favourites");
        icons.add("@all");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            Screen a = new Screen(Kind.ALL, null, null, null, null);
            a.query = new Query();
            push(a);
        });
        titles.add("Collections");
        subs.add("Favourites, rotation, pins & shelves");
        icons.add("@collections");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.COLLECTIONS, null, null, null, null));
        });
        titles.add("Apps");
        subs.add(installedApps().size() + " installed entries");
        icons.add("@apps");
        acts.add(() -> {
            stack.remove(stack.size() - 1);
            push(new Screen(Kind.APPS, null, null, null, null));
        });

        // 6. Top consoles quick jump
        for (String sysId : library.systems()) {
            final String sid = sysId;
            titles.add("Open " + library.shortName(sid));
            subs.add(library.readyCount(sid, host) + " ready");
            icons.add(sid);
            acts.add(() -> {
                stack.remove(stack.size() - 1);
                push(new Screen(Kind.SYSTEM, sid, null, null, null));
            });
        }

        float rowTop = py + 66, rowH = 60;
        int visible = Math.max(1, (int) ((ph - 84) / rowH));
        int first = (int) s.scroll;
        if (s.focus < first) first = s.focus;
        if (s.focus > first + visible - 1) first = s.focus - visible + 1;
        first = Math.max(0, Math.min(first, Math.max(0, titles.size() - visible)));
        s.scroll = first;
        float anim = ease(s.scrollAnim, first, 0.01f);
        s.scrollAnim = anim;

        float rightPad = titles.size() > visible ? 28f : 20f;
        c.save();
        c.clipRect(px + 14, rowTop - 2, px + pw - 14, rowTop + visible * rowH);
        if (s.focus >= 0 && s.focus < titles.size()) {
            float fy = rowTop + (s.focus - first) * rowH;
            focusFill(c, new RectF(px + 20, fy, px + pw - rightPad, fy + rowH - 6), cRaised());
        }
        for (int i = 0; i < titles.size(); i++) {
            float ty = rowTop + (i - first) * rowH, y = rowTop + (i - anim) * rowH;
            RectF hb = new RectF(px + 20, y, px + pw - rightPad, y + rowH - 6);
            RectF clipped = new RectF(hb);
            if (!clipped.intersect(px + 20, rowTop, px + pw - rightPad, rowTop + visible * rowH)) clipped = null;
            nodes.add(new Node(new Focus.Item("pal:" + i, px + 20, ty, px + pw - rightPad, ty + rowH - 6),
                clipped, acts.get(i), null, true).sys(icons.get(i).startsWith("@") ? null : icons.get(i)));
            if (y < rowTop - rowH || y > rowTop + visible * rowH) continue;
            boolean on = s.focus == i;
            String ic = icons.get(i);
            float tx = hb.left + 20;
            if (!ic.startsWith("@")) {
                p.setColor(on ? cInk() : cQuiet());
                if (PlatformMarks.draw(c, ic, tx, hb.top + 16, 26, 20, 0f, p)) tx += 34;
            }
            float tRes = tallyReserve(on);
            float skinSwatchReserve = "@skin".equals(ic) ? 26f : 0f;
            p.setTextSize(22f);
            p.setTypeface(on ? bold : sans);
            float titleW = Math.min(340f, p.measureText(titles.get(i)));
            float subMax = Math.max(220f, hb.width() - (tx - hb.left) - titleW - 28f - tRes - skinSwatchReserve);
            p.setTextSize(theme.monoMeta ? 17f * 0.92f : 17f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            String fittedSub = fit(subs.get(i), subMax);
            float sw = p.measureText(fittedSub);
            text(c, titles.get(i), tx, hb.top + 35, 22, on ? cInk() : cQuiet(), on, hb.width() - (tx - hb.left) - sw - 28f - tRes - skinSwatchReserve);
            float subRight = hb.right - 18f - tRes;
            metaText(c, fittedSub, subRight - sw, hb.top + 34, 17, on ? cQuiet() : cFaint(), false, subMax + 4f);
            if ("@skin".equals(ic)) {
                float swR = Math.min(4f, capRadius());
                float sx = subRight - sw - 25f;
                RectF swBox = new RectF(sx, hb.centerY() - 8.5f, sx + 16f, hb.centerY() + 8.5f);
                p.setColor(cGround());
                c.drawRoundRect(swBox, swR, swR, p);
                p.setColor(cFocus());
                c.drawRect(swBox.left + 3f, swBox.bottom - 5.5f, swBox.right - 3f, swBox.bottom - 2.5f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.4f);
                p.setColor(cInk());
                c.drawRoundRect(swBox, swR, swR, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
        c.restore();
        if (titles.size() > visible) {
            float trackTop = rowTop + 4f, trackBot = rowTop + visible * rowH - 10f;
            float trackH = Math.max(40f, trackBot - trackTop);
            float trackX = px + pw - 13f;
            p.setColor(cBorder());
            c.drawRoundRect(new RectF(trackX, trackTop, trackX + 3.5f, trackBot), 2f, 2f, p);
            float thumbH = Math.max(36f, trackH * visible / (float) titles.size());
            float maxScroll = Math.max(1f, titles.size() - visible);
            float thumbY = trackTop + (trackH - thumbH) * Math.max(0f, Math.min(1f, anim / maxScroll));
            p.setColor(cQuiet());
            c.drawRoundRect(new RectF(trackX, thumbY, trackX + 3.5f, thumbY + thumbH), 2f, 2f, p);
            p.setFontFeatureSettings("tnum");
            String pg = (first + 1) + "–" + Math.min(titles.size(), first + visible) + " of " + titles.size();
            p.setTextSize(14f);
            p.setTypeface(theme.monoMeta ? mono : medium);
            metaText(c, pg, px + pw - 28f - p.measureText(pg), py + ph - 12f, 14f, cFaint(), false, 160f);
            p.setFontFeatureSettings(null);
        }
        hints(c, "A", "Run", "B", "Close");
    }

    // ------------------------------------------------------------------ Mechanical Roulette

    private void drawRoulette(Canvas c, Screen s, long now) {
        if (rouletteSpinning && now >= rouletteNextTickAt) {
            rouletteIdx = (rouletteIdx + 1) % Math.max(1, roulettePool.size());
            rouletteTicksLeft--;
            if (rouletteTicksLeft <= 0) {
                rouletteSpinning = false;
                rouletteLockedAt = now;
                Synth sy = host.synth();
                if (sy != null) sy.rouletteWin();
            } else {
                // Smooth mechanical deceleration curve.
                rouletteStepMs = Math.min(340f, rouletteStepMs * 1.13f);
                rouletteNextTickAt = now + (long) rouletteStepMs;
                Synth sy = host.synth();
                if (sy != null) sy.rouletteTick();
            }
        }
        if (rouletteSpinning) moving = true;

        header(c, "Mechanical Roulette");
        if (roulettePool.isEmpty()) {
            para(c, "No ready games found.", 64, 200, 28, cQuiet(), 600, 2);
            hints(c, "B", "Close");
            return;
        }
        Catalogue.Game cur = roulettePool.get(rouletteIdx % roulettePool.size());
        int pos = (rouletteIdx % roulettePool.size()) + 1;
        String poolName = rouletteModeLabel(rouletteMode);
        String poolLabel = poolName + " · " + pos + " / " + roulettePool.size();
        float rx = 64;
        if (!rouletteSpinning) {
            int dotCol = theme.ringStyle == Themes.RING_TALLY ? 0xFFE8322A : cOk();
            rx = drawDot(c, rx, 110, dotCol);
            String hdr = theme.ringStyle == Themes.RING_TALLY
                ? ("LOCKED · " + poolLabel)
                : theme.serifTitles
                    ? ("PLATE " + String.format(Locale.ROOT, "%02d", pos) + " / " + roulettePool.size() + " · " + poolName)
                    : ("Locked in · " + poolLabel);
            metaText(c, hdr, rx, 110, 19, cInk(), true, 640);
        } else {
            int dotCol = theme.ringStyle == Themes.RING_TALLY ? 0xFFE8322A : cFocus();
            rx = drawDot(c, rx, 110, dotCol);
            String prefix = theme.ringStyle == Themes.RING_TALLY ? "CUEING · " : "Spinning · ";
            metaText(c, prefix + poolLabel, rx, 110, 19, cQuiet(), false, 640);
        }

        // Precision mechanical vernier / drum ticker rail above the cover stage.
        float railW = 540f, railL = (W - railW) / 2f, railR = railL + railW, railY = 148f;
        if (theme.ringStyle == Themes.RING_MAT && theme.surfaceStyle == Themes.SURF_NONE) {
            p.setColor(0x997F1A2B);
            c.drawRect(railL, railY + 8f, railR, railY + 9.6f, p);
            p.setColor(cMatInner());
            c.drawRect(railL, railY + 10.6f, railR, railY + 11.8f, p);
        } else {
            p.setColor(cBorderStrong());
            c.drawRect(railL, railY + 9f, railR, railY + 10.2f, p);
        }
        int ticks = 29;
        int centerTick = (ticks - 1) / 2;
        float step = railW / (ticks - 1);
        for (int ti = 0; ti < ticks; ti++) {
            float tx = railL + ti * step;
            boolean isCenter = (ti == centerTick);
            int virtualIdx = ti + rouletteIdx;
            boolean major = isCenter || (virtualIdx % 5 == 0);
            float distCenter = Math.abs(ti - centerTick) / (float) centerTick;
            int ta = isCenter ? 255 : Math.round((1f - 0.50f * distCenter) * (major ? 235 : 150));
            if (theme.ringStyle == Themes.RING_SHARP) {
                p.setColor(isCenter ? cFocus() : (major ? cInk() : cQuiet()));
                p.setAlpha(ta);
                float bh = isCenter ? 12f : (major ? 10f : 5f);
                c.drawRect(tx - 2f, railY + 9f - bh, tx + 2f, railY + 9f, p);
            } else {
                p.setColor(isCenter ? cFocus() : (major ? cInk() : cQuiet()));
                p.setAlpha(ta);
                p.setStrokeWidth(isCenter ? 2.6f : (major ? 2.0f : 1.2f));
                c.drawLine(tx, railY + (isCenter ? -4f : (major ? -2f : 3f)), tx, railY + 9f, p);
            }
        }
        p.setAlpha(255);
        // Center detent pointer needle engaged directly above the center tick.
        float cx = W / 2f;
        p.setColor(cFocus());
        bookmarkPath.reset();
        bookmarkPath.moveTo(cx - 7.5f, railY - 14f);
        bookmarkPath.lineTo(cx + 7.5f, railY - 14f);
        bookmarkPath.lineTo(cx, railY - 4f);
        bookmarkPath.close();
        c.drawPath(bookmarkPath, p);

        RectF stage = new RectF((W - 440) / 2f, 174, (W + 440) / 2f, 174 + 412);
        RectF drawn = drawCover(c, cur, stage, true, !rouletteSpinning, false);
        if (!rouletteSpinning) {
            focusRing(c, drawn, theme.cardRadius, true);
            c.save();
            c.clipRect(0f, railY + 14f, W, H);
            drawRouletteSparks(c, cur, drawn, now);
            c.restore();
        }

        float ty = drawn.bottom + 66f;
        p.setLetterSpacing(theme.serifTitles ? -0.01f : -0.024f);
        float tSize = theme.serifTitles ? 42 : 40;
        p.setTextSize(tSize);
        p.setTypeface(theme.serifTitles ? serifBold : heavy);
        String tStr = fit(cur.setTitle(), W - 160);
        titleText(c, tStr, (W - p.measureText(tStr)) / 2f, ty, tSize, cInk(), W - 160);
        p.setLetterSpacing(0f);

        String sub = library.shortName(cur.systemId()) + library.lastLine(cur);
        p.setTextSize(theme.monoMeta ? 19.3f : 21f);
        p.setTypeface(theme.monoMeta ? mono : sans);
        float subW = p.measureText(sub);
        float sx = (W - subW - 32) / 2f;
        p.setColor(cQuiet());
        if (PlatformMarks.draw(c, cur.systemId(), sx, ty + 20, 24, 18, 0f, p)) sx += 32;
        metaText(c, sub, sx, ty + 37, 21, cQuiet(), false, W - 160);

        Notebook.Note stop = host.notebook(cur.noteKey()).stopping();
        if (!rouletteSpinning && stop != null) {
            String sl = "Stopped: " + stop.text.replace('\n', ' ');
            p.setTextSize(20);
            p.setTypeface(medium);
            String fitS = fit(sl, W - 200);
            text(c, fitS, (W - p.measureText(fitS)) / 2f, ty + 76, 20, cInk(), false, W - 200);
        }

        // Touch-friendly Play / Spin hit targets.
        nodes.add(new Node(new Focus.Item("roulette:play", drawn.left, drawn.top, drawn.right, drawn.bottom),
            drawn, this::select, this::spinRoulette, true).game(cur));

        if (rouletteSpinning) hints(c, "B", "Cancel");
        else hints(c, "A", "Play", "X", "Spin again", "Y", rouletteModeLabel(nextRouletteMode(rouletteMode)), "Start", "Details", "B", "Close");
    }

    // ------------------------------------------------------------------ Storage & Hotkeys

    private volatile StorageAudit.Report storageReport;
    private volatile boolean storageLoading;

    private void loadStorage(boolean force) {
        if (storageLoading || (!force && storageReport != null)) return;
        storageLoading = true;
        host.background(() -> {
            StorageAudit.Report rep = host.scanStorage();
            post(() -> {
                storageLoading = false;
                if (destroyed) return;
                storageReport = rep;
                invalidate();
            });
        });
    }

    private void drawStorage(Canvas c, Screen s) {
        header(c, "Storage");
        StorageAudit.Report rep = storageReport;
        if (rep == null) {
            loadStorage(false);
            text(c, "Measuring internal storage, ROMs, saves & frontend folders...", 64, 180, 24, cQuiet(), false, W - 128);
            hints(c, "B", "Back");
            return;
        }

        // Precision capacity bar (exact StatFs bytes)
        float barX = 64, barY = 114, barW = W - 128, barH = 14;
        float barR = Math.min(7f, theme.tileRadius);
        float usedFrac = rep.totalBytes > 0 ? Math.max(0f, Math.min(1f, (float) rep.usedBytes / (float) rep.totalBytes)) : 0f;
        p.setColor(cSlab());
        c.drawRoundRect(new RectF(barX, barY, barX + barW, barY + barH), barR, barR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(cBorder());
        c.drawRoundRect(new RectF(barX, barY, barX + barW, barY + barH), barR, barR, p);
        p.setStyle(Paint.Style.FILL);
        if (usedFrac > 0.005f) {
            p.setColor(usedFrac > 0.88f ? cWarn() : cInk());
            c.drawRoundRect(new RectF(barX, barY, barX + Math.max(14, barW * usedFrac), barY + barH), barR, barR, p);
        }

        p.setFontFeatureSettings("tnum");
        String capLeft = rep.totalBytes > 0
            ? StorageAudit.formatBytes(rep.usedBytes) + " used · " + StorageAudit.formatBytes(rep.freeBytes) + " free"
            : "Internal capacity unavailable";
        String capRight = rep.totalBytes > 0 ? StorageAudit.formatBytes(rep.totalBytes) + " total" : "";
        metaText(c, capLeft, 64, 158, 21, cInk(), true, 760);
        if (!capRight.isEmpty()) {
            p.setTextSize(theme.monoMeta ? 17.5f : 19f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            metaText(c, capRight, W - 64 - p.measureText(capRight), 158, 19, cQuiet(), false, 300);
        }
        p.setFontFeatureSettings(null);

        p.setColor(cBorder());
        c.drawRect(64, 184, W - 64, 185.2f, p);

        // Two-column split: left buckets (D-pad navigable), right top space-eaters & safety guidance
        float lx = 64, lw = 460, rx = 556, rw = W - 64 - rx, topY = 212;
        float rowH = 98, rowGap = 14;
        float cardR = Math.min(12f, theme.tileRadius);
        for (int i = 0; i < rep.buckets.size(); i++) {
            StorageAudit.Bucket b = rep.buckets.get(i);
            float y = topY + i * (rowH + rowGap);
            RectF box = new RectF(lx, y, lx + lw, y + rowH);
            boolean on = s.focus == i;
            final int idx = i;
            nodes.add(new Node(new Focus.Item("st:" + b.id, box.left, box.top, box.right, box.bottom),
                new RectF(box), () -> { s.focus = idx; invalidate(); }, null, true));

            if (on) {
                focusFill(c, box, cRaised());
            } else {
                p.setColor(cSlab());
                c.drawRoundRect(box, cardR, cardR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.1f);
                p.setColor(cBorder());
                c.drawRoundRect(box, cardR, cardR, p);
                p.setStyle(Paint.Style.FILL);
            }

            float tRes = tallyReserve(on);
            p.setLetterSpacing(-0.015f);
            text(c, b.title, box.left + 22, box.top + 40, 24, on ? cInk() : cQuiet(), true, 260 - tRes);
            p.setLetterSpacing(0f);
            metaText(c, b.summary, box.left + 22, box.top + 70, 17.5f, on ? cQuiet() : cFaint(), false, 260 - tRes);

            p.setFontFeatureSettings("tnum");
            String sz = StorageAudit.formatBytes(b.bytes);
            p.setTextSize(theme.monoMeta ? 21.2f : 23f);
            p.setTypeface(theme.monoMeta ? monoBold : bold);
            metaText(c, sz, box.right - 20 - tRes - p.measureText(sz), box.top + 56, 23, on ? cInk() : cQuiet(), true, 160);
            p.setFontFeatureSettings(null);
        }

        // Right detail slab for focused bucket
        int curIdx = Math.max(0, Math.min(s.focus, rep.buckets.size() - 1));
        StorageAudit.Bucket cur = rep.buckets.get(curIdx);
        float panelR = Math.min(14f, theme.tileRadius);
        RectF detail = new RectF(rx, topY, rx + rw, H - 96);
        p.setColor(cSlab());
        c.drawRoundRect(detail, panelR, panelR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(cBorder());
        c.drawRoundRect(detail, panelR, panelR, p);
        p.setStyle(Paint.Style.FILL);

        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.05f);
        metaText(c, cur.title.toUpperCase(Locale.ROOT) + " BREAKDOWN", detail.left + 26, detail.top + 40, 16, cQuiet(), true, detail.width() - 52);
        p.setLetterSpacing(0f);
        p.setColor(cBorder());
        c.drawRect(detail.left + 26, detail.top + 54, detail.right - 26, detail.top + 55.2f, p);

        float iy = detail.top + 92;
        if (cur.topItems.isEmpty()) {
            text(c, "No files found in this category.", detail.left + 26, iy, 20, cQuiet(), false, detail.width() - 52);
        } else {
            p.setFontFeatureSettings("tnum");
            int shownCount = Math.min(7, cur.topItems.size());
            boolean isRoms = "roms".equals(cur.id);
            for (int i = 0; i < shownCount; i++) {
                StorageAudit.Entry e = cur.topItems.get(i);
                String label = isRoms ? friendlyStorageFolder(e.label) : e.label;
                String sz = StorageAudit.formatBytes(e.bytes);
                String fc = e.files + (e.files == 1 ? " file" : " files");
                p.setTextSize(theme.monoMeta ? 17.5f : 19f);
                p.setTypeface(theme.monoMeta ? monoBold : bold);
                float sw = p.measureText(sz);
                float sizeColW = 112f;
                p.setTextSize(theme.monoMeta ? 16.5f * 0.92f : 16.5f);
                p.setTypeface(theme.monoMeta ? mono : sans);
                float fcW = Math.min(100f, p.measureText(fc));
                float fcRight = detail.right - 26 - sizeColW - 16;
                text(c, label, detail.left + 26, iy, 20, cInk(), false, Math.max(80f, fcRight - 110f - (detail.left + 26)));
                metaText(c, fc, fcRight - fcW, iy, 16.5f, cFaint(), false, 100);
                metaText(c, sz, detail.right - 26 - sw, iy, 19, cInk(), true, sw + 4);
                iy += 48;
            }
            if (cur.topItems.size() > shownCount) {
                int restCount = cur.topItems.size() - shownCount;
                int restFiles = 0;
                long restBytes = 0;
                for (int i = shownCount; i < cur.topItems.size(); i++) {
                    restFiles += cur.topItems.get(i).files;
                    restBytes += cur.topItems.get(i).bytes;
                }
                String restLabel = "+ " + restCount + (restCount == 1 ? " other folder" : " other folders");
                String sz = StorageAudit.formatBytes(restBytes);
                String fc = restFiles + (restFiles == 1 ? " file" : " files");
                p.setTextSize(theme.monoMeta ? 16.5f : 18f);
                p.setTypeface(theme.monoMeta ? mono : medium);
                float sw = p.measureText(sz);
                float sizeColW = 112f;
                p.setTextSize(theme.monoMeta ? 15.5f * 0.92f : 15.5f);
                p.setTypeface(theme.monoMeta ? mono : sans);
                float fcW = Math.min(100f, p.measureText(fc));
                float fcRight = detail.right - 26 - sizeColW - 16;
                text(c, restLabel, detail.left + 26, iy + 2, 18, cQuiet(), false, Math.max(80f, fcRight - 110f - (detail.left + 26)));
                metaText(c, fc, fcRight - fcW, iy + 2, 15.5f, cFaint(), false, 100);
                metaText(c, sz, detail.right - 26 - sw, iy + 2, 18, cQuiet(), false, sw + 4);
            }
            p.setFontFeatureSettings(null);
        }

        // Bottom architectural guidance note inside detail slab
        Parked pk = host.parked();
        int queuedPark = pk != null ? pk.countByState(Parked.WANT_PARK) : 0;
        int archivedPark = pk != null ? pk.countByState(Parked.ARCHIVED) : 0;
        String guidance = cur.note;
        if ("roms".equals(cur.id) && (queuedPark > 0 || archivedPark > 0)) {
            guidance = queuedPark + " queued to park · " + archivedPark + " archived on Mac. Run tools/nova_tidy.py --sync-parked ~/nova-vault.";
        }
        p.setColor(cBorder());
        c.drawRect(detail.left + 26, detail.bottom - 102, detail.right - 26, detail.bottom - 100.8f, p);
        para(c, guidance, detail.left + 26, detail.bottom - 68, 17, cQuiet(), detail.width() - 52, 3);

        hints(c, "Y", "Rescan", "B", "Back");
    }

    /** Subtle 12-ray geometric burst around the winning cover when Roulette locks in. */
    private void drawRouletteSparks(Canvas c, Catalogue.Game cur, RectF box, long now) {
        if (rouletteLockedAt <= 0L) return;
        float t = (now - rouletteLockedAt) / 380f;
        if (t < 0f || t >= 1f) return;
        moving = true;
        float ease = 1f - (1f - t) * (1f - t) * (1f - t);
        int alpha = Math.round(210f * (1f - t));
        if (alpha <= 2) return;
        Integer acc = coverAccent.get(cur.editionId());
        int tintRgb = (acc != null ? acc : cFocus()) & 0x00FFFFFF;
        float cx = box.centerX(), cy = box.centerY();
        float rx = box.width() * 0.5f + 10f, ry = box.height() * 0.5f + 10f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 12; i++) {
            double ang = (Math.PI * 2.0 * i) / 12.0 + 0.26;
            float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);
            float r0 = 8f + 34f * ease;
            float len = (i % 2 == 0 ? 18f : 11f) * (1f - 0.55f * ease);
            float sx = cx + cos * (rx + r0), sy = cy + sin * (ry + r0);
            float ex = sx + cos * len, ey = sy + sin * len;
            p.setStrokeWidth(i % 2 == 0 ? 2.6f : 1.8f);
            p.setColor((alpha << 24) | (i % 2 == 0 ? (cFocus() & 0x00FFFFFF) : tintRgb));
            c.drawLine(sx, sy, ex, ey, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    // Authentic 5x7 dot-matrix glyph bitmaps for Pocket DMG OLED Desk Clock (0..9, 1-col ':', and blank well).
    private static final String[][] DMG_DIGITS = {
        {"01110", "10001", "10001", "10001", "10001", "10001", "01110"}, // 0
        {"00100", "01100", "00100", "00100", "00100", "00100", "01110"}, // 1
        {"01110", "10001", "00001", "00110", "01000", "10000", "11111"}, // 2
        {"11110", "00001", "00001", "01110", "00001", "00001", "11110"}, // 3
        {"00010", "00110", "01010", "10010", "11111", "00010", "00010"}, // 4
        {"11111", "10000", "11110", "00001", "00001", "10001", "01110"}, // 5
        {"01110", "10000", "11110", "10001", "10001", "10001", "01110"}, // 6
        {"11111", "00001", "00010", "00100", "01000", "01000", "01000"}, // 7
        {"01110", "10001", "10001", "01110", "10001", "10001", "01110"}, // 8
        {"01110", "10001", "10001", "01111", "00001", "00001", "01110"}, // 9
        {"0", "0", "1", "0", "1", "0", "0"},                             // : (crisp 2-dot matrix colon)
        {"00000", "00000", "00000", "00000", "00000", "00000", "00000"}  // blank 12h leading well
    };

    /** Returns the most recently played non-app game from History (cached by event count). */
    private Catalogue.Game curtainLastPlayedGame() {
        if (library == null) return null;
        int sz = library.history().events().size();
        if (sz == cachedHistCount) return cachedLastPlayed;
        cachedHistCount = sz;
        cachedLastPlayed = null;
        for (String ed : library.history().recent(12)) {
            Catalogue.Game g = library.byEdition(ed);
            if (g != null && !g.isApp()) {
                cachedLastPlayed = g;
                break;
            }
        }
        return cachedLastPlayed;
    }

    /** Pure #000 OLED burn-in care curtain & instant stand Desk Clock; wakes in 1 frame on any input. */
    private void drawOledCurtain(Canvas c, Screen s, long now) {
        long idleMs = host.prefs() != null ? host.prefs().curtainMs() : 45_000L;
        boolean allow = idleMs > 0L && s.kind == Kind.HOME && flipTarget < 0.5f && flipPeek < 0.02f && toastUntil <= now;
        boolean want = curtainPreview || (allow && (now - lastInputAt) >= idleMs);
        if (want && curtainAlpha < 0.01f && !curtainPreview) {
            curtainLegendUntil = now + 5000L;
        }
        curtainAlpha = ease(curtainAlpha, want ? 1f : 0f, 0.01f);
        if (curtainAlpha < 0.01f) return;

        p.setColor(0xFF000000);
        p.setAlpha((int) (255 * Math.min(1f, curtainAlpha)));
        c.drawRect(0, 0, W, H, p);

        // Gentle per-minute 14px x 10px OLED pixel orbit runs in BOTH idle sleep and Desk Clock stand mode.
        long min = System.currentTimeMillis() / 60000L;
        float driftX = (float) Math.sin(min * 0.7) * 14f;
        float driftY = (float) Math.cos(min * 0.5) * 10f;

        int resolvedFace = curtainPreview && curtainBrowseFace > 0
            ? curtainBrowseFace
            : (host.prefs() != null ? host.prefs().effectiveFace(theme.id) : Prefs.FACE_FLAP);
        curtainFullBox.set(driftX, driftY, W + driftX, H + driftY);
        drawClockFace(c, curtainFullBox, resolvedFace, curtainAlpha, false, now, curtainLastPlayedGame());

        // Single deduplicated standby tick (never chains or amplifies postInvalidateDelayed).
        if (resolvedFace == Prefs.FACE_FLAP && flapChangedAt > 0L && (now - flapChangedAt) < 300L) {
            moving = true;
        } else if (resolvedFace == Prefs.FACE_MONOLITH) {
            scheduleClockTick(50L);
        } else if (resolvedFace == Prefs.FACE_BRAUN) {
            scheduleClockTick(250L);
        } else if (resolvedFace == Prefs.FACE_PVM || resolvedFace == Prefs.FACE_FLAP) {
            scheduleClockTick(500L);
        } else if (curtainLegendUntil > now) {
            scheduleClockTick(250L);
        } else {
            removeCallbacks(clockTick);
        }
        p.setAlpha(255);
    }

    /**
     * Shared pure-#000 OLED Desk Clock renderer used identically by full-screen Desk Clock / sleep curtain
     * and the live Settings preview stage so preview and hardware stay 100% faithful.
     */
    private void drawClockFace(Canvas c, RectF box, int face, float alpha, boolean mini, long now,
                               Catalogue.Game lastGame) {
        if (alpha <= 0.01f) return;
        float cx = box.centerX(), cy = box.centerY();
        long wallMs = System.currentTimeMillis();
        clockCal.setTimeInMillis(wallMs);
        int h24 = clockCal.get(Calendar.HOUR_OF_DAY);
        int mn = clockCal.get(Calendar.MINUTE);
        int sec = clockCal.get(Calendar.SECOND);
        int msPart = clockCal.get(Calendar.MILLISECOND);
        boolean is24 = host.prefs() != null && host.prefs().clock24h;
        int hDisp = is24 ? h24 : (h24 % 12 == 0 ? 12 : h24 % 12);
        String ampm = is24 ? "" : (h24 < 12 ? "AM" : "PM");
        String hh = String.format(Locale.ROOT, is24 ? "%02d" : "%d", hDisp);
        String hhCell = String.format(Locale.ROOT, is24 ? "%02d" : "%2d", hDisp);
        String hh2 = String.format(Locale.ROOT, "%02d", hDisp);
        String mm = String.format(Locale.ROOT, "%02d", mn);
        String ss = String.format(Locale.ROOT, "%02d", sec);
        clockDateBuf.setTime(wallMs);
        String dateStr = clockDateFmt.format(clockDateBuf).toUpperCase(Locale.ROOT);
        String gameTitle = lastGame != null ? lastGame.setTitle() : "";
        String sysId = lastGame != null ? lastGame.systemId() : "";
        String sysShort = lastGame != null && library != null ? library.shortName(sysId) : "";
        String gameLine = !gameTitle.isEmpty()
            ? (!sysShort.isEmpty() ? (gameTitle + " · " + sysShort) : gameTitle)
            : "";

        int aFull = Math.round(255 * alpha);
        int aHi = Math.round(240 * alpha);
        int aMid = Math.round(195 * alpha);

        p.setFontFeatureSettings("tnum");
        switch (face) {
            case Prefs.FACE_BRAUN: {
                // Field 01 Braun / Teenage Engineering 60-tick hairline dial + radial orange baton.
                float rad = (mini ? 124f : 235f);
                float dialCy = cy - (mini ? 4f : 28f);
                for (int i = 0; i < 60; i++) {
                    double ang = Math.toRadians(i * 6.0 - 90.0);
                    boolean major = (i % 5 == 0);
                    float r0 = rad - (major ? 16f : 8f) * (mini ? 0.65f : 1f);
                    float r1 = rad;
                    p.setColor(major ? 0xFFE6E2DA : 0xFF7B7870);
                    p.setAlpha(Math.round((major ? 205 : 120) * alpha));
                    p.setStrokeWidth((major ? 2.2f : 1.1f) * (mini ? 0.7f : 1f));
                    c.drawLine(cx + (float) Math.cos(ang) * r0, dialCy + (float) Math.sin(ang) * r0,
                        cx + (float) Math.cos(ang) * r1, dialCy + (float) Math.sin(ang) * r1, p);
                }
                // Crisp Braun International Orange second baton sitting right on the tick ring.
                double sAng = Math.toRadians(((sec + (Math.floor(msPart / 250.0) * 0.25)) * 6.0) - 90.0);
                float b0 = rad - (mini ? 16f : 28f);
                float b1 = rad + (mini ? 3f : 5f);
                p.setColor(0xFFE8471E);
                p.setAlpha(aFull);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(mini ? 3.2f : 5.4f);
                c.drawLine(cx + (float) Math.cos(sAng) * b0, dialCy + (float) Math.sin(sAng) * b0,
                    cx + (float) Math.cos(sAng) * b1, dialCy + (float) Math.sin(sAng) * b1, p);
                p.setStrokeCap(Paint.Cap.BUTT);
                // Clean geometric sans center readout with tabular numerals
                String main = hh + ":" + mm;
                p.setTypeface(heavy);
                p.setTextSize(mini ? 46f : 96f);
                p.setColor(Prefs.CLOCK_BRAUN_INK);
                p.setAlpha(aHi);
                c.drawText(main, cx - p.measureText(main) / 2f, dialCy + (mini ? 15f : 30f), p);
                String meta = dateStr + (ampm.isEmpty() ? "" : (" · " + ampm));
                p.setTypeface(medium);
                p.setTextSize(mini ? 12.5f : 19f);
                p.setColor(Prefs.CLOCK_BRAUN_META);
                p.setAlpha(aMid);
                c.drawText(meta, cx - p.measureText(meta) / 2f, dialCy + (mini ? 38f : 74f), p);
                if (!mini && !gameLine.isEmpty()) {
                    // Bottom viewfinder-bracketed last-played tag anchored to drifting box.bottom.
                    String tag = "LAST · " + gameLine.toUpperCase(Locale.ROOT);
                    p.setTypeface(medium);
                    p.setTextSize(19f);
                    String ft = fit(tag, W - 260f);
                    float tw = p.measureText(ft);
                    RectF tb = new RectF(cx - tw / 2f - 24f, box.bottom - 186f, cx + tw / 2f + 24f, box.bottom - 134f);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(2.4f);
                    p.setStrokeCap(Paint.Cap.SQUARE);
                    p.setColor(0xFFE8471E);
                    p.setAlpha(aHi);
                    float leg = 10f;
                    c.drawLine(tb.left, tb.top + leg, tb.left, tb.top, p);
                    c.drawLine(tb.left, tb.top, tb.left + leg, tb.top, p);
                    c.drawLine(tb.right - leg, tb.top, tb.right, tb.top, p);
                    c.drawLine(tb.right, tb.top, tb.right, tb.top + leg, p);
                    c.drawLine(tb.left, tb.bottom - leg, tb.left, tb.bottom, p);
                    c.drawLine(tb.left, tb.bottom, tb.left + leg, tb.bottom, p);
                    c.drawLine(tb.right - leg, tb.bottom, tb.right, tb.bottom, p);
                    c.drawLine(tb.right, tb.bottom - leg, tb.right, tb.bottom, p);
                    p.setStrokeCap(Paint.Cap.BUTT);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Prefs.CLOCK_BRAUN_INK);
                    p.setAlpha(aHi);
                    c.drawText(ft, cx - tw / 2f, tb.centerY() + 7f, p);
                }
                break;
            }
            case Prefs.FACE_PVM: {
                // Sony Trinitron PVM Broadcast Monitor clock on 100% pure #000 OLED + CRT digit scanlines.
                float padX = mini ? 26f : 112f, padY = mini ? 26f : 118f;
                float inset = mini ? 12f : 26f;
                RectF safe = new RectF(box.left + padX, box.top + padY, box.right - padX, box.bottom - padY - (mini ? 0f : 44f));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(mini ? 1.4f : 2.0f);
                p.setColor(0xFFE89B2D);
                p.setAlpha(Math.round(145 * alpha));
                c.drawRoundRect(safe, 3f, 3f, p);
                // Safe-area midpoint ticks
                float my = safe.centerY();
                c.drawLine(safe.left - (mini ? 4f : 8f), my, safe.left + (mini ? 4f : 8f), my, p);
                c.drawLine(safe.right - (mini ? 4f : 8f), my, safe.right + (mini ? 4f : 8f), my, p);
                p.setStyle(Paint.Style.FILL);
                // Top-left broadcast deck label & symmetric top-right pulsing WCAG AA STBY tally
                p.setTypeface(monoBold);
                p.setTextSize(mini ? 11.5f : 18f);
                p.setColor(Prefs.CLOCK_PVM_INK);
                p.setAlpha(aMid);
                c.drawText("PVM-20M4U · " + dateStr, safe.left + inset, safe.top + (mini ? 22f : 40f), p);
                boolean blink = ((wallMs / 1000L) % 2L) == 0L;
                float stbyW = p.measureText("STBY");
                float stbyX = safe.right - inset - stbyW;
                float ledR = mini ? 3.5f : 5.5f;
                float ledX = stbyX - (mini ? 9f : 14f) - ledR;
                float ledY = safe.top + (mini ? 18f : 33f);
                p.setColor(Prefs.CLOCK_PVM_STBY);
                p.setAlpha(Math.round((blink ? 245 : 145) * alpha));
                c.drawCircle(ledX, ledY, ledR, p);
                p.setAlpha(aFull);
                c.drawText("STBY", stbyX, safe.top + (mini ? 22f : 40f), p);
                // Giant amber phosphor clock with pure-black horizontal CRT scanlines over digits ONLY
                String tc = hh2 + ":" + mm + ":" + ss;
                p.setTypeface(monoBold);
                p.setTextSize(mini ? 44f : 108f);
                p.setColor(Prefs.CLOCK_PVM_INK);
                p.setAlpha(aFull);
                float tcW = p.measureText(tc);
                float tcX = cx - tcW / 2f;
                float tcY = safe.centerY() + (mini ? 16f : 34f);
                c.drawText(tc, tcX, tcY, p);
                // Cut crisp opaque #000 CRT scanlines across the amber phosphor digits while background stays true #000
                p.setColor(0xFF000000);
                p.setAlpha(Math.round(235 * alpha));
                float slTop = tcY - (mini ? 38f : 86f), slBot = tcY + 4f, slPitch = mini ? 3f : 4f;
                for (float sy = slTop; sy < slBot; sy += slPitch) {
                    c.drawRect(tcX - 4f, sy, tcX + tcW + 4f, sy + (mini ? 1.0f : 1.3f), p);
                }
                // Truthful NTSC 4:3 broadcast format label shown in BOTH 12h and 24h modes
                String modeTag = "NTSC 4:3 · " + (is24 ? "24H" : ampm);
                p.setColor(Prefs.CLOCK_PVM_INK);
                p.setTextSize(mini ? 13f : 22f);
                p.setAlpha(aMid);
                c.drawText(modeTag, cx - p.measureText(modeTag) / 2f, safe.centerY() + (mini ? 38f : 82f), p);
                if (!mini && !gameLine.isEmpty()) {
                    String slug = "LAST · " + gameLine.toUpperCase(Locale.ROOT);
                    p.setTypeface(mono);
                    p.setTextSize(20f);
                    p.setColor(0xFFEEEBE2);
                    p.setAlpha(aHi);
                    String fs = fit(slug, safe.width() - inset * 2f);
                    c.drawText(fs, safe.left + inset, safe.bottom - 26f, p);
                }
                break;
            }
            case Prefs.FACE_DMG: {
                // 1989 Game Boy Pocket 5x7 dot-matrix phosphor clock on pure #000 OLED.
                float padX = mini ? 24f : 118f, padY = mini ? 24f : 118f;
                RectF bezel = new RectF(box.left + padX, box.top + padY, box.right - padX, box.bottom - padY - (mini ? 0f : 44f));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(mini ? 1.8f : 2.5f);
                p.setColor(0xFF7D9352);
                p.setAlpha(Math.round(150 * alpha));
                c.drawRect(bezel, p);
                p.setStyle(Paint.Style.FILL);
                // Authentic top-left bezel BATTERY LED so the entire center matrix sits on true center axis.
                float ledX = bezel.left + (mini ? 16f : 32f);
                float ledY = bezel.top + (mini ? 18f : 36f);
                p.setColor(0xFFE04434);
                p.setAlpha(aHi);
                c.drawCircle(ledX, ledY, mini ? 3.2f : 5.5f, p);
                if (!mini) {
                    p.setTypeface(monoBold);
                    p.setTextSize(14f);
                    p.setColor(Prefs.CLOCK_DMG_INK);
                    p.setAlpha(aMid);
                    c.drawText("BATT", ledX + 14f, ledY + 5f, p);
                }
                // Custom 5x7 dot-matrix digits with 2-dot colon, visually centered on bezel.centerX().
                String dig = hh + ":" + mm;
                float dot = mini ? 7.5f : 19f;
                float gap = mini ? 2.2f : 5f;
                float cell = dot + gap;
                float charGap = mini ? 10f : 24f;
                float totalW = 0f;
                for (int ci = 0; ci < dig.length(); ci++) {
                    int cols = dig.charAt(ci) == ':' ? 1 : 5;
                    totalW += cols * cell - gap;
                    if (ci < dig.length() - 1) totalW += charGap;
                }
                float totalH = 7f * cell - gap;
                float gx = bezel.centerX() - totalW / 2f;
                float dy0 = bezel.centerY() - totalH / 2f - (mini ? 8f : 24f);
                for (int ci = 0; ci < dig.length(); ci++) {
                    char ch = dig.charAt(ci);
                    int gi = ch == ':' ? 10 : ch == ' ' ? 11 : Math.max(0, Math.min(9, ch - '0'));
                    String[] rows = DMG_DIGITS[gi];
                    int cols = rows[0].length();
                    for (int ry = 0; ry < 7; ry++) {
                        String rowBits = rows[ry];
                        for (int rx = 0; rx < cols; rx++) {
                            boolean lit = rowBits.charAt(rx) == '1';
                            p.setColor(lit ? Prefs.CLOCK_DMG_INK : 0xFF1A2213);
                            p.setAlpha(Math.round((lit ? 242 : 165) * alpha));
                            float px0 = gx + rx * cell, py0 = dy0 + ry * cell;
                            c.drawRect(px0, py0, px0 + dot, py0 + dot, p);
                        }
                    }
                    gx += cols * cell - gap + charGap;
                }
                // Date + truthful CART:/DISC:/LAST: media footer aligned on the exact same vertical centerline
                String sub = (ampm.isEmpty() ? dateStr : (ampm + " · " + dateStr));
                p.setTypeface(monoBold);
                p.setTextSize(mini ? 12.5f : 20f);
                p.setColor(Prefs.CLOCK_DMG_INK);
                p.setAlpha(aHi);
                c.drawText(sub, bezel.centerX() - p.measureText(sub) / 2f,
                    dy0 + totalH + (mini ? 24f : 56f), p);
                if (!mini && !gameLine.isEmpty()) {
                    String media = Prefs.mediaPrefix(sysId) + ": " + gameLine.toUpperCase(Locale.ROOT);
                    p.setTypeface(mono);
                    p.setTextSize(19f);
                    p.setColor(0xFFB5CC82);
                    p.setAlpha(aHi);
                    String fc = fit(media, bezel.width() - 80f);
                    c.drawText(fc, bezel.centerX() - p.measureText(fc) / 2f, bezel.bottom - 28f, p);
                }
                break;
            }
            case Prefs.FACE_SERIF: {
                // Quiet geometric sans timepiece strictly centered on cx with balanced optical framing (zero serif).
                String main = hh + ":" + mm;
                float baseY = cy - (mini ? 2f : 18f);
                p.setFontFeatureSettings(null);
                p.setTypeface(heavy);
                p.setLetterSpacing(-0.03f);
                p.setTextSize(mini ? 64f : 152f);
                p.setColor(Prefs.CLOCK_SERIF_INK);
                p.setAlpha(aHi);
                c.drawText(main, cx - p.measureText(main) / 2f, baseY, p);
                p.setLetterSpacing(0f);
                p.setFontFeatureSettings("tnum");
                // Delicate hairline rule centered strictly under lockup
                float ruleW = mini ? 180f : 380f;
                p.setColor(0xFF9C978D);
                p.setAlpha(Math.round(135 * alpha));
                c.drawRect(cx - ruleW / 2f, baseY + (mini ? 16f : 36f), cx + ruleW / 2f, baseY + (mini ? 17.2f : 37.5f), p);
                String metaLine = (ampm.isEmpty() ? "" : (ampm + " · ")) + dateStr;
                p.setTypeface(medium);
                p.setLetterSpacing(0.11f);
                p.setTextSize(mini ? 12f : 19f);
                p.setColor(Prefs.CLOCK_SERIF_META);
                p.setAlpha(aMid);
                c.drawText(metaLine, cx - p.measureText(metaLine) / 2f, baseY + (mini ? 38f : 78f), p);
                p.setLetterSpacing(0f);
                if (!mini && !gameLine.isEmpty()) {
                    p.setTypeface(sans);
                    p.setTextSize(22f);
                    p.setColor(0xFFE8E4DC);
                    p.setAlpha(aHi);
                    String fg = fit(gameLine, W - 240f);
                    c.drawText(fg, cx - p.measureText(fg) / 2f, baseY + 128f, p);
                }
                break;
            }
            case Prefs.FACE_MONOLITH: {
                // PS2 Midnight ice-cyan clock unified above breathing cobalt monoliths (zero per-frame allocs).
                int towers = 9;
                float tW = (mini ? 18f : 44f), tGap = (mini ? 12f : 26f);
                float totalTW = towers * tW + (towers - 1) * tGap;
                float tx0 = cx - totalTW / 2f;
                float floorY = box.bottom - (mini ? 18f : 164f);
                float phase = (now % 9000L) / 9000f * (float) (Math.PI * 2.0);
                float maxTH = mini ? 104f : 276f;
                for (int i = 0; i < towers; i++) {
                    float breath = 1f + 0.08f * (float) Math.sin(phase + i * 0.72f);
                    float th = maxTH * MONOLITH_BASE_H[i] * breath;
                    float x0 = tx0 + i * (tW + tGap);
                    float topY = floorY - th;
                    // Layered translucent cobalt monolith planes (no per-frame LinearGradient allocations)
                    monoTowerRect.set(x0, topY, x0 + tW, floorY);
                    p.setColor(0xFF1A428A);
                    p.setAlpha(Math.round(32 * alpha));
                    c.drawRoundRect(monoTowerRect, 3f, 3f, p);
                    monoTowerRect.set(x0, topY, x0 + tW, topY + th * 0.55f);
                    p.setColor(0xFF3A82D8);
                    p.setAlpha(Math.round(44 * alpha));
                    c.drawRoundRect(monoTowerRect, 3f, 3f, p);
                    monoTowerRect.set(x0, topY, x0 + tW, topY + th * 0.22f);
                    p.setColor(0xFF60B8FF);
                    p.setAlpha(Math.round(52 * alpha));
                    c.drawRoundRect(monoTowerRect, 3f, 3f, p);
                    p.setColor(0xFF7CC8FF);
                    p.setAlpha(Math.round(165 * alpha));
                    c.drawRect(x0 + 2f, topY, x0 + tW - 2f, topY + (mini ? 1.6f : 2.6f), p);
                }
                // Luminous ice-cyan clock poised cleanly above the monolith skyline
                String main = hh + ":" + mm;
                p.setTypeface(bold);
                p.setTextSize(mini ? 54f : 126f);
                p.setColor(Prefs.CLOCK_MONOLITH_INK);
                p.setAlpha(aFull);
                float clockY = box.top + (mini ? 90f : 318f);
                c.drawText(main, cx - p.measureText(main) / 2f, clockY, p);
                String meta = (ampm.isEmpty() ? "" : (ampm + " · ")) + dateStr;
                p.setTypeface(medium);
                p.setTextSize(mini ? 13f : 20f);
                p.setColor(Prefs.CLOCK_MONOLITH_META);
                p.setAlpha(aHi);
                c.drawText(meta, cx - p.measureText(meta) / 2f, clockY + (mini ? 25f : 48f), p);
                if (!mini && !gameLine.isEmpty()) {
                    p.setTypeface(sans);
                    p.setTextSize(21f);
                    p.setColor(0xFFDCEBFF);
                    p.setAlpha(aHi);
                    String fg = fit(gameLine, W - 240f);
                    c.drawText(fg, cx - p.measureText(fg) / 2f, box.bottom - 104f, p);
                }
                break;
            }
            default: {
                // FACE_FLAP: Mechanical Solari split-flap departure board (3 centered cards for 1-9 in 12h mode, 4 otherwise).
                boolean brassAccent = "famicom".equals(theme.id);
                float cardW = mini ? 58f : 146f;
                float cardH = mini ? 88f : 216f;
                float digitGap = mini ? 8f : 18f;
                float colonW = mini ? 22f : 50f;
                boolean threeCard = !is24 && hDisp < 10;
                float totalW = threeCard ? (cardW * 3f + digitGap + colonW) : (cardW * 4f + digitGap * 2f + colonW);
                float x0 = cx - totalW / 2f;
                float colonX = threeCard ? (x0 + cardW + colonW * 0.5f) : cx;
                float y0 = cy - cardH / 2f - (mini ? 10f : 38f);
                float cr = mini ? 6f : 12f;
                String flapText = hhCell + mm;
                if (!mini) {
                    if (prevFlapText.length() == 4 && !prevFlapText.equals(flapText)) {
                        flapFromText = prevFlapText;
                        flapChangedAt = now;
                    }
                    prevFlapText = flapText;
                }
                float flipT = (!mini && flapChangedAt > 0L) ? Math.min(1f, (now - flapChangedAt) / 280f) : 1f;
                int startIdx = threeCard ? 1 : 0;
                for (int i = startIdx; i < 4; i++) {
                    float fx = threeCard
                        ? (i == 1 ? x0 : i == 2 ? (x0 + cardW + colonW) : (x0 + cardW * 2f + colonW + digitGap))
                        : (x0 + i * cardW + (i == 1 ? digitGap : i == 2 ? (digitGap + colonW) : i == 3 ? (digitGap * 2f + colonW) : 0f));
                    RectF tile = new RectF(fx, y0, fx + cardW, y0 + cardH);
                    // Upper flap
                    p.setColor(0xFF17191E);
                    p.setAlpha(aFull);
                    c.drawRoundRect(tile, cr, cr, p);
                    // Slightly darker lower half for real physical lighting depth
                    p.setColor(0xFF101216);
                    p.setAlpha(aFull);
                    c.save();
                    c.clipRect(tile.left, tile.centerY(), tile.right, tile.bottom);
                    c.drawRoundRect(tile, cr, cr, p);
                    c.restore();
                    // Subtle border
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(mini ? 1.1f : 1.6f);
                    p.setColor(brassAccent ? 0xFFA8781E : 0xFF343842);
                    p.setAlpha(Math.round((brassAccent ? 180 : 190) * alpha));
                    c.drawRoundRect(tile, cr, cr, p);
                    p.setStyle(Paint.Style.FILL);
                    // True two-half mechanical split-flap fold (outgoing top folds down 0..0.5, incoming bottom unfolds 0.5..1.0)
                    char ch = flapText.charAt(i);
                    char oldCh = (flapFromText.length() == 4) ? flapFromText.charAt(i) : ch;
                    boolean digitChanged = !mini && oldCh != ch && flipT < 1f;
                    p.setTypeface(heavy);
                    p.setTextSize(mini ? 52f : 132f);
                    int glyphCol = brassAccent ? 0xFFF4EDE0 : Prefs.CLOCK_FLAP_INK;
                    float ny = tile.centerY() + (mini ? 19f : 47f);
                    if (digitChanged) {
                        // 1. Stationary incoming upper half behind the folding leaf
                        if (ch != ' ') {
                            String ns = String.valueOf(ch);
                            c.save();
                            c.clipRect(tile.left, tile.top, tile.right, tile.centerY());
                            p.setColor(glyphCol);
                            p.setAlpha(aFull);
                            c.drawText(ns, tile.centerX() - p.measureText(ns) / 2f, ny, p);
                            c.restore();
                        }
                        // 2. Stationary outgoing lower half beneath
                        if (oldCh != ' ') {
                            String os = String.valueOf(oldCh);
                            c.save();
                            c.clipRect(tile.left, tile.centerY(), tile.right, tile.bottom);
                            p.setColor(glyphCol);
                            p.setAlpha(aFull);
                            c.drawText(os, tile.centerX() - p.measureText(os) / 2f, ny, p);
                            c.restore();
                        }
                        // 3. Animated hinged flap leaf
                        if (flipT < 0.5f) {
                            float sY = Math.max(0.02f, 1f - flipT * 2f);
                            c.save();
                            c.clipRect(tile.left, tile.top, tile.right, tile.centerY());
                            c.scale(1f, sY, tile.centerX(), tile.centerY());
                            p.setColor(0xFF17191E);
                            p.setAlpha(aFull);
                            c.drawRoundRect(tile, cr, cr, p);
                            if (oldCh != ' ') {
                                String os = String.valueOf(oldCh);
                                p.setColor(glyphCol);
                                p.setAlpha(Math.round((0.55f + 0.45f * sY) * aFull));
                                c.drawText(os, tile.centerX() - p.measureText(os) / 2f, ny, p);
                            }
                            c.restore();
                        } else {
                            float sY = Math.max(0.02f, (flipT - 0.5f) * 2f);
                            c.save();
                            c.clipRect(tile.left, tile.centerY(), tile.right, tile.bottom);
                            c.scale(1f, sY, tile.centerX(), tile.centerY());
                            p.setColor(0xFF101216);
                            p.setAlpha(aFull);
                            c.drawRoundRect(tile, cr, cr, p);
                            if (ch != ' ') {
                                String ns = String.valueOf(ch);
                                p.setColor(glyphCol);
                                p.setAlpha(Math.round((0.55f + 0.45f * sY) * aFull));
                                c.drawText(ns, tile.centerX() - p.measureText(ns) / 2f, ny, p);
                            }
                            c.restore();
                        }
                    } else if (ch != ' ') {
                        String ds = String.valueOf(ch);
                        p.setColor(glyphCol);
                        p.setAlpha(aFull);
                        c.drawText(ds, tile.centerX() - p.measureText(ds) / 2f, ny, p);
                    }
                    // Thin mechanical split hinge + side rivets
                    p.setColor(0xFF000000);
                    p.setAlpha(aFull);
                    c.drawRect(tile.left, tile.centerY() - (mini ? 0.9f : 1.6f), tile.right, tile.centerY() + (mini ? 0.9f : 1.6f), p);
                    p.setColor(brassAccent ? 0xFFC59638 : 0xFF565C68);
                    p.setAlpha(aMid);
                    float pinW = mini ? 2.5f : 5f, pinH = mini ? 6f : 12f;
                    c.drawRect(tile.left, tile.centerY() - pinH / 2f, tile.left + pinW, tile.centerY() + pinH / 2f, p);
                    c.drawRect(tile.right - pinW, tile.centerY() - pinH / 2f, tile.right, tile.centerY() + pinH / 2f, p);
                }
                // Live pulsing center colon dots (invalidated every 500ms)
                boolean dotOn = ((wallMs / 1000L) % 2L) == 0L;
                p.setColor(brassAccent ? 0xFFC59638 : 0xFFDFE3EA);
                p.setAlpha(Math.round((dotOn ? 235 : 115) * alpha));
                float dotR = mini ? 3.2f : 6.5f;
                c.drawCircle(colonX, y0 + cardH * 0.34f, dotR, p);
                c.drawCircle(colonX, y0 + cardH * 0.66f, dotR, p);
                // AM/PM + Date strip below flaps
                String strip = (ampm.isEmpty() ? "" : (ampm + " · ")) + dateStr;
                p.setTypeface(bold);
                p.setLetterSpacing(0.08f);
                p.setTextSize(mini ? 12.5f : 19f);
                p.setColor(Prefs.CLOCK_FLAP_META);
                p.setAlpha(aHi);
                c.drawText(strip, cx - p.measureText(strip) / 2f, y0 + cardH + (mini ? 26f : 56f), p);
                p.setLetterSpacing(0f);
                if (!mini && !gameLine.isEmpty()) {
                    // Last-played pill card (omitted cleanly if no play history)
                    String gate = "LAST · " + gameLine;
                    p.setTypeface(medium);
                    p.setTextSize(19.5f);
                    String fg = fit(gate, W - 260f);
                    float gw = p.measureText(fg);
                    RectF gb = new RectF(cx - gw / 2f - 24f, y0 + cardH + 86f, cx + gw / 2f + 24f, y0 + cardH + 136f);
                    p.setColor(0xFF121418);
                    p.setAlpha(aFull);
                    c.drawRoundRect(gb, 8f, 8f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.3f);
                    p.setColor(brassAccent ? 0xFFA8781E : 0xFF3A3F4A);
                    p.setAlpha(aMid);
                    c.drawRoundRect(gb, 8f, 8f, p);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFEBECEF);
                    p.setAlpha(aHi);
                    c.drawText(fg, cx - gw / 2f, gb.centerY() + 7f, p);
                }
                break;
            }
        }
        p.setFontFeatureSettings(null);
        // Subtle top-right USB-C charging telemetry when docked on pure #000 OLED stand mode.
        if (!mini && charging && battery >= 0) {
            String chgStr = battery + "%" + (hwChargeWatts > 0 ? (" · " + hwChargeWatts + "W") : "");
            p.setFontFeatureSettings("tnum");
            p.setTypeface(medium);
            p.setTextSize(16.5f);
            float cw = p.measureText(chgStr);
            float tx = box.right - 48f - cw;
            int aChg = Math.round(188 * alpha);
            drawBolt(c, tx - 11f, box.top + 42f, 13.5f, Prefs.CLOCK_WAKE_INK, aChg);
            p.setColor(Prefs.CLOCK_WAKE_INK);
            p.setAlpha(aChg);
            c.drawText(chgStr, tx, box.top + 48f, p);
            p.setFontFeatureSettings(null);
        }
        // Auto-fading truthful wake/browse legend (gives clocks the full screen after 6s of stillness).
        if (!mini && curtainLegendUntil > now) {
            float rem = Math.min(1f, (curtainLegendUntil - now) / 900f);
            String wakeStr;
            if (!curtainPreview) {
                wakeStr = "Any button wakes";
            } else if (curtainSavedAt > 0L && (now - curtainSavedAt) < 2600L) {
                wakeStr = "Saved default: " + Prefs.curtainFaceName(face) + " · B Exit";
            } else {
                wakeStr = "◀ ▶ " + Prefs.curtainFaceName(face) + " · A Set default · B Exit";
            }
            p.setTypeface(medium);
            p.setTextSize(17.5f);
            p.setColor(Prefs.CLOCK_WAKE_INK);
            p.setAlpha(Math.round(198 * alpha * rem));
            c.drawText(wakeStr, cx - p.measureText(wakeStr) / 2f, box.bottom - 44f, p);
        }
        p.setAlpha(255);
    }

    /** Renders a 1280x960 offline PNG shelf & Play Log receipt poster to /sdcard/Pictures/Nova/. */
    private void exportSharePoster() {
        if (library == null) return;
        final File dir = host.posterDir();
        if (dir == null) {
            say("Storage folder unavailable");
            return;
        }
        final Bitmap bmp = Bitmap.createBitmap(1280, 960, Bitmap.Config.ARGB_8888);
        Canvas pc = new Canvas(bmp);
        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        pc.drawColor(cGround());
        // Header strip
        pp.setTypeface(theme.monoMeta ? monoBold : heavy);
        pp.setTextSize(36f);
        pp.setColor(cInk());
        pc.drawText("KOMA", 64f, 92f, pp);
        pp.setTypeface(theme.monoMeta ? mono : medium);
        pp.setTextSize(20f);
        pp.setColor(cQuiet());
        String sub = theme.name.toUpperCase(Locale.ROOT) + " · " + library.allGames().size() + " GAMES · "
            + History.formatPlayTime(library.history().totalAllPlayMs()) + " TRACKED";
        pc.drawText(sub, 64f, 126f, pp);
        int beatenCnt = host.beaten() != null ? host.beaten().count() : 0;
        if (beatenCnt > 0) {
            String bt = "★ " + beatenCnt + " BEATEN";
            pp.setFontFeatureSettings("tnum");
            pp.setTypeface(theme.monoMeta ? monoBold : bold);
            pp.setTextSize(20f);
            float bw = pp.measureText(bt) + 28f;
            RectF sb = new RectF(1216f - bw, 62f, 1216f, 102f);
            pp.setStyle(Paint.Style.STROKE);
            pp.setStrokeWidth(2f);
            pp.setColor(cOk());
            pc.drawRoundRect(sb, 6f, 6f, pp);
            pp.setStyle(Paint.Style.FILL);
            pc.drawText(bt, sb.left + 14f, sb.bottom - 12f, pp);
            pp.setFontFeatureSettings(null);
        }
        pp.setColor(cBorder());
        pc.drawRect(64f, 148f, 1216f, 150f, pp);

        // Featured 4-cover showcase strip from Continue / Top Played
        List<Catalogue.Game> shelf = library.continueRow(4);
        float cx = 64f, cy = 186f, ch = 310f;
        for (int i = 0; i < shelf.size(); i++) {
            Catalogue.Game g = shelf.get(i);
            float asp = Math.max(0.68f, Math.min(1.48f, rawAspect(g)));
            float cw = Math.min(340f, ch * asp);
            if (cx + cw > 1216f) break;
            RectF card = new RectF(cx, cy, cx + cw, cy + ch);
            drawArt(pc, g, card, theme.cardRadius, (int) cw, 1f, true);
            focusRing(pc, card, theme.cardRadius, i == 0);
            cx += cw + 24f;
        }

        // Ranked Top 6 Play Log strip below
        pp.setTypeface(theme.monoMeta ? monoBold : bold);
        pp.setTextSize(17f);
        pp.setColor(cQuiet());
        pc.drawText("MOST PLAYED ON RETROID POCKET NOVA", 64f, 554f, pp);
        pp.setColor(cBorder());
        pc.drawRect(64f, 568f, 1216f, 569.5f, pp);
        List<History.PlaySummary> rawTop = library.history().topPlayed(12);
        int shown = 0;
        for (History.PlaySummary ps : rawTop) {
            Catalogue.Game g = library.byEdition(ps.edition);
            if (g == null || g.isApp()) continue;
            int col = shown % 2, row = shown / 2;
            float rx = col == 0 ? 64f : 656f;
            float ry = 590f + row * 94f;
            RectF pill = new RectF(rx, ry, rx + 560f, ry + 78f);
            pp.setColor(cSlab());
            pc.drawRoundRect(pill, Math.min(10f, theme.tileRadius), Math.min(10f, theme.tileRadius), pp);
            pp.setStyle(Paint.Style.STROKE);
            pp.setStrokeWidth(1.2f);
            pp.setColor(cBorderStrong());
            pc.drawRoundRect(pill, Math.min(10f, theme.tileRadius), Math.min(10f, theme.tileRadius), pp);
            pp.setStyle(Paint.Style.FILL);
            pp.setFontFeatureSettings("tnum");
            pp.setTypeface(theme.monoMeta ? monoBold : bold);
            pp.setTextSize(16f);
            pp.setColor(cFaint());
            pc.drawText(String.format(Locale.ROOT, "%02d", shown + 1), pill.left + 18f, pill.top + 36f, pp);
            pp.setFontFeatureSettings(null);
            pp.setTypeface(theme.serifTitles ? serifBold : bold);
            pp.setTextSize(22f);
            pp.setColor(cInk());
            String t = g.setTitle();
            if (t.length() > 28) t = t.substring(0, 27) + "…";
            pc.drawText(t, pill.left + 52f, pill.top + 38f, pp);
            long ms = library.totalPlayMs(g);
            String dur = ms >= 60_000L ? History.formatPlayTime(ms) : (library.starts(g) + " starts");
            pp.setFontFeatureSettings("tnum");
            pp.setTypeface(theme.monoMeta ? monoBold : bold);
            pp.setTextSize(19f);
            pp.setColor(cOk());
            pc.drawText(dur, pill.right - 18f - pp.measureText(dur), pill.top + 38f, pp);
            pp.setFontFeatureSettings(null);
            pp.setTypeface(theme.monoMeta ? mono : medium);
            pp.setTextSize(14f);
            pp.setColor(cQuiet());
            pc.drawText(library.shortName(g.systemId()).toUpperCase(Locale.ROOT), pill.left + 52f, pill.top + 62f, pp);
            shown++;
            if (shown >= 6) break;
        }

        // Footer watermark
        pp.setFontFeatureSettings("tnum");
        pp.setTypeface(theme.monoMeta ? mono : medium);
        pp.setTextSize(15f);
        pp.setColor(cFaint());
        String stamp = "KOMA · OFFLINE · " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date());
        pc.drawText(stamp, 64f, 922f, pp);
        pp.setFontFeatureSettings(null);

        final String fname = "nova-poster-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date()) + ".png";
        host.background(() -> {
            String msg;
            try {
                if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("Could not create Pictures/Nova");
                File out = new File(dir, fname);
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                    if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                        throw new java.io.IOException("PNG encode failed");
                    }
                    fos.flush();
                    fos.getFD().sync();
                }
                msg = "Saved Pictures/Nova/" + fname;
            } catch (Exception e) {
                msg = "Poster save failed: " + e.getMessage();
            } finally {
                bmp.recycle();
            }
            final String fMsg = msg;
            post(() -> {
                if (destroyed) return;
                confirmSound();
                say(fMsg);
            });
        });
    }

    // ------------------------------------------------------------------ Settings

    private void stepSetting(int idx, int dir) {
        Prefs pr = host.prefs();
        if (pr == null) return;
        switch (idx) {
            case 0: {
                Themes.Palette next = Themes.step(host.preferredTheme(), dir);
                host.saveThemeId(next.id);
                break;
            }
            case 1:
                pr.clock24h = !pr.clock24h;
                clockMinute = -1;
                host.savePrefs();
                break;
            case 2:
                pr.autoNightSkin = !pr.autoNightSkin;
                host.savePrefs();
                break;
            case 3:
                pr.audioMode = Prefs.cycleAudioMode(pr.audioMode, dir);
                host.savePrefs();
                break;
            case 4:
                pr.ambientGlow = Prefs.cycleAmbientGlow(pr.ambientGlow, dir);
                host.savePrefs();
                break;
            case 5:
                pr.gyroEnabled = !pr.gyroEnabled;
                host.savePrefs();
                break;
            case 6:
                pr.curtainSec = Prefs.cycleCurtainSec(pr.curtainSec, dir);
                host.savePrefs();
                wake();
                break;
            case 7:
                pr.curtainFace = Prefs.cycleCurtainFace(pr.curtainFace, dir);
                host.savePrefs();
                break;
            case 8:
                pr.dockClock = !pr.dockClock;
                host.savePrefs();
                break;
            case 9:
                pr.brightnessPct = Prefs.cycleBrightnessPct(pr.brightnessPct, dir);
                host.savePrefs();
                break;
            case 10:
                pr.showBatteryPct = !pr.showBatteryPct;
                host.savePrefs();
                break;
            case 11:
                pr.swapAB = !pr.swapAB;
                host.savePrefs();
                break;
            case 12:
                host.openHomeSettings();
                return;
            default:
                return;
        }
        tickSound(null);
        invalidate();
    }

    private void drawSettings(Canvas c, Screen s) {
        header(c, "Settings");
        Prefs pr = host.prefs();
        if (pr == null) return;
        Themes.Palette prefTheme = host.preferredTheme();

        String[] labels = {
            "Skin",
            "Clock format",
            "Auto night skin",
            "Sound & haptics",
            "Ambient cover glow",
            "Gyro foil & tilt",
            "OLED sleep curtain",
            "Sleep clock face",
            "USB-C dock clock",
            "Screen brightness",
            "Battery readout",
            "Button layout",
            "Default Home app"
        };
        String[] values = {
            prefTheme.name,
            pr.clockLabel(),
            pr.autoNightSkin ? "On" : "Off",
            pr.audioLabel(),
            theme.light ? (pr.glowLabel() + " (dark only)") : pr.glowLabel(),
            pr.gyroEnabled ? "On" : "Off",
            pr.curtainLabel(),
            pr.curtainFaceLabel(),
            pr.dockClock ? "On" : "Off",
            pr.brightnessLabel(),
            pr.batteryLabel(),
            pr.buttonLayoutLabel(),
            host.isDefaultHome() ? "Koma (active)" : (host.defaultHomeLabel() + " -> Switch")
        };

        float lx = 64, lw = Math.min(620f, Math.max(460f, (W - 164f) * 0.49f));
        float rx = lx + lw + 36f, rw = W - 64f - rx, topY = 104;
        float rowH = 50, rowGap = 6;
        float sr = Math.min(11f, theme.tileRadius);

        for (int i = 0; i < labels.length; i++) {
            float y = topY + i * (rowH + rowGap);
            RectF box = new RectF(lx, y, lx + lw, y + rowH);
            boolean on = s.focus == i;
            final int idx = i;
            Runnable sec = (i == 6 || i == 7 || i == 8) ? this::enterDeskClock : null;
            nodes.add(new Node(new Focus.Item("set:" + i, box.left, box.top, box.right, box.bottom),
                new RectF(box), () -> stepSetting(idx, 1), sec, true));

            if (on) {
                focusFill(c, box, cRaised());
            } else {
                p.setColor(cSlab());
                c.drawRoundRect(box, sr, sr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.1f);
                p.setColor(cBorder());
                c.drawRoundRect(box, sr, sr, p);
                p.setStyle(Paint.Style.FILL);
            }

            float tRes = tallyReserve(on);
            text(c, labels[i], box.left + 22, box.top + 33, 20f, on ? cInk() : cQuiet(), on, lw * 0.50f - tRes);

            String val = (on && i < 12) ? ("◀ " + values[i] + " ▶") : values[i];
            p.setTextSize(theme.monoMeta ? 17.5f * 0.92f : 17.5f);
            p.setTypeface(theme.monoMeta ? (on ? monoBold : mono) : (on ? bold : sans));
            float maxVw = lw * 0.48f;
            float vw = Math.min(maxVw, p.measureText(val));
            int vc = on ? cInk() : cQuiet();
            metaText(c, val, box.right - 20 - tRes - vw, box.top + 32, 17.5f, vc, on, maxVw);
        }

        // Right column: live interactive preview slab tailored to the focused setting
        int curIdx = Math.max(0, Math.min(s.focus, labels.length - 1));
        float panelR = Math.min(14f, theme.tileRadius);
        RectF panel = new RectF(rx, topY, rx + rw, topY + labels.length * (rowH + rowGap) - rowGap);
        p.setColor(cSlab());
        c.drawRoundRect(panel, panelR, panelR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f);
        p.setColor(cBorder());
        c.drawRoundRect(panel, panelR, panelR, p);
        p.setStyle(Paint.Style.FILL);

        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.05f);
        metaText(c, labels[curIdx].toUpperCase(Locale.ROOT), panel.left + 28, panel.top + 42, 16, cQuiet(), true, panel.width() - 56);
        p.setLetterSpacing(0f);
        p.setColor(cBorder());
        c.drawRect(panel.left + 28, panel.top + 56, panel.right - 28, panel.top + 57.2f, p);

        drawSettingsPreview(c, panel, curIdx, pr, prefTheme);
        if (curIdx == 6 || curIdx == 7 || curIdx == 8) {
            hints(c, "◀ ▶ / A", "Change", "X", "Preview full screen", "B", "Back");
        } else {
            hints(c, "◀ ▶ / A", "Change", "B", "Back");
        }
    }

    private void drawSettingsPreview(Canvas c, RectF panel, int idx, Prefs pr, Themes.Palette prefTheme) {
        float pad = 28;
        float stageR = Math.min(12f, theme.cardRadius);
        RectF stage = new RectF(panel.left + pad, panel.top + 80, panel.right - pad, panel.top + 404);
        p.setColor(cGround());
        c.drawRoundRect(stage, stageR, stageR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.1f);
        p.setColor(cBorder());
        c.drawRoundRect(stage, stageR, stageR, p);
        p.setStyle(Paint.Style.FILL);

        String caption;
        String detail;
        switch (idx) {
            case 0: { // Architectural 7-skin gallery showing real textures, corners, focus frames, and typography
                int total = Themes.ALL.length;
                float padX = 20f, gapX = 12f, gapY = 14f;
                float sw = (stage.width() - padX * 2f - 3f * gapX) / 4f;
                float sh = 122f;
                float topY0 = stage.centerY() - sh - gapY / 2f;
                for (int i = 0; i < total; i++) {
                    Themes.Palette pal = Themes.ALL[i];
                    boolean row2 = i >= 4;
                    int col = row2 ? (i - 4) : i;
                    float rowOffset = row2 ? (sw + gapX) * 0.5f : 0f;
                    float sx = stage.left + padX + rowOffset + col * (sw + gapX);
                    float sy = topY0 + (row2 ? (sh + gapY) : 0f);
                    float rad = Math.min(10f, pal.cardRadius * 0.85f);
                    RectF chip = new RectF(sx, sy, sx + sw, sy + sh);
                    p.setColor(pal.ground);
                    c.drawRoundRect(chip, rad, rad, p);
                    // Miniature real surface texture patch inside each swatch
                    if (pal.surfaceStyle != Themes.SURF_NONE) {
                        clip.reset();
                        clip.addRoundRect(chip, rad, rad, Path.Direction.CW);
                        c.save();
                        c.clipPath(clip);
                        if (pal.surfaceStyle == Themes.SURF_GRID) texturePaint.setShader(dmgGrid);
                        else if (pal.surfaceStyle == Themes.SURF_SCANLINE) texturePaint.setShader(scanlineGrid);
                        else if (pal.surfaceStyle == Themes.SURF_PAPER) texturePaint.setShader(paperGrain);
                        else texturePaint.setShader(new LinearGradient(sx, sy, sx + sw, sy + sh,
                            new int[] {0x44529FFF, 0x00529FFF}, null, Shader.TileMode.CLAMP));
                        c.drawRect(chip, texturePaint);
                        texturePaint.setShader(null);
                        c.restore();
                    }
                    // Mini cover slab + exact focus frame language preview
                    RectF miniCover = new RectF(sx + 10, sy + 12, sx + sw - 10, sy + 64);
                    float mcr = Math.max(1.5f, rad * 0.6f);
                    p.setColor(pal.slab);
                    c.drawRoundRect(miniCover, mcr, mcr, p);
                    if ((pal.bevelColor >>> 24) > 12) {
                        p.setColor(pal.bevelColor);
                        c.drawRect(miniCover.left + mcr, miniCover.top + 1f, miniCover.right - mcr, miniCover.top + 2.6f, p);
                    }
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(pal.focus);
                    if (pal.ringStyle == Themes.RING_BRACKETS) {
                        p.setStrokeWidth(2.2f);
                        p.setStrokeCap(Paint.Cap.SQUARE);
                        float bl = 7.5f;
                        c.drawLine(miniCover.left, miniCover.top + bl, miniCover.left, miniCover.top, p);
                        c.drawLine(miniCover.left, miniCover.top, miniCover.left + bl, miniCover.top, p);
                        c.drawLine(miniCover.right - bl, miniCover.top, miniCover.right, miniCover.top, p);
                        c.drawLine(miniCover.right, miniCover.top, miniCover.right, miniCover.top + bl, p);
                        c.drawLine(miniCover.left, miniCover.bottom - bl, miniCover.left, miniCover.bottom, p);
                        c.drawLine(miniCover.left, miniCover.bottom, miniCover.left + bl, miniCover.bottom, p);
                        c.drawLine(miniCover.right - bl, miniCover.bottom, miniCover.right, miniCover.bottom, p);
                        c.drawLine(miniCover.right, miniCover.bottom - bl, miniCover.right, miniCover.bottom, p);
                        p.setStrokeCap(Paint.Cap.BUTT);
                    } else if (pal.ringStyle == Themes.RING_TALLY) {
                        p.setStrokeWidth(1.8f);
                        c.drawRoundRect(miniCover, mcr, mcr, p);
                        float mcy = miniCover.centerY();
                        c.drawLine(miniCover.left - 3f, mcy, miniCover.left + 2.5f, mcy, p);
                        c.drawLine(miniCover.right - 2.5f, mcy, miniCover.right + 3f, mcy, p);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(0xFFE8322A);
                        c.drawCircle(miniCover.right - 1.5f, miniCover.top + 1.5f, 3.2f, p);
                    } else if (pal.ringStyle == Themes.RING_MAT) {
                        p.setStrokeWidth(1.8f);
                        c.drawRoundRect(miniCover, mcr, mcr, p);
                        p.setStrokeWidth(pal.surfaceStyle == Themes.SURF_NONE ? 1.45f : 1.05f);
                        p.setColor((pal.matInner >>> 24) > 8 ? pal.matInner : pal.borderStrong);
                        c.drawRoundRect(new RectF(miniCover.left + 3, miniCover.top + 3, miniCover.right - 3, miniCover.bottom - 3),
                            Math.max(1f, mcr - 2f), Math.max(1f, mcr - 2f), p);
                    } else {
                        p.setStrokeWidth(pal.ringStyle == Themes.RING_SHARP ? 2.2f : 1.5f);
                        c.drawRoundRect(miniCover, mcr, mcr, p);
                    }
                    p.setStyle(Paint.Style.FILL);
                    // Accent bar & short label in that skin's real typeface
                    p.setColor(pal.accent);
                    c.drawRoundRect(new RectF(sx + 10, sy + 74, sx + sw * 0.48f, sy + 79), Math.min(2f, rad), Math.min(2f, rad), p);
                    p.setTextSize(13.5f);
                    p.setTypeface(pal.monoMeta ? monoBold : (pal.serifTitles ? serifBold : bold));
                    p.setColor(pal.ink);
                    c.drawText(fit(pal.shortName, sw - 18), sx + 10, sy + 104, p);
                    // Frame around swatch: inactive hairline, active swatch mirrors that skin's own focus ring language
                    p.setStyle(Paint.Style.STROKE);
                    if (pal != prefTheme) {
                        p.setStrokeWidth(1.1f);
                        p.setColor(cBorderStrong());
                        c.drawRoundRect(chip, rad, rad, p);
                    } else if (pal.ringStyle == Themes.RING_BRACKETS) {
                        p.setStrokeWidth(1f);
                        p.setColor(cBorder());
                        c.drawRoundRect(chip, rad, rad, p);
                        float bl = 11f;
                        p.setStrokeWidth(2.8f);
                        p.setStrokeCap(Paint.Cap.SQUARE);
                        p.setColor(pal.focus);
                        c.drawLine(chip.left, chip.top + bl, chip.left, chip.top, p);
                        c.drawLine(chip.left, chip.top, chip.left + bl, chip.top, p);
                        c.drawLine(chip.right - bl, chip.top, chip.right, chip.top, p);
                        c.drawLine(chip.right, chip.top, chip.right, chip.top + bl, p);
                        c.drawLine(chip.left, chip.bottom - bl, chip.left, chip.bottom, p);
                        c.drawLine(chip.left, chip.bottom, chip.left + bl, chip.bottom, p);
                        c.drawLine(chip.right - bl, chip.bottom, chip.right, chip.bottom, p);
                        c.drawLine(chip.right, chip.bottom - bl, chip.right, chip.bottom, p);
                        p.setStrokeCap(Paint.Cap.BUTT);
                    } else if (pal.ringStyle == Themes.RING_TALLY) {
                        p.setStrokeWidth(2.2f);
                        p.setColor(pal.focus);
                        c.drawRoundRect(chip, rad, rad, p);
                        float cy = chip.centerY();
                        c.drawLine(chip.left - 3f, cy, chip.left + 3f, cy, p);
                        c.drawLine(chip.right - 3f, cy, chip.right + 3f, cy, p);
                    } else if (pal.ringStyle == Themes.RING_MAT) {
                        p.setStrokeWidth(2.2f);
                        p.setColor(pal.focus);
                        c.drawRoundRect(chip, rad, rad, p);
                        p.setStrokeWidth(pal.surfaceStyle == Themes.SURF_NONE ? 1.5f : 1.0f);
                        p.setColor((pal.matInner >>> 24) > 8 ? pal.matInner : pal.borderStrong);
                        c.drawRoundRect(new RectF(chip.left + 3.2f, chip.top + 3.2f, chip.right - 3.2f, chip.bottom - 3.2f),
                            Math.max(1f, rad - 2.5f), Math.max(1f, rad - 2.5f), p);
                    } else {
                        p.setStrokeWidth(2.6f);
                        int ringCol = (theme != prefTheme && theme.light != pal.light) ? cFocus() : pal.focus;
                        p.setColor(ringCol);
                        c.drawRoundRect(chip, rad, rad, p);
                    }
                    p.setStyle(Paint.Style.FILL);
                }
                caption = prefTheme.tagline;
                detail = prefTheme.specLine + ".";
                break;
            }
            case 1: { // Clock format
                String live = refreshClock();
                int h = clockCal.get(Calendar.HOUR_OF_DAY), m = clockCal.get(Calendar.MINUTE);
                String alt = Prefs.formatClock(h, m, !pr.clock24h);
                p.setFontFeatureSettings("tnum");
                p.setTextSize(theme.monoMeta ? 62 : 68);
                p.setTypeface(theme.monoMeta ? monoBold : heavy);
                p.setColor(cInk());
                c.drawText(live, stage.centerX() - p.measureText(live) / 2f, stage.centerY() + 12, p);
                String sub = (pr.clock24h ? "12-hour would show " : "24-hour would show ") + alt;
                p.setTextSize(theme.monoMeta ? 16.5f : 18f);
                p.setTypeface(theme.monoMeta ? mono : sans);
                p.setColor(cQuiet());
                c.drawText(sub, stage.centerX() - p.measureText(sub) / 2f, stage.centerY() + 58, p);
                p.setFontFeatureSettings(null);
                caption = pr.clockLabel() + " clock active";
                detail = "Applies instantly to the top-right status cluster and the idle OLED sleep curtain. Tap the clock anytime to jump straight back here.";
                break;
            }
            case 2: { // Auto night skin
                float barL = stage.left + 36, barR = stage.right - 36, barY = stage.centerY() - 14;
                float br = Math.min(13f, theme.tileRadius);
                p.setColor(cRaised());
                c.drawRoundRect(new RectF(barL, barY, barR, barY + 26), br, br, p);
                float wBar = barR - barL;
                p.setColor(pr.autoNightSkin ? 0xFF000000 : cSlab());
                c.drawRoundRect(new RectF(barL, barY, barL + wBar * (6f / 24f), barY + 26), br, br, p);
                c.drawRoundRect(new RectF(barL + wBar * (22f / 24f), barY, barR, barY + 26), br, br, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.3f);
                p.setColor(cBorderStrong());
                c.drawRoundRect(new RectF(barL, barY, barR, barY + 26), br, br, p);
                p.setStyle(Paint.Style.FILL);
                int nowH = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
                float hx = barL + wBar * (nowH / 24f);
                p.setColor(cFocus());
                c.drawCircle(hx, barY + 13, 8, p);
                metaText(c, "00:00", barL, barY + 56, 16, cQuiet(), false, 70);
                metaText(c, "06:00", barL + wBar * 0.21f, barY + 56, 16, cQuiet(), false, 70);
                metaText(c, "22:00", barR - 58, barY + 56, 16, cQuiet(), false, 70);
                caption = pr.autoNightSkin ? "Shifts to OLED Noir from 22:00 to 06:00" : "Stays on " + prefTheme.name + " all day";
                detail = "Saves battery and eliminates late-night glare in bed while keeping your daytime skin untouched.";
                break;
            }
            case 3: { // Sound & haptics
                int bars = 9;
                float bw = 12, gap = 14, totalW = bars * bw + (bars - 1) * gap;
                float sx = stage.centerX() - totalW / 2f;
                float br = Math.min(6f, theme.cardRadius);
                float[] heights = {26, 48, 86, 114, 72, 98, 60, 40, 22};
                for (int i = 0; i < bars; i++) {
                    float bh = pr.soundEnabled() ? heights[i] : (pr.hapticsEnabled() ? heights[i] * 0.32f : 12f);
                    p.setColor(pr.soundEnabled() ? cInk() : (pr.hapticsEnabled() ? cQuiet() : cFaint()));
                    c.drawRoundRect(new RectF(sx + i * (bw + gap), stage.centerY() - bh / 2f,
                        sx + i * (bw + gap) + bw, stage.centerY() + bh / 2f), br, br, p);
                }
                caption = pr.audioLabel();
                detail = pr.audioMode == Prefs.AUDIO_HAPTICS
                    ? "Zero speaker audio, full per-console haptic pulses. Ideal for flights, couches, or late-night sessions."
                    : (pr.audioMode == Prefs.AUDIO_MUTED
                        ? "Both procedural 24 kHz acoustics and motor haptics are completely silent."
                        : "Console-tuned 24 kHz PCM ticks paired with material haptics. Softens automatically after 22:00.");
                break;
            }
            case 4: { // Ambient cover glow
                RectF card = new RectF(stage.centerX() - 62, stage.centerY() - 94, stage.centerX() + 62, stage.centerY() + 62);
                if (!theme.light && pr.glowFactor() > 0f) {
                    int a = Math.round(156f * pr.glowFactor());
                    c.save();
                    c.translate(card.centerX(), card.bottom + 8);
                    c.scale(1f, 30f / 145f);
                    p.setShader(new RadialGradient(0, 0, 145,
                        new int[] {(a << 24) | 0x005BB4FF, ((a / 3) << 24) | 0x005BB4FF, 0x005BB4FF},
                        new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
                    c.drawCircle(0, 0, 145, p);
                    p.setShader(null);
                    c.restore();
                }
                p.setColor(cRaised());
                c.drawRoundRect(card, stageR, stageR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(theme.light ? cBorderStrong() : cFocus());
                c.drawRoundRect(card, stageR, stageR, p);
                p.setStyle(Paint.Style.FILL);
                if (theme.light) {
                    caption = "Off on light paper and LCD skins";
                    detail = pr.ambientGlow == Prefs.GLOW_OFF
                        ? "Light skins keep grounds clean so box art never tints. Glow is also turned off for dark skins."
                        : "Light skins keep grounds clean so box art never tints. Saved dark-skin setting: " + pr.glowLabel() + ".";
                } else {
                    caption = "Cover backdrop wash & shelf glow: " + pr.glowLabel();
                    detail = "Extracts the dominant colour from your focused cover art for a soft backdrop wash and OLED shelf reflection beneath the case.";
                }
                break;
            }
            case 5: { // Gyro foil & tilt
                float px = pr.gyroEnabled ? tiltX * 14f : 0f, py = pr.gyroEnabled ? tiltY * 10f : 0f;
                RectF card = new RectF(stage.centerX() - 66 + px, stage.centerY() - 92 + py,
                    stage.centerX() + 66 + px, stage.centerY() + 92 + py);
                p.setColor(cRaised());
                c.drawRoundRect(card, stageR, stageR, p);
                if (pr.gyroEnabled) {
                    float sx = card.centerX() + tiltX * 48f;
                    clip.reset();
                    clip.addRoundRect(card, stageR, stageR, Path.Direction.CW);
                    c.save();
                    c.clipPath(clip);
                    p.setShader(new LinearGradient(sx - 44, card.top, sx + 44, card.bottom,
                        new int[] {0x00FFFFFF, 0x44FFFFFF, 0x00FFFFFF}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
                    c.drawRect(card, p);
                    p.setShader(null);
                    c.restore();
                }
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.5f);
                p.setColor(cBorderStrong());
                c.drawRoundRect(card, stageR, stageR, p);
                p.setStyle(Paint.Style.FILL);
                caption = pr.gyroEnabled ? "Tilt handheld to catch the cover foil" : "Sensor unregistered · zero tilt draw";
                detail = "Foreground-only accelerometer parallax and glossy jewel-case specular sheen. Turn off to disable motion entirely.";
                break;
            }
            case 6: { // OLED sleep curtain (timeout + live miniature active clock face)
                int face = pr.effectiveFace(theme.id);
                p.setColor(0xFF000000);
                c.drawRoundRect(stage, stageR, stageR, p);
                clip.reset();
                clip.addRoundRect(stage, stageR, stageR, Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                drawClockFace(c, stage, face, pr.curtainSec > 0 ? 1f : 0.35f, true, SystemClock.uptimeMillis(),
                    curtainLastPlayedGame());
                c.restore();
                if (face == Prefs.FACE_MONOLITH) scheduleClockTick(50L);
                else if (face == Prefs.FACE_BRAUN) scheduleClockTick(250L);
                else if (face == Prefs.FACE_PVM || face == Prefs.FACE_FLAP) scheduleClockTick(500L);
                caption = "OLED sleep curtain: " + pr.curtainLabel();
                detail = pr.curtainSec > 0
                    ? ("Fades Home to pure #000 after " + pr.curtainLabel() + " idle with gentle pixel drift. Press X to test full-screen Desk Clock now.")
                    : "Idle curtain disabled. Press X to launch full-screen Desk Clock manually anytime.";
                break;
            }
            case 7: { // Collectible OLED Sleep Clock Face gallery preview
                int face = pr.effectiveFace(theme.id);
                p.setColor(0xFF000000);
                c.drawRoundRect(stage, stageR, stageR, p);
                clip.reset();
                clip.addRoundRect(stage, stageR, stageR, Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                drawClockFace(c, stage, face, 1f, true, SystemClock.uptimeMillis(),
                    curtainLastPlayedGame());
                c.restore();
                if (face == Prefs.FACE_MONOLITH) scheduleClockTick(50L);
                else if (face == Prefs.FACE_BRAUN) scheduleClockTick(250L);
                else if (face == Prefs.FACE_PVM || face == Prefs.FACE_FLAP) scheduleClockTick(500L);
                caption = pr.curtainFace == Prefs.FACE_AUTO
                    ? ("Auto (" + Prefs.curtainFaceName(face) + ")")
                    : Prefs.curtainFaceName(face);
                detail = Prefs.curtainFaceTagline(face) + ". Press X to preview full-screen; ◀ ▶ browses, A sets default, B exits.";
                break;
            }
            case 8: { // USB-C dock auto Desk Clock
                int face = pr.effectiveFace(theme.id);
                p.setColor(0xFF000000);
                c.drawRoundRect(stage, stageR, stageR, p);
                clip.reset();
                clip.addRoundRect(stage, stageR, stageR, Path.Direction.CW);
                c.save();
                c.clipPath(clip);
                drawClockFace(c, stage, face, pr.dockClock ? 1f : 0.35f, true, SystemClock.uptimeMillis(),
                    curtainLastPlayedGame());
                c.restore();
                if (pr.dockClock) {
                    String badge = "USB-C DOCK";
                    p.setTypeface(bold);
                    p.setTextSize(12.5f);
                    float bx = stage.right - 14f - p.measureText(badge);
                    drawBolt(c, bx - 9f, stage.top + 19.5f, 11f, Prefs.CLOCK_WAKE_INK, 255);
                    p.setColor(Prefs.CLOCK_WAKE_INK);
                    c.drawText(badge, bx, stage.top + 24f, p);
                }
                caption = pr.dockClock ? "Auto Desk Clock on USB-C power" : "Manual Desk Clock only";
                detail = pr.dockClock
                    ? "Plugging into USB-C power glides straight into your pure #000 OLED Desk Clock with live charge telemetry. Unplugging wakes back to Home."
                    : "Enable to turn Koma into an automatic bedside or desk clock whenever you plug in USB-C power. Press X to test Desk Clock now.";
                break;
            }
            case 9: { // Screen brightness
                float barL = stage.left + 46, barR = stage.right - 46, barY = stage.centerY() + 18, barH = 22;
                float br = Math.min(11f, theme.tileRadius);
                float frac = pr.brightnessPct <= 0 ? 0.6f : (pr.brightnessPct / 100f);
                p.setFontFeatureSettings("tnum");
                String bLbl = pr.brightnessLabel();
                p.setTextSize(theme.monoMeta ? 50 : 54);
                p.setTypeface(theme.monoMeta ? monoBold : heavy);
                p.setColor(cInk());
                c.drawText(bLbl, stage.centerX() - p.measureText(bLbl) / 2f, stage.centerY() - 22, p);
                p.setFontFeatureSettings(null);
                p.setColor(cRaised());
                c.drawRoundRect(new RectF(barL, barY, barR, barY + barH), br, br, p);
                p.setColor(pr.brightnessPct <= 0 ? cQuiet() : cFocus());
                c.drawRoundRect(new RectF(barL, barY, barL + Math.max(22f, (barR - barL) * frac), barY + barH), br, br, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.2f);
                p.setColor(cBorderStrong());
                c.drawRoundRect(new RectF(barL, barY, barR, barY + barH), br, br, p);
                p.setStyle(Paint.Style.FILL);
                caption = pr.brightnessPct <= 0 ? "Following Android system brightness" : ("Koma OLED brightness locked at " + pr.brightnessPct + "%");
                detail = "Adjust display brightness directly inside Koma with D-pad Left/Right without pulling down the Android shade. Emulators still respect system brightness.";
                break;
            }
            case 10: { // Battery readout
                int lvl = battery >= 0 ? battery : 88;
                float bw = 54, bh = 26, by = stage.centerY() - bh / 2f;
                String pct = lvl + "%";
                p.setFontFeatureSettings("tnum");
                p.setTextSize(theme.monoMeta ? 25.5f : 28f);
                p.setTypeface(theme.monoMeta ? monoBold : bold);
                float boltSpace = charging ? 22f : 0f;
                float tw = pr.showBatteryPct ? (boltSpace + p.measureText(pct) + 16f) : (charging ? 26f : 0f);
                float bx = stage.centerX() - (tw + bw) / 2f;
                if (pr.showBatteryPct) {
                    if (charging) drawBolt(c, bx + 7f, stage.centerY(), 20f, cInk(), 255);
                    p.setColor(cInk());
                    c.drawText(pct, bx + boltSpace, stage.centerY() + 10, p);
                } else if (charging) {
                    drawBolt(c, bx + 8f, stage.centerY(), 20f, cInk(), 255);
                }
                float ix = bx + tw;
                float batR = Math.min(6f, theme.cardRadius);
                r.set(ix, by, ix + bw, by + bh);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.2f);
                p.setColor(cInk());
                c.drawRoundRect(r, batR, batR, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(ix + bw + 3, by + 7, ix + bw + 6.5f, by + bh - 7), 1.5f, 1.5f, p);
                float fw = Math.max(4, (bw - 10) * lvl / 100f);
                c.drawRoundRect(new RectF(ix + 5, by + 5, ix + 5 + fw, by + bh - 5), Math.min(3f, batR), Math.min(3f, batR), p);
                p.setFontFeatureSettings(null);
                caption = "Status bar battery: " + pr.batteryLabel();
                detail = "Switch to Icon only for an even quieter top-right header while keeping the low-battery amber warning intact.";
                break;
            }
            case 11: { // Button layout (Nintendo B/A vs Xbox A/B)
                float cx = stage.centerX(), cy = stage.centerY();
                float rad = 26f, off = 46f;
                String[] btns = {"Y", "X", pr.swapAB ? "A" : "B", pr.swapAB ? "B" : "A"};
                float[] bx = {cx - off, cx, cx + off, cx};
                float[] by = {cy, cy - off, cy, cy + off};
                for (int bi = 0; bi < 4; bi++) {
                    boolean confirm = "A".equals(btns[bi]);
                    p.setColor(confirm ? cAccent() : cRaised());
                    c.drawCircle(bx[bi], by[bi], rad, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.6f);
                    p.setColor(confirm ? cAccent() : cBorderStrong());
                    c.drawCircle(bx[bi], by[bi], rad, p);
                    p.setStyle(Paint.Style.FILL);
                    p.setTextSize(22f);
                    p.setTypeface(heavy);
                    p.setColor(confirm ? cOnAccent() : cInk());
                    c.drawText(btns[bi], bx[bi] - p.measureText(btns[bi]) / 2f, by[bi] + 8f, p);
                }
                caption = "Confirm layout: " + pr.buttonLayoutLabel();
                detail = pr.swapAB
                    ? "East face button confirms and South goes back. Ideal for Retroid and AYN handhelds set to Nintendo physical glyphs."
                    : "South face button confirms and East goes back. Matches standard Android / Xbox controller layout on Retroid Pocket 6, Odin, and Thor.";
                break;
            }
            default: { // Default Home app
                boolean activeHome = host.isDefaultHome();
                String curHome = host.defaultHomeLabel();
                p.setTextSize(42);
                p.setTypeface(heavy);
                p.setColor(activeHome ? cAccent() : cInk());
                String title = "KOMA";
                c.drawText(title, stage.centerX() - p.measureText(title) / 2f, stage.centerY() - 6, p);
                String sub = activeHome ? "Active Android Home App" : ("Current Home: " + curHome);
                p.setTextSize(19);
                p.setTypeface(activeHome ? bold : sans);
                p.setColor(activeHome ? cInk() : cQuiet());
                c.drawText(sub, stage.centerX() - p.measureText(sub) / 2f, stage.centerY() + 34, p);
                caption = activeHome
                    ? "Koma is your Default Home app"
                    : ("Press A to switch Default Home from " + curHome);
                detail = activeHome
                    ? "Swiping up and tapping Clear All or pressing Home always stays on Koma. Press A anytime if you want to switch back."
                    : ("Right now Android Recents Clear All drops back to " + curHome + ". Set Koma as Default Home so Clear All and Home stay in Koma.");
                break;
            }
        }

        text(c, caption, panel.left + pad, stage.bottom + 46, 22, cInk(), true, panel.width() - pad * 2);
        para(c, detail, panel.left + pad, stage.bottom + 84, 18.5f, cQuiet(), panel.width() - pad * 2, 5);
    }

    // ------------------------------------------------------------------ Play Log (local journal)

    private void drawPlayLog(Canvas c, Screen s) {
        header(c, "Play Log");
        if (library == null) return;
        History h = library.history();
        List<History.PlaySummary> rawTop = h.topPlayed(24);
        List<Catalogue.Game> topGames = new ArrayList<>();
        List<Long> topMs = new ArrayList<>();
        List<Integer> topRuns = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        for (History.PlaySummary ps : rawTop) {
            Catalogue.Game g = library.byEdition(ps.edition);
            if (g == null || g.isApp()) continue;
            if (!seenKeys.add(g.noteKey())) continue;
            long ms = library.totalPlayMs(g);
            int runs = library.starts(g);
            if (ms <= 0L && runs <= 0) continue;
            topGames.add(g);
            topMs.add(ms);
            topRuns.add(runs);
            if (topGames.size() >= 8) break;
        }
        long maxMs = 1L;
        for (Long m : topMs) if (m > maxMs) maxMs = m;

        float lx = 64, lw = Math.round((W - 164f) * 0.56f), rx = lx + lw + 36f, rw = W - 64f - rx, topY = 114;
        float cardR = Math.min(12f, theme.tileRadius);
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "MOST PLAYED", lx, topY + 14, 16, cQuiet(), true, lw);
        metaText(c, "RECENT SESSIONS", rx, topY + 14, 16, cQuiet(), true, rw);
        p.setLetterSpacing(0f);
        p.setColor(cBorder());
        c.drawRect(lx, topY + 28, lx + lw, topY + 29.2f, p);
        c.drawRect(rx, topY + 28, rx + rw, topY + 29.2f, p);

        float rowTop = topY + 46, rowH = 82;
        if (topGames.isEmpty()) {
            text(c, "No play history yet. Start a game from Home or the Library.", lx, rowTop + 34, 21, cQuiet(), false, lw);
        } else {
            for (int i = 0; i < topGames.size(); i++) {
                final Catalogue.Game g = topGames.get(i);
                long ms = topMs.get(i);
                int runs = topRuns.get(i);
                float y = rowTop + i * rowH;
                RectF box = new RectF(lx, y, lx + lw, y + rowH - 10);
                boolean on = s.focus == i;
                nodes.add(new Node(new Focus.Item("pl:" + g.editionId(), box.left, box.top, box.right, box.bottom),
                    new RectF(box), () -> details(g), null, true).game(g));

                if (on) {
                    focusFill(c, box, cRaised());
                } else {
                    p.setColor(cSlab());
                    c.drawRoundRect(box, cardR, cardR, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.1f);
                    p.setColor(cBorder());
                    c.drawRoundRect(box, cardR, cardR, p);
                    p.setStyle(Paint.Style.FILL);
                }

                float tRes = tallyReserve(on);
                float tx = box.left + 18;
                String rank = String.format(Locale.ROOT, "%02d", i + 1);
                p.setFontFeatureSettings("tnum");
                metaText(c, rank, tx, box.top + 32, 16f, on ? cInk() : cFaint(), true, 30);
                tx += 30;
                p.setColor(on ? cInk() : cQuiet());
                if (PlatformMarks.draw(c, g.systemId(), tx, box.top + 16, 24, 18, 0f, p)) tx += 32;
                String durStr = ms >= 60_000L ? History.formatPlayTime(ms) : (runs + (runs == 1 ? " start" : " starts"));
                p.setTextSize(theme.monoMeta ? 19.3f : 21f);
                p.setTypeface(theme.monoMeta ? monoBold : bold);
                float dw = p.measureText(durStr);
                text(c, g.setTitle(), tx, box.top + 33, 21.5f, on ? cInk() : cQuiet(), on, box.right - tx - dw - 34 - tRes);
                metaText(c, durStr, box.right - 20 - tRes - dw, box.top + 33, 21, on ? cInk() : cQuiet(), true, 160);
                p.setFontFeatureSettings(null);

                // Subtle proportional time bar along the lower third of the card (omitted when 0m tracked)
                float barX = box.left + 20, barW = box.width() - 40 - tRes, barY = box.bottom - 16;
                float br = Math.min(3f, cardR);
                p.setColor(cGround());
                c.drawRoundRect(new RectF(barX, barY, barX + barW, barY + 6), br, br, p);
                if (ms > 0L) {
                    float fill = Math.max(0.012f, (float) ms / (float) maxMs);
                    p.setColor(on ? cFocus() : cQuiet());
                    c.drawRoundRect(new RectF(barX, barY, barX + Math.max(6f, barW * fill), barY + 6), br, br, p);
                }
            }
        }

        // Right column: Recent completed sessions (>= 1m) + bottom-aligned J-card session ledger
        float colBottom = rowTop + 8f * rowH - 10f; // aligns symmetrically with left column bottom (806)
        float ledgerH = 112f;
        float ledgerTop = colBottom - ledgerH;
        List<History.Event> recents = h.recentSessions(8);
        float sy = rowTop;
        if (recents.isEmpty()) {
            text(c, "Completed sessions over 1 minute appear here as you play.", rx, sy + 34, 19.5f, cQuiet(), false, rw);
        } else {
            p.setFontFeatureSettings("tnum");
            for (History.Event ev : recents) {
                Catalogue.Game g = library.byEdition(ev.edition);
                if (g == null || g.isApp()) continue;
                if (sy + 62f > ledgerTop - 14f) break;
                RectF card = new RectF(rx, sy, rx + rw, sy + 62f);
                p.setColor(cSlab());
                c.drawRoundRect(card, cardR, cardR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.1f);
                p.setColor(cBorder());
                c.drawRoundRect(card, cardR, cardR, p);
                p.setStyle(Paint.Style.FILL);
                String dStr = History.formatPlayTime(ev.durationMs);
                p.setTextSize(theme.monoMeta ? 18f : 19.5f);
                p.setTypeface(theme.monoMeta ? monoBold : bold);
                float dw = p.measureText(dStr);
                text(c, g.setTitle(), card.left + 18, card.top + 28, 19.5f, cQuiet(), false, card.width() - dw - 48);
                metaText(c, dStr, card.right - 18 - dw, card.top + 28, 19.5f, cQuiet(), true, 120);
                boolean is24 = host.prefs() != null && host.prefs().clock24h;
                String when = library.shortName(g.systemId()) + " · " + (is24 ? noteFmt : noteFmt12).format(new Date(ev.at));
                metaText(c, when, card.left + 18, card.top + 50, 15.5f, cFaint(), false, card.width() - 36);
                sy += 70f;
            }
            p.setFontFeatureSettings(null);
        }

        // Perforated cassette J-card / studio session receipt ledger aligned cleanly with left column bottom.
        RectF sum = new RectF(rx, ledgerTop, rx + rw, colBottom);
        p.setColor(cRaised());
        c.drawRoundRect(sum, cardR, cardR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 1.6f : 1.1f);
        p.setColor(cBorderStrong());
        c.drawRoundRect(sum, cardR, cardR, p);
        p.setStyle(Paint.Style.FILL);
        // Clean perforated tear-seam dashes along the top receipt edge
        p.setColor(cBorderStrong());
        for (float dx = sum.left + 14f; dx < sum.right - 16f; dx += 12f) {
            c.drawRect(dx, sum.top + 8f, Math.min(dx + 6f, sum.right - 14f), sum.top + 9.4f, p);
        }
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "KOMA SESSION LEDGER", sum.left + 18, sum.top + 32, 12.5f, cQuiet(), true, sum.width() - 36);
        p.setLetterSpacing(0f);
        long totalMs = h.totalAllPlayMs();
        Set<String> playedGames = new HashSet<>();
        for (History.Event ev : h.events()) {
            Catalogue.Game g = library.byEdition(ev.edition);
            if (g != null && !g.isApp()) playedGames.add(g.noteKey());
        }
        int totalPlayed = playedGames.size();
        int beatenCnt = host.beaten() != null ? host.beaten().count() : 0;
        p.setFontFeatureSettings("tnum");
        metaText(c, History.formatPlayTime(totalMs) + " total tracked", sum.left + 18, sum.top + 66, 21.5f, cInk(), true, sum.width() - (beatenCnt > 0 ? 174 : 36));
        metaText(c, totalPlayed + " played · " + beatenCnt + " beaten · local on device", sum.left + 18, sum.top + 94, 15.5f, cQuiet(), false, sum.width() - 36);
        if (beatenCnt > 0) {
            String bTag = "★ " + beatenCnt + " BEATEN";
            p.setTextSize(theme.monoMeta ? 12.2f : 13f);
            p.setTypeface(theme.monoMeta ? monoBold : bold);
            float bw = p.measureText(bTag) + 22f;
            float sr = Math.min(4f, cardR);
            RectF sb = new RectF(sum.right - 16f - bw, sum.top + 42f, sum.right - 16f, sum.top + 74f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(cOk());
            c.drawRoundRect(sb, sr, sr, p);
            p.setStrokeWidth(0.85f);
            c.drawRoundRect(new RectF(sb.left + 2.8f, sb.top + 2.8f, sb.right - 2.8f, sb.bottom - 2.8f),
                Math.max(0f, sr - 1.5f), Math.max(0f, sr - 1.5f), p);
            p.setStyle(Paint.Style.FILL);
            metaText(c, bTag, sb.left + 11f, sb.bottom - 10f, 13f, cOk(), true, bw);
        }
        p.setFontFeatureSettings(null);

        hints(c, "A", "Details", "B", "Back");
    }

    private void drawHotkeys(Canvas c, Screen s) {
        header(c, "Hotkeys");
        text(c, "One implicit Select chord across RetroArch, DuckStation, NetherSX2, Dolphin & PPSSPP.",
            64, 112, 20, cQuiet(), false, W - 128);
        p.setColor(cBorder());
        c.drawRect(64, 134, W - 64, 135.2f, p);

        // Left column: In-game unified Select chord (7 rows)
        float lx = 64, lw = 688, topY = 178;
        float rowR = Math.min(11f, theme.tileRadius);
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "IN-GAME · HOLD SELECT + BUTTON", lx, topY, 16, cQuiet(), true, lw);
        p.setLetterSpacing(0f);

        float ry = topY + 36;
        float rowH = 82;
        for (int i = 0; i < Hotkeys.IN_GAME.size(); i++) {
            Hotkeys.Binding b = Hotkeys.IN_GAME.get(i);
            RectF row = new RectF(lx, ry, lx + lw, ry + rowH - 10);
            p.setColor(cSlab());
            c.drawRoundRect(row, rowR, rowR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.1f);
            p.setColor(cBorder());
            c.drawRoundRect(row, rowR, rowR, p);
            p.setStyle(Paint.Style.FILL);

            float kx = keyCap(c, b.mod, row.left + 18, row.top + 43);
            text(c, "+", kx + 8, row.top + 42, 18, cFaint(), true, 24);
            float kx2 = keyCap(c, b.key, kx + 26, row.top + 43);
            float ax = Math.max(kx2 + 22, row.left + 216);
            text(c, b.action, ax, row.top + 43, 21.5f, cInk(), true, 190);
            p.setTextSize(theme.monoMeta ? 15.6f : 17f);
            p.setTypeface(theme.monoMeta ? mono : sans);
            float dw = Math.min(260, p.measureText(b.detail));
            metaText(c, b.detail, row.right - 18 - dw, row.top + 42, 17, cQuiet(), false, 260);
            ry += rowH;
        }

        // Right column: Nova Shell controls + sync note
        float rx = 788, rw = W - 64 - rx;
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.06f);
        metaText(c, "KOMA", rx, topY, 16, cQuiet(), true, rw);
        p.setLetterSpacing(0f);

        float sy = topY + 36;
        for (int i = 0; i < Hotkeys.SHELL.size(); i++) {
            Hotkeys.Binding b = Hotkeys.SHELL.get(i);
            RectF row = new RectF(rx, sy, rx + rw, sy + 76);
            p.setColor(cSlab());
            c.drawRoundRect(row, rowR, rowR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.1f);
            p.setColor(cBorder());
            c.drawRoundRect(row, rowR, rowR, p);
            p.setStyle(Paint.Style.FILL);

            keyCap(c, b.key, row.left + 18, row.top + 45);
            text(c, b.action, row.left + 132, row.top + 36, 20, cInk(), true, rw - 148);
            metaText(c, b.detail, row.left + 132, row.top + 61, 15.5f, cQuiet(), false, rw - 148);
            sy += 88;
        }

        // Subtle footer card on right column explaining how to sync configs cleanly
        RectF info = new RectF(rx, sy + 14, rx + rw, H - 102);
        p.setColor(cRaised());
        c.drawRoundRect(info, rowR, rowR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.1f);
        p.setColor(cBorder());
        c.drawRoundRect(info, rowR, rowR, p);
        p.setStyle(Paint.Style.FILL);
        p.setLetterSpacing(theme.monoMeta ? 0.08f : 0.05f);
        metaText(c, "SYNC ACROSS EMULATORS", info.left + 20, info.top + 34, 14, cQuiet(), true, info.width() - 40);
        p.setLetterSpacing(0f);
        para(c, "Run tools/nova_hotkeys.py over USB to preview and apply this exact Select chord with automatic backups and revert.",
            info.left + 20, info.top + 66, 17, cInk(), info.width() - 40, 5);

        hints(c, "B", "Back");
    }

    // ------------------------------------------------------------------ Lists & System

    private void drawSystem(Canvas c, Screen s) {
        header(c, library.longName(s.system), s.system);
        List<Row> ready = new ArrayList<>(), not = new ArrayList<>();
        boolean known = host.readinessKnown();
        Shelves sh = host.shelves();
        Beaten bt = host.beaten();
        for (Catalogue.Game g : library.browse(s.system)) {
            Catalogue.Game playable = library.playableDisc(g, host);
            if (s.sysFilter == Prefs.FILTER_READY && playable == null) continue;
            if (s.sysFilter == Prefs.FILTER_FAV && !library.isFavourite(g, sh)) continue;
            if (s.sysFilter == Prefs.FILTER_UNPLAYED && library.lastStart(g) != null) continue;
            if (s.sysFilter == Prefs.FILTER_BEATEN && (bt == null || !bt.isBeaten(g.noteKey()))) continue;
            Row r = Row.of(g, () -> details(g));
            if (playable != null) r.quickPlay = () -> host.play(playable);
            int discs = library.discs(g).size();
            if (discs > 1) {
                r.note = known && playable == null ? discs + " discs · not ready" : discs + " discs";
            } else if (known && playable == null) {
                Launcher.Readiness rd = host.readiness(g);
                r.note = g.launch().isEmpty() ? "Catalogue only"
                    : rd.reason.startsWith("File missing") ? "Not on device" : "Not ready";
            } else if (bt != null && bt.isBeaten(g.noteKey())) {
                r.note = "Beaten";
            }
            (playable != null ? ready : not).add(r);
        }
        ready.addAll(not);
        if (s.sysSort == Prefs.SORT_RECENT) {
            ready.sort((a, b) -> {
                History.Event ea = library.lastStart(a.game), eb = library.lastStart(b.game);
                long ta = ea != null ? ea.at : 0L, tb = eb != null ? eb.at : 0L;
                int cmp = Long.compare(tb, ta);
                return cmp != 0 ? cmp : a.title.compareToIgnoreCase(b.title);
            });
        }
        if (s.sysFilter != Prefs.FILTER_ALL || s.sysSort != Prefs.SORT_AZ) {
            StringBuilder chip = new StringBuilder();
            if (s.sysFilter != Prefs.FILTER_ALL) chip.append(Prefs.sysFilterLabel(s.sysFilter));
            if (s.sysSort != Prefs.SORT_AZ) {
                if (chip.length() > 0) chip.append(" · ");
                chip.append(Prefs.sysSortLabel(s.sysSort));
            }
            chip.append(" · ").append(ready.size());
            String cs = chip.toString();
            p.setTextSize(theme.monoMeta ? 16.1f : 17.5f);
            p.setTypeface(theme.monoMeta ? monoBold : bold);
            float cw = p.measureText(cs) + 28;
            float chipR = capRadius();
            float chipRight = W - 516f;
            RectF cr = new RectF(chipRight - cw, 45, chipRight, 79);
            p.setColor(cRaised());
            c.drawRoundRect(cr, chipR, chipR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f);
            p.setColor(cBorderStrong());
            c.drawRoundRect(cr, chipR, chipR, p);
            p.setStyle(Paint.Style.FILL);
            metaText(c, cs, cr.left + 14, cr.top + 23, 17.5f, cInk(), true, cw - 20);
        }
        Catalogue.Game focused = drawRows(c, s, ready, 114, 12, 0);
        if (ready.isEmpty() && s.sysFilter != Prefs.FILTER_ALL) {
            text(c, "No " + Prefs.sysFilterLabel(s.sysFilter).toLowerCase(Locale.ROOT) + " games here. Press Start to switch filter.",
                64, 194, 20, cQuiet(), false, 680);
        }
        List<String> keys = new ArrayList<>(Arrays.asList("A", "Details"));
        if (focused != null && library.anyReady(focused, host)) keys.addAll(Arrays.asList("X", "Play"));
        if (focused != null) keys.addAll(Arrays.asList("Y", library.isFavourite(focused, sh) ? "Unfavourite" : "Favourite"));
        keys.addAll(Arrays.asList("Start", Prefs.sysFilterLabel(s.sysFilter)));
        keys.addAll(Arrays.asList("Select", s.sysSort == Prefs.SORT_AZ ? "A-Z" : "Recent"));
        keys.addAll(Arrays.asList("B", "Back"));
        if (ready.size() > 12) keys.addAll(Arrays.asList("L1 R1", "Page"));
        hints(c, keys.toArray(new String[0]));
    }

    private void details(Catalogue.Game g) { push(new Screen(Kind.DETAILS, null, g, null, null)); }

    static final class Row {
        Catalogue.Game game;
        String title, note, badge;
        int dotColor, badgeColor;
        boolean warn, dividerAbove;
        Runnable select, quickPlay;

        static Row of(Catalogue.Game g, Runnable select) {
            Row r = new Row();
            r.game = g;
            r.title = g.setTitle();
            r.select = select;
            return r;
        }
    }

    private float listPreviewWidth() {
        return Math.min(500f, Math.max(296f, Math.round((W - 176f) * 0.365f)));
    }

    private float listPreviewX() {
        return W - 64f - listPreviewWidth();
    }

    private Catalogue.Game drawRows(Canvas c, Screen s, List<Row> rows, float top, int visible, int base) {
        return drawRows(c, s, rows, top, visible, base, false);
    }

    private Catalogue.Game drawRows(Canvas c, Screen s, List<Row> rows, float top, int visible, int base, boolean fullWidth) {
        s.listBase = base;
        float pw = listPreviewWidth(), px = listPreviewX();
        float rowH = 58, listW = fullWidth ? (W - 128f) : (px - 48f - 64f), clipBottom = top + visible * rowH;
        float fullTitleColW = Math.round(listW * 0.44f);
        float maxNoteW = fullWidth ? Math.max(240f, listW - fullTitleColW - 44f) : 220f;
        int f = s.focus - base;
        int first = (int) s.scroll;
        if (f >= 0 && f < first) first = f;
        if (f > first + visible - 1) first = f - visible + 1;
        first = Math.max(0, Math.min(first, Math.max(0, rows.size() - visible)));
        s.scroll = first;
        float anim = ease(s.scrollAnim, first, 0.01f);
        s.scrollAnim = anim;
        Shelves sh = host.shelves();
        c.save();
        c.clipRect(40, top - 4, 64 + listW + 24, clipBottom);
        if (f >= 0 && f < rows.size()) {
            float y = top + (f - first) * rowH;
            focusFill(c, new RectF(64, y, 64 + listW, y + rowH - 6), s.editing ? cBorderStrong() : cRaised());
        }
        for (int i = 0; i < rows.size(); i++) {
            final Row row = rows.get(i);
            float ty = top + (i - first) * rowH, y = top + (i - anim) * rowH;
            String id = row.game != null ? "g:" + row.game.editionId() : "row:" + row.title;
            RectF hitBox = new RectF(64, y, 64 + listW, y + rowH - 6);
            RectF clippedHit = new RectF(hitBox);
            if (!clippedHit.intersect(64, top, 64 + listW, clipBottom)) clippedHit = null;
            Runnable sec = row.quickPlay != null ? row.quickPlay : (row.game == null ? null : () -> details(row.game));
            nodes.add(new Node(new Focus.Item(id, 64, ty, 64 + listW, ty + rowH - 6),
                clippedHit, row.select, sec, false).game(row.game));
            if (y < top - rowH || y > clipBottom) continue;
            boolean on = s.focus == base + i;
            boolean ready = row.game != null && library.anyReady(row.game, host);
            boolean dim = row.game != null && !ready;
            boolean fav = row.game != null && library.isFavourite(row.game, sh);
            float nw = 0;
            if (row.note != null) {
                p.setTextSize(theme.monoMeta ? 17.5f * 0.92f : 17.5f);
                p.setTypeface(theme.monoMeta ? mono : sans);
                nw = Math.min(maxNoteW, p.measureText(row.note));
            }
            float tRes = tallyReserve(on);
            float editReserve = (on && s.editing ? 76 : 0) + tRes;
            float noteReserve = (row.note != null ? nw + 34 : 24) + editReserve;
            if (row.dividerAbove && i > 0) {
                p.setColor(cBorder());
                c.drawRect(hitBox.left + 16f, hitBox.top - 3.5f, hitBox.right - 16f, hitBox.top - 2.3f, p);
            }
            float tx = hitBox.left + 20;
            if (fav) {
                text(c, "★", tx, hitBox.top + 35, 20, cStar(), true, 30);
                tx += 26;
            } else if (row.dotColor != 0) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(row.dotColor);
                c.drawCircle(tx + 4.5f, hitBox.centerY(), 4.5f, p);
                tx += 20;
            }
            float badgeReserve = 0f;
            if (row.badge != null && !row.badge.isEmpty()) {
                p.setTextSize(13f);
                p.setTypeface(bold);
                badgeReserve = p.measureText(row.badge) + 28f;
            }
            float titleMaxW = fullWidth
                ? Math.max(80, fullTitleColW - (tx - hitBox.left) - 18 - badgeReserve)
                : Math.max(80, listW - (tx - hitBox.left) - noteReserve - badgeReserve);
            text(c, row.title, tx, hitBox.top + 35, 23, on ? cInk() : dim ? cFaint() : cQuiet(), on, titleMaxW);
            if (row.badge != null && !row.badge.isEmpty()) {
                p.setTextSize(23f);
                p.setTypeface(on ? bold : sans);
                float drawnTitleW = Math.min(titleMaxW, p.measureText(fit(row.title, titleMaxW)));
                p.setTextSize(13f);
                p.setTypeface(bold);
                float bw = p.measureText(row.badge) + 18f;
                float bx = tx + drawnTitleW + 12f;
                RectF pill = new RectF(bx, hitBox.centerY() - 12f, bx + bw, hitBox.centerY() + 12f);
                int bc = row.badgeColor != 0 ? row.badgeColor : cQuiet();
                p.setColor((0x24 << 24) | (bc & 0x00FFFFFF));
                c.drawRoundRect(pill, 6f, 6f, p);
                p.setColor(bc);
                c.drawText(row.badge, pill.left + 9f, pill.centerY() + 4.5f, p);
            }
            if (row.note != null) {
                int nc = row.warn ? cWarn() : (dim && !on ? cFaint() : cQuiet());
                float noteX = fullWidth ? (hitBox.left + fullTitleColW) : (hitBox.right - 18 - editReserve - nw);
                float noteW = fullWidth ? Math.max(120, hitBox.right - 20 - editReserve - noteX) : maxNoteW;
                metaText(c, row.note, noteX, hitBox.top + 34, 17.5f, nc, false, noteW);
            }
            if (on && s.editing) text(c, "◀ ▶", hitBox.right - 70 - tRes, hitBox.top + 35, 21, cInk(), true, 0);
        }
        c.restore();
        long nowHud = SystemClock.uptimeMillis();
        if (rows.size() > visible && nowHud < hudUntil && !hudLetter.isEmpty()) {
            float rem = (hudUntil - nowHud) / 240f;
            float a = Math.max(0f, Math.min(1f, rem));
            if (rem < 1f) moving = true;
            else postInvalidateDelayed(Math.max(16L, hudUntil - nowHud - 240L));
            float hudR = Math.min(14f, theme.tileRadius);
            RectF pill = new RectF(64 + listW - 76, top + 14, 64 + listW - 14, top + 76);
            p.setColor(cRaised());
            p.setAlpha(Math.round(232 * a));
            c.drawRoundRect(pill, hudR, hudR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(cFocus());
            p.setAlpha(Math.round(210 * a));
            c.drawRoundRect(pill, hudR, hudR, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(30);
            p.setTypeface(theme.monoMeta ? monoBold : heavy);
            p.setColor(cInk());
            p.setAlpha(Math.round(255 * a));
            c.drawText(hudLetter, pill.centerX() - p.measureText(hudLetter) / 2f, pill.centerY() + 11, p);
            p.setAlpha(255);
        }
        if (rows.isEmpty()) text(c, "Nothing here.", 64, top + 40, 24, cQuiet(), false, 600);
        if (rows.size() > visible) {
            p.setFontFeatureSettings("tnum");
            metaText(c, (first + 1) + "–" + Math.min(rows.size(), first + visible) + " of " + rows.size(), 64, top + visible * rowH + 28, 19, cFaint(), false, 400);
            p.setFontFeatureSettings(null);
        }
        int fi = Math.max(0, Math.min(f, rows.size() - 1));
        Catalogue.Game focused = (!rows.isEmpty() && f >= 0) ? rows.get(fi).game : null;
        Catalogue.Game preview = focused != null ? focused : (!rows.isEmpty() ? rows.get(0).game : null);
        if (!fullWidth && preview != null) {
            RectF box = new RectF(px, top, px + pw, top + 420);
            RectF drawn = drawCover(c, preview, box, false);
            float py = drawn.bottom + 28;
            String sub = join(preview.get("developer"), preview.get("genre"));
            if (!sub.isEmpty()) {
                metaText(c, sub, px, py, 19, cQuiet(), false, pw);
                py += 30;
            }

            Catalogue.Game playable = library.playableDisc(preview, host);
            Launcher.Readiness rd = host.readiness(playable != null ? playable : preview);
            boolean unknown = !host.readinessKnown();
            if (rd.ready) {
                float lx = drawDot(c, px, py, cOk());
                metaText(c, "Ready · " + rd.reason, lx, py, 20, cInk(), false, (px + pw) - lx);
                py += 30;
            } else if (unknown) {
                metaText(c, "Checking…", px, py, 20, cFaint(), false, pw);
                py += 30;
            } else {
                float lx = drawDot(c, px, py, cWarn());
                metaText(c, rd.reason, lx, py, 19.5f, cWarn(), false, (px + pw) - lx);
                py += 30;
            }
            History.Event last = library.lastStart(preview);
            if (last != null) {
                metaText(c, library.historyText(preview), px, py + 2, 18.5f, cFaint(), false, pw);
                py += 28;
            }
            Notebook.Note stop = host.notebook(preview.noteKey()).stopping();
            if (stop != null && py < H - 120) {
                py += 8;
                para(c, "Stopped: " + stop.text.replace('\n', ' '), px, py, 19.5f, cInk(), pw, 2);
            }
        }
        return focused;
    }

    private float buttons(Canvas c, Screen s, float x, float y, String[] labels, Runnable[] acts, int base) {
        float br = Math.min(12f, theme.tileRadius);
        for (int i = 0; i < labels.length; i++) {
            p.setTextSize(21);
            p.setTypeface(bold);
            float w = p.measureText(labels[i]) + 42;
            RectF b = new RectF(x, y, x + w, y + 50);
            boolean focused = s.focus == base + i;
            nodes.add(new Node(new Focus.Item("b" + i, b.left, b.top, b.right, b.bottom), b, acts[i], null, true));
            p.setColor(focused ? cRaised() : cSlab());
            c.drawRoundRect(b, br, br, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.25f);
            p.setColor(focused ? cBorderStrong() : cBorder());
            c.drawRoundRect(b, br, br, p);
            p.setStyle(Paint.Style.FILL);
            text(c, labels[i], b.left + 21, b.top + 32, 21, cInk(), true, 0);
            focusRing(c, b, br, focused);
            x += w + 14;
        }
        return x;
    }

    // ------------------------------------------------------------------ Details

    private void drawDetails(Canvas c, Screen s) {
        final Catalogue.Game g = s.game;
        header(c, g.systemName(), g.systemId());
        drawCover(c, g, new RectF(64, 114, 64 + 416, 114 + 540), false, true, true);
        float x = 528, mw = W - x - 64;

        boolean isFav = library.isFavourite(g, host.shelves());
        p.setTypeface(theme.serifTitles ? serifBold : heavy);
        float y = drawWrapped(c, g.setTitle(), x, 168, 44, cInk(), mw - (isFav ? 40 : 0), 2);
        if (isFav) text(c, "★", W - 96, 164, 28, cStar(), true, 36);

        String sub = join(g.get("developer"), g.get("genre"));
        if (!sub.isEmpty()) {
            metaText(c, sub, x, y + 4, 21, cQuiet(), false, mw);
            y += 32;
        }

        List<Catalogue.Game> discs = library.discs(g);
        Catalogue.Game playable = library.playableDisc(g, host);
        Launcher.Readiness rd = host.readiness(playable != null ? playable : g);
        y += 20;
        if (rd.ready) {
            float lx = drawDot(c, x, y, cOk());
            p.setTypeface(theme.monoMeta ? mono : sans);
            y = drawWrapped(c, "Ready · " + rd.reason, lx, y, theme.monoMeta ? 19.3f : 21f, cQuiet(), W - lx - 64, 2);
        } else if (!host.readinessKnown()) {
            metaText(c, "Checking…", x, y, 21, cFaint(), false, mw);
            y += 28;
        } else {
            float lx = drawDot(c, x, y, cWarn());
            metaText(c, "Can't start here yet", lx, y, 22, cWarn(), false, W - lx - 64);
            y += 30;
            y = para(c, rd.reason, x, y, 19.5f, cQuiet(), mw, 2);
        }

        List<String> labels = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        List<Boolean> primary = new ArrayList<>();
        if (discs.size() > 1) {
            List<Catalogue.Game> order = new ArrayList<>(discs);
            if (host.readiness(g).ready) {
                order.remove(g);
                order.add(0, g);
            }
            for (final Catalogue.Game d : order) {
                if (!host.readiness(d).ready) continue;
                labels.add((labels.isEmpty() ? "Play Disc " : "Disc ") + d.discNumber());
                acts.add(() -> host.play(d));
                primary.add(primary.isEmpty());
            }
        } else if (rd.ready) {
            labels.add("Play");
            acts.add(() -> host.play(g));
            primary.add(true);
        }
        if (labels.isEmpty() && "pc".equals(g.systemId()) && library.droidDeckInstalled()) {
            labels.add("Open DroidDeck");
            acts.add(() -> host.openPackage("com.droiddeck.launcher"));
            primary.add(true);
        }
        labels.add("Collections");
        acts.add(() -> push(new Screen(Kind.PICKER, null, g, null, null)));
        primary.add(false);
        labels.add("Notes");
        acts.add(() -> push(new Screen(Kind.NOTES, null, g, null, null)));
        primary.add(false);
        int copies = host.saveCopies().forEdition(g.editionId()).size();
        if (copies > 0) {
            labels.add("Save copies (" + copies + ")");
            acts.add(() -> push(new Screen(Kind.SAVES, null, g, null, null)));
            primary.add(false);
        }
        if (!g.isApp() && host.overrides() != null) {
            final List<AutoScan.RouteOption> opts = host.routesForSystem(g.systemId());
            if (opts != null && opts.size() > 1) {
                final Overrides.Entry curOv = host.overrides().get(g.editionId());
                String activeLbl = (curOv != null && !curOv.label.isEmpty()) ? curOv.label
                    : (g.routeLabel().isEmpty() ? "Default" : g.routeLabel());
                labels.add("Core: " + activeLbl);
                acts.add(() -> {
                    int idx = -1;
                    if (curOv != null) {
                        for (int oi = 0; oi < opts.size(); oi++) {
                            if (opts.get(oi).label.equals(curOv.label)) { idx = oi; break; }
                        }
                    }
                    int next = idx + 1;
                    try {
                        if (next >= opts.size()) {
                            host.overrides().clear(g.editionId());
                            say("Route: Default (" + (g.routeLabel().isEmpty() ? "catalogue" : g.routeLabel()) + ")");
                        } else {
                            AutoScan.RouteOption pick = opts.get(next);
                            host.overrides().set(g.editionId(), pick.label, pick.launch);
                            say("Route: " + pick.label);
                        }
                        confirmSound();
                        host.recheckReadiness(g);
                    } catch (java.io.IOException e) {
                        say("Could not save override: " + e.getMessage());
                    }
                });
                primary.add(false);
            }
        }
        if (!g.isApp() && ArtFetcher.libretroRepo(g.systemId()) != null) {
            String artTag = g.boxArt().isEmpty() ? "auto" : g.boxArt();
            String checkKey = g.editionId() + "|" + artTag + "@512";
            boolean missingArt = g.boxArt().isEmpty() || failed.contains(checkKey);
            if (missingArt && !host.isFetchingArt()) {
                labels.add("Fetch art");
                acts.add(() -> host.fetchMissingArt(Arrays.asList(g)));
                primary.add(false);
            }
        }
        if (!g.isApp() && host.sessionTags() != null) {
            final int curTag = host.sessionTags().get(g.noteKey());
            labels.add(curTag == SessionTags.NONE ? "Session length" : ("Session: " + SessionTags.label(curTag)));
            acts.add(() -> {
                try {
                    int next = host.sessionTags().cycle(g.noteKey());
                    confirmSound();
                    say("Session length: " + SessionTags.label(next));
                    invalidate();
                } catch (java.io.IOException e) {
                    say("Could not save session tag: " + e.getMessage());
                }
            });
            primary.add(false);
        }
        if (!g.isApp() && host.beaten() != null) {
            final Beaten.Stamp bs = host.beaten().get(g.editionId());
            labels.add(bs != null ? "Beaten · " + Beaten.formatDate(bs.beatenAtMs) : "Mark beaten");
            acts.add(() -> {
                try {
                    boolean now = host.beaten().toggle(g.editionId(), System.currentTimeMillis(), 0L, g.setTitle());
                    confirmSound();
                    say(now ? "Stamped beaten in logbook" : "Removed beaten stamp");
                    invalidate();
                } catch (java.io.IOException e) {
                    say("Could not update beaten.tsv: " + e.getMessage());
                }
            });
            primary.add(false);
        }
        if (!g.isApp() && host.parked() != null) {
            final String pState = host.parked().stateOf(g.editionId());
            String pLabel = Parked.ARCHIVED.equals(pState) ? "Archived on Mac"
                : Parked.WANT_PARK.equals(pState) ? "Queued to park"
                : "Park on Mac";
            labels.add(pLabel);
            acts.add(() -> {
                if (Parked.ARCHIVED.equals(pState)) {
                    say("Restore via tools/nova_tidy.py --restore");
                    return;
                }
                long sz = 0L;
                try {
                    String rawSz = g.get("x-size-bytes");
                    if (!rawSz.isEmpty()) sz = Long.parseLong(rawSz.trim());
                    else if (!g.file().isEmpty()) {
                        File rf = new File(g.file());
                        if (rf.isFile()) sz = rf.length();
                    }
                } catch (RuntimeException ignored) {}
                try {
                    boolean queued = host.parked().toggleWantPark(g.editionId(), g.file(), g.setTitle(), sz);
                    confirmSound();
                    say(queued ? "Queued to park on Mac (run nova_tidy.py --sync-parked)" : "Removed from park queue");
                    invalidate();
                } catch (java.io.IOException e) {
                    say("Could not update parked.tsv: " + e.getMessage());
                }
            });
            primary.add(false);
        }

        float bx = x, by = y + 18;
        for (int i = 0; i < labels.size(); i++) {
            p.setTextSize(23);
            p.setTypeface(bold);
            float w = p.measureText(labels.get(i)) + 48;
            if (bx + w > W - 64 && bx > x) {
                bx = x;
                by += 72;
            }
            RectF b = new RectF(bx, by, bx + w, by + 58);
            boolean focused = s.focus == i;
            nodes.add(new Node(new Focus.Item(labels.get(i), b.left, b.top, b.right, b.bottom), b, acts.get(i), null, true));
            boolean main = primary.get(i);
            // Keep primary button at full AA accent contrast whether focused or not (focusRing signals active focus).
            int mainFill = main ? cAccent() : (focused ? cRaised() : cSlab());
            float btnR = Math.min(12f, theme.tileRadius);
            p.setColor(mainFill);
            c.drawRoundRect(b, btnR, btnR, p);
            if (!main) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.25f);
                p.setColor(focused ? cBorderStrong() : cBorder());
                c.drawRoundRect(b, btnR, btnR, p);
                p.setStyle(Paint.Style.FILL);
            }
            text(c, labels.get(i), b.left + 24, b.top + 37, 23, main ? cGround() : cInk(), true, 0);
            focusRing(c, b, btnR, focused);
            bx += w + 14;
        }
        y = by + 58 + 34;

        Notebook.Note stop = host.notebook(g.noteKey()).stopping();
        if (stop != null) {
            float noteR = Math.min(12f, theme.tileRadius);
            RectF card = new RectF(x, y, x + mw, y + 66);
            p.setColor(cSlab());
            c.drawRoundRect(card, noteR, noteR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.25f);
            p.setColor(cBorder());
            c.drawRoundRect(card, noteR, noteR, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(cAccent());
            c.drawRoundRect(new RectF(card.left + 4, card.top + 12, card.left + 7.5f, card.bottom - 12), Math.min(2f, noteR), Math.min(2f, noteR), p);
            metaText(c, "STOPPING NOTE", card.left + 22, card.top + 24, 13.5f, cQuiet(), true, mw - 36);
            text(c, stop.text.replace('\n', ' '), card.left + 22, card.top + 50, 22, cInk(), false, mw - 36);
            y = card.bottom + 26;
        }
        if (isReturned(g)) {
            float kx = keyCap(c, "Start", x, y + 12);
            text(c, "Write where you stopped", kx + 10, y + 12, 21, cInk(), false, mw);
            y += 46;
        }
        long playMs = library.totalPlayMs(g);
        String histLine = playMs >= 60_000L
            ? History.formatPlayTime(playMs) + " tracked · " + library.historyText(g)
            : library.historyText(g);
        p.setTypeface(theme.monoMeta ? mono : sans);
        y = drawWrapped(c, histLine, x, y + 6, theme.monoMeta ? 18.4f : 20f, cQuiet(), mw, 2);
        String note = g.get("description");
        if (!note.isEmpty() && y < H - 120) {
            para(c, note, x, y + 14, 19.5f, cFaint(), mw, Math.max(1, (int) ((H - 96 - y) / 27)));
        }
        hints(c, "A", "Choose", "Y", isFav ? "Unfavourite" : "Favourite",
            "L2", flipTarget > 0.5f ? "Front" : "Flip box", "B", "Back");
    }

    // ------------------------------------------------------------------ Apps

    private List<Catalogue.Game> installedApps() {
        List<Catalogue.Game> out = new ArrayList<>();
        if (library == null) return out;
        for (Catalogue.Game g : library.apps()) {
            String pkg = g.appPackage();
            if (!pkg.isEmpty() ? host.isAppInstalled(pkg) : !g.launch().isEmpty()) out.add(g);
        }
        return out;
    }

    private void drawApps(Canvas c, Screen s) {
        header(c, "Apps");
        List<Catalogue.Game> apps = installedApps();
        if (apps.isEmpty()) {
            text(c, "No installed Android apps in this catalogue.", 64, 176, 24, cQuiet(), false, W - 128);
            hints(c, "B", "Back");
            return;
        }
        float gap = 21, th = 118, top = 114;
        int cols = Math.max(3, Math.min(6, (int) ((W - 128f + gap) / (272f + gap))));
        float tw = (W - 128f - (cols - 1) * gap) / cols;
        int rowsVisible = Math.max(3, (int) (((H - 110f) - top + gap) / (th + gap)));
        int totalRows = (apps.size() + cols - 1) / cols;
        int maxFirst = Math.max(0, totalRows - rowsVisible);
        int focusRow = Math.max(0, Math.min(apps.size() - 1, s.focus)) / cols;
        int first = Math.max(0, Math.min(maxFirst, (int) s.scroll));
        if (focusRow < first) first = focusRow;
        if (focusRow > first + rowsVisible - 1) first = focusRow - rowsVisible + 1;
        first = Math.max(0, Math.min(maxFirst, first));
        s.scroll = first;
        for (int i = 0; i < apps.size(); i++) {
            final Catalogue.Game g = apps.get(i);
            int row = i / cols, col = i % cols;
            float x = 64 + col * (tw + gap), y = top + (row - first) * (th + gap);
            RectF box = new RectF(x, y, x + tw, y + th);
            boolean visible = row >= first && row < first + rowsVisible;
            nodes.add(new Node(new Focus.Item(g.editionId(), box.left, box.top, box.right, box.bottom),
                visible ? box : null, () -> host.play(g), () -> details(g), false));
            if (!visible) continue;
            boolean focused = s.focus == i;
            float tr = theme.tileRadius;
            p.setColor(focused ? cRaised() : cSlab());
            c.drawRoundRect(box, tr, tr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.25f);
            p.setColor(focused ? cBorderStrong() : cBorder());
            c.drawRoundRect(box, tr, tr, p);
            p.setStyle(Paint.Style.FILL);
            Launcher.Readiness rd = host.readiness(g);
            boolean pinnedHome = host.shelves() != null && host.shelves().isPinned(g.editionId());
            String sub = !rd.ready ? rd.reason : (pinnedHome ? "Pinned to Home" : null);
            if (sub != null) {
                text(c, g.displayTitle(), box.left + 20, box.top + 52, 24, rd.ready ? cInk() : cFaint(), true, tw - 40);
                metaText(c, sub, box.left + 20, box.top + 86, 17.5f, !rd.ready ? cWarn() : cOk(), false, tw - 40);
            } else {
                text(c, g.displayTitle(), box.left + 20, box.centerY() + 9, 24, cInk(), true, tw - 40);
            }
            focusRing(c, box, tr, focused);
        }
        if (apps.size() > cols * rowsVisible) {
            int firstIdx = first * cols + 1;
            int lastIdx = Math.min(apps.size(), (first + rowsVisible) * cols);
            p.setFontFeatureSettings("tnum");
            metaText(c, firstIdx + "–" + lastIdx + " of " + apps.size(), 64, top + rowsVisible * (th + gap) + 12, 18, cFaint(), false, 300);
            p.setFontFeatureSettings(null);
        }
        boolean focusPinned = s.focus >= 0 && s.focus < apps.size() && host.shelves() != null
            && host.shelves().isPinned(apps.get(s.focus).editionId());
        if (apps.size() > cols * rowsVisible) {
            hints(c, "A", "Open", "Y", focusPinned ? "Unpin from Home" : "Pin to Home", "X", "Details", "L1 R1", "Page", "B", "Back");
        } else {
            hints(c, "A", "Open", "Y", focusPinned ? "Unpin from Home" : "Pin to Home", "X", "Details", "B", "Back");
        }
    }

    // ------------------------------------------------------------------ Search, Collections, Keyboard

    private static final String[] STATUS_LABEL = {"Everything", "Ready", "Not ready", "Favourites"};
    private static final String[] SORT_LABEL = {"A–Z", "Recent", "Console"};

    private void drawAll(Canvas c, Screen s) {
        header(c, "All games");
        final Query q = s.query;
        List<String> systems = library.systems();
        String console = q.system == null ? "All consoles" : library.shortName(q.system);
        String search = q.text.isEmpty() ? "Search" : "“" + q.text + "”";
        Runnable[] acts = {
            () -> keyboard("Search all games", "Type a title, console or genre…", q.text, false, new KeyTarget() {
                @Override public void changed(String t) {}
                @Override public boolean done(String t) {
                    q.text = t;
                    s.focus = 0;
                    s.focusId = null;
                    s.scroll = 0;
                    return true;
                }
            }),
            () -> {
                int i = q.system == null ? 0 : systems.indexOf(q.system) + 1;
                q.system = i >= systems.size() ? null : systems.get(i);
                s.scroll = 0;
                invalidate();
            },
            () -> {
                q.status = Query.Status.values()[(q.status.ordinal() + 1) % Query.Status.values().length];
                s.scroll = 0;
                invalidate();
            },
            () -> {
                q.sort = Query.Sort.values()[(q.sort.ordinal() + 1) % Query.Sort.values().length];
                s.scroll = 0;
                invalidate();
            },
        };
        String[] labels = {search, console, STATUS_LABEL[q.status.ordinal()], "Sort: " + SORT_LABEL[q.sort.ordinal()]};
        buttons(c, s, 64, 102, labels, acts, 0);
        List<Catalogue.Game> found = results(q);
        p.setFontFeatureSettings("tnum");
        metaText(c, found.size() + (found.size() == 1 ? " game" : " games"), 64, 188, 19, cFaint(), false, 400);
        p.setFontFeatureSettings(null);
        List<Row> rows = new ArrayList<>(found.size());
        for (Catalogue.Game g : found) {
            Row r = Row.of(g, () -> details(g));
            Catalogue.Game playable = library.playableDisc(g, host);
            if (playable != null) r.quickPlay = () -> host.play(playable);
            r.note = library.shortName(g.systemId());
            rows.add(r);
        }
        Catalogue.Game focused = drawRows(c, s, rows, 206, 11, labels.length);
        List<String> keys = new ArrayList<>(Arrays.asList("A", s.focus < labels.length ? "Change" : "Details"));
        if (focused != null && library.anyReady(focused, host)) keys.addAll(Arrays.asList("X", "Play"));
        if (focused != null) keys.addAll(Arrays.asList("Y", library.isFavourite(focused, host.shelves()) ? "Unfavourite" : "Favourite"));
        keys.addAll(Arrays.asList("B", "Back"));
        if (rows.size() > 11 && s.focus >= labels.length) keys.addAll(Arrays.asList("L1 R1", "Page"));
        hints(c, keys.toArray(new String[0]));
    }

    private List<Catalogue.Game> results(Query q) {
        Shelves sh = host.shelves();
        return q.run(library.allGames(), g -> library.anyReady(g, host), g -> library.isFavourite(g, sh),
            g -> library.lastStarted(g.editionId()));
    }

    private void drawCollections(Canvas c, Screen s) {
        header(c, "Collections");
        Shelves sh = host.shelves();
        List<Row> rows = new ArrayList<>();
        if (sh.unreadable != null) {
            para(c, sh.unreadable, 64, 136, 21, cWarn(), W - 128, 3);
        }
        rows.add(collectionRow("favourites", "Favourites", sh.favourites.size() + ""));
        rows.add(collectionRow("rotation", "Your rotation", sh.rotation.size() + " of " + Shelves.ROTATION_LIMIT));
        rows.add(collectionRow("pins", "Pinned to Home", sh.pins.size() + ""));
        for (Shelves.Shelf shelf : sh.shelves)
            rows.add(collectionRow(shelf.id, shelf.name, "Yours · " + ("purpose".equals(shelf.kind) ? "Purpose" : "Feeling") + " · " + shelf.members.size()));
        drawRows(c, s, rows, sh.unreadable != null ? 224 : 114, 11, 0);
        if (sh.shelves.isEmpty())
            para(c, "Make a shelf from a game's Details → Collections → New shelf. Shelves hold only what you put on them.", listPreviewX(), 152, 21, cQuiet(), listPreviewWidth(), 6);
        hints(c, "A", "Open", "B", "Back");
    }

    private Row collectionRow(String id, String title, String note) {
        Row r = new Row();
        r.title = title;
        r.note = note;
        r.select = () -> {
            Screen l = new Screen(Kind.LIST, null, null, null, null);
            l.list = id;
            push(l);
        };
        return r;
    }

    private List<Shelves.Entry> entries(String list) {
        Shelves sh = host.shelves();
        switch (list) {
            case "favourites": return sh.favourites;
            case "rotation": return sh.rotation;
            case "pins": return sh.pins;
            default: {
                Shelves.Shelf shelf = sh.shelf(list);
                return shelf == null ? new ArrayList<>() : shelf.members;
            }
        }
    }

    private String listTitle(String list) {
        switch (list) {
            case "favourites": return "Favourites";
            case "rotation": return "Your rotation";
            case "pins": return "Pinned to Home";
            default: {
                Shelves.Shelf shelf = host.shelves().shelf(list);
                return shelf == null ? "Shelf" : shelf.name;
            }
        }
    }

    private void drawListScreen(Canvas c, Screen s) {
        final Shelves sh = host.shelves();
        final Shelves.Shelf shelf = sh.shelf(s.list);
        header(c, listTitle(s.list));
        int base = 0;
        if (shelf != null) {
            List<String> labels = new ArrayList<>();
            List<Runnable> acts = new ArrayList<>();
            final String shelfId = shelf.id;
            labels.add("Rename");
            acts.add(() -> keyboard("Rename shelf", "Type a shelf name…", shelf.name, true, new KeyTarget() {
                @Override public void changed(String t) {}
                @Override public boolean done(String t) {
                    Shelves cur = host.shelves();
                    Shelves.Shelf target = cur.shelf(shelfId);
                    return target != null && keep(() -> cur.rename(target, t));
                }
            }));
            labels.add("purpose".equals(shelf.kind) ? "Purpose" : "Feeling");
            acts.add(() -> keep(() -> sh.toggleKind(shelf)));
            labels.add("Earlier");
            acts.add(() -> keep(() -> sh.move(sh.shelves, sh.shelves.indexOf(shelf), -1)));
            labels.add("Later");
            acts.add(() -> keep(() -> sh.move(sh.shelves, sh.shelves.indexOf(shelf), 1)));
            if (shelf.members.isEmpty()) {
                labels.add("Delete shelf");
                acts.add(() -> {
                    if (keep(() -> sh.deleteShelf(shelf))) back();
                });
            }
            buttons(c, s, 64, 102, labels.toArray(new String[0]), acts.toArray(new Runnable[0]), 0);
            base = labels.size();
        }
        final List<Shelves.Entry> list = entries(s.list);
        if (list.isEmpty()) s.editing = false;
        List<Row> rows = new ArrayList<>(list.size());
        for (final Shelves.Entry e : list) {
            final Catalogue.Game g = library.byEdition(e.edition);
            Row r = new Row();
            r.game = g;
            r.title = g != null ? g.setTitle() : e.title;
            if (g == null) {
                r.note = "Not in catalogue";
                r.warn = true;
            }
            r.select = () -> {
                if (s.editing) keep(() -> removeFrom(s.list, e, g));
                else if (g != null) details(g);
            };
            rows.add(r);
        }
        float top = shelf != null ? 182 : 114;
        if (s.editing) text(c, "Editing order: ◀ ▶ moves, A removes, X finishes", 64, top - 12, 19, cWarn(), false, 700);
        int vis = shelf != null ? 10 : 12;
        Catalogue.Game focused = drawRows(c, s, rows, top + (s.editing ? 12 : 0), vis, base);
        if (s.editing) {
            hints(c, "◀ ▶", "Move", "A", "Remove", "X", "Done", "B", "Back");
        } else {
            List<String> keys = new ArrayList<>();
            if (s.focus < base) keys.addAll(Arrays.asList("A", "Choose"));
            else if (focused != null) keys.addAll(Arrays.asList("A", "Details"));
            if (!list.isEmpty()) keys.addAll(Arrays.asList("X", "Edit order"));
            if (focused != null) keys.addAll(Arrays.asList("Y", library.isFavourite(focused, sh) ? "Unfavourite" : "Favourite"));
            keys.addAll(Arrays.asList("B", "Back"));
            if (rows.size() > vis && s.focus >= base) keys.addAll(Arrays.asList("L1 R1", "Page"));
            hints(c, keys.toArray(new String[0]));
        }
    }

    private String removeFrom(String list, Shelves.Entry e, Catalogue.Game g) throws java.io.IOException {
        Shelves sh = host.shelves();
        switch (list) {
            case "favourites":
                if (g != null && library != null && !g.discSet().isEmpty()) {
                    List<String> ids = new ArrayList<>();
                    for (Catalogue.Game d : library.discs(g)) ids.add(d.editionId());
                    return sh.setFavouriteSet(ids, library.canonical(g).editionId(), g.setTitle(), false);
                }
                return sh.toggleFavourite(e.edition, e.title);
            case "rotation": return sh.toggleRotation(e.edition, e.title);
            case "pins": return sh.togglePin(e.edition, e.title);
            default: return sh.toggleOnShelf(sh.shelf(list), e.edition, e.title);
        }
    }

    public boolean toggleEdit() {
        Screen s = top();
        if (s.kind != Kind.LIST) return false;
        if (host.shelves().unreadable != null) {
            say(host.shelves().unreadable);
            return true;
        }
        if (entries(s.list).isEmpty()) {
            s.editing = false;
            return true;
        }
        s.editing = !s.editing;
        tickSound(null);
        invalidate();
        return true;
    }

    private void reorder(Screen s, int dx) {
        List<Shelves.Entry> list = entries(s.list);
        int base = nodes.size() - list.size();
        int i = s.focus - base;
        if (i < 0 || i >= list.size()) return;
        int j = i + dx;
        if (j < 0 || j >= list.size()) {
            edgeSound();
            return;
        }
        if (keep(() -> host.shelves().move(list, i, dx))) {
            s.focus = base + j;
            tickSound(null);
        }
    }

    private void drawPicker(Canvas c, Screen s) {
        final Catalogue.Game g = s.game;
        final Catalogue.Game canon = library != null ? library.canonical(g) : g;
        final Shelves sh = host.shelves();
        header(c, "Collections · " + g.setTitle());
        final String id = canon.editionId(), title = g.setTitle();
        List<Row> rows = new ArrayList<>();
        rows.add(toggleRow("Favourite", library.isFavourite(g, sh) ? "On" : "Off", () -> keep(() -> toggleFavouriteSet(g))));
        rows.add(toggleRow("Pin to Home", sh.isPinned(id) ? "Pinned" : "Not pinned", () -> keep(() -> sh.togglePin(id, title))));
        rows.add(toggleRow("Your rotation", sh.inRotation(id) ? "In rotation" : sh.rotation.size() + " of 12", () -> keep(() -> sh.toggleRotation(id, title))));
        for (final Shelves.Shelf shelf : sh.shelves)
            rows.add(toggleRow(shelf.name, sh.onShelf(shelf, id) ? "On this shelf" : "Add here", () -> keep(() -> sh.toggleOnShelf(shelf, id, title))));
        if (sh.unreadable == null && sh.shelves.size() < Shelves.SHELF_LIMIT)
            rows.add(toggleRow("New shelf…", "Mood presets or custom", () -> keyboardWithPresets("Name the new shelf", "Pick a mood above or type…", Prefs.MOOD_PRESETS, new KeyTarget() {
                @Override public void changed(String t) {}
                @Override public boolean done(String t) {
                    if (keep(() -> host.shelves().newShelf(t, id, title))) {
                        say("Made “" + Shelves.normaliseName(t) + "” with " + title);
                        return true;
                    }
                    return false;
                }
            })));
        float rowsTop = 114;
        if (id.isEmpty()) {
            rowsTop = para(c, "This entry has no stable edition id, so it can't be kept in a collection.", 64, 132, 21, cWarn(), W - 128, 2) + 14;
        }
        if (sh.unreadable != null) {
            rowsTop = para(c, sh.unreadable, 64, rowsTop + 18, 21, cWarn(), W - 128, 3) + 14;
        }
        drawRows(c, s, rows, rowsTop, rowsTop > 160 ? 9 : 11, 0);
        hints(c, "A", "Toggle", "B", "Back");
    }

    private Row toggleRow(String title, String state, Runnable act) {
        Row r = new Row();
        r.title = title;
        r.note = state;
        r.select = act;
        return r;
    }

    private static final String[] KEYS = {"1234567890", "qwertyuiop", "asdfghjkl'", "zxcvbnm,.:?"};
    private static final String[] QUICK_CHIPS = {"Before boss", "New area", "Need to grind", "Mid-stage"};

    private void drawKeyboard(Canvas c, Screen s) {
        header(c, s.prompt);
        float fieldR = Math.min(14f, theme.tileRadius);
        float keyR = Math.min(11f, theme.tileRadius);
        RectF field = new RectF(64, 104, W - 64, 178);
        p.setColor(cSlab());
        c.drawRoundRect(field, fieldR, fieldR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(cBorderStrong());
        c.drawRoundRect(field, fieldR, fieldR, p);
        p.setStyle(Paint.Style.FILL);

        boolean empty = s.input.length() == 0;
        String shown = empty ? "" : s.input.toString();
        boolean caretOn = ((SystemClock.uptimeMillis() / 520L) % 2L) == 0;
        removeCallbacks(blink);
        postDelayed(blink, 520);
        if (empty) {
            if (caretOn) {
                p.setColor(cInk());
                c.drawRoundRect(new RectF(field.left + 24, field.top + 20, field.left + 27, field.top + 52), 1.5f, 1.5f, p);
            }
            String ph = s.placeholder != null && !s.placeholder.isEmpty() ? s.placeholder : "Type here…";
            text(c, ph, field.left + 36, field.top + 47, 28, cFaint(), false, field.width() - 60);
        } else {
            p.setTypeface(sans);
            p.setTextSize(30);
            p.setColor(cInk());
            p.setTextAlign(Paint.Align.LEFT);
            String visible = fitTail(shown, field.width() - 62);
            c.drawText(visible, field.left + 26, field.top + 47, p);
            if (caretOn) {
                float cx = field.left + 26 + p.measureText(visible) + 4;
                c.drawRoundRect(new RectF(cx, field.top + 20, cx + 3, field.top + 52), 1.5f, 1.5f, p);
            }
        }

        if (s.prompt.startsWith("Search")) {
            Query q = new Query();
            Screen under = stack.size() > 1 ? stack.get(stack.size() - 2) : null;
            if (under != null && under.query != null) {
                q.system = under.query.system;
                q.status = under.query.status;
            }
            q.text = s.input.toString();
            int m = results(q).size();
            text(c, m + (m == 1 ? " match" : " matches"), 64, 218, 19, cQuiet(), false, 400);
        } else {
            p.setFontFeatureSettings("tnum");
            String cnt = s.input.length() + " / " + s.limit;
            p.setTextSize(18);
            p.setTypeface(sans);
            text(c, cnt, field.right - p.measureText(cnt), 92, 18, cFaint(), false, 140);
            p.setFontFeatureSettings(null);
        }

        int idx = 0;
        float gridW = 1070f, gridX0 = (W - gridW) / 2f, kh = 84, gap = 10, top = 256;
        if (s.quickChips) {
            String[] chips = s.customChips != null ? s.customChips : QUICK_CHIPS;
            float chipW = (gridW - (chips.length - 1) * gap) / chips.length;
            float cy = 194, chH = 44;
            for (int i = 0; i < chips.length; i++) {
                final String chip = chips[i];
                float bx = gridX0 + i * (chipW + gap);
                RectF b = new RectF(bx, cy, bx + chipW, cy + chH);
                boolean focused = s.focus == idx;
                nodes.add(new Node(new Focus.Item("chip:" + i, b.left, b.top, b.right, b.bottom), b,
                    () -> {
                        if (s.chipInstant) {
                            s.input.setLength(0);
                            s.input.append(chip);
                            finishTyping(s);
                        } else {
                            appendQuickChip(s, chip);
                        }
                    }, null, true));
                p.setColor(focused ? cRaised() : cSlab());
                c.drawRoundRect(b, keyR, keyR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.25f);
                p.setColor(focused ? cBorderStrong() : cBorder());
                c.drawRoundRect(b, keyR, keyR, p);
                p.setStyle(Paint.Style.FILL);
                float fontSize = chips.length > 4 ? 15.5f : 19f;
                p.setTextSize(fontSize);
                p.setTypeface(focused ? bold : medium);
                p.setColor(focused ? cInk() : cQuiet());
                String dispChip = fit(chip, chipW - 14);
                c.drawText(dispChip, b.centerX() - p.measureText(dispChip) / 2, b.top + 28, p);
                focusRing(c, b, keyR, focused);
                idx++;
            }
        }

        boolean upper = s.shift || s.capsLock;
        for (int row = 0; row < KEYS.length; row++) {
            String keys = KEYS[row];
            float rkw = (gridW - (keys.length() - 1) * gap) / keys.length();
            for (int i = 0; i < keys.length(); i++) {
                final char ch = keys.charAt(i);
                char disp = upper && Character.isLetter(ch) ? Character.toUpperCase(ch) : ch;
                float bx = gridX0 + i * (rkw + gap);
                RectF b = new RectF(bx, top + row * (kh + gap), bx + rkw, top + row * (kh + gap) + kh);
                boolean focused = s.focus == idx;
                nodes.add(new Node(new Focus.Item("k" + idx, b.left, b.top, b.right, b.bottom), b, () -> type(ch), null, true));
                p.setColor(focused ? cRaised() : cSlab());
                c.drawRoundRect(b, keyR, keyR, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.25f);
                p.setColor(focused ? cBorderStrong() : cBorder());
                c.drawRoundRect(b, keyR, keyR, p);
                p.setStyle(Paint.Style.FILL);
                String ds = String.valueOf(disp);
                p.setTextSize(32);
                p.setTypeface(focused ? bold : sans);
                p.setColor(cInk());
                c.drawText(ds, b.centerX() - p.measureText(ds) / 2, b.top + 52, p);
                focusRing(c, b, keyR, focused);
                idx++;
            }
        }
        String shiftLabel = s.capsLock ? "CAPS" : s.shift ? "Shift •" : "Shift";
        String[] wide = {shiftLabel, "Space", "Delete", "Done"};
        float[] widthsW = {180, 380, 220, 260};
        Runnable[] acts = {this::toggleShift, () -> type(' '), () -> type('\b'), () -> finishTyping(s)};
        float y = top + KEYS.length * (kh + gap) + 10, x0 = gridX0;
        for (int i = 0; i < wide.length; i++) {
            RectF b = new RectF(x0, y, x0 + widthsW[i], y + kh);
            boolean focused = s.focus == idx + i;
            boolean isDone = i == 3;
            nodes.add(new Node(new Focus.Item(wide[i], b.left, b.top, b.right, b.bottom), b, acts[i], null, true));
            int fill = isDone ? (focused ? cAccent() : cSlab()) : (focused ? cRaised() : cSlab());
            p.setColor(fill);
            c.drawRoundRect(b, keyR, keyR, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.25f);
            p.setColor(focused || isDone ? cBorderStrong() : cBorder());
            c.drawRoundRect(b, keyR, keyR, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextSize(25);
            p.setTypeface(bold);
            p.setColor(isDone && focused ? cGround() : (i == 0 && upper ? cStar() : cInk()));
            c.drawText(wide[i], b.centerX() - p.measureText(wide[i]) / 2, b.top + 50, p);
            focusRing(c, b, keyR, focused);
            x0 += widthsW[i] + gap;
        }
        hints(c, "A", "Type", "X", "Delete", "Y", "Space", "L1", "Shift", "Start", "Done", "B", "Cancel");
    }

    private void drawNotes(Canvas c, Screen s) {
        final Catalogue.Game g = s.game;
        final Notebook nb = host.notebook(g.noteKey());
        header(c, "Notes · " + g.setTitle());
        float btnTop = 102;
        if (nb.unreadable != null) {
            btnTop = para(c, nb.unreadable, 64, 132, 21, cWarn(), W - 128, 3) + 12;
        }
        buttons(c, s, 64, btnTop, new String[] {"New note"}, new Runnable[] {
            () -> keyboard("New note for " + g.setTitle(), "Type where you stopped…", "", Notebook.TEXT_LIMIT, true, true, new KeyTarget() {
                @Override public void changed(String t) {}
                @Override public boolean done(String t) {
                    if (keep(() -> nb.add(t, System.currentTimeMillis()))) {
                        say("Saved. It's the stopping note now.");
                        return true;
                    }
                    return false;
                }
            })}, 0);
        List<Row> rows = new ArrayList<>();
        Notebook.Note stop = nb.stopping();
        boolean is24 = host.prefs() != null && host.prefs().clock24h;
        for (final Notebook.Note n : nb.notes) {
            Row r = new Row();
            r.title = n.text.replace('\n', ' ');
            r.note = (n == stop ? "Stopping note · " : n.cleared ? "Cleared · " : "") + (is24 ? noteFmt : noteFmt12).format(new Date(n.at));
            r.warn = false;
            r.select = () -> keep(() -> nb.toggleCleared(n));
            rows.add(r);
        }
        float rowsTop = btnTop + 80;
        drawRows(c, s, rows, rowsTop, rowsTop > 220 ? 8 : 10, 1);
        if (nb.notes.isEmpty()) para(c, "Write where you stopped, so Home can show it next time. Notes stay on this device.", listPreviewX(), rowsTop + 28, 21, cQuiet(), listPreviewWidth(), 6);
        hints(c, "A", s.focus == 0 ? "Write note" : "Clear / restore", "B", "Back");
    }

    private void drawSaves(Canvas c, final Screen s) {
        final Catalogue.Game g = s.game;
        final SaveCopies sc = host.saveCopies();
        header(c, "Save copies · " + g.setTitle());
        para(c, "Read-only. Check copy rehashes the stored archive; a match means the bytes are intact, not that the game can load them. Nothing is restored from here.", 64, 118, 19.5f, cQuiet(), W - 128, 2);
        List<Row> rows = new ArrayList<>();
        for (final SaveCopies.Copy cp : sc.forEdition(g.editionId())) {
            Row r = new Row();
            r.title = (cp.pinned ? "★ " : "") + (cp.name.isEmpty() ? "Unnamed copy" : cp.name) + " · " + cp.capturedAt.replace('T', ' ').replace("Z", " UTC");
            String result = s.checks.get(cp.checkpointId);
            r.note = result != null ? result : cp.kind + " · " + cp.runtime;
            r.warn = result != null && !result.startsWith("Intact");
            r.select = () -> {
                s.checks.put(cp.checkpointId, "Checking…");
                invalidate();
                host.background(() -> {
                    String why = sc.check(cp);
                    post(() -> {
                        if (destroyed) return;
                        s.checks.put(cp.checkpointId, why == null ? "Intact · checked now" : why);
                        invalidate();
                    });
                });
            };
            rows.add(r);
        }
        drawRows(c, s, rows, 196, 10, 0, true);
        hints(c, "A", "Check copy", "B", "Back");
    }

    private void drawSetupHub(Canvas c, final Screen s) {
        header(c, "Emulator & Tool Setup");
        para(c, "Upstream project links for modern Android handhelds (DroidDeck, Obtainium, Syncthing, RetroArch, Eden, Azahar, NetherSX2, Dolphin, Cemu, Winlator). Bring your own games.", 64, 116, 19f, cQuiet(), W - 128, 2);
        java.util.Set<String> present = new java.util.HashSet<>();
        if (library != null) present.addAll(library.systems());
        List<SetupHub.StatusItem> items = SetupHub.evaluate(pkg -> host.isAppInstalled(pkg), present);
        List<Row> rows = new ArrayList<>();
        Row packRow = new Row();
        packRow.title = "Export Obtainium Pack";
        packRow.note = "Writes koma-obtainium-pack.json to /sdcard/Download";
        packRow.select = () -> host.exportObtainiumPack();
        rows.add(packRow);

        Row updRow = new Row();
        updRow.title = "Check for Koma update now";
        updRow.note = "Fetches latest GitHub release and requires a verified SHA-256 match";
        updRow.select = () -> host.checkForUpdates();
        rows.add(updRow);

        boolean firstCatalog = true;
        for (final SetupHub.StatusItem item : items) {
            Row r = new Row();
            r.title = item.entry.name;
            r.note = item.entry.role;
            r.dotColor = item.installed ? cOk() : (item.needed ? cWarn() : cFaint());
            if (item.installed) {
                r.badge = "Installed";
                r.badgeColor = cOk();
            } else if (item.needed) {
                r.badge = "Needed";
                r.badgeColor = cWarn();
            }
            r.dividerAbove = firstCatalog;
            firstCatalog = false;
            r.warn = item.needed && !item.installed;
            r.select = () -> host.openExternalUrl(item.entry.url);
            rows.add(r);
        }
        drawRows(c, s, rows, 196, 10, 0, true);
        String aHint = s.focus == 0 ? "Export pack" : (s.focus == 1 ? "Check update" : "Open project release");
        if (rows.size() > 10) hints(c, "A", aHint, "L1 R1", "Page", "B", "Back");
        else hints(c, "A", aHint, "B", "Back");
    }

    private void drawSafeMode(Canvas c, final Screen s) {
        header(c, "Koma Safe Mode");
        String reason = host.safeModeSummary();
        String msg = "Koma noticed repeated crashes and switched to Safe Mode so you are never trapped. "
            + "Dual-screen companion and custom skins are paused."
            + (reason != null && !reason.isEmpty() ? (" Last error: " + reason) : "");
        para(c, msg, 64, 118, 20f, cQuiet(), W - 128, 3);
        List<Row> rows = new ArrayList<>();

        Row r1 = new Row();
        r1.title = "Continue in normal mode";
        r1.note = "Clears Safe Mode and reloads your game library";
        r1.select = () -> host.relaunchNormalFromSafeMode();
        rows.add(r1);

        Row r2 = new Row();
        r2.title = "Clear app temp cache (safe)";
        r2.note = "Clears Koma's private cache without touching ROMs, saves, notes, or user box art";
        r2.select = () -> host.clearArtCache();
        rows.add(r2);

        Row r3 = new Row();
        r3.title = "Check for a Koma update";
        r3.note = "Download a newer verified build from GitHub Releases";
        r3.select = () -> host.checkForUpdates();
        rows.add(r3);

        Row r4 = new Row();
        r4.title = "Open Android Home settings";
        r4.note = "Switch your Default Home app immediately at any time";
        r4.select = () -> host.openHomeSettings();
        rows.add(r4);

        drawRows(c, s, rows, 224, 6, 0, true);
        hints(c, "A", "Run recovery action");
    }

    private void drawNotice(Canvas c, Screen s) {
        header(c, "Koma");
        float maxW = Math.min(W - 128f, 920f);
        float y = para(c, s.title, 64, 186, 44, cInk(), maxW, 2);
        y = para(c, s.body, 64, y + 18, 22.5f, cQuiet(), maxW, 4);

        // 3 compact onboarding pillars (responsive across 1:1, 4:3, and 16:9)
        float cardTop = y + 34f;
        float gap = 18f;
        float totalW = Math.min(W - 128f, 1180f);
        float cw = (totalW - gap * 2f) / 3f;
        float ch = 154f;
        float cr = Math.min(14f, theme.tileRadius);
        String[] stepNums = {"01 · AUTO-SCAN", "02 · ZERO-KEY ART", "03 · ANY HANDHELD"};
        String[] stepTitles = {"25 Systems + microSD", "Built-in Libretro CDN", "16:9, 4:3 & Dual-Screen"};
        String[] stepDesc = {
            "Reads /ROMs on internal + external SD, ES-DE gamelists, and RetroArch thumbnails.",
            "Pull missing box art from R2 Palette anytime with zero API keys or PC setup.",
            "Adapts to Retroid Pocket 6, AYN Thor dual AMOLED, Nova, Odin 2, and RG Cube."
        };
        for (int i = 0; i < 3; i++) {
            float cx = 64f + i * (cw + gap);
            RectF box = new RectF(cx, cardTop, cx + cw, cardTop + ch);
            p.setColor(cSlab());
            c.drawRoundRect(box, cr, cr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.2f);
            p.setColor(cBorder());
            c.drawRoundRect(box, cr, cr, p);
            p.setStyle(Paint.Style.FILL);
            metaText(c, stepNums[i], cx + 18f, cardTop + 30f, 14.5f, cAccent(), true, cw - 36f);
            text(c, stepTitles[i], cx + 18f, cardTop + 62f, 20.5f, cInk(), true, cw - 36f);
            para(c, stepDesc[i], cx + 18f, cardTop + 92f, 16.5f, cQuiet(), cw - 36f, 3);
        }

        // Tactile primary action button (works with both A button and direct touch tap)
        float btnTop = cardTop + ch + 34f;
        RectF btn = new RectF(64f, btnTop, 64f + Math.min(420f, totalW), btnTop + 62f);
        float br = Math.min(12f, theme.tileRadius);
        nodes.add(new Node(new Focus.Item("notice:grant", btn.left, btn.top, btn.right, btn.bottom),
            btn, () -> host.openFileAccessSettings(), null, true));
        p.setColor(cAccent());
        c.drawRoundRect(btn, br, br, p);
        p.setTypeface(bold);
        p.setTextSize(22f);
        p.setColor(cOnAccent());
        String cta = "Grant All Files Access";
        c.drawText(cta, btn.centerX() - p.measureText(cta) / 2f, btn.centerY() + 8f, p);
        focusRing(c, btn, br, true);
        hints(c, "A", "Grant file access");
    }

    private void drawToast(Canvas c, long now) {
        if (toast == null || now > toastUntil) return;
        float fadeIn = Math.min(1f, (now - toastAt) / 140f);
        float fadeOut = Math.min(1f, (toastUntil - now) / 240f);
        float alpha = Math.max(0f, Math.min(fadeIn, fadeOut));
        if (fadeIn < 1f || fadeOut < 1f) moving = true;
        float dy = -(1f - fadeIn) * 8f;

        p.setTextSize(theme.monoMeta ? 18.4f : 20f);
        p.setTypeface(theme.monoMeta ? mono : medium);
        float w = Math.min(Math.min(520f, W - 720f), p.measureText(toast) + 44);
        float toastR = theme.ringStyle == Themes.RING_SHARP ? 2f : Math.min(23f, theme.tileRadius * 1.8f);
        RectF b = new RectF((W - w) / 2f, 36f + dy, (W + w) / 2f, 82f + dy);
        p.setColor(cRaised());
        p.setAlpha((int) (244 * alpha));
        if (theme.ringStyle != Themes.RING_SHARP) {
            p.setShadowLayer(20, 0, 8, (int) ((theme.light ? 0x3A : 0xA0) * alpha) << 24);
        }
        c.drawRoundRect(b, toastR, toastR, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(theme.ringStyle == Themes.RING_SHARP ? 2f : 1.25f);
        p.setColor(theme.ringStyle == Themes.RING_SHARP ? cFocus() : cBorderStrong());
        p.setAlpha((int) ((theme.ringStyle == Themes.RING_SHARP ? 240 : 96) * alpha));
        c.drawRoundRect(b, toastR, toastR, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(cInk());
        p.setAlpha((int) (255 * alpha));
        c.drawText(fit(toast, w - 44), b.left + 22, b.top + 30, p);
        p.setAlpha(255);
    }

    private String friendlyStorageFolder(String raw) {
        if (raw == null) return "";
        String key = raw.toLowerCase(Locale.ROOT);
        if ("gc".equals(key) || "gamecube".equals(key)) return "GameCube";
        if ("psx".equals(key) || "ps1".equals(key)) return "PS1";
        if ("ps2".equals(key)) return "PS2";
        if ("psp".equals(key)) return "PSP";
        if ("snes".equals(key) || "snesna".equals(key)) return "SNES";
        if ("n64".equals(key)) return "N64";
        if ("nds".equals(key)) return "Nintendo DS";
        if ("gbc".equals(key)) return "Game Boy Color";
        if ("gba".equals(key)) return "GBA";
        if ("gb".equals(key)) return "Game Boy";
        if ("dreamcast".equals(key) || "dc".equals(key)) return "Dreamcast";
        if ("xbox".equals(key)) return "Xbox";
        if ("scummvm".equals(key)) return "ScummVM";
        if ("segacd".equals(key)) return "Sega CD";
        if ("androidapps".equals(key)) return "Android Apps";
        if ("emulators".equals(key)) return "Emulators";
        if ("nova-cloud".equals(key)) return "Cloud Staging";
        if (library != null) {
            String sn = library.shortName(key);
            if (sn != null && !sn.isEmpty() && !sn.equalsIgnoreCase(raw)) return sn;
        }
        return raw;
    }

    private static String join(String a, String b) {
        if (a == null || a.isEmpty()) return b == null ? "" : b;
        if (b == null || b.isEmpty()) return a;
        return a + " · " + b;
    }
}
