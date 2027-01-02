package info.maxwellyoung.nova;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a Pegasus metadata file (the same personal-library/metadata.txt the Pegasus build uses),
 * so the native shell and the old frontend share one catalogue during the move.
 *
 * Format: "key: value" lines; a line starting with whitespace continues the previous value
 * (a lone "." is an empty line). "game:" starts an entry; "collection:" and its keys are skipped.
 * Pure Java with no Android types, so it is tested on the Mac.
 */
public final class Catalogue {
    public static final class Game {
        public final Map<String, String> fields = new LinkedHashMap<>();
        public String title = "";

        /** Keys are case-insensitive, as in Pegasus; they are stored lowercased. */
        public String get(String key) {
            String v = fields.get(key.toLowerCase(Locale.ROOT));
            return v == null ? "" : v;
        }

        public String editionId() { return get("x-edition-id"); }
        public String systemId() { return get("x-system-id"); }
        public String systemName() { return get("x-system-name").isEmpty() ? systemId() : get("x-system-name"); }
        public String file() { return get("file"); }
        public String launch() { return get("launch"); }
        public String routeLabel() { return get("x-route-label"); }
        public String appPackage() { return get("x-app-package"); }
        public String boxArt() { return get("assets.boxFront"); }
        public boolean home() { return "true".equals(get("x-home")); }
        public boolean declaredLaunchable() { return "true".equals(get("x-launchable")); }
        public boolean isApp() { return "androidapps".equals(systemId()) || "emulators".equals(systemId()); }

        public int homeOrder() {
            try { return Integer.parseInt(get("x-home-order")); } catch (NumberFormatException e) { return Integer.MAX_VALUE; }
        }

        /** Explicitly tagged multi-disc set (x-disc-set-id), or "" for a single entry. */
        public String discSet() { return get("x-disc-set-id"); }

        private static final java.util.regex.Pattern DISC_TAG = java.util.regex.Pattern.compile("\\(Disc (\\d+)\\)");

        /** Disc number from x-disc-number or the "(Disc N)" title tag, or 0 when untagged. */
        public int discNumber() {
            try { return Integer.parseInt(get("x-disc-number")); } catch (NumberFormatException ignored) { /* fall back to the title */ }
            java.util.regex.Matcher m = DISC_TAG.matcher(title);
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        }

        /** What notes and "you just came back" follow: the disc set when there is one, else the edition. */
        public String noteKey() { return discSet().isEmpty() ? editionId() : "set:" + discSet(); }

        /** Title for the whole set: the set name, prettified, or this disc's title. */
        public String setTitle() {
            if (discSet().isEmpty() || get("x-disc-set-name").isEmpty()) return displayTitle();
            return pretty(get("x-disc-set-name")).replaceAll("(\\s*\\([^()]*\\))+$", "");
        }

        /** Display title: No-Intro "Legend of Zelda, The - X" becomes "The Legend of Zelda: X". */
        public String displayTitle() { return pretty(title); }
    }

    public final List<Game> games;
    public final List<String> warnings;

    private Catalogue(List<Game> games, List<String> warnings) {
        this.games = Collections.unmodifiableList(games);
        this.warnings = Collections.unmodifiableList(warnings);
    }

    public static Catalogue read(File file) throws IOException {
        try (Reader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            return parse(r);
        }
    }

