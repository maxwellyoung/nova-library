package info.maxwellyoung.nova;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * DroidDeck's "Frontend files" switch keeps one small file per installed game in a folder, next to an inventory
 * it owns. Koma reads that inventory, so a PC game is offered Play only when DroidDeck itself says it is installed;
 * the same kind of file written by another app is ignored. Pure Java, tested on the Mac.
 */
public final class DroidDeck {
    public static final String PKG = "com.droiddeck.launcher";
    public static final String ROUTE = "DroidDeck";
    /** Folder Koma suggests, under ROMs/. Any folder directly under ROMs/ works. */
    public static final String FOLDER = "droiddeck";
    static final String INVENTORY = ".droiddeck-sync.json";
    private static final String FORMAT = "droiddeck-game-files-v1";
    private static final long MAX_INVENTORY = 4L * 1024 * 1024;

    public static final class Volume {
        public final String name;
        public final long free, total;

        public Volume(String name, long free, long total) {
            this.name = name;
            this.free = free;
            this.total = total;
        }

        public float used() { return total <= 0 ? 0f : Math.max(0f, Math.min(1f, 1f - free / (float) total)); }

        public String label() { return gb(free) + " free of " + gb(total); }

        private static String gb(long bytes) { return Math.round(bytes / 1_000_000_000.0) + " GB"; }
    }

    private DroidDeck() {}

    /** The Steam app id in an edition id such as "steam:620", or 0. */
    public static long steamId(String editionId) {
        if (editionId == null || !editionId.matches("steam:[1-9][0-9]{0,9}")) return 0L;
        return Long.parseLong(editionId.substring(6));
    }

    public static boolean isRoute(Catalogue.Game g) { return g != null && "true".equals(g.get("x-droiddeck")); }

    /** Catalogue text for every game DroidDeck has listed under these ROM folders. */
    public static String entries(List<File> romRoots, Predicate<String> isInstalled, Predicate<String> volumeMounted) {
        StringBuilder md = new StringBuilder();
        if (romRoots == null || !isInstalled.test(PKG)) return md.toString();
        Set<String> seen = new HashSet<>();
        for (File root : romRoots) {
            File[] dirs = root == null ? null : root.listFiles(File::isDirectory);
            if (dirs == null) continue;
            Arrays.sort(dirs, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
            for (File dir : dirs) append(md, dir, seen, volumeMounted);
        }
        return md.toString();
    }

    private static void append(StringBuilder md, File dir, Set<String> seen, Predicate<String> volumeMounted) {
        File inv = new File(dir, INVENTORY);
        if (!inv.isFile() || inv.length() > MAX_INVENTORY) return;
        Map<String, Object> games, libraries;
        try {
            Map<String, Object> rec = Json.obj(Json.parse(new String(Files.readAllBytes(inv.toPath()), StandardCharsets.UTF_8)));
            if (!FORMAT.equals(Json.str(rec, "format"))) return;
            games = Json.obj(rec.get("games"));
            libraries = rec.get("libraries") instanceof Map ? Json.obj(rec.get("libraries")) : new java.util.HashMap<>();
        } catch (IOException | IllegalArgumentException e) {
            return; // half-written or unknown: the next load reads it again
        }
        List<String> names = new ArrayList<>(games.keySet());
        names.sort(String::compareToIgnoreCase);
        for (String name : names) {
            String id = Json.str(games, name);
            int dot = name.lastIndexOf('.');
            File file = new File(dir, name);
            if (dot <= 0 || name.indexOf('/') >= 0 || !id.matches("[1-9][0-9]{0,19}") || !file.isFile()) continue;
            String source = source(name.substring(dot + 1));
            if (source == null || !seen.add(source + ":" + id)) continue;
            boolean steam = source.equals("STEAM") && id.length() <= 10 && Long.parseLong(id) <= 0xFFFFFFFFL;
            String volume = volumeOf(Json.str(libraries, name));
            boolean here = volume.isEmpty() || volumeMounted.test(volume);
            md.append("game: ").append(title(name.substring(0, dot), id)).append('\n');
            md.append("file: ").append(file.getAbsolutePath()).append('\n');
            md.append("x-edition-id: ").append(steam ? "steam:" : "droiddeck:").append(id).append('\n');
            md.append("x-system-id: pc\nx-system-name: PC\nx-droiddeck: true\n");
            md.append("x-storage: ").append(volume.isEmpty() ? "Internal" : "microSD").append('\n');
            md.append("x-launchable: ").append(here).append('\n');
            if (!here) md.append("x-unavailable: On a microSD card that isn't in\n");
            md.append("x-route-label: ").append(ROUTE).append('\n');
            md.append("launch: am start -n ").append(PKG).append("/.FrontEndActivity -a ").append(PKG)
                .append(".LAUNCH_GAME --es app_id ").append(id).append(" --es game_source ").append(source).append("\n\n");
        }
    }

    private static String source(String ext) {
        switch (ext.toLowerCase(Locale.ROOT)) {
            case "steam": return "STEAM";
            case "pcgame": return "CUSTOM_GAME";
            case "epic": case "gog": case "amazon": case "xbox": case "ubisoft": case "ea": case "rockstar":
            case "battlenet": case "itch": case "gamejolt": return ext.toUpperCase(Locale.ROOT);
            default: return null;
        }
    }

    /** DroidDeck swaps characters a filename can't hold for "_" and adds " (id)" to duplicates. Undo what is certain. */
    static String title(String base, String id) {
        String t = base.endsWith(" (" + id + ")") ? base.substring(0, base.length() - id.length() - 3) : base;
        return t.replace("_ ", ": ").replaceAll("[\\r\\n]+", " ").trim();
    }

    /** "399A-C000" for a path on removable storage, "" for internal. */
    public static String volumeOf(String path) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^/(?:storage|mnt/media_rw)/([^/]+)").matcher(path);
        if (!m.find() || m.group(1).equals("emulated") || m.group(1).equals("self")) return "";
        return m.group(1);
    }
}
