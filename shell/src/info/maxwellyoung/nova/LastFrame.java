package info.maxwellyoung.nova;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Finds real local memory artifacts for the back of a flipped 3D game box:
 * 1) The newest real RetroArch save-state thumbnail (.state*.png) or screenshot matching the ROM basename.
 * 2) An optional local game pamphlet/manual (.txt) in Nova's own manuals/ folder.
 * Pure Java (no Android types) so resolution rules are tested on the Mac. Never fabricates data.
 */
public final class LastFrame {
    public static final class Found {
        public final File image;
        public final String source;
        public final long at;

        public Found(File image, String source, long at) {
            this.image = image;
            this.source = source;
            this.at = at;
        }
    }

    private LastFrame() {}

    /** Base filename without extension (e.g. "/r/Chrono Trigger (U) [!].zip" -> "Chrono Trigger (U) [!]"). */
    public static String basename(String path) {
        if (path == null || path.isEmpty()) return "";
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * Searches stateDirs (and one level of core subdirs inside each) first for real save-state
     * frames, then screenshotDirs for real emulator screenshots (recency wins within a tier,
     * save states always outrank plain screenshots). Returns null if none exists.
     */
    public static Found find(List<String> basenames, List<File> stateDirs, List<File> screenshotDirs) {
        List<String> keys = new ArrayList<>();
        for (String b : basenames) {
            if (b != null && !b.isEmpty()) keys.add(b.toLowerCase(Locale.ROOT));
        }
        if (keys.isEmpty()) return null;
        Found stateBest = null;
        if (stateDirs != null) {
            for (File root : stateDirs) {
                stateBest = scanDir(root, keys, true, stateBest, 1);
            }
        }
        if (stateBest != null) return stateBest;

        Found shotBest = null;
        if (screenshotDirs != null) {
            for (File root : screenshotDirs) {
                shotBest = scanDir(root, keys, false, shotBest, 2);
            }
        }
        return shotBest;
    }

    private static Found scanDir(File dir, List<String> keys, boolean stateMode, Found best, int depth) {
        if (dir == null || !dir.isDirectory()) return best;
        File[] list = dir.listFiles();
        if (list == null) return best;
        for (File f : list) {
            if (f.isDirectory()) {
                String dn = f.getName().toLowerCase(Locale.ROOT);
                if (!stateMode && (dn.equals("covers") || dn.equals("boxart") || dn.equals("marquees") || dn.equals("wheels") || dn.equals("titlescreens"))) {
                    continue;
                }
                if (depth > 0) best = scanDir(f, keys, stateMode, best, depth - 1);
                continue;
            }
            String low = f.getName().toLowerCase(Locale.ROOT);
            if (!low.endsWith(".png") && !low.endsWith(".jpg") && !low.endsWith(".jpeg") && !low.endsWith(".webp")) continue;
            if (!matches(low, keys, stateMode)) continue;
            long mod = f.lastModified();
            if (best == null || mod > best.at) {
                String kind = stateMode ? "Save state frame" : "Screenshot";
                best = new Found(f, kind + " · " + day(mod), mod);
            }
        }
        return best;
    }

    private static boolean matches(String filenameLow, List<String> keys, boolean stateMode) {
        for (String k : keys) {
            if (stateMode) {
                // RetroArch writes "<basename>.state.auto.png", "<basename>.state.png", "<basename>.state1.png"
                // Standalone emulators may also write "<basename>_slot0.png" or "<basename>.slot0.png"
                if (filenameLow.startsWith(k + ".state")
                    || filenameLow.startsWith(k + ".slot")
                    || filenameLow.startsWith(k + "_slot")) return true;
            } else {
                // Emulator screenshots & synced snaps: "<basename>-YYMMDD.png", "<basename>_*.png", or "<basename>.png"
                if (filenameLow.startsWith(k + "-")
                    || filenameLow.startsWith(k + "_")
                    || filenameLow.startsWith(k + ".")) return true;
            }
        }
        return false;
    }

    /**
     * Reads an optional local pamphlet/manual from manualsDir (up to 4 KB), matching either
     * sha256(noteKey).txt, basename.txt, or sanitized title.txt. Returns null if none exists.
     */
    public static String readManual(File manualsDir, String noteKey, String romPath, String title) {
        if (manualsDir == null || !manualsDir.isDirectory()) return null;
        List<File> candidates = new ArrayList<>();
        if (noteKey != null && !noteKey.isEmpty()) candidates.add(new File(manualsDir, Notebook.sha(noteKey) + ".txt"));
        String base = basename(romPath);
        if (!base.isEmpty()) candidates.add(new File(manualsDir, base + ".txt"));
        if (title != null && !title.isEmpty()) {
            String safe = title.replaceAll("[^a-zA-Z0-9._ -]", "").trim();
            if (!safe.isEmpty()) candidates.add(new File(manualsDir, safe + ".txt"));
        }
        for (File f : candidates) {
            if (!f.isFile() || f.length() == 0 || f.length() > 8192) continue;
            try {
                String raw = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
                if (!raw.isEmpty()) return raw.length() > 1200 ? raw.substring(0, 1200) + "…" : raw;
            } catch (IOException ignored) {
                // Unreadable optional pamphlet is skipped cleanly.
            }
        }
        return null;
    }

    private static final SimpleDateFormat DAY_FMT = new SimpleDateFormat("d MMM", Locale.getDefault());
    private static final Date DAY_BUF = new Date();

    private static synchronized String day(long ms) {
        DAY_BUF.setTime(ms);
        return DAY_FMT.format(DAY_BUF);
    }
}