    public static Catalogue parse(String text) {
        try {
            return parse(new StringReader(text));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Catalogue parse(Reader reader) throws IOException {
        List<Game> games = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        BufferedReader in = new BufferedReader(reader);
        Game cur = null;
        boolean inCollection = false;
        String lastKey = null;
        String line;
        int n = 0;
        while ((line = in.readLine()) != null) {
            n++;
            if (line.startsWith("#")) continue;
            if (line.isEmpty()) { lastKey = null; continue; }
            if (Character.isWhitespace(line.charAt(0))) {
                String part = line.trim();
                if (lastKey == null) continue;
                Map<String, String> target = cur != null && !inCollection ? cur.fields : null;
                if (target == null) continue;
                String prev = target.get(lastKey);
                String add = ".".equals(part) ? "" : part;
                target.put(lastKey, prev == null || prev.isEmpty() ? add : prev + "\n" + add);
                continue;
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                warnings.add("line " + n + ": not a key");
                continue;
            }
            String key = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            lastKey = key;
            if (key.equals("collection")) {
                inCollection = true;
                cur = null;
                continue;
            }
            if (key.equals("game")) {
                inCollection = false;
                cur = new Game();
                cur.title = value;
                games.add(cur);
                lastKey = null;
                continue;
            }
            if (inCollection || cur == null) continue;
            if (key.equals("files")) key = "file"; // Pegasus accepts both
            cur.fields.put(key, value);
        }
        for (Game g : games) {
            if (g.editionId().isEmpty()) warnings.add("'" + g.title + "' has no x-edition-id; history cannot follow it");
        }
        return new Catalogue(games, warnings);
    }

    /**
     * Merges newly auto-scanned ROMs into a curated Pegasus/Nova catalogue without duplicating
     * existing entries or disturbing the curated Home shelf order.
     */
    public static Catalogue merge(Catalogue curated, Catalogue scanned) {
        if (curated == null) return scanned == null ? new Catalogue(Collections.emptyList(), Collections.emptyList()) : scanned;
        if (scanned == null || scanned.games.isEmpty()) return curated;
        java.util.Set<String> seenPath = new java.util.HashSet<>();
        java.util.Set<String> seenSysFile = new java.util.HashSet<>();
        for (Game g : curated.games) {
            String p = normalizeFileKey(g.file());
            if (!p.isEmpty()) {
                seenPath.add(p);
                int slash = p.lastIndexOf('/');
                String base = slash >= 0 ? p.substring(slash + 1) : p;
                seenSysFile.add(g.systemId().toLowerCase(Locale.ROOT) + "|" + base);
            }
        }
        List<Game> merged = new ArrayList<>(curated.games);
        Map<String, Integer> byEdition = new java.util.HashMap<>();
        for (int i = 0; i < merged.size(); i++) byEdition.put(merged.get(i).editionId(), i);
        boolean overlaid = false;
        for (Game g : scanned.games) {
            Integer at = DroidDeck.isRoute(g) ? byEdition.get(g.editionId()) : null;
            if (at != null) {
                // The same Steam game: keep the curated title, art and notes; take how and whether it starts from DroidDeck.
                Game own = merged.get(at);
                if (own.declaredLaunchable()) continue;
                Game both = new Game();
                both.title = own.title;
                both.fields.putAll(own.fields);
                for (String k : new String[] {"file", "launch", "x-launchable", "x-route-label", "x-droiddeck", "x-storage", "x-unavailable"})
                    if (!g.get(k).isEmpty()) both.fields.put(k, g.get(k));
                merged.set(at, both);
                overlaid = true;
                continue;
            }
            String p = normalizeFileKey(g.file());
            int slash = p.lastIndexOf('/');
            String base = slash >= 0 ? p.substring(slash + 1) : p;
            String sysFile = g.systemId().toLowerCase(Locale.ROOT) + "|" + base;
            if (!p.isEmpty() && (seenPath.contains(p) || seenSysFile.contains(sysFile))) continue;
            Game copy = new Game();
            copy.title = g.title;
            copy.fields.putAll(g.fields);
            copy.fields.remove("x-home");
            copy.fields.remove("x-home-order");
            merged.add(copy);
            if (!p.isEmpty()) {
                seenPath.add(p);
                seenSysFile.add(sysFile);
            }
        }
        if (!overlaid && merged.size() == curated.games.size()) return curated;
        return new Catalogue(merged, curated.warnings);
    }

    private static String normalizeFileKey(String path) {
        if (path == null) return "";
        String p = path.trim();
        int nl = p.indexOf('\n');
        if (nl >= 0) p = p.substring(0, nl).trim();
        if (p.startsWith("/sdcard/")) p = "/storage/emulated/0/" + p.substring("/sdcard/".length());
        else if (p.startsWith("/storage/self/primary/")) p = "/storage/emulated/0/" + p.substring("/storage/self/primary/".length());
        else if (p.startsWith("/mnt/sdcard/")) p = "/storage/emulated/0/" + p.substring("/mnt/sdcard/".length());
        return p.toLowerCase(Locale.ROOT);
    }

    private static final java.util.regex.Pattern TRAILING_ROM_EXT = java.util.regex.Pattern.compile("(?i)\\.(nkit|iso|ciso|rvz|chd|pbp|sfc|smc|z64|v64|n64|nds|gba|gbc|gb|nes)$");
    private static final java.util.regex.Pattern NOISE_PAREN = java.util.regex.Pattern.compile(
        "(?i)\\s*\\((usa|eu|europe|japan|jp|world|canada|usa,\\s*canada|en|fr|de|es|it|rev\\s*[0-9a-z]+|v[0-9.]+|19[89]\\d|20[0-2]\\d|racing|adventure|action|rpg|puzzle|sports|gamecube|ps2|ps1|psx|snes|n64|nds|gba|gbc|dreamcast)\\)$");

    public static String pretty(String title) {
        String cleaned = title == null ? "" : title.trim();
        // Strip accidental trailing ROM extensions (e.g. ".nkit") and trailing region/year/genre filename tags
        // while keeping meaningful tags such as "(Disc 1)".
        String prev;
        do {
            prev = cleaned;
            cleaned = TRAILING_ROM_EXT.matcher(cleaned).replaceAll("").trim();
            cleaned = NOISE_PAREN.matcher(cleaned).replaceAll("").trim();
        } while (!cleaned.equals(prev));
        if (cleaned.isEmpty()) cleaned = title == null ? "" : title;

        String head = cleaned, tail = null;
        int dash = cleaned.indexOf(" - ");
        if (dash >= 0) {
            head = cleaned.substring(0, dash);
            tail = cleaned.substring(dash + 3);
        }
        for (String art : new String[] {"The", "A", "An"}) {
            if (head.endsWith(", " + art)) {
                head = art + " " + head.substring(0, head.length() - art.length() - 2);
                break;
            }
        }
        String out = tail == null ? head : head + ": " + tail;
        return out.replace(" : ", ": ");
    }

    /** Session pace classification for Roulette filtering: 1 = quick hit (~10m), 2 = deep campaign, 0 = either. */
    public static int sessionPace(Game g) {
        if (g == null) return 0;
        String text = (g.get("genre") + " " + g.title).toLowerCase(Locale.ROOT);
        for (String q : new String[] {
            "puzzle", "racing", "sport", "ski", "snowboard", "skate", "fight", "arcade", "rhythm",
            "music", "shooter", "shoot 'em", "shmup", "beat 'em", "tetris", "bomberman", "f-zero",
            "mario kart", "crazy taxi", "burnout", "ssx", "tony hawk", "fifa", "wave race", "cruis'n", "gitaroo"
        }) {
            if (text.contains(q)) return 1;
        }
        for (String d : new String[] {
            "role-playing", "rpg", "adventure", "strategy", "tactics", "stealth", "survival",
            "metroid", "zelda", "chrono", "final fantasy", "metal gear", "earthbound", "paper mario",
            "hotel dusk", "snatcher", "policenauts", "castlevania", "resident evil", "silent hill"
        }) {
            if (text.contains(d)) return 2;
        }
        return 0;
    }
}
