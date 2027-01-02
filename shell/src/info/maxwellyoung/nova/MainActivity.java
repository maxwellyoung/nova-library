package info.maxwellyoung.nova;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Nova's only activity. It can be chosen as the Home app; until then it is opened like any app.
 * Reads the shared Pegasus catalogue (read-only), keeps its own history, shelves, notes and
 * preferences under its external/private folders, drives procedural acoustics/haptics and
 * foreground-only gyro tilt, and starts games through Launcher.
 */
public final class MainActivity extends Activity implements NovaView.Host, SensorEventListener, DualScreenPresentation.Listener {
    static final File NOVA_CATALOGUE = new File(Environment.getExternalStorageDirectory(), "Nova/metadata.txt");
    static final File CATALOGUE = new File(Environment.getExternalStorageDirectory(), "pegasus-frontend/personal-library/metadata.txt");

    private File activeCatalogue() {
        return NOVA_CATALOGUE.isFile() ? NOVA_CATALOGUE : CATALOGUE;
    }

    private NovaView view;
    private Launcher launcher;
    private Synth synth;
    private History history;
    private Library library;
    private Shelves shelves;
    private static final int REQ_ROLE_HOME = 901;
    private Map<String, Launcher.Readiness> readiness = new HashMap<>();
    private boolean readinessKnown;
    private boolean cachedDefaultHome;
    private String cachedDefaultHomeLabel = "Other";
    private final java.util.concurrent.atomic.AtomicBoolean artFetchRunning = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean artFetchCancel = new java.util.concurrent.atomic.AtomicBoolean(false);
    private final java.util.concurrent.atomic.AtomicBoolean updateRunning = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static volatile boolean crashGuardInstalled;
    private boolean safeModeActive;
    private String safeModeReason = "";
    private final Runnable markStableBoot = () -> {
        if (!safeModeActive) CrashGuard.markStable(crashStateFile());
    };
    private DisplayManager displayManager;
    private DualScreenPresentation dualScreen;
    private int dualDisplayId = -1;
    private Catalogue.Game dualFocusedGame;
    private boolean dualCurtainActive;
    private int lastBatteryPct = -1;
    private boolean lastCharging;
    private int lastHwHz, lastHwTempTenths, lastHwChargeWatts;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { refreshDualScreen(); }
        @Override public void onDisplayRemoved(int displayId) { refreshDualScreen(); }
        @Override public void onDisplayChanged(int displayId) { syncDualScreen(); }
    };
    private long catalogueStamp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String act = i.getAction();
            if (Intent.ACTION_TIME_TICK.equals(act)) {
                syncEffectiveTheme(true);
                view.invalidate(); // the header clock
            } else if (Intent.ACTION_TIME_CHANGED.equals(act) || Intent.ACTION_TIMEZONE_CHANGED.equals(act)) {
                syncEffectiveTheme(true);
                view.onTimeChanged();
            } else if (Intent.ACTION_POWER_CONNECTED.equals(act)) {
                if (prefs.dockClock && view != null && !view.isCurtainActive()) {
                    view.enterDeskClock();
                }
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(act)) {
                if (prefs.dockClock && view != null && view.isDeskClock()) {
                    view.wake();
                }
            } else {
                battery(i);
            }
        }
    };
    private static final Launcher.Readiness CHECKING = Launcher.checking();
    private Themes.Palette preferredTheme = Themes.OBSIDIAN;
    private long themeOverrideUntil = 0L;
    private boolean lastAutoNightPref = false;
    private final Prefs prefs = new Prefs();
    private Parked parked;
    private Beaten beaten;
    private SessionTags sessionTags;
    private Overrides overrides;
    private String awayEdition;
    private long awaySince;
    private int repeatDx, repeatDy;
    private boolean repeatFromHat;
    private int repeatSteps;
    private final GamepadInput gamepad = new GamepadInput(new GamepadInput.Sink() {
        @Override public void onMove(int dx, int dy) {
            if (view == null) return;
            if (view.clockPress(dy == 0 ? dx : 0, false)) return;
            view.wake();
            view.move(dx, dy);
        }
        @Override public void onStartRepeat(int dx, int dy, long delayMs, boolean fromHat) {
            if (view != null && view.isCurtainActive()) return;
            repeatDx = dx;
            repeatDy = dy;
            repeatFromHat = fromHat;
            repeatSteps = 0;
            ui.removeCallbacks(axisRepeat);
            ui.postDelayed(axisRepeat, delayMs);
        }
        @Override public void onCancelRepeat() {
            ui.removeCallbacks(axisRepeat);
            repeatDx = repeatDy = 0;
            repeatSteps = 0;
        }
        @Override public void onEdgeReset() {
            if (view != null) view.clearEdge();
        }
        @Override public void onFlip() {
            if (view == null) return;
            if (view.clockPress(0, false)) return;
            view.wake();
            view.toggleFlip();
        }
        @Override public void onFlipPeek(float fraction) {
            if (view == null) return;
            if (view.isCurtainActive()) {
                return; // the full pull arrives as onFlip
            }
            if (fraction > 0.02f) view.wake();
            view.setFlipPeek(fraction);
        }
        @Override public void onPalette() {
            if (view == null) return;
            if (view.clockPress(0, false)) return;
            view.wake();
            view.togglePalette();
        }
    });

    // Shoulder chord tracking (L1 + R1 opens the global Command Palette).
    private boolean l1Down, r1Down;
    private long l1At, r1At;

    // Foreground-only motion sensors (specular foil tilt + shake-to-roll in Roulette).
    private SensorManager sensors;
    private Sensor accelSensor;
    private float tiltX, tiltY;
    private long lastShakeAt;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        installCrashGuard();
        CrashGuard.State cg = CrashGuard.load(crashStateFile());
        safeModeActive = cg.safeMode;
        safeModeReason = cg.lastError;
        launcher = new Launcher(this);
        synth = new Synth(this);
        SharedPreferences sp = getPreferences(MODE_PRIVATE);
        preferredTheme = safeModeActive ? Themes.NOIR : Themes.byId(sp.getString("theme", "obsidian"));
        prefs.clock24h = sp.contains("clock_24h")
            ? sp.getBoolean("clock_24h", false)
            : DateFormat.is24HourFormat(this);
        if (sp.contains("audio_mode")) {
            prefs.audioMode = Prefs.clampAudioMode(sp.getInt("audio_mode", Prefs.AUDIO_ALL));
        } else {
            prefs.audioMode = sp.getBoolean("synth", true) ? Prefs.AUDIO_ALL : Prefs.AUDIO_MUTED;
        }
        prefs.autoNightSkin = sp.getBoolean("auto_night_skin", false);
        lastAutoNightPref = prefs.autoNightSkin;
        themeOverrideUntil = sp.getLong("theme_override_until", 0L);
        prefs.gyroEnabled = sp.getBoolean("gyro_enabled", true);
        prefs.ambientGlow = Prefs.clampAmbientGlow(sp.getInt("ambient_glow", Prefs.GLOW_VIVID));
        prefs.curtainSec = Prefs.normalizeCurtainSec(sp.getInt("curtain_sec", 45));
        prefs.curtainFace = Prefs.clampCurtainFace(sp.getInt("curtain_face", Prefs.FACE_FRAME));
        prefs.dockClock = sp.getBoolean("dock_clock", false);
        prefs.showBatteryPct = sp.getBoolean("show_battery_pct", true);
        prefs.brightnessPct = Prefs.clampBrightnessPct(sp.getInt("brightness_pct", 0));
        prefs.swapAB = sp.getBoolean("swap_ab", false);
        synth.setMode(prefs.audioMode);
        refreshDefaultHome();
        view = new NovaView(this, this);
        syncEffectiveTheme(false);
        applyWindowBrightness();
        setContentView(view);
        view.requestFocus();
        sensors = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensors != null) accelSensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (safeModeActive) {
            view.openSafeMode();
        } else {
            ui.postDelayed(markStableBoot, CrashGuard.ROLLING_WINDOW_MS);
        }
    }

    private File crashStateFile() {
        return new File(getFilesDir(), "crash-guard.tsv");
    }

    private File crashLogFile() {
        File ext = getExternalFilesDir(null);
        return new File(ext != null ? ext : getFilesDir(), "crash-latest.txt");
    }

    private String currentAppVersion() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            return pi != null && pi.versionName != null ? pi.versionName : "0.1.0";
        } catch (Exception e) {
            return "0.1.0";
        }
    }

    private void installCrashGuard() {
        if (crashGuardInstalled) return;
        crashGuardInstalled = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        final File stFile = crashStateFile();
        final File lgFile = crashLogFile();
        final String ver = currentAppVersion();
        final int sdk = android.os.Build.VERSION.SDK_INT;
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            CrashGuard.recordCrash(stFile, lgFile, System.currentTimeMillis(), ver, sdk, error);
            if (prev != null) prev.uncaughtException(thread, error);
        });
    }

    private void refreshDualScreen() {
        if (safeModeActive) {
            dismissDualScreen();
            return;
        }
        if (displayManager == null) return;
        Display[] pres = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        Display target = null;
        Display primary = getDisplay();
        int primaryId = primary != null ? primary.getDisplayId() : Display.DEFAULT_DISPLAY;
        for (Display d : pres) {
            if (d != null && d.getDisplayId() != primaryId) {
                target = d;
                break;
            }
        }
        if (target == null) {
            dismissDualScreen();
            return;
        }
        if (dualScreen != null && dualDisplayId == target.getDisplayId() && dualScreen.isShowing()) {
            syncDualScreen();
            return;
        }
        dismissDualScreen();
        try {
            dualScreen = new DualScreenPresentation(this, target, this);
            dualDisplayId = target.getDisplayId();
            dualScreen.show();
            syncDualScreen();
        } catch (RuntimeException ignored) {
            dismissDualScreen();
        }
    }

    private void dismissDualScreen() {
        if (dualScreen != null) {
            try {
                dualScreen.release();
                dualScreen.dismiss();
            } catch (RuntimeException ignored) {}
            dualScreen = null;
        }
        dualDisplayId = -1;
    }

    private void syncDualScreen() {
        if (dualScreen == null || !dualScreen.isShowing()) return;
        Themes.Palette activeTheme = view != null ? view.currentTheme() : preferredTheme;
        dualScreen.sync(activeTheme, library, dualFocusedGame, dualCurtainActive,
            lastBatteryPct, lastCharging, lastHwHz, lastHwTempTenths, lastHwChargeWatts);
    }

    private void syncEffectiveTheme(boolean animate) {
        if (view == null) return;
        long now = System.currentTimeMillis();
        int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        boolean overrideActive = themeOverrideUntil > now;
        if (!overrideActive && themeOverrideUntil != 0L) {
            themeOverrideUntil = 0L;
            getPreferences(MODE_PRIVATE).edit().remove("theme_override_until").apply();
        }
        Themes.Palette target = Themes.effective(preferredTheme, prefs.autoNightSkin, hour, overrideActive);
        view.setTheme(target, animate);
        syncDualScreen();
    }

    private float clockNight;

    @Override public void onClock(boolean showing, boolean keepOn, float night) {
        if (keepOn) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        clockNight = showing ? night : 0f;
        applyWindowBrightness();
    }

    private void applyWindowBrightness() {
        float usual = prefs.brightnessFloat();
        if (clockNight > 0f && usual < 0f)
            usual = android.provider.Settings.System.getInt(getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f;
        float target = Prefs.clockBrightness(usual, clockNight);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if (lp.screenBrightness != target) {
            lp.screenBrightness = target;
            getWindow().setAttributes(lp);
        }
        if (dualScreen != null && dualScreen.getWindow() != null) {
            WindowManager.LayoutParams dlp = dualScreen.getWindow().getAttributes();
            if (dlp.screenBrightness != target) {
                dlp.screenBrightness = target;
                dualScreen.getWindow().setAttributes(dlp);
            }
        }
    }

    private void syncSensorRegistration() {
        if (sensors == null || accelSensor == null) return;
        sensors.unregisterListener(this);
        if (prefs.gyroEnabled) {
            sensors.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_UI);
        } else {
            tiltX = tiltY = 0f;
            if (view != null) view.setTilt(0f, 0f);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasCategory(Intent.CATEGORY_HOME) && view != null) {
            view.onHomeIntent();
        }
    }

    @Override @SuppressWarnings("deprecation") protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ROLE_HOME) {
            refreshDefaultHome();
            if (view != null) {
                if (cachedDefaultHome) view.say("Koma set as Default Home");
                view.invalidate();
            }
        }
    }

    @Override protected void onResume() {
        super.onResume();
        refreshDefaultHome();
        immersive();
        if (view != null) {
            view.wake();
            view.requestFocus();
        }
        if (parked != null) parked.reload();
        if (beaten != null) beaten.reload();
        if (sessionTags != null) sessionTags.reload();
        syncEffectiveTheme(true);
        applyWindowBrightness();
        IntentFilter f = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        battery(registerReceiver(power, f));
        syncSensorRegistration();
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, ui);
            refreshDualScreen();
        }
        load();
        if (library != null && history != null) {
            if (awayEdition == null) {
                SharedPreferences sp = getPreferences(MODE_PRIVATE);
                awayEdition = sp.getString("awayEdition", null);
                awaySince = sp.getLong("awaySince", 0);
            }
            if (awayEdition != null) {
                getPreferences(MODE_PRIVATE).edit().remove("awayEdition").remove("awaySince").apply();
                long awayMs = Math.max(0L, System.currentTimeMillis() - awaySince);
                try {
                    history.append(System.currentTimeMillis(), awayEdition, "nova-away", awayMs);
                } catch (IOException ignored) {
                    // A lost away-time row loses nothing else; the launch row was already written.
                }
                view.returned(awayEdition, awayMs);
                awayEdition = null;
            }
        }
    }

    @Override protected void onPause() {
        super.onPause();
        unregisterReceiver(power);
        if (sensors != null) sensors.unregisterListener(this);
        if (displayManager != null) displayManager.unregisterDisplayListener(displayListener);
        dismissDualScreen();
        l1Down = r1Down = false;
        stopStick();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        ui.removeCallbacks(markStableBoot);
        artFetchCancel.set(true);
        if (launcher != null) launcher.cancel();
        if (synth != null) synth.release();
        worker.shutdownNow();
        controlWorker.shutdownNow();
        if (view != null) view.shutdown();
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER || view == null) return;
        // Landscape handheld: ax = pitch (forward/back), ay = roll (left/right).
        float ax = event.values[0], ay = event.values[1], az = event.values[2];
        float nx = Math.max(-1f, Math.min(1f, ay / 6.5f));
        float ny = Math.max(-1f, Math.min(1f, (ax - 3.5f) / 6.5f));
        tiltX += (nx - tiltX) * 0.14f;
        tiltY += (ny - tiltY) * 0.14f;
        view.setTilt(tiltX, tiltY);

        float mag = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        long now = SystemClock.uptimeMillis();
        if (mag > 18.0f && now - lastShakeAt > 900) {
            lastShakeAt = now;
            view.onShake();
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void battery(Intent i) {
        if (i == null || view == null) return;
        int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), max = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        if (level >= 0 && max > 0) {
            lastBatteryPct = Math.round(level * 100f / max);
            lastCharging = charging;
            view.setBattery(lastBatteryPct, charging);
        }
        int tempTenths = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        int voltMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        int watts = 0;
        try {
            BatteryManager bm = (BatteryManager) getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                int ua = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                watts = Prefs.computeChargeWatts(ua, voltMv);
            }
        } catch (RuntimeException ignored) {}
        int hz = 0;
        try {
            if (getDisplay() != null) hz = Math.round(getDisplay().getRefreshRate());
        } catch (RuntimeException ignored) {}
        lastHwHz = hz;
        lastHwTempTenths = tempTenths;
        lastHwChargeWatts = watts;
        view.setHardwareTelemetry(hz, tempTenths, watts);
        syncDualScreen();
    }

    private void immersive() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) {
            c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private void load() {
        if (safeModeActive) {
            if (view != null) view.openSafeMode();
            return;
        }
        saveCopies = null;
        if (!Environment.isExternalStorageManager()) {
            view.notice("Welcome to Koma",
                "Grant All Files Access once so Koma can auto-scan 25 console folders across internal storage and microSD, "
                    + "import existing box art, and verify installed emulators before Play.");
            return;
        }
        File catFile = activeCatalogue();
        if (!catFile.isFile()) {
            loadAutoOrShowcase();
            return;
        }
        long stamp = catFile.lastModified() ^ (catFile.length() << 20) ^ romFoldersStamp();
        if (library != null && stamp == catalogueStamp) {
            if (view.isNotice()) view.home();
            refreshReadiness(library.catalogue());
            return;
        }
        try {
            Catalogue cat = Catalogue.merge(Catalogue.read(catFile), scanDeviceRoms());
            File own = getExternalFilesDir(null);
            History newHistory = new History(new File(own, "history.tsv"));
            Shelves newShelves = new Shelves(new File(own, "shelves.tsv"));
            final Catalogue seedFrom = cat;
            try {
                newShelves.seedPins(readLines(new File(own, "pins.txt")), id -> {
                    for (Catalogue.Game g : seedFrom.games) if (g.editionId().equals(id)) return g.displayTitle();
                    return id;
                });
            } catch (IOException pinErr) {
                view.say("Couldn't import pins: " + pinErr.getMessage());
            }
            Library newLibrary = new Library(cat, newHistory, newShelves, catFile.getParentFile(), launcher.installed("com.droiddeck.launcher"));
            history = newHistory;
            shelves = newShelves;
            library = newLibrary;
            catalogueStamp = stamp;
            importPegasus(own, cat);
            readiness = new HashMap<>();
            readinessKnown = false;
            view.setLibrary(library);
            refreshReadiness(cat);
            if (libraryShown && !view.isNotice()) return;
            libraryShown = true;
            view.home();
        } catch (IOException e) {
            view.notice("The library couldn't be read", e.getMessage() + "\nNothing was changed.");
        }
    }

    private boolean libraryShown;

    private List<File> discoverRomRoots() {
        File ext = Environment.getExternalStorageDirectory();
        List<File> volumes = AutoScan.discoverStorageRoots(ext, new File("/storage"));
        List<File> romRoots = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (File vol : volumes) {
            for (String name : new String[] {"ROMs", "Roms", "Games"}) {
                File dir = new File(vol, name);
                if (!dir.isDirectory()) continue;
                String key;
                try { key = dir.getCanonicalPath().toLowerCase(java.util.Locale.ROOT); }
                catch (IOException e) { key = dir.getAbsolutePath().toLowerCase(java.util.Locale.ROOT); }
                if (seen.add(key)) romRoots.add(dir);
            }
        }
        return romRoots;
    }

    private long romFoldersStamp() {
        long h = 0x517cc1b727220a95L;
        for (File root : discoverRomRoots()) {
            h = h * 31L + root.lastModified();
            File[] kids = root.listFiles();
            if (kids == null) continue;
            for (File sub : kids) {
                if (sub.isDirectory()) h = h * 31L + sub.getName().hashCode() + sub.lastModified();
            }
        }
        return h;
    }

    private Catalogue scanDeviceRoms() {
        File ext = Environment.getExternalStorageDirectory();
        List<File> volumes = AutoScan.discoverStorageRoots(ext, new File("/storage"));
        List<File> romRoots = discoverRomRoots();
        List<File> mediaRoots = new ArrayList<>();
        java.util.Set<String> seenMedia = new java.util.HashSet<>();
        for (File candidate : new File[] {new File(ext, "Nova/boxart")}) {
            if (candidate.isDirectory()) {
                String k = candidate.getAbsolutePath().toLowerCase(java.util.Locale.ROOT);
                if (seenMedia.add(k)) mediaRoots.add(candidate);
            }
        }
        for (File vol : volumes) {
            for (String rel : new String[] {"Nova/boxart", "ES-DE/downloaded_media", "RetroArch/thumbnails", "ROMs", "Roms"}) {
                File dir = new File(vol, rel);
                if (!dir.isDirectory()) continue;
                String key;
                try { key = dir.getCanonicalPath().toLowerCase(java.util.Locale.ROOT); }
                catch (IOException e) { key = dir.getAbsolutePath().toLowerCase(java.util.Locale.ROOT); }
                if (seenMedia.add(key)) mediaRoots.add(dir);
            }
        }
        return AutoScan.scan(romRoots, mediaRoots, pkg -> launcher.installed(pkg));
    }

    /** Zero-config fallback when no Pegasus metadata.txt exists: auto-scans /sdcard/ROMs or opens Showcase Mode. */
    private void loadAutoOrShowcase() {
        long stamp = romFoldersStamp() | 1L;
        if (library != null && catalogueStamp == -stamp) {
            if (view.isNotice()) view.home();
            refreshReadiness(library.catalogue());
            return;
        }
        File ext = Environment.getExternalStorageDirectory();
        Catalogue cat = scanDeviceRoms();
        boolean isShowcase = cat.games.isEmpty();
        if (isShowcase) cat = AutoScan.showcase();
        File own = getExternalFilesDir(null);
        history = new History(new File(own, "history.tsv"));
        shelves = new Shelves(new File(own, "shelves.tsv"));
        library = new Library(cat, history, shelves, ext, launcher.installed("com.droiddeck.launcher"));
        catalogueStamp = -stamp;
        readiness = new HashMap<>();
        readinessKnown = false;
        view.setLibrary(library);
        refreshReadiness(cat);
        if (isShowcase) view.say("Showcase Mode · add ROMs to /sdcard/ROMs");
        if (libraryShown && !view.isNotice()) return;
        libraryShown = true;
        view.home();
    }

    private void importPegasus(File own, Catalogue cat) {
        File in = new File(own, "import/pegasus-plays.tsv");
        if (!in.isFile()) return;
        List<String[]> plays = new ArrayList<>();
        for (String line : readLines(in)) {
            String[] p = line.split("\t");
            if (p.length == 3) plays.add(p);
        }
        try {
            int[] r = history.importPegasus(plays, cat);
            File done = new File(own, "import/pegasus-plays.imported.tsv");
            if (in.renameTo(done)) view.say("Imported " + r[0] + " Pegasus plays" + (r[1] > 0 ? " (" + r[1] + " unmatched)" : ""));
        } catch (IOException | NumberFormatException e) {
            view.say("Pegasus history import failed: " + e.getMessage());
        }
    }

    private static List<String> readLines(File f) {
        List<String> out = new ArrayList<>();
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) if (!line.trim().isEmpty()) out.add(line.trim());
        } catch (IOException ignored) {
            // Missing pins or import files mean "none".
        }
        return out;
    }

    private void refreshReadiness(final Catalogue cat) {
        final Overrides ov = overrides();
        worker.execute(() -> {
            final Map<String, Launcher.Readiness> fresh = new HashMap<>();
            for (Catalogue.Game g : cat.games) fresh.put(key(g), launcher.check(g, ov.get(g.editionId())));
            ui.post(() -> {
                if (isDestroyed() || isFinishing() || library == null || library.catalogue() != cat) return;
                readiness = fresh;
                readinessKnown = true;
                view.invalidate();
            });
        });
    }

    // ------------------------------------------------------------------ Host

    @Override public boolean readinessKnown() { return readinessKnown; }

    @Override public Launcher.Readiness readiness(Catalogue.Game g) {
        Launcher.Readiness r = readiness.get(key(g));
        return r != null ? r : CHECKING;
    }

    @Override public void recheckReadiness(final Catalogue.Game g) {
        if (g == null) return;
        Launcher.Readiness r = launcher.check(g, overrides().get(g.editionId()));
        readiness.put(key(g), r);
        if (view != null) view.invalidate();
    }

    private static String key(Catalogue.Game g) {
        return g.editionId().isEmpty() ? "untagged\t" + g.file() + "\t" + g.title : g.editionId();
    }

    @Override public void play(final Catalogue.Game g) {
        launchReadiness(g, launcher.check(g, overrides().get(g.editionId())));
    }

    @Override public void playWithState(final Catalogue.Game g, int stateSlot, boolean autoState) {
        launchReadiness(g, launcher.checkWithState(g, overrides().get(g.editionId()), stateSlot, autoState));
    }

    private void launchReadiness(final Catalogue.Game g, Launcher.Readiness r) {
        readiness.put(key(g), r);
        launcher.start(r, this, err -> {
            if (err != null) {
                view.say(err);
                return;
            }
            if (synth != null) synth.launch();
            try {
                if (history != null) history.append(System.currentTimeMillis(), g.editionId(), "nova-launch", -1);
            } catch (IOException ignored) {
                // The game still starts; only its history row is lost.
            }
            if (!g.isApp()) {
                awayEdition = g.editionId();
                awaySince = System.currentTimeMillis();
                getPreferences(MODE_PRIVATE).edit().putString("awayEdition", awayEdition).putLong("awaySince", awaySince).apply();
            }
        });
    }

    private final Map<String, Notebook> notebooks = new HashMap<>();
    private SaveCopies saveCopies;
    private final java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.ExecutorService controlWorker = java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public Notebook notebook(String edition) {
        Notebook nb = notebooks.get(edition);
        if (nb == null) {
            nb = new Notebook(new File(getExternalFilesDir(null), "notes"), edition);
            notebooks.put(edition, nb);
        }
        return nb;
    }

    @Override public SaveCopies saveCopies() {
        if (saveCopies == null) saveCopies = SaveCopies.open(new File(getExternalFilesDir(null), "save-copies-v1"));
        return saveCopies;
    }

    @Override public void background(Runnable work) { worker.execute(work); }

    @Override public Shelves shelves() {
        if (shelves == null) shelves = new Shelves(new File(getExternalFilesDir(null), "shelves.tsv"));
        return shelves;
    }

    @Override public void openPackage(String pkg) {
        String err = launcher.openPackage(pkg, this);
        if (err != null) view.say(err);
    }

    @Override public Synth synth() { return synth; }

    @Override public void saveThemeId(String id) {
        preferredTheme = Themes.byId(id);
        long now = System.currentTimeMillis();
        // An explicit late-night pick holds until the next 06:00 boundary instead of snapping back on the next minute tick.
        themeOverrideUntil = (prefs.autoNightSkin && preferredTheme != Themes.NOIR)
            ? Themes.nightOverrideUntil(now) : 0L;
        getPreferences(MODE_PRIVATE).edit()
            .putString("theme", preferredTheme.id)
            .putLong("theme_override_until", themeOverrideUntil)
            .apply();
        syncEffectiveTheme(true);
    }

    @Override public Themes.Palette preferredTheme() { return preferredTheme; }

    @Override public Prefs prefs() { return prefs; }

    @Override public void savePrefs() {
        if (prefs.autoNightSkin != lastAutoNightPref) {
            lastAutoNightPref = prefs.autoNightSkin;
            themeOverrideUntil = 0L;
        }
        getPreferences(MODE_PRIVATE).edit()
            .putBoolean("clock_24h", prefs.clock24h)
            .putInt("audio_mode", prefs.audioMode)
            .putBoolean("synth", prefs.soundEnabled())
            .putBoolean("auto_night_skin", prefs.autoNightSkin)
            .putLong("theme_override_until", themeOverrideUntil)
            .putBoolean("gyro_enabled", prefs.gyroEnabled)
            .putInt("ambient_glow", prefs.ambientGlow)
            .putInt("curtain_sec", prefs.curtainSec)
            .putInt("curtain_face", prefs.curtainFace)
            .putBoolean("dock_clock", prefs.dockClock)
            .putBoolean("show_battery_pct", prefs.showBatteryPct)
            .putInt("brightness_pct", prefs.brightnessPct)
            .putBoolean("swap_ab", prefs.swapAB)
            .apply();
        if (synth != null) synth.setMode(prefs.audioMode);
        syncSensorRegistration();
        syncEffectiveTheme(true);
        applyWindowBrightness();
    }

    private void refreshDefaultHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager().resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (ri == null || ri.activityInfo == null) {
                cachedDefaultHome = false;
                cachedDefaultHomeLabel = "Not set";
                return;
            }
            if (getPackageName().equals(ri.activityInfo.packageName)) {
                cachedDefaultHome = true;
                cachedDefaultHomeLabel = "Koma (active)";
                return;
            }
            cachedDefaultHome = false;
            CharSequence lbl = ri.loadLabel(getPackageManager());
            String s = lbl != null ? lbl.toString().trim() : ri.activityInfo.packageName;
            cachedDefaultHomeLabel = s.isEmpty() ? ri.activityInfo.packageName : s;
        } catch (RuntimeException ignored) {
            cachedDefaultHome = false;
            cachedDefaultHomeLabel = "Other";
        }
    }

    @Override public boolean isDefaultHome() { return cachedDefaultHome; }

    @Override public String defaultHomeLabel() { return cachedDefaultHomeLabel; }

    @Override public void openFileAccessSettings() {
        askForFiles();
    }

    @Override @SuppressWarnings("deprecation") public void openHomeSettings() {
        try {
            android.app.role.RoleManager rm = (android.app.role.RoleManager) getSystemService(Context.ROLE_SERVICE);
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)
                    && !rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), REQ_ROLE_HOME);
                return;
            }
        } catch (RuntimeException ignored) {
            // Fall through to Android Home settings picker.
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (RuntimeException ignored) {
                view.say("Couldn't open Android Home settings");
            }
        }
    }

    @Override public Parked parked() {
        if (parked == null) parked = new Parked(new File(getExternalFilesDir(null), "parked.tsv"));
        return parked;
    }

    @Override public Beaten beaten() {
        if (beaten == null) beaten = new Beaten(new File(getExternalFilesDir(null), "beaten.tsv"));
        return beaten;
    }

    @Override public SessionTags sessionTags() {
        if (sessionTags == null) sessionTags = new SessionTags(new File(getExternalFilesDir(null), "session-tags.tsv"));
        return sessionTags;
    }

    @Override public Overrides overrides() {
        if (overrides == null) overrides = new Overrides(new File(getExternalFilesDir(null), "overrides.tsv"));
        return overrides;
    }

    @Override public List<AutoScan.RouteOption> routesForSystem(String sysId) {
        return AutoScan.routesForSystem(sysId, pkg -> launcher != null && launcher.installed(pkg));
    }

    @Override public File posterDir() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Nova");
    }

    @Override public File boxartDir() {
        return new File(Environment.getExternalStorageDirectory(), "Nova/boxart");
    }

    @Override public List<DroidDeck.Volume> volumes() {
        List<DroidDeck.Volume> out = new ArrayList<>();
        File ext = Environment.getExternalStorageDirectory();
        for (File root : AutoScan.discoverStorageRoots(ext, new File("/storage")))
            out.add(new DroidDeck.Volume(root.equals(ext) ? "Internal" : "microSD", root.getUsableSpace(), root.getTotalSpace()));
        return out;
    }

    @Override public boolean isFetchingArt() {
        return artFetchRunning.get();
    }

    @Override public void stopFetchingArt() {
        artFetchCancel.set(true);
        if (view != null) view.say("Stopping box art fetch…");
    }

    @Override public void fetchMissingArt(List<Catalogue.Game> games) {
        if (games == null || games.isEmpty()) {
            if (view != null) view.say("No games to fetch box art for");
            return;
        }
        if (!artFetchRunning.compareAndSet(false, true)) {
            if (view != null) view.say("Box art fetch already running");
            return;
        }
        artFetchCancel.set(false);
        final List<Catalogue.Game> snapshot = new ArrayList<>(games);
        final File dstRoot = boxartDir();
        final File artRoot = library != null ? library.artDir() : Environment.getExternalStorageDirectory();
        if (view != null) view.say("Fetching missing box art…");
        worker.execute(() -> {
            final int[] lastReported = {-1};
            try {
                ArtFetcher.Result res = ArtFetcher.fetchMissing(dstRoot, artRoot, snapshot, (done, total, fetched, title) -> {
                    if (total > 0 && (done == 0 || done == total || done - lastReported[0] >= 3)) {
                        lastReported[0] = done;
                        ui.post(() -> {
                            if (view != null) {
                                view.say("Box art " + done + "/" + total + " · " + fetched + " fetched");
                                if (fetched > 0) view.clearArtCache();
                            }
                        });
                    }
                }, artFetchCancel);
                // The sleep clock shows the last game played, so played games also get a scene.
                for (Catalogue.Game g : snapshot) {
                    if (artFetchCancel.get()) break;
                    if (library != null && library.history().starts(g.editionId()) > 0) ArtFetcher.fetchScene(dstRoot, g);
                }
                ui.post(() -> {
                    if (view != null) {
                        view.refreshClockPicture();
                        if (res.fetched > 0) view.clearArtCache();
                        if (res.total == 0) view.say("All covers already present (" + res.skipped + ")");
                        else if (res.cancelled) view.say("Stopped · " + res.fetched + " fetched");
                        else view.say("Box art done · " + res.fetched + " fetched, " + res.missed + " not found");
                    }
                });
            } finally {
                artFetchRunning.set(false);
                artFetchCancel.set(false);
            }
        });
    }

    @Override public boolean isAppInstalled(String pkg) {
        return pkg == null || pkg.isEmpty() || (launcher != null && launcher.installed(pkg));
    }

    @Override public File manualsDir() {
        return new File(getExternalFilesDir(null), "manuals");
    }

    @Override public List<File> stateDirs() {
        File ext = Environment.getExternalStorageDirectory();
        List<File> out = new ArrayList<>();
        out.add(new File(ext, "RetroArch/states"));
        out.add(new File(ext, "Android/data/com.retroarch.aarch64/files/states"));
        out.add(new File(ext, "Android/data/xyz.aethersx2.android/files/sstates"));
        out.add(new File(ext, "Android/data/com.github.stenzek.duckstation/files/savestates"));
        return out;
    }

    @Override public List<File> screenshotDirs() {
        File ext = Environment.getExternalStorageDirectory();
        List<File> out = new ArrayList<>();
        out.add(new File(ext, "RetroArch/screenshots"));
        out.add(new File(ext, "Android/data/com.github.stenzek.duckstation/files/screenshots"));
        out.add(new File(ext, "Android/data/xyz.aethersx2.android/files/snaps"));
        out.add(new File(ext, "Android/data/org.dolphinemu.dolphinemu/files/ScreenShots"));
        out.add(new File(ext, "PSP/SCREENSHOT"));
        out.add(new File(ext, "Pictures/Screenshots"));
        out.add(new File(ext, "ES-DE/downloaded_media"));
        return out;
    }

    @Override public void onFocusChanged(Catalogue.Game focused, boolean curtainActive) {
        dualFocusedGame = focused;
        dualCurtainActive = curtainActive;
        syncDualScreen();
    }

    @Override public void onDualPlay(Catalogue.Game game) { play(game); }
    @Override public void onDualPlayState(Catalogue.Game game, int slot, boolean autoState) { playWithState(game, slot, autoState); }
    @Override public void onDualSelectGame(Catalogue.Game game, boolean allowFlip) {
        if (view != null && game != null) view.selectGameFromCompanion(game, allowFlip);
    }
    @Override public void onDualToggleFavourite(Catalogue.Game game) { if (view != null) view.toggleFavouriteGame(game); }
    @Override public void onDualFlipCase() { if (view != null) view.flipFromCompanion(); }
    @Override public void onDualFlipPeek(float fraction) { if (view != null) view.flipPeekFromCompanion(fraction); }
    @Override public void onDualOpenSystem(String systemId) { if (view != null) view.openSystemFromCompanion(systemId); }
    @Override public void onDualJumpLetter(char letter) { if (view != null) view.jumpLetterFromCompanion(letter); }
    @Override public void onDualOpenRoulette() { if (view != null) view.openRouletteFromCompanion(); }
    @Override public void onDualAppendNote(Catalogue.Game game, String tag) {
        if (game == null || tag == null || tag.trim().isEmpty()) return;
        Notebook nb = notebook(game.noteKey());
        Notebook.Note cur = nb.stopping();
        String existing = cur != null ? cur.text.trim() : "";
        String nextText = existing.isEmpty() ? tag.trim() : (existing + " · " + tag.trim());
        try {
            String err = nb.add(nextText, System.currentTimeMillis());
            if (view != null) {
                view.say(err != null ? err : ("Saved note: " + tag.trim()));
                view.invalidate();
            }
        } catch (IOException e) {
            if (view != null) view.say("Could not save note: " + e.getMessage());
        }
        syncDualScreen();
    }
    @Override public void onDualOpenCompanionUrl(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (dualDisplayId >= 0) {
                android.app.ActivityOptions opts = android.app.ActivityOptions.makeBasic();
                opts.setLaunchDisplayId(dualDisplayId);
                startActivity(i, opts.toBundle());
            } else {
                startActivity(i);
            }
        } catch (RuntimeException e) {
            openExternalUrl(url);
        }
    }
    @Override public void onDualOpenDroidDeck() {
        String[] pkgs = new String[] {"com.droiddeck.launcher", "com.droiddeck.app", "dev.droiddeck.app"};
        for (String pkg : pkgs) {
            if (launcher != null && launcher.installed(pkg)) {
                openPackage(pkg);
                return;
            }
        }
        if (view != null) {
            view.openSetupHub();
            view.say("DroidDeck not installed yet · open in Setup Hub");
        }
    }
    @Override public void onDualSetBrightness(int pct, boolean persist) {
        int clamped = Prefs.clampBrightnessPct(pct);
        if (prefs.brightnessPct != clamped) {
            prefs.brightnessPct = clamped;
            applyWindowBrightness();
        }
        if (persist) {
            getPreferences(MODE_PRIVATE).edit().putInt("brightness_pct", prefs.brightnessPct).apply();
        }
    }
    @Override public void onDualSetVolume(int pct) {
        int clamped = Math.max(0, Math.min(100, pct));
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                int target = Math.round(max * (clamped / 100f));
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0);
            }
        } catch (RuntimeException ignored) {}
        syncDualScreen();
    }
    @Override public int dualVolumePct() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am != null) {
                int max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);
                if (max > 0) return Math.round(100f * am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) / max);
            }
        } catch (RuntimeException ignored) {}
        return 60;
    }
    @Override public void onDualCycleSkin() {
        Themes.Palette next = Themes.step(preferredTheme, 1);
        saveThemeId(next.id);
        if (view != null) view.say("Skin: " + next.name);
    }
    @Override public void onDualSelectSkin(int index) {
        if (index < 0 || index >= Themes.ALL.length) return;
        Themes.Palette picked = Themes.ALL[index];
        saveThemeId(picked.id);
        if (view != null) view.say("Skin: " + picked.name);
    }
    @Override public void onDualToggleSwapAB() {
        prefs.swapAB = !prefs.swapAB;
        savePrefs();
        if (view != null) view.say("Buttons: " + prefs.buttonLayoutLabel());
        syncDualScreen();
    }
    @Override public void onDualToggleDeskClock() { if (view != null) view.toggleDeskClockFromCompanion(); }
    @Override public void onDualCheckUpdates() { checkForUpdates(); }
    @Override public void onDualOpenSetupHub() { if (view != null) view.openSetupHub(); }

    @Override public void checkForUpdates() {
        if (!updateRunning.compareAndSet(false, true)) {
            if (view != null) view.say("Update check already running...");
            return;
        }
        final String curVer = currentAppVersion();
        if (view != null) view.say("Checking GitHub Releases (v" + curVer + ")...");
        controlWorker.execute(() -> {
            try {
                SelfUpdate.Release rel = SelfUpdate.fetchLatest(curVer);
                if (rel == null) {
                    ui.post(() -> { if (view != null) view.say("No Koma APK asset found on latest release"); });
                    return;
                }
                if (!rel.isNewer) {
                    ui.post(() -> { if (view != null) view.say("Koma v" + curVer + " is up to date"); });
                    return;
                }
                ui.post(() -> { if (view != null) view.say("Downloading Koma " + rel.tag + "..."); });
                File dest = new File(new File(getCacheDir(), "update"), rel.apkName);
                SelfUpdate.downloadApk(rel, dest);
                String archiveErr = verifyUpdateArchive(dest);
                if (archiveErr != null) {
                    dest.delete();
                    final String errMsg = archiveErr;
                    ui.post(() -> { if (view != null) view.say("Update rejected: " + errMsg); });
                    return;
                }
                ui.post(() -> launchApkInstaller(dest, rel.tag));
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                ui.post(() -> {
                    if (view != null) {
                        if (msg.contains("403")) {
                            view.say("GitHub API rate-limited · opening releases page");
                            openExternalUrl(SelfUpdate.RELEASES_PAGE);
                        } else {
                            view.say("Update check failed: " + msg);
                        }
                    }
                });
            } finally {
                updateRunning.set(false);
            }
        });
    }

    /** Fail-closed verification of downloaded APK package ID, version upgrade, and signing lineage. */
    private String verifyUpdateArchive(File apkFile) {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            int flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES;
            android.content.pm.PackageInfo arch = pm.getPackageArchiveInfo(apkFile.getPath(), flags);
            if (arch == null) return "unreadable APK archive";
            if (!getPackageName().equals(arch.packageName)) {
                return "package mismatch (" + arch.packageName + ")";
            }
            android.content.pm.PackageInfo installed = pm.getPackageInfo(getPackageName(), flags);
            if (installed == null || installed.signingInfo == null || arch.signingInfo == null) {
                return "missing APK signing certificate metadata";
            }
            if (arch.getLongVersionCode() <= installed.getLongVersionCode()) {
                return "archive version is not newer";
            }
            if (arch.signingInfo.hasMultipleSigners() || installed.signingInfo.hasMultipleSigners()) {
                return "multi-signer APK rejected";
            }
            android.content.pm.Signature[] curSigs = installed.signingInfo.getApkContentsSigners();
            android.content.pm.Signature[] newCur = arch.signingInfo.getApkContentsSigners();
            android.content.pm.Signature[] newHist = arch.signingInfo.getSigningCertificateHistory();
            if (curSigs == null || curSigs.length != 1 || newCur == null || newCur.length != 1) {
                return "unexpected APK signing certificate set";
            }
            byte[] curBytes = curSigs[0].toByteArray();
            boolean exactMatch = java.util.Arrays.equals(curBytes, newCur[0].toByteArray());
            boolean lineageMatch = false;
            if (!exactMatch && newHist != null) {
                for (android.content.pm.Signature cand : newHist) {
                    if (java.util.Arrays.equals(curBytes, cand.toByteArray())) { lineageMatch = true; break; }
                }
            }
            if (!exactMatch && !lineageMatch) return "signing certificate mismatch";
            return null;
        } catch (RuntimeException | android.content.pm.PackageManager.NameNotFoundException e) {
            return "archive verification failed";
        }
    }

    private void launchApkInstaller(File apkFile, String tag) {
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
                perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(perm);
                if (view != null) view.say("Allow Koma to install updates, then run Check for updates again");
                return;
            }
            Uri uri = FilesProvider.uriFor(apkFile);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            if (view != null) view.say("Verified Koma " + tag + " · opening installer");
        } catch (RuntimeException e) {
            if (view != null) view.say("Could not open Android installer: " + e.getMessage());
        }
    }

    @Override public void openExternalUrl(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (RuntimeException e) {
            if (view != null) view.say("No browser available to open " + url);
        }
    }

    @Override public void exportObtainiumPack() {
        controlWorker.execute(() -> {
            try {
                File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                boolean usedDownloads = dlDir != null && (dlDir.isDirectory() || dlDir.mkdirs());
                File out = new File(usedDownloads ? dlDir : getFilesDir(), "koma-obtainium-pack.json");
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                    fos.write(SetupHub.buildObtainiumPackJson().getBytes(StandardCharsets.UTF_8));
                }
                final String label = usedDownloads ? "Download/koma-obtainium-pack.json" : out.getPath();
                ui.post(() -> {
                    if (view != null) view.say("Saved Obtainium pack to " + label);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    if (view != null) view.say("Could not export Obtainium pack: " + e.getMessage());
                });
            }
        });
    }

    @Override public void clearArtCache() {
        controlWorker.execute(() -> {
            // Only clear app-owned temp/cache storage; NEVER touch user-managed /sdcard/Nova/boxart
            File cache = getCacheDir();
            int deleted = (cache != null && cache.isDirectory()) ? deleteChildren(cache) : 0;
            final int count = deleted;
            ui.post(() -> {
                if (view != null) view.say("Cleared " + count + " app cache files (user box art untouched)");
            });
        });
    }

    private static int deleteChildren(File dir) {
        int n = 0;
        File[] kids = dir.listFiles();
        if (kids == null) return 0;
        for (File k : kids) {
            if (k.isDirectory()) n += deleteChildren(k);
            if (k.delete()) n++;
        }
        return n;
    }

    @Override public void relaunchNormalFromSafeMode() {
        CrashGuard.exitSafeMode(crashStateFile());
        safeModeActive = false;
        safeModeReason = "";
        if (view != null) {
            view.home();
            view.say("Safe Mode cleared; reloading library");
        }
        load();
        refreshDualScreen();
        ui.postDelayed(markStableBoot, CrashGuard.ROLLING_WINDOW_MS);
    }

    @Override public boolean isSafeMode() { return safeModeActive; }
    @Override public String safeModeSummary() { return safeModeReason; }
    @Override public Launcher.Readiness dualReadiness(Catalogue.Game game) { return readiness(game); }
    @Override public boolean dualIsFavourite(Catalogue.Game game) {
        return library != null && shelves != null && game != null && library.isFavourite(game, shelves);
    }
    @Override public String dualStoppingNote(Catalogue.Game game) {
        if (game == null) return "";
        Notebook.Note n = notebook(game.noteKey()).stopping();
        return n != null ? n.text : "";
    }
    @Override public List<File> dualStateDirs() { return stateDirs(); }
    @Override public List<File> dualScreenshotDirs() { return screenshotDirs(); }
    @Override public File dualBoxartDir() { return boxartDir(); }
    @Override public Prefs dualPrefs() { return prefs; }

    @Override public StorageAudit.Report scanStorage() {
        File ext = Environment.getExternalStorageDirectory();
        long total = 0L, free = 0L;
        try {
            StatFs sf = new StatFs(ext.getPath());
            total = sf.getTotalBytes();
            free = sf.getAvailableBytes();
        } catch (RuntimeException ignored) {
            // Unreadable StatFs falls back to 0/0 rather than inventing bytes.
        }
        List<File> volumes = AutoScan.discoverStorageRoots(ext, new File("/storage"));
        return StorageAudit.scan(total, free, ext, volumes, getExternalFilesDir(null),
            stateDirs(), screenshotDirs(), !NOVA_CATALOGUE.isFile() && CATALOGUE.isFile());
    }

    // ------------------------------------------------------------------ input

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (prefs.swapAB) {
            if (code == KeyEvent.KEYCODE_BUTTON_A) code = KeyEvent.KEYCODE_BUTTON_B;
            else if (code == KeyEvent.KEYCODE_BUTTON_B) code = KeyEvent.KEYCODE_BUTTON_A;
        }
        long now = SystemClock.uptimeMillis();
        if (view != null && view.isCurtainActive()) {
            if (e.getRepeatCount() == 0) {
                int dx = code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : code == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
                view.clockPress(dx, code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_BACK);
            }
            return true;
        }
        if (view != null) view.wake();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: gamepad.onDpadKeyDown(0, -1, e.getRepeatCount(), now); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: gamepad.onDpadKeyDown(0, 1, e.getRepeatCount(), now); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: gamepad.onDpadKeyDown(-1, 0, e.getRepeatCount(), now); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: gamepad.onDpadKeyDown(1, 0, e.getRepeatCount(), now); return true;
            case KeyEvent.KEYCODE_BUTTON_L1:
                if (e.getRepeatCount() == 0) {
                    l1Down = true;
                    l1At = now;
                    if (r1Down && now - r1At < 350) {
                        view.togglePalette();
                        return true;
                    }
                    if (view.typing()) view.toggleShift();
                    else view.page(-1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_R1:
                if (e.getRepeatCount() == 0) {
                    r1Down = true;
                    r1At = now;
                    if (l1Down && now - l1At < 350) {
                        view.togglePalette();
                        return true;
                    }
                    if (view.typing()) view.type(' ');
                    else view.page(1);
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_L2:
                if (e.getRepeatCount() == 0) gamepad.onTriggerKeyDown(true, now);
                return true;
            case KeyEvent.KEYCODE_BUTTON_R2:
                if (e.getRepeatCount() == 0) gamepad.onTriggerKeyDown(false, now);
                return true;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                if (e.getRepeatCount() == 0) view.selectButton();
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (e.getRepeatCount() == 0) {
                    if (!safeModeActive && !Environment.isExternalStorageManager()) askForFiles();
                    else view.select();
                }
                return true;
            case KeyEvent.KEYCODE_BUTTON_X:
                if (view.typing()) view.type('\b');
                else if (e.getRepeatCount() == 0 && !view.toggleEdit()) view.details();
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y:
                if (view.typing()) view.type(' ');
                else if (e.getRepeatCount() == 0) view.favourite();
                return true;
            case KeyEvent.KEYCODE_BUTTON_START: if (e.getRepeatCount() == 0) view.start(); return true;
            case KeyEvent.KEYCODE_DEL: if (view.typing()) { view.type('\b'); return true; } return super.onKeyDown(code, e);
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (e.getRepeatCount() == 0) view.back();
                return true;
            default:
                int ch = e.getUnicodeChar();
                if (ch > 0 && view.typing() && view.type((char) ch)) return true;
                return super.onKeyDown(code, e);
        }
    }

    @Override public boolean onKeyUp(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BUTTON_L1) l1Down = false;
        if (code == KeyEvent.KEYCODE_BUTTON_R1) r1Down = false;
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN
                || code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            gamepad.onDpadKeyUp();
            return true;
        }
        return super.onKeyUp(code, e);
    }

    @Override public boolean onGenericMotionEvent(MotionEvent e) {
        int src = e.getSource();
        boolean isController = (src & (InputDevice.SOURCE_JOYSTICK | InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_DPAD)) != 0;
        if (!isController || e.getAction() != MotionEvent.ACTION_MOVE)
            return super.onGenericMotionEvent(e);
        float x = e.getAxisValue(MotionEvent.AXIS_X), y = e.getAxisValue(MotionEvent.AXIS_Y);
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        float l2 = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        float r2 = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
        float rx = e.getAxisValue(MotionEvent.AXIS_Z), ry = e.getAxisValue(MotionEvent.AXIS_RZ);
        if (view != null) view.setOrbitStick(rx, ry);
        gamepad.onMotion(hx, hy, x, y, l2, r2, SystemClock.uptimeMillis());
        return true;
    }

    private final Runnable axisRepeat = new Runnable() {
        @Override public void run() {
            if (repeatDx == 0 && repeatDy == 0) return;
            if (view != null && view.isCurtainActive()) {
                repeatDx = repeatDy = 0;
                repeatSteps = 0;
                return;
            }
            if (view != null) view.move(repeatDx, repeatDy);
            repeatSteps++;
            ui.postDelayed(this, GamepadInput.nextRepeatDelayMs(repeatSteps, repeatFromHat));
        }
    };

    private void stopStick() {
        gamepad.reset();
    }

    private void askForFiles() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();
        else stopStick();
    }
}
