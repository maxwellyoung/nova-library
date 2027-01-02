package info.maxwellyoung.nova;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Strictly opt-in, zero-API-key box art fetcher backed by the public Libretro Thumbnails CDN
 * (thumbnails.libretro.com). Never runs automatically: only fetches when the user explicitly
 * triggers "Fetch missing box art" or "Fetch art" on a game. Writes verified PNGs atomically
 * under /sdcard/Nova/boxart/<systemId>/ so every scan and catalogue picks them up offline.
 */
public final class ArtFetcher {
    public static final String CDN_BASE = "https://thumbnails.libretro.com/";
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int CONNECT_MS = 5000;
    private static final int READ_MS = 8000;

    public interface Progress {
        void onStep(int done, int total, int fetched, String currentTitle);
    }

    public static final class Result {
        public final int total;
        public final int fetched;
        public final int skipped;
        public final int missed;
        public final boolean cancelled;

        public Result(int total, int fetched, int skipped, int missed, boolean cancelled) {
            this.total = total;
            this.fetched = fetched;
            this.skipped = skipped;
            this.missed = missed;
            this.cancelled = cancelled;
        }
    }

    private ArtFetcher() {}

    /** Maps a Nova or Pegasus system id to its exact thumbnails.libretro.com repository folder. */
    public static String libretroRepo(String sysId) {
        if (sysId == null || sysId.isEmpty()) return null;
        String k = sysId.toLowerCase(Locale.ROOT).trim();
        AutoScan.SystemDef def = AutoScan.byId(k);
        if (def != null && def.retroThumbDirs != null && def.retroThumbDirs.length > 0) {
            return def.retroThumbDirs[0];
        }
        switch (k) {
            case "snesna":
            case "sfc":
            case "superfamicom": return "Nintendo - Super Nintendo Entertainment System";
            case "fc":
            case "famicom": return "Nintendo - Nintendo Entertainment System";
            case "gamecube":
            case "ngc": return "Nintendo - GameCube";
            case "gameboy": return "Nintendo - Game Boy";
            case "gameboycolor": return "Nintendo - Game Boy Color";
            case "ds": return "Nintendo - Nintendo DS";
            case "n3ds": return "Nintendo - Nintendo 3DS";
            case "ps1":
            case "playstation": return "Sony - PlayStation";
            case "playstation2": return "Sony - PlayStation 2";
            case "vita": return "Sony - PlayStation Vita";
            case "dc": return "Sega - Dreamcast";
            case "megadrive":
            case "md": return "Sega - Mega Drive - Genesis";
            case "mastersystem": return "Sega - Master System - Mark III";
            case "gamegear": return "Sega - Game Gear";
            case "pcengine":
            case "tg16": return "NEC - PC Engine - TurboGrafx 16";
            case "fbneo":
            case "neogeo": return "FBNeo - Arcade Games";
            case "mame": return "MAME";
            case "nsw": return "Nintendo - Switch";
            default: return null;
        }
    }

