package info.maxwellyoung.nova;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Everything you keep by hand: favourites, Home pins, Your rotation and named shelves. It follows
 * the Nova theme's rules (docs/ROTATION.md, docs/DISCOVERY-SHELVES.md): rotation holds at most 12
 * editions, up to 8 shelves of 24, unique names (ignoring case) of at most 40 characters, a shelf
 * is deleted only when empty, nothing is displaced at a limit, and an edition that leaves the
 * catalogue keeps its place and last title. An unreadable file is reported and never replaced.
 *
 * Stored as one versioned TSV file:
 *   nova-shelves \t 1 \t <next shelf serial>
 *   F \t edition \t title              favourite
 *   P \t edition \t title              pinned to Home
 *   R \t edition \t title              rotation member, in order
 *   S \t id \t kind \t name            shelf, in order
 *   M \t shelfId \t edition \t title   shelf member, in order
 */
public final class Shelves {
    public static final int ROTATION_LIMIT = 12, SHELF_LIMIT = 8, SHELF_SIZE = 24, NAME_LIMIT = 40;

    public static final class Entry {
        public final String edition, title;

        Entry(String edition, String title) {
            this.edition = edition;
            this.title = title;
        }
    }

    public static final class Shelf {
        public final String id;
        public String name, kind;
        public final List<Entry> members = new ArrayList<>();

        Shelf(String id, String kind, String name) {
            this.id = id;
            this.kind = kind;
            this.name = name;
        }
    }

    public final List<Entry> favourites = new ArrayList<>(), pins = new ArrayList<>(), rotation = new ArrayList<>();
    public final List<Shelf> shelves = new ArrayList<>();
    private final File file;
    private int serial = 1;
    /** Non-null when the file exists but can't be trusted; editing is then refused. */
    public String unreadable;

    public Shelves(File file) {
        this.file = file;
        load();
    }

