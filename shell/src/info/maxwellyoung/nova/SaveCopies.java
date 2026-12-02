package info.maxwellyoung.nova;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Read-only view of an exported save-copy bundle (docs/SAVE-COPIES.md): catalogue.json plus
 * archives/<sha256>.nvs. It lists an edition's copies and can recheck one archive's bytes against
 * the index. It never restores, deletes, renames or writes anything. A matching checksum means the
 * stored bytes are intact, not that the game can load them.
 */
public final class SaveCopies {
    public static final class Copy {
        public String checkpointId, name, capturedAt, addedAt, sha256, editionId, kind, recipeId, runtime;
        public long bytes, payloadBytes, files;
        public boolean pinned;
    }

    public final List<Copy> copies;
    public final String unavailable; // why the bundle can't be listed, or null
    private final File dir;

    private SaveCopies(File dir, List<Copy> copies, String unavailable) {
        this.dir = dir;
        this.copies = copies;
        this.unavailable = unavailable;
    }

    public static SaveCopies open(File dir) {
        File index = new File(dir, "catalogue.json");
        if (!index.isFile()) return new SaveCopies(dir, Collections.emptyList(), "No save copies have been delivered to this device.");
        try {
            if (index.length() > 256 * 1024) throw new IOException("index is larger than 256 KiB");
            Map<String, Object> root = Json.obj(Json.parse(new String(Files.readAllBytes(index.toPath()), StandardCharsets.UTF_8)));
            if (Json.num(root, "schemaVersion") != 1) throw new IOException("unknown schema " + root.get("schemaVersion"));
            List<Copy> out = new ArrayList<>();
            for (Object o : Json.arr(root.get("entries"))) {
                Map<String, Object> e = Json.obj(o);
                Map<String, Object> id = Json.obj(e.get("identity"));
                Map<String, Object> rt = Json.obj(id.get("runtime"));
                Copy c = new Copy();
                c.checkpointId = Json.str(e, "checkpointId");
                c.name = Json.str(e, "name");
                c.capturedAt = Json.str(e, "capturedAt");
                c.addedAt = Json.str(e, "addedAt");
                c.sha256 = Json.str(e, "sha256");
                c.bytes = Json.num(e, "bytes");
                c.payloadBytes = Json.num(e, "payloadBytes");
                c.files = Json.num(e, "files");
                c.pinned = Boolean.TRUE.equals(e.get("pinned"));
                c.editionId = Json.str(id, "editionId");
                c.kind = Json.str(id, "kind");
                c.recipeId = Json.str(id, "recipeId");
                c.runtime = (Json.str(rt, "name") + " " + Json.str(rt, "version") + " " + Json.str(rt, "core")).trim();
                if (!c.sha256.matches("[0-9a-f]{64}") || c.bytes < 0 || c.editionId.isEmpty())
                    throw new IOException("an entry has no valid checksum, size or edition");
                out.add(c);
            }
            out.sort((a, b) -> b.capturedAt.compareTo(a.capturedAt));
            return new SaveCopies(dir, Collections.unmodifiableList(out), null);
        } catch (IOException | RuntimeException e) {
            return new SaveCopies(dir, Collections.emptyList(), "The save-copy index couldn't be read: " + e.getMessage());
        }
    }

    public List<Copy> forEdition(String edition) {
        List<Copy> out = new ArrayList<>();
        for (Copy c : copies) if (c.editionId.equals(edition)) out.add(c);
        return out;
    }

    /** Rehash one archive. Returns null when it matches the index, else what is wrong. */
    public String check(Copy c) {
        File f = new File(new File(dir, "archives"), c.sha256 + ".nvs");
        if (!f.isFile()) return "Missing: the archive isn't in the bundle.";
        if (f.length() != c.bytes) return "Changed: the archive is " + f.length() + " bytes, the index says " + c.bytes + ".";
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b));
            return hex.toString().equals(c.sha256) ? null : "Changed: the archive's checksum differs from the index.";
        } catch (IOException | NoSuchAlgorithmException e) {
            return "Couldn't read the archive: " + e.getMessage();
        }
    }
}
