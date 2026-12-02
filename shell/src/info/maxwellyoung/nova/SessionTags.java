package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Explicit user-chosen session-length tags (session-tags.tsv): 5 min, 20 min, or Evening.
 * Never inferred or overwritten automatically. Atomic temp-file + fsync + rename persistence.
 */
public final class SessionTags {
    public static final int NONE = 0;
    public static final int QUICK_5 = 1;
    public static final int MID_20 = 2;
    public static final int EVENING = 3;

    private final File file;
    private final Map<String, Integer> tags = new LinkedHashMap<>();

    public SessionTags(File file) {
        this.file = file;
        reload();
    }

    public synchronized void reload() {
        tags.clear();
        if (file == null || !file.isFile()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 2 || p[0].isEmpty()) continue;
                int v = parseTag(p[1]);
                if (v != NONE) tags.put(p[0], v);
            }
        } catch (IOException ignored) {
            // Missing or unreadable tag store starts empty without blocking Home.
        }
    }

    public synchronized int get(String noteKey) {
        if (noteKey == null || noteKey.isEmpty()) return NONE;
        Integer v = tags.get(noteKey);
        return v == null ? NONE : v;
    }

    public synchronized int cycle(String noteKey) throws IOException {
        if (noteKey == null || noteKey.isEmpty()) return NONE;
        int next = (get(noteKey) + 1) % 4;
        set(noteKey, next);
        return next;
    }

    public synchronized void set(String noteKey, int tag) throws IOException {
        if (noteKey == null || noteKey.isEmpty()) return;
        int clean = clampTag(tag);
        Integer prev = tags.get(noteKey);
        if (clean == NONE) tags.remove(noteKey);
        else tags.put(noteKey, clean);
        try {
            writeAtomic();
        } catch (IOException e) {
            if (prev == null) tags.remove(noteKey);
            else tags.put(noteKey, prev);
            throw e;
        }
    }

    public synchronized int count() { return tags.size(); }

    public static int clampTag(int tag) {
        return (tag >= NONE && tag <= EVENING) ? tag : NONE;
    }

    public static String label(int tag) {
        switch (tag) {
            case QUICK_5: return "5 min";
            case MID_20: return "20 min";
            case EVENING: return "Evening";
            default: return "Not labelled";
        }
    }

    public static String shortLabel(int tag) {
        switch (tag) {
            case QUICK_5: return "5m";
            case MID_20: return "20m";
            case EVENING: return "Evening";
            default: return "";
        }
    }

    private static int parseTag(String raw) {
        String s = raw == null ? "" : raw.trim();
        if ("1".equals(s) || "5m".equals(s)) return QUICK_5;
        if ("2".equals(s) || "20m".equals(s)) return MID_20;
        if ("3".equals(s) || "evening".equals(s)) return EVENING;
        return NONE;
    }

    private void writeAtomic() throws IOException {
        if (file == null) return;
        File dir = file.getParentFile();
        if (dir != null && !dir.exists() && !dir.mkdirs()) throw new IOException("Could not create " + dir);
        File tmp = new File(file.getPath() + ".tmp");
        StringBuilder sb = new StringBuilder("# nova-session-tags-v1\n");
        for (Map.Entry<String, Integer> e : tags.entrySet()) {
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            if (file.exists() && !file.delete()) throw new IOException("Could not replace " + file);
            if (!tmp.renameTo(file)) throw new IOException("Could not commit " + file);
        }
    }
}
