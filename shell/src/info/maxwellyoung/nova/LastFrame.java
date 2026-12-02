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
        public final boolean isState;
        public final boolean isAutoState;
        public final int stateSlot;

        public Found(File image, String source, long at) {
            this(image, source, at, false, false, -1);
        }

        public Found(File image, String source, long at, boolean isState, boolean isAutoState, int stateSlot) {
            this.image = image;
            this.source = source;
            this.at = at;
            this.isState = isState;
            this.isAutoState = isAutoState;
            this.stateSlot = stateSlot;
        }
    }

    /** Parses RetroArch/emulator save-state slot from thumbnail filename: -2 = auto, >=0 = slot N, -1 = unknown. */
    public static int parseStateSlot(String filenameLow) {
        if (filenameLow == null) return -1;
        if (filenameLow.contains(".state.auto.")) return -2;
        int idx = filenameLow.lastIndexOf(".state");
        if (idx >= 0) {
            int p = idx + 6;
            if (p < filenameLow.length() && filenameLow.charAt(p) == '.') return 0;
            int end = p;
            while (end < filenameLow.length() && Character.isDigit(filenameLow.charAt(end))) end++;
            if (end > p) {
                try { return Integer.parseInt(filenameLow.substring(p, end)); } catch (NumberFormatException ignored) {}
            }
        }
        int sidx = filenameLow.lastIndexOf("slot");
        if (sidx >= 0) {
            int p = sidx + 4;
            int end = p;
            while (end < filenameLow.length() && Character.isDigit(filenameLow.charAt(end))) end++;
            if (end > p) {
                try { return Integer.parseInt(filenameLow.substring(p, end)); } catch (NumberFormatException ignored) {}
            }
        }
        return -1;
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
        List<Found> all = findAll(basenames, stateDirs, screenshotDirs, 1);
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * Returns up to {@code limit} newest real save-state frames and screenshots for a game
     * (save-state frames ranked before plain screenshots, newest first inside each tier).
     */
    public static List<Found> findAll(List<String> basenames, List<File> stateDirs, List<File> screenshotDirs, int limit) {
        List<Found> out = new ArrayList<>();
        if (limit <= 0) return out;
        List<String> keys = new ArrayList<>();
        for (String b : basenames) {
            if (b != null && !b.isEmpty()) keys.add(b.toLowerCase(Locale.ROOT));
        }
        if (keys.isEmpty()) return out;

        List<Found> states = new ArrayList<>();
        if (stateDirs != null) {
            for (File root : stateDirs) collectDir(root, keys, true, states, 1);
        }
        states.sort((a, b) -> Long.compare(b.at, a.at));

        List<Found> shots = new ArrayList<>();
        if (screenshotDirs != null) {
            for (File root : screenshotDirs) collectDir(root, keys, false, shots, 2);
        }
        shots.sort((a, b) -> Long.compare(b.at, a.at));

        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Found f : states) {
            if (out.size() >= limit) return out;
            if (seen.add(f.image.getAbsolutePath().toLowerCase(Locale.ROOT))) out.add(f);
        }
        for (Found f : shots) {
            if (out.size() >= limit) return out;
            if (seen.add(f.image.getAbsolutePath().toLowerCase(Locale.ROOT))) out.add(f);
        }
        return out;
    }

    private static void collectDir(File dir, List<String> keys, boolean stateMode, List<Found> acc, int depth) {
        if (dir == null || !dir.isDirectory()) return;
        File[] list = dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.isDirectory()) {
                String dn = f.getName().toLowerCase(Locale.ROOT);
                if (!stateMode && (dn.equals("covers") || dn.equals("boxart") || dn.equals("marquees") || dn.equals("wheels") || dn.equals("titlescreens"))) {
                    continue;
                }
                if (depth > 0) collectDir(f, keys, stateMode, acc, depth - 1);
                continue;
            }
            String low = f.getName().toLowerCase(Locale.ROOT);
            if (!low.endsWith(".png") && !low.endsWith(".jpg") && !low.endsWith(".jpeg") && !low.endsWith(".webp")) continue;
            if (!matches(low, keys, stateMode)) continue;
            long mod = f.lastModified();
            if (stateMode) {
                int slot = parseStateSlot(low);
                boolean auto = (slot == -2);
                String kind = auto ? "Save state frame (Auto)" : (slot >= 0 ? ("Save state frame (Slot " + slot + ")") : "Save state frame");
                acc.add(new Found(f, kind + " · " + day(mod), mod, true, auto, auto ? -1 : slot));
            } else {
                acc.add(new Found(f, "Screenshot · " + day(mod), mod, false, false, -1));
            }
        }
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
