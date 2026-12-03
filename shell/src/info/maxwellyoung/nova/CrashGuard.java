package info.maxwellyoung.nova;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure-Java crash-loop protection and automatic Safe Mode state machine.
 * Stored atomically in app-private storage so recovery works even if external storage is unmounted
 * or permissions were revoked. Tracks the last 3 crash timestamps so Safe Mode triggers on either:
 *   - 2 rapid crashes within 30 seconds, OR
 *   - 3 crashes inside a true rolling 2-minute window (newest - oldest <= 120s).
 */
public final class CrashGuard {
    public static final long RAPID_WINDOW_MS = 30_000L;
    public static final long ROLLING_WINDOW_MS = 120_000L;
    public static final int RAPID_THRESHOLD = 2;
    public static final int ROLLING_THRESHOLD = 3;

    public static final class State {
        public final int rapidCrashes;
        public final int windowCrashes;
        public final long lastCrashMs;
        public final long[] recentCrashMs;
        public final boolean safeMode;
        public final String lastError;

        public State(int rapidCrashes, int windowCrashes, long lastCrashMs, long[] recentCrashMs,
                     boolean safeMode, String lastError) {
            this.rapidCrashes = rapidCrashes;
            this.windowCrashes = windowCrashes;
            this.lastCrashMs = lastCrashMs;
            this.recentCrashMs = recentCrashMs == null ? new long[0] : recentCrashMs;
            this.safeMode = safeMode;
            this.lastError = lastError == null ? "" : lastError;
        }
    }

    private CrashGuard() {}

