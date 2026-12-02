package info.maxwellyoung.nova;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Local stopping notes, one notebook per exact edition (docs/STOPPING-NOTES.md): written text with
 * a time, newest first. The newest note that isn't cleared is the stopping note Home shows.
 * Clearing is reversible and never deletes text. Nothing is inferred from play time and nothing is
 * sent anywhere.
 *
 * Stored as notes/<sha256(edition)>.tsv: header "nova-notes \t 1 \t edition", then
 * "at \t active|cleared \t text" with \n, \t and \\ escaped.
 */
public final class Notebook {
    public static final int TEXT_LIMIT = 400;

    public static final class Note {
        public final long at;
        public boolean cleared;
        public final String text;

        Note(long at, boolean cleared, String text) {
            this.at = at;
            this.cleared = cleared;
            this.text = text;
        }
    }

    public final String edition;
    public final List<Note> notes = new ArrayList<>(); // newest first
    public String unreadable;
    private final File file;

    public Notebook(File dir, String edition) {
        this.edition = edition;
        this.file = new File(dir, sha(edition) + ".tsv");
        if (!file.exists()) return;
        try {
            List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
            String[] h = lines.isEmpty() ? new String[0] : lines.get(0).split("\t", -1);
            if (h.length != 3 || !h[0].equals("nova-notes") || !h[1].equals("1")) throw new IOException("not a version 1 notebook");
            if (!unescape(h[2]).equals(edition)) throw new IOException("belongs to another edition");
            for (int i = 1; i < lines.size(); i++) {
                String[] p = lines.get(i).split("\t", -1);
                if (p.length != 3) throw new IOException("damaged line " + (i + 1));
                notes.add(new Note(Long.parseLong(p[0]), "cleared".equals(p[1]), unescape(p[2])));
            }
            notes.sort((a, b) -> Long.compare(b.at, a.at));
        } catch (IOException | RuntimeException e) {
            notes.clear();
            unreadable = "This game's notebook couldn't be read (" + e.getMessage() + "). It was left untouched; writing is off.";
        }
    }

    /** The stopping note: newest note that isn't cleared, or null. */
    public Note stopping() {
        for (Note n : notes) if (!n.cleared) return n;
        return null;
    }

    public String add(String text, long now) throws IOException {
        if (unreadable != null) return unreadable;
        if (edition == null || edition.isEmpty() || edition.startsWith("untagged:")) return "This entry has no stable edition id, so notes can't follow it.";
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) return "An empty note wasn't saved.";
        if (t.length() > TEXT_LIMIT) return "Notes are at most 400 characters.";
        notes.add(0, new Note(now, false, t));
        try {
            save();
        } catch (IOException e) {
            notes.remove(0);
            throw e;
        }
        return null;
    }

    /** Clear or restore; the text is always kept. */
    public String toggleCleared(Note n) throws IOException {
        if (unreadable != null) return unreadable;
        n.cleared = !n.cleared;
        try {
            save();
        } catch (IOException e) {
            n.cleared = !n.cleared;
            throw e;
        }
        return null;
    }

    private void save() throws IOException {
        StringBuilder b = new StringBuilder("nova-notes\t1\t" + escape(edition) + "\n");
        for (Note n : notes) b.append(n.at).append('\t').append(n.cleared ? "cleared" : "active").append('\t').append(escape(n.text)).append('\n');
        file.getParentFile().mkdirs();
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp);
             Writer w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(b.toString());
            w.flush();
            fos.getFD().sync();
        }
        if (!tmp.renameTo(file)) throw new IOException("couldn't replace the notebook file");
    }

    static String escape(String s) { return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n"); }

    static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char d = s.charAt(++i);
                b.append(d == 'n' ? '\n' : d == 't' ? '\t' : d);
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    static String sha(String s) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))) hex.append(String.format("%02x", x));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