    /**
     * Libretro filename sanitization rule: characters & * / : ` < > ? \ | and " become '_'.
     */
    public static String sanitizeLibretroName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&':
                case '*':
                case '/':
                case ':':
                case '`':
                case '<':
                case '>':
                case '?':
                case '\\':
                case '|':
                case '"':
                    sb.append('_');
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString().replaceAll("\\s+", " ").trim();
    }

    /** Percent-encodes a single URL path segment (spaces become %20, preserves unreserved chars). */
    public static String encodePathSegment(String segment) {
        if (segment == null) return "";
        byte[] bytes = segment.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder(bytes.length + 16);
        for (byte b : bytes) {
            int c = b & 0xFF;
            boolean safe = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                || c == '-' || c == '_' || c == '.' || c == '~' || c == '(' || c == ')' || c == '!' || c == '\'';
            if (safe) {
                out.append((char) c);
            } else {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return out.toString();
    }

    /** Ordered list of candidate Libretro Named_Boxarts URLs for a game (highest hit-rate first). */
    public static List<String> candidateUrls(String sysId, String displayTitle, String romBasename) {
        List<String> urls = new ArrayList<>();
        String repo = libretroRepo(sysId);
        if (repo == null) return urls;

        Set<String> names = new LinkedHashSet<>();
        if (romBasename != null && !romBasename.trim().isEmpty()) {
            String rawBase = sanitizeLibretroName(romBasename);
            if (!rawBase.isEmpty()) names.add(rawBase);
        }
        String cleanTitle = sanitizeLibretroName(displayTitle);
        if (!cleanTitle.isEmpty()) {
            // Strip any existing trailing parentheticals before adding regional suffixes.
            String core = cleanTitle.replaceAll("(\\s*\\([^)]*\\))+$", "").trim();
            if (core.isEmpty()) core = cleanTitle;
            names.add(core + " (USA)");
            names.add(core + " (USA, Europe)");
            names.add(core + " (World)");
            names.add(core + " (Europe)");
            names.add(core + " (Japan)");
            names.add(core);
            if (!cleanTitle.equals(core)) names.add(cleanTitle);
        }

        String encRepo = encodePathSegment(repo);
        for (String n : names) {
            urls.add(CDN_BASE + encRepo + "/Named_Boxarts/" + encodePathSegment(n) + ".png");
        }
        return urls;
    }

    /** Whether Koma knows a public source of covers for this game. */
    public static boolean canFetch(Catalogue.Game g) {
        return g != null && !g.isApp() && (DroidDeck.steamId(g.editionId()) > 0 || libretroRepo(g.systemId()) != null);
    }

    /** Steam's own portrait covers, sharpest first. */
    public static List<String> steamCoverUrls(long appId) {
        List<String> urls = new ArrayList<>();
        for (String name : new String[] {"library_600x900_2x.jpg", "library_600x900.jpg"})
            urls.add("https://cdn.cloudflare.steamstatic.com/steam/apps/" + appId + "/" + name);
        return urls;
    }

    /**
     * A picture of the game itself, for the sleep clock: Steam's text-free banner, or a Libretro gameplay shot.
     * Same names as the covers, different folder.
     */
    public static List<String> sceneUrls(Catalogue.Game g) {
        List<String> urls = new ArrayList<>();
        long steam = DroidDeck.steamId(g.editionId());
        if (steam > 0) {
            urls.add("https://cdn.cloudflare.steamstatic.com/steam/apps/" + steam + "/library_hero.jpg");
            return urls;
        }
        for (String u : candidateUrls(g.systemId(), g.setTitle(), g.file().isEmpty() ? "" : LastFrame.basename(g.file())))
            urls.add(u.replace("/Named_Boxarts/", "/Named_Snaps/"));
        return urls;
    }

    /** Where the scene sits: beside the cover, as name.scene.jpg or name.scene.png. */
    public static File sceneFile(File boxartRoot, Catalogue.Game g) {
        File cover = targetFile(boxartRoot, g);
        if (cover == null) return null;
        String n = cover.getName();
        int dot = n.lastIndexOf('.');
        return new File(cover.getParentFile(), n.substring(0, dot) + ".scene" + n.substring(dot));
    }

    public static boolean fetchScene(File boxartRoot, Catalogue.Game g) {
        File dst = g == null || g.isApp() ? null : sceneFile(boxartRoot, g);
        if (dst == null) return false;
        if (dst.isFile() && dst.length() > 64) return true;
        for (String u : sceneUrls(g)) {
            byte[] d = download(u);
            if ((isJpegBytes(d) || isPngBytes(d)) && writeAtomic(dst, d)) return true;
        }
        return false;
    }

    static boolean isJpegBytes(byte[] d) {
        return d != null && d.length >= 24 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF;
    }

    /** Deterministic local cache filename under <boxartRoot>/<sysId>/<safeName>.png. */
    public static File targetFile(File boxartRoot, Catalogue.Game g) {
        if (boxartRoot == null || g == null) return null;
        String sys = g.systemId();
        if (sys == null || sys.isEmpty()) sys = "other";
        String base = !g.file().isEmpty() ? LastFrame.basename(g.file()) : g.setTitle();
        String safe = sanitizeFilename(base);
        if (safe.isEmpty()) safe = sanitizeFilename(g.noteKey());
        if (safe.isEmpty()) return null;
        String ext = DroidDeck.steamId(g.editionId()) > 0 ? ".jpg" : ".png";
        return new File(new File(boxartRoot, sys.toLowerCase(Locale.ROOT)), safe + ext);
    }

    /** Returns an existing cached PNG if previously fetched for this game, else null. */
    public static File existingCachedArt(File boxartRoot, Catalogue.Game g) {
        File f = targetFile(boxartRoot, g);
        if (f != null && f.isFile() && f.length() > 64) return f;
        return null;
    }

    private static String sanitizeFilename(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
    }

    /** Verifies PNG magic header bytes (89 50 4E 47 0D 0A 1A 0A). */
    public static boolean isPngBytes(byte[] data) {
        return data != null && data.length >= 24
            && (data[0] & 0xFF) == 0x89 && data[1] == 0x50 && data[2] == 0x4E && data[3] == 0x47
            && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A;
    }

    /** Downloads a single missing cover for game g if found on thumbnails.libretro.com. */
    public static boolean fetchOne(File boxartRoot, Catalogue.Game g) {
        if (boxartRoot == null || g == null || g.isApp()) return false;
        File dst = targetFile(boxartRoot, g);
        if (dst == null) return false;
        if (dst.isFile() && dst.length() > 64) return true;

        long steam = DroidDeck.steamId(g.editionId());
        if (steam > 0) {
            for (String u : steamCoverUrls(steam)) {
                byte[] jpg = download(u);
                if (isJpegBytes(jpg) && writeAtomic(dst, jpg)) return true;
            }
            return false;
        }
        String romBase = !g.file().isEmpty() ? LastFrame.basename(g.file()) : "";
        List<String> urls = candidateUrls(g.systemId(), g.setTitle(), romBase);
        for (String u : urls) {
            byte[] png = download(u);
            if (isPngBytes(png)) {
                if (writeAtomic(dst, png)) return true;
            }
        }
        return false;
    }

    /** Fetches missing covers across a game list, honoring cancellation and reporting progress. */
    public static Result fetchMissing(File boxartRoot, File storageRoot, List<Catalogue.Game> games,
                                      Progress progress, AtomicBoolean cancel) {
        if (games == null || games.isEmpty()) return new Result(0, 0, 0, 0, false);
        List<Catalogue.Game> missing = new ArrayList<>();
        int skipped = 0;
        for (Catalogue.Game g : games) {
            if (g == null || g.isApp()) continue;
            if (hasLocalCover(boxartRoot, storageRoot, g)) {
                skipped++;
            } else {
                missing.add(g);
            }
        }
        int fetched = 0, missed = 0, done = 0;
        boolean cancelled = false;
        for (Catalogue.Game g : missing) {
            if (cancel != null && cancel.get()) {
                cancelled = true;
                break;
            }
            if (progress != null) progress.onStep(done, missing.size(), fetched, g.setTitle());
            if (fetchOne(boxartRoot, g)) fetched++;
            else missed++;
            done++;
            if (progress != null) progress.onStep(done, missing.size(), fetched, g.setTitle());
        }
        return new Result(missing.size(), fetched, skipped, missed, cancelled);
    }

    private static boolean hasLocalCover(File boxartRoot, File storageRoot, Catalogue.Game g) {
        if (existingCachedArt(boxartRoot, g) != null) return true;
        String art = g.boxArt();
        if (art == null || art.isEmpty()) return false;
        File f = art.startsWith("/") ? new File(art)
            : (storageRoot != null ? new File(storageRoot, art) : new File(art));
        return f.isFile() && f.length() > 64;
    }

    private static byte[] download(String urlStr) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(CONNECT_MS);
            conn.setReadTimeout(READ_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "NovaShell/0.1");
            int code = conn.getResponseCode();
            if (code != 200) return null;
            int len = conn.getContentLength();
            if (len > MAX_BYTES) return null;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(len > 0 ? len : 32768);
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) >= 0) {
                    total += n;
                    if (total > MAX_BYTES) return null;
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        } catch (IOException ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean writeAtomic(File dst, byte[] data) {
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        File tmp = new File(parent, dst.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
            fos.flush();
        } catch (IOException ignored) {
            tmp.delete();
            return false;
        }
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) {
            tmp.delete();
            return false;
        }
        return true;
    }
}
