package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Atomic personal completion logbook (beaten.tsv). Stamps the date and cumulative play time when
 * you finish a game on the Nova, with zero online accounts or achievement popups.
 */
public final class Beaten {
    public static final class Stamp {
        public final String editionId;
        public final long beatenAtMs;
        public final long awayMs;
        public final String title;

        public Stamp(String editionId, long beatenAtMs, long awayMs, String title) {
            this.editionId = editionId;
            this.beatenAtMs = beatenAtMs;
            this.awayMs = Math.max(0L, awayMs);
            this.title = title;
        }
    }

    private final File file;
    private final Map<String, Stamp> stamps = new LinkedHashMap<>();

    public Beaten(File file) {
        this.file = file;
        reload();
    }

    public synchronized void reload() {
        stamps.clear();
        if (file == null || !file.isFile()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 4) continue;
                long at = 0L, away = 0L;
                try { at = Long.parseLong(p[1]); } catch (NumberFormatException ignored) {}
                try { away = Long.parseLong(p[2]); } catch (NumberFormatException ignored) {}
                stamps.put(p[0], new Stamp(p[0], at, away, p[3]));
            }
        } catch (IOException ignored) {
            // Missing or unreadable log starts empty rather than blocking home.
        }
    }

    public synchronized Stamp get(String editionId) {
        return editionId == null ? null : stamps.get(editionId);
    }

    public synchronized boolean isBeaten(String editionId) {
        return get(editionId) != null;
    }

    public synchronized int count() {
        return stamps.size();
    }

    public synchronized List<Stamp> all() {
        return new ArrayList<>(stamps.values());
    }

    public synchronized boolean toggle(String editionId, long nowMs, long awayMs, String title) throws IOException {
        if (editionId == null || editionId.isEmpty()) return false;
        Stamp prev = stamps.get(editionId);
        boolean nowBeaten;
        if (prev != null) {
            stamps.remove(editionId);
            nowBeaten = false;
        } else {
            stamps.put(editionId, new Stamp(editionId, nowMs, awayMs, clean(title)));
            nowBeaten = true;
        }
        try {
            writeAtomic();
        } catch (IOException e) {
            if (prev == null) stamps.remove(editionId);
            else stamps.put(editionId, prev);
            throw e;
        }
        return nowBeaten;
    }

    private void writeAtomic() throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("cannot create directory " + parent);
        }
        File tmp = new File(file.getPath() + ".tmp");
        StringBuilder sb = new StringBuilder("# edition_id\tbeaten_at_ms\taway_ms\ttitle\n");
        for (Stamp s : stamps.values()) {
            sb.append(clean(s.editionId)).append('\t')
              .append(s.beatenAtMs).append('\t')
              .append(s.awayMs).append('\t')
              .append(clean(s.title)).append('\n');
        }
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            out.getFD().sync();
        }
        if (!tmp.renameTo(file)) {
            if (file.exists() && !file.delete() || !tmp.renameTo(file)) {
                throw new IOException("atomic rename failed for " + file);
            }
        }
    }

    private static final SimpleDateFormat FMT = new SimpleDateFormat("d MMM yyyy", Locale.getDefault());
    private static final Date BUF = new Date();

    public static synchronized String formatDate(long ms) {
        BUF.setTime(ms);
        return FMT.format(BUF);
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }
}
