package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Play history as an append-only TSV: at(ms) \t edition \t source \t durationMs.
 *
 * Sources say what each row can claim:
 *   pegasus-launch imported from the Pegasus build's stats.db: a launch Pegasus recorded. Its
 *                 duration column is not kept: on Android, Pegasus can't see play once an
 *                 emulator takes over (its rows are 0-5 s), so durationMs is -1 (unknown)
 *   nova-launch    Nova started the game (durationMs -1)
 *   nova-away      Nova was back in front; durationMs is the time away from Nova, not play time
 * Pure Java; tested on the Mac.
 */
public final class History {
    public static final class Event {
        public final long at;
        public final String edition, source;
        public final long durationMs;

        Event(long at, String edition, String source, long durationMs) {
            this.at = at;
            this.edition = edition;
            this.source = source;
            this.durationMs = durationMs;
        }
    }

    public static final class PlaySummary {
        public final String edition;
        public final long totalMs;
        public final int launches;
        public final long lastAt;

        public PlaySummary(String edition, long totalMs, int launches, long lastAt) {
            this.edition = edition;
            this.totalMs = totalMs;
            this.launches = launches;
            this.lastAt = lastAt;
        }
    }

    private static final long MAX_SINGLE_SESSION_MS = 12L * 3600_000L;

    private final File file;
    private final List<Event> events = new ArrayList<>();

    public History(File file) {
        this.file = file;
        load();
    }

