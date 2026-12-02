package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Atomic Park-to-Mac manifest (parked.tsv). Lets the handheld mark large ISOs to offload onto the
 * host Mac vault (WANT_PARK) or remember archived titles (ARCHIVED) while keeping box art,
 * stopping notes, and saves intact. Pure Java; writes temp + fsync + atomic rename.
 */
public final class Parked {
    public static final String WANT_PARK = "WANT_PARK";
    public static final String ARCHIVED = "ARCHIVED";

    public static final class Item {
        public final String editionId;
        public final String filePath;
        public final String title;
        public final long bytes;
        public final String state;

        public Item(String editionId, String filePath, String title, long bytes, String state) {
            this.editionId = editionId;
            this.filePath = filePath;
            this.title = title;
            this.bytes = Math.max(0L, bytes);
            this.state = state;
        }
    }

    private final File file;
    private final Map<String, Item> items = new LinkedHashMap<>();

    public Parked(File file) {
        this.file = file;
        reload();
    }

    public synchronized void reload() {
        items.clear();
        if (file == null || !file.isFile()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                long sz = 0L;
                try { sz = Long.parseLong(p[3]); } catch (NumberFormatException ignored) {}
                String st = ARCHIVED.equals(p[4]) ? ARCHIVED : WANT_PARK;
                items.put(p[0], new Item(p[0], p[1], p[2], sz, st));
            }
        } catch (IOException ignored) {
            // Missing or unreadable manifest starts empty rather than crashing home.
        }
    }

    public synchronized Item get(String editionId) {
        return editionId == null ? null : items.get(editionId);
    }

    public synchronized String stateOf(String editionId) {
        Item it = get(editionId);
        return it == null ? null : it.state;
    }

    public synchronized List<Item> all() {
        return new ArrayList<>(items.values());
    }

    public synchronized int countByState(String state) {
        int n = 0;
        for (Item it : items.values()) if (state.equals(it.state)) n++;
        return n;
    }

    public synchronized boolean toggleWantPark(String editionId, String filePath, String title, long bytes) throws IOException {
        if (editionId == null || editionId.isEmpty()) return false;
        Item prev = items.get(editionId);
        boolean nowQueued;
        if (prev != null && WANT_PARK.equals(prev.state)) {
            items.remove(editionId);
            nowQueued = false;
        } else {
            items.put(editionId, new Item(editionId, clean(filePath), clean(title), bytes, WANT_PARK));
            nowQueued = true;
        }
        try {
            writeAtomic();
        } catch (IOException e) {
            // Roll back in-memory state on IO failure.
            if (prev == null) items.remove(editionId);
            else items.put(editionId, prev);
            throw e;
        }
        return nowQueued;
    }

    private void writeAtomic() throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("cannot create directory " + parent);
        }
        File tmp = new File(file.getPath() + ".tmp");
        StringBuilder sb = new StringBuilder("# edition_id\tfile_path\ttitle\tbytes\tstate\n");
        for (Item it : items.values()) {
            sb.append(clean(it.editionId)).append('\t')
              .append(clean(it.filePath)).append('\t')
              .append(clean(it.title)).append('\t')
              .append(it.bytes).append('\t')
              .append(it.state).append('\n');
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

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim();
    }
}
