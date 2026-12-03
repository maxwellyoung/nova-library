package info.maxwellyoung.nova;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Pure-Java crash-loop protection and automatic Safe Mode state machine.
 * Stored inside app-private storage so recovery works even if external storage is unmounted
 * or permissions were revoked. Two crashes within 30 seconds trigger Safe Mode automatically.
 */
public final class CrashGuard {
    public static final long RAPID_WINDOW_MS = 30_000L;
    public static final int SAFE_MODE_THRESHOLD = 2;

    public static final class State {
        public final int rapidCrashes;
        public final long lastCrashMs;
        public final boolean safeMode;
        public final String lastError;

        public State(int rapidCrashes, long lastCrashMs, boolean safeMode, String lastError) {
            this.rapidCrashes = rapidCrashes;
            this.lastCrashMs = lastCrashMs;
            this.safeMode = safeMode;
            this.lastError = lastError == null ? "" : lastError;
        }
    }

    private CrashGuard() {}

    public static State load(File stateFile) {
        if (stateFile == null || !stateFile.isFile()) return new State(0, 0L, false, "");
        try {
            List<String> lines = Files.readAllLines(stateFile.toPath(), StandardCharsets.UTF_8);
            int count = 0;
            long lastMs = 0L;
            boolean safe = false;
            String err = "";
            for (String line : lines) {
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                String k = line.substring(0, tab);
                String v = line.substring(tab + 1);
                if ("rapidCrashes".equals(k)) count = parseInt(v, 0);
                else if ("lastCrashMs".equals(k)) lastMs = parseLong(v, 0L);
                else if ("safeMode".equals(k)) safe = "1".equals(v) || "true".equalsIgnoreCase(v);
                else if ("lastError".equals(k)) err = v;
            }
            return new State(count, lastMs, safe, err);
        } catch (IOException e) {
            return new State(0, 0L, false, "");
        }
    }

    /** Records an uncaught crash and escalates to Safe Mode after repeated rapid crashes. */
    public static State recordCrash(File stateFile, File logFile, long nowMs,
                                    String version, int sdkInt, Throwable error) {
        State prev = load(stateFile);
        boolean withinWindow = prev.lastCrashMs > 0L && (nowMs - prev.lastCrashMs) <= RAPID_WINDOW_MS && nowMs >= prev.lastCrashMs;
        int nextCount = withinWindow ? (prev.rapidCrashes + 1) : 1;
        boolean triggerSafe = prev.safeMode || nextCount >= SAFE_MODE_THRESHOLD;
        String summary = summarize(error);
        State next = new State(nextCount, nowMs, triggerSafe, summary);
        save(stateFile, next);
        if (logFile != null) {
            writeCrashLog(logFile, nowMs, version, sdkInt, error);
        }
        return next;
    }

    /** Called after a clean stable runtime window (e.g. 10s) to clear transient crash counters. */
    public static State markStable(File stateFile) {
        State prev = load(stateFile);
        if (prev.rapidCrashes == 0 && !prev.safeMode) return prev;
        State clean = new State(0, prev.lastCrashMs, false, prev.lastError);
        save(stateFile, clean);
        return clean;
    }

    /** User-triggered recovery from Safe Mode. */
    public static State exitSafeMode(File stateFile) {
        State clean = new State(0, 0L, false, "");
        save(stateFile, clean);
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

    private static void save(File stateFile, State st) {
        if (stateFile == null) return;
        File parent = stateFile.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        String content = "rapidCrashes\t" + st.rapidCrashes + "\n"
            + "lastCrashMs\t" + st.lastCrashMs + "\n"
            + "safeMode\t" + (st.safeMode ? "1" : "0") + "\n"
            + "lastError\t" + st.lastError + "\n";
        try (FileOutputStream fos = new FileOutputStream(stateFile)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Never throw inside a crash handler.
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
        } catch (IOException ignored) {
            // Best-effort diagnostic output.
        }
    }

    private static int parseInt(String s, int fallback) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return fallback; }
    }

    private static long parseLong(String s, long fallback) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return fallback; }
    }
}
