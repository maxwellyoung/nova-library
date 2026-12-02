package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Atomic per-game emulator / RetroArch core overrides stored in overrides.tsv.
 * Format: editionId \t label \t launchCommand
 * Pure Java (no Android types) so persistence and lookup are unit-tested on the Mac.
 */
public final class Overrides {
    public static final class Entry {
        public final String editionId;
        public final String label;
        public final String launch;

        public Entry(String editionId, String label, String launch) {
            this.editionId = editionId;
            this.label = label;
            this.launch = launch;
        }
    }

    private final File file;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public Overrides(File file) {
        this.file = file;
        load();
    }

    private void load() {
        entries.clear();
        if (file == null || !file.isFile()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", 3);
                if (p.length < 3 || p[0].isEmpty() || p[2].isEmpty()) continue;
                entries.put(p[0], new Entry(p[0], p[1], p[2]));
            }
        } catch (IOException ignored) {
            // Unreadable overrides fall back cleanly to default routes.
        }
    }

    public Entry get(String editionId) {
        return editionId == null ? null : entries.get(editionId);
    }

    public int count() {
        return entries.size();
    }

    public void set(String editionId, String label, String launch) throws IOException {
        if (editionId == null || editionId.isEmpty()) return;
        if (launch == null || launch.isEmpty()) {
            entries.remove(editionId);
        } else {
            entries.put(editionId, new Entry(editionId, clean(label), clean(launch)));
        }
        save();
    }

    public void clear(String editionId) throws IOException {
        if (editionId == null || entries.remove(editionId) == null) return;
        save();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }

    private void save() throws IOException {
        if (file == null) return;
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp);
             OutputStreamWriter w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write("# editionId\tlabel\tlaunch\n");
            for (Entry e : entries.values()) {
                w.write(e.editionId + "\t" + e.label + "\t" + e.launch + "\n");
            }
            w.flush();
            fos.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            if (file.exists() && !file.delete()) throw new IOException("Could not replace " + file.getName());
            if (!tmp.renameTo(file)) throw new IOException("Could not save " + file.getName());
        }
    }
}