    public static State load(File stateFile) {
        if (stateFile == null || !stateFile.isFile()) return new State(0, 0, 0L, new long[0], false, "");
        try {
            List<String> lines = Files.readAllLines(stateFile.toPath(), StandardCharsets.UTF_8);
            int rapid = 0, window = 0;
            long lastMs = 0L;
            long[] recent = new long[0];
            boolean sawRecent = false;
            boolean safe = false;
            String err = "";
            for (String line : lines) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String k = line.substring(0, tab);
                String v = line.substring(tab + 1);
                if ("rapidCrashes".equals(k)) rapid = parseInt(v, 0);
                else if ("windowCrashes".equals(k)) window = parseInt(v, 0);
                else if ("lastCrashMs".equals(k)) lastMs = parseLong(v, 0L);
                else if ("recentCrashMs".equals(k)) { recent = parseLongList(v); sawRecent = true; }
                else if ("safeMode".equals(k)) safe = "1".equals(v) || "true".equalsIgnoreCase(v);
                else if ("lastError".equals(k)) err = v;
            }
            if (!sawRecent && recent.length == 0 && lastMs > 0L) recent = new long[] { lastMs };
            return new State(rapid, window, lastMs, recent, safe, err);
        } catch (IOException e) {
            return new State(0, 0, 0L, new long[0], false, "");
        }
    }

    /** Records an uncaught crash and escalates to Safe Mode on 2 crashes <= 30s or 3 crashes <= 120s. */
    public static State recordCrash(File stateFile, File logFile, long nowMs,
                                    String version, int sdkInt, Throwable error) {
        State prev = load(stateFile);
        List<Long> kept = new ArrayList<>(ROLLING_THRESHOLD);
        for (long ts : prev.recentCrashMs) {
            if (ts > 0L && nowMs >= ts && (nowMs - ts) <= ROLLING_WINDOW_MS) {
                kept.add(ts);
            }
        }
        kept.add(nowMs);
        while (kept.size() > ROLLING_THRESHOLD) {
            kept.remove(0);
        }
        long[] nextRecent = new long[kept.size()];
        int rapidCount = 0;
        for (int i = 0; i < kept.size(); i++) {
            long ts = kept.get(i);
            nextRecent[i] = ts;
            if ((nowMs - ts) <= RAPID_WINDOW_MS) rapidCount++;
        }
        int windowCount = nextRecent.length;
        boolean triggerSafe = prev.safeMode
            || rapidCount >= RAPID_THRESHOLD
            || (windowCount >= ROLLING_THRESHOLD && (nowMs - nextRecent[0]) <= ROLLING_WINDOW_MS);
        String summary = summarize(error);
        State next = new State(rapidCount, windowCount, nowMs, nextRecent, triggerSafe, summary);
        saveAtomic(stateFile, next);
        if (logFile != null) {
            writeCrashLog(logFile, nowMs, version, sdkInt, error);
        }
        return next;
    }

    /** Called after a full 2-minute clean runtime window to reset transient counters. */
    public static State markStable(File stateFile) {
        State prev = load(stateFile);
        if (prev.rapidCrashes == 0 && prev.windowCrashes == 0 && prev.recentCrashMs.length == 0 && !prev.safeMode) {
            return prev;
        }
        State clean = new State(0, 0, prev.lastCrashMs, new long[0], false, prev.lastError);
        saveAtomic(stateFile, clean);
        return clean;
    }

    public static State exitSafeMode(File stateFile) {
        State clean = new State(0, 0, 0L, new long[0], false, "");
        saveAtomic(stateFile, clean);
        return clean;
    }

    public static String summarize(Throwable error) {
        if (error == null) return "Unknown crash";
        String msg = error.getMessage();
        String cls = error.getClass().getSimpleName();
        String out = (msg == null || msg.trim().isEmpty()) ? cls : (cls + ": " + msg.trim());
        out = out.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ');
        return out.length() > 180 ? out.substring(0, 177) + "..." : out;
    }

    /** Writes atomically via .tmp + fsync + rename; never truncates the existing file if replace fails. */
    private static void saveAtomic(File stateFile, State st) {
        if (stateFile == null) return;
        File parent = stateFile.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        StringBuilder recentStr = new StringBuilder();
        for (int i = 0; i < st.recentCrashMs.length; i++) {
            if (i > 0) recentStr.append(',');
            recentStr.append(st.recentCrashMs[i]);
        }
        String content = "rapidCrashes\t" + st.rapidCrashes + "\n"
            + "windowCrashes\t" + st.windowCrashes + "\n"
            + "lastCrashMs\t" + st.lastCrashMs + "\n"
            + "recentCrashMs\t" + recentStr + "\n"
            + "safeMode\t" + (st.safeMode ? "1" : "0") + "\n"
            + "lastError\t" + st.lastError + "\n";
        File tmp = new File(stateFile.getPath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.getFD().sync();
        } catch (IOException ignored) {
            if (tmp.exists()) tmp.delete();
            return;
        }
        if (!tmp.renameTo(stateFile)) {
            // Preserve existing stateFile instead of truncating it in place.
            try {
                Files.move(tmp.toPath(), stateFile.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ignored) {
                try {
                    Files.move(tmp.toPath(), stateFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored2) {
                    tmp.delete();
                }
            }
        }
    }

    private static void writeCrashLog(File logFile, long nowMs, String version, int sdkInt, Throwable error) {
        File parent = logFile.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        pw.println("Koma Crash Report");
        pw.println("Version: " + (version == null ? "unknown" : version));
        pw.println("Android SDK: " + sdkInt);
        pw.println("TimestampMs: " + nowMs);
        pw.println();
        if (error != null) error.printStackTrace(pw);
        pw.flush();
        try (FileOutputStream fos = new FileOutputStream(logFile)) {
            fos.write(sw.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {}
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static long[] parseLongList(String s) {
        if (s == null || s.trim().isEmpty()) return new long[0];
        String[] parts = s.trim().split(",");
        List<Long> vals = new ArrayList<>(parts.length);
        for (String p : parts) {
            long v = parseLong(p, 0L);
            if (v > 0L) vals.add(v);
        }
        long[] out = new long[vals.size()];
        for (int i = 0; i < vals.size(); i++) out[i] = vals.get(i);
        return out;
    }
}