    private void load() {
        events.clear();
        if (file == null || !file.exists()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                if (p.length < 4 || p[1].isEmpty()) continue;
                try {
                    events.add(new Event(Long.parseLong(p[0]), p[1], p[2], Long.parseLong(p[3])));
                } catch (NumberFormatException ignored) {
                    // A damaged line is skipped, never guessed at.
                }
            }
        } catch (IOException ignored) {
            // Unreadable history shows as no history; the file is left as it is.
        }
        events.sort((x, y) -> Long.compare(x.at, y.at));
    }

    public List<Event> events() { return Collections.unmodifiableList(events); }

    public synchronized void append(long at, String edition, String source, long durationMs) throws IOException {
        if (edition == null || edition.isEmpty() || edition.contains("\t") || edition.contains("\n")) return;
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            w.write(at + "\t" + edition + "\t" + source + "\t" + durationMs + "\n");
        }
        events.add(new Event(at, edition, source, durationMs));
    }

    /** Editions, most recent first, each once. */
    public List<String> recent(int limit) {
        Set<String> seen = new LinkedHashSet<>();
        for (int i = events.size() - 1; i >= 0 && seen.size() < limit; i--) seen.add(events.get(i).edition);
        return new ArrayList<>(seen);
    }

    /** Number of recorded starts (Pegasus or Nova launches) for an edition. */
    public int starts(String edition) {
        int n = 0;
        for (Event e : events) if (e.edition.equals(edition) && !"nova-away".equals(e.source)) n++;
        return n;
    }

    public Event last(String edition) {
        for (int i = events.size() - 1; i >= 0; i--) if (events.get(i).edition.equals(edition)) return events.get(i);
        return null;
    }

    /** The newest start (Pegasus or Nova launch), skipping "time away" rows, or null. */
    public Event lastStart(String edition) {
        for (int i = events.size() - 1; i >= 0; i--) {
            Event e = events.get(i);
            if (e.edition.equals(edition) && !"nova-away".equals(e.source)) return e;
        }
        return null;
    }

    /** Total tracked away time for an edition, ignoring negative or >12h outlier rows. */
    public long totalPlayMs(String edition) {
        long sum = 0L;
        for (Event e : events) {
            if (e.edition.equals(edition) && "nova-away".equals(e.source)
                    && e.durationMs > 0L && e.durationMs <= MAX_SINGLE_SESSION_MS) {
                sum += e.durationMs;
            }
        }
        return sum;
    }

    public long totalAllPlayMs() {
        long sum = 0L;
        for (Event e : events) {
            if ("nova-away".equals(e.source) && e.durationMs > 0L && e.durationMs <= MAX_SINGLE_SESSION_MS) {
                sum += e.durationMs;
            }
        }
        return sum;
    }

    /** Total distinct editions with any recorded launch or play session (not capped by topPlayed limit). */
    public int uniquePlayedCount() {
        Set<String> seen = new LinkedHashSet<>();
        for (Event e : events) {
            if (e.edition != null && !e.edition.isEmpty()) seen.add(e.edition);
        }
        return seen.size();
    }

    /** Most-played editions sorted by total tracked duration descending (then launch count). */
    public List<PlaySummary> topPlayed(int limit) {
        Map<String, long[]> acc = new HashMap<>(); // [totalMs, launches, lastAt]
        for (Event e : events) {
            long[] s = acc.computeIfAbsent(e.edition, k -> new long[3]);
            if ("nova-away".equals(e.source)) {
                if (e.durationMs > 0L && e.durationMs <= MAX_SINGLE_SESSION_MS) s[0] += e.durationMs;
            } else {
                s[1] += 1L;
            }
            if (e.at > s[2]) s[2] = e.at;
        }
        List<PlaySummary> out = new ArrayList<>();
        for (Map.Entry<String, long[]> en : acc.entrySet()) {
            long[] v = en.getValue();
            if (v[0] > 0L || v[1] > 0L) out.add(new PlaySummary(en.getKey(), v[0], (int) v[1], v[2]));
        }
        out.sort((a, b) -> {
            int c = Long.compare(b.totalMs, a.totalMs);
            if (c != 0) return c;
            c = Integer.compare(b.launches, a.launches);
            return c != 0 ? c : Long.compare(b.lastAt, a.lastAt);
        });
        return out.size() > limit ? out.subList(0, limit) : out;
    }

    /** Recent completed away sessions (>= 1 minute), newest first. */
    public List<Event> recentSessions(int limit) {
        List<Event> out = new ArrayList<>();
        for (int i = events.size() - 1; i >= 0 && out.size() < limit; i--) {
            Event e = events.get(i);
            if ("nova-away".equals(e.source) && e.durationMs >= 60_000L && e.durationMs <= MAX_SINGLE_SESSION_MS) {
                out.add(e);
            }
        }
        return out;
    }

    public static String formatPlayTime(long ms) {
        if (ms <= 0L) return "0m";
        if (ms < 60_000L) return "< 1m";
        long mins = Math.round(ms / 60_000.0);
        if (mins < 60L) return mins + "m";
        long h = mins / 60L;
        long m = mins % 60L;
        return m == 0L ? (h + "h") : (h + "h " + m + "m");
    }

    /**
     * Import Pegasus launches exported as TSV "path \t startEpochSeconds \t durationSeconds"
     * (the duration is read but not kept; see the class comment).
     * Paths are matched to editions through the catalogue's file field; unmatched paths are
     * counted and left out. Returns {imported, unmatched}. Importing twice adds nothing new.
     */
    public int[] importPegasus(List<String[]> plays, Catalogue catalogue) throws IOException {
        Map<String, String> byPath = new HashMap<>();
        for (Catalogue.Game g : catalogue.games) if (!g.file().isEmpty()) byPath.put(g.file(), g.editionId());
        Set<String> have = new java.util.HashSet<>();
        for (Event e : events) if ("pegasus-launch".equals(e.source)) have.add(e.at + "|" + e.edition);
        int imported = 0, unmatched = 0;
        for (String[] p : plays) {
            String edition = byPath.get(p[0]);
            if (edition == null || edition.isEmpty()) { unmatched++; continue; }
            long at = Long.parseLong(p[1]) * 1000;
            Long.parseLong(p[2]); // still validated, so a malformed row is refused rather than half-read
            if (have.add(at + "|" + edition)) {
                append(at, edition, "pegasus-launch", -1);
                imported++;
            }
        }
        events.sort((x, y) -> Long.compare(x.at, y.at));
        return new int[] {imported, unmatched};
    }
}