    private void load() {
        if (file == null || !file.exists()) return;
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty() || !lines.get(0).startsWith("nova-shelves\t")) throw new IOException("not a Nova shelves file");
            String[] h = lines.get(0).split("\t");
            if (h.length < 3 || !h[1].equals("1")) throw new IOException("unknown shelves version " + (h.length > 1 ? h[1] : "?"));
            serial = Integer.parseInt(h[2]);
            for (int i = 1; i < lines.size(); i++) {
                String[] p = lines.get(i).split("\t", -1);
                switch (p[0]) {
                    case "F": favourites.add(new Entry(p[1], p[2])); break;
                    case "P": pins.add(new Entry(p[1], p[2])); break;
                    case "R": rotation.add(new Entry(p[1], p[2])); break;
                    case "S": shelves.add(new Shelf(p[1], p[2], p[3])); break;
                    case "M": {
                        Shelf s = shelf(p[1]);
                        if (s == null) throw new IOException("member of unknown shelf " + p[1]);
                        s.members.add(new Entry(p[2], p[3]));
                        break;
                    }
                    default: throw new IOException("unknown line type " + p[0]);
                }
            }
        } catch (IOException | RuntimeException e) {
            favourites.clear();
            pins.clear();
            rotation.clear();
            shelves.clear();
            unreadable = "Your shelves file couldn't be read (" + e.getMessage() + "). It was left untouched; editing is off.";
        }
    }

    public Shelf shelf(String id) {
        for (Shelf s : shelves) if (s.id.equals(id)) return s;
        return null;
    }

    private static int indexOf(List<Entry> list, String edition) {
        for (int i = 0; i < list.size(); i++) if (list.get(i).edition.equals(edition)) return i;
        return -1;
    }

    public boolean isFavourite(String edition) { return indexOf(favourites, edition) >= 0; }
    public boolean isPinned(String edition) { return indexOf(pins, edition) >= 0; }
    public boolean inRotation(String edition) { return indexOf(rotation, edition) >= 0; }
    public boolean onShelf(Shelf s, String edition) { return indexOf(s.members, edition) >= 0; }

    /** All edits return null on success or the reason nothing changed. */
    private String guard(String edition) {
        if (unreadable != null) return unreadable;
        if (edition == null || edition.isEmpty()) return "This entry has no stable edition id, so it can't be kept.";
        return null;
    }

    private static String clean(String title) {
        String t = title == null ? "" : title.replaceAll("[\\t\\r\\n]+", " ").trim();
        return t.length() > 160 ? t.substring(0, 160) : t;
    }

    private String toggle(List<Entry> list, String edition, String title, int limit, String full) throws IOException {
        String why = guard(edition);
        if (why != null) return why;
        int i = indexOf(list, edition);
        Entry removed = null;
        if (i >= 0) {
            removed = list.remove(i);
        } else if (list.size() >= limit) {
            return full;
        } else {
            list.add(new Entry(edition, clean(title)));
        }
        try {
            save();
        } catch (IOException e) {
            if (removed != null) list.add(i, removed);
            else list.remove(list.size() - 1);
            throw e;
        }
        return null;
    }

    public String toggleFavourite(String edition, String title) throws IOException {
        return toggle(favourites, edition, title, Integer.MAX_VALUE, null);
    }

    /** Atomically removes every edition in removeIds (or adds canonicalEdition when add is true) in one save. */
    public String setFavouriteSet(List<String> removeIds, String addEdition, String title, boolean add) throws IOException {
        if (add) return toggleFavourite(addEdition, title);
        if (unreadable != null) return unreadable;
        List<Entry> prev = new ArrayList<>(favourites);
        boolean changed = false;
        for (int i = favourites.size() - 1; i >= 0; i--) {
            if (removeIds.contains(favourites.get(i).edition)) {
                favourites.remove(i);
                changed = true;
            }
        }
        if (!changed) return null;
        try {
            save();
        } catch (IOException e) {
            favourites.clear();
            favourites.addAll(prev);
            throw e;
        }
        return null;
    }

    public String togglePin(String edition, String title) throws IOException {
        return toggle(pins, edition, title, 12, "Home holds 12 pins. Unpin one first.");
    }

    public String toggleRotation(String edition, String title) throws IOException {
        return toggle(rotation, edition, title, ROTATION_LIMIT, "Your rotation holds 12. Remove one first; nothing is pushed out.");
    }

    public String toggleOnShelf(Shelf s, String edition, String title) throws IOException {
        return toggle(s.members, edition, title, SHELF_SIZE, "\"" + s.name + "\" holds 24. Remove one first.");
    }

    public static String normaliseName(String name) {
        return name == null ? "" : name.trim().replaceAll("\\s+", " ");
    }

    private String nameProblem(String name, Shelf except) {
        if (name.isEmpty()) return "A shelf needs a name.";
        if (name.length() > NAME_LIMIT) return "Shelf names are at most 40 characters.";
        if (name.contains("\t")) return "Shelf names can't contain tabs.";
        for (Shelf s : shelves)
            if (s != except && s.name.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) return "You already have a shelf called \"" + s.name + "\".";
        return null;
    }

    /** Creates a shelf holding this edition, in one write. */
    public String newShelf(String name, String edition, String title) throws IOException {
        String why = guard(edition);
        if (why != null) return why;
        name = normaliseName(name);
        if ((why = nameProblem(name, null)) != null) return why;
        if (shelves.size() >= SHELF_LIMIT) return "You can keep 8 shelves. Empty and delete one first.";
        int prevSerial = serial;
        Shelf s = new Shelf("shelf:" + serial++, "feeling", name);
        s.members.add(new Entry(edition, clean(title)));
        shelves.add(s);
        try {
            save();
        } catch (IOException e) {
            shelves.remove(s);
            serial = prevSerial;
            throw e;
        }
        return null;
    }

    public String rename(Shelf s, String name) throws IOException {
        if (unreadable != null) return unreadable;
        name = normaliseName(name);
        String why = nameProblem(name, s);
        if (why != null) return why;
        String prev = s.name;
        s.name = name;
        try {
            save();
        } catch (IOException e) {
            s.name = prev;
            throw e;
        }
        return null;
    }

    public String toggleKind(Shelf s) throws IOException {
        if (unreadable != null) return unreadable;
        String prev = s.kind;
        s.kind = "feeling".equals(s.kind) ? "purpose" : "feeling";
        try {
            save();
        } catch (IOException e) {
            s.kind = prev;
            throw e;
        }
        return null;
    }

    public String deleteShelf(Shelf s) throws IOException {
        if (unreadable != null) return unreadable;
        if (!s.members.isEmpty()) return "Only an empty shelf can be deleted. Remove its games first.";
        int idx = shelves.indexOf(s);
        if (idx < 0) return null;
        shelves.remove(idx);
        try {
            save();
        } catch (IOException e) {
            shelves.add(idx, s);
            throw e;
        }
        return null;
    }

    /** Moves item i of a list by delta (-1 earlier, +1 later). */
    public <T> String move(List<T> list, int i, int delta) throws IOException {
        if (unreadable != null) return unreadable;
        int j = i + delta;
        if (i < 0 || i >= list.size() || j < 0 || j >= list.size()) return null;
        T t = list.remove(i);
        list.add(j, t);
        try {
            save();
        } catch (IOException e) {
            list.remove(j);
            list.add(i, t);
            throw e;
        }
        return null;
    }

    private void save() throws IOException {
        StringBuilder b = new StringBuilder("nova-shelves\t1\t" + serial + "\n");
        for (Entry e : favourites) b.append("F\t").append(e.edition).append('\t').append(e.title).append('\n');
        for (Entry e : pins) b.append("P\t").append(e.edition).append('\t').append(e.title).append('\n');
        for (Entry e : rotation) b.append("R\t").append(e.edition).append('\t').append(e.title).append('\n');
        for (Shelf s : shelves) b.append("S\t").append(s.id).append('\t').append(s.kind).append('\t').append(s.name).append('\n');
        for (Shelf s : shelves)
            for (Entry e : s.members) b.append("M\t").append(s.id).append('\t').append(e.edition).append('\t').append(e.title).append('\n');
        File parent = file.getParentFile();
        if (parent != null) parent.mkdirs();
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp);
             Writer w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(b.toString());
            w.flush();
            fos.getFD().sync();
        }
        if (!tmp.renameTo(file)) throw new IOException("couldn't replace " + file.getName());
    }

    /** One-time seed from the old pins.txt (edition per line), only when nothing is kept yet. */
    public void seedPins(List<String> editions, java.util.function.Function<String, String> titleOf) throws IOException {
        if (unreadable != null || file.exists() || editions.isEmpty()) return;
        List<Entry> prev = new ArrayList<>(pins);
        for (String e : editions) if (indexOf(pins, e) < 0) pins.add(new Entry(e, clean(titleOf.apply(e))));
        try {
            save();
        } catch (IOException e) {
            pins.clear();
            pins.addAll(prev);
            throw e;
        }
    }
}
