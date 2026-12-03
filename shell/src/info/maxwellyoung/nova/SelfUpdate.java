package info.maxwellyoung.nova;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java opt-in self-updater for Koma. Checks GitHub Releases on user request, compares semver,
 * verifies optional SHA-256 digests from release notes, and downloads verified APKs over HTTPS.
 * Stays completely offline unless explicitly invoked by the user.
 */
public final class SelfUpdate {
    public static final String LATEST_API =
        "https://api.github.com/repos/maxwellyoung/nova-library/releases/latest";
    public static final String RELEASES_PAGE =
        "https://github.com/maxwellyoung/nova-library/releases";

    public static final class Release {
        public final String tag;
        public final String version;
        public final String apkName;
        public final String downloadUrl;
        public final long bytes;
        public final String sha256;
        public final String notes;
        public final boolean isNewer;

        public Release(String tag, String version, String apkName, String downloadUrl,
                       long bytes, String sha256, String notes, boolean isNewer) {
            this.tag = tag;
            this.version = version;
            this.apkName = apkName;
            this.downloadUrl = downloadUrl;
            this.bytes = bytes;
            this.sha256 = sha256;
            this.notes = notes;
            this.isNewer = isNewer;
        }
    }

    private SelfUpdate() {}

    /** Normalizes tags like "v0.2.1-koma" or "0.2.1" into comparable [major, minor, patch]. */
    public static int[] parseSemver(String raw) {
        int[] out = new int[] {0, 0, 0};
        if (raw == null) return out;
        String s = raw.trim();
        int start = 0;
        while (start < s.length() && (s.charAt(start) < '0' || s.charAt(start) > '9')) start++;
        int part = 0, val = 0;
        boolean inNum = false;
        for (int i = start; i < s.length() && part < 3; i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') {
                val = val * 10 + (c - '0');
                inNum = true;
            } else if (c == '.') {
                out[part++] = val;
                val = 0;
                inNum = false;
            } else {
                break;
            }
        }
        if (inNum && part < 3) out[part] = val;
        return out;
    }

    /** Returns >0 if candidate is newer than current, 0 if equal, <0 if older. */
    public static int compareSemver(String candidate, String current) {
        int[] a = parseSemver(candidate);
        int[] b = parseSemver(current);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    /** Extracts a 64-character lowercase hex SHA-256 digest from release notes if present. */
    public static String extractSha256(String body) {
        if (body == null || body.length() < 64) return "";
        int run = 0;
        for (int i = 0; i <= body.length(); i++) {
            char c = i < body.length() ? body.charAt(i) : ' ';
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (hex) {
                run++;
            } else {
                if (run == 64) {
                    return body.substring(i - 64, i).toLowerCase(Locale.ROOT);
                }
                run = 0;
            }
        }
        return "";
    }

    public static boolean isTrustedDownloadUrl(String url) {
        if (url == null) return false;
        return url.startsWith("https://github.com/maxwellyoung/")
            || url.startsWith("https://objects.githubusercontent.com/")
            || url.startsWith("https://release-assets.githubusercontent.com/");
    }

    /** Parses GitHub's /releases/latest JSON response and chooses the best APK asset. */
    public static Release parseLatestRelease(String json, String currentVersion) {
        Map<String, Object> root = Json.obj(Json.parse(json));
        String tag = Json.str(root, "tag_name");
        String body = Json.str(root, "body");
        int[] v = parseSemver(tag);
        String ver = v[0] + "." + v[1] + "." + v[2];

        String bestName = "", bestUrl = "";
        long bestBytes = 0L;
        Object rawAssets = root.get("assets");
        if (rawAssets instanceof List) {
            for (Object item : Json.arr(rawAssets)) {
                Map<String, Object> a = Json.obj(item);
                String name = Json.str(a, "name");
                String dl = Json.str(a, "browser_download_url");
                long sz = Json.num(a, "size");
                if (!name.toLowerCase(Locale.ROOT).endsWith(".apk") || !isTrustedDownloadUrl(dl)) continue;
                boolean preferred = name.equalsIgnoreCase("koma.apk") || name.equalsIgnoreCase("nova.apk");
                if (bestUrl.isEmpty() || preferred) {
                    bestName = name;
                    bestUrl = dl;
                    bestBytes = Math.max(0L, sz);
                    if (preferred) break;
                }
            }
        }
        if (bestUrl.isEmpty()) return null;
        String sha = extractSha256(body);
        boolean newer = compareSemver(ver, currentVersion) > 0;
        String firstLine = body.trim();
        int nl = firstLine.indexOf('\n');
        if (nl > 0) firstLine = firstLine.substring(0, nl).trim();
        return new Release(tag, ver, bestName, bestUrl, bestBytes, sha, firstLine, newer);
    }

    public static String sha256File(File file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new BufferedInputStream(new FileInputStream(file))) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    public static boolean verifySha256(File file, String expectedHex) throws IOException {
        if (expectedHex == null || expectedHex.isEmpty()) return true;
        return sha256File(file).equalsIgnoreCase(expectedHex.trim());
    }

    /** Fetches latest release metadata from GitHub over HTTPS. Must be called off the UI thread. */
    public static Release fetchLatest(String currentVersion) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(LATEST_API).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(12000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "Koma-Launcher/" + currentVersion);
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new IOException("GitHub API returned HTTP " + code);
        }
        byte[] raw;
        try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
            raw = readAllBounded(in, 512 * 1024);
        } finally {
            conn.disconnect();
        }
        return parseLatestRelease(new String(raw, StandardCharsets.UTF_8), currentVersion);
    }

    /** Downloads a verified APK to dest (max 16 MiB) and checks SHA-256 when provided. */
    public static File downloadApk(Release rel, File dest) throws IOException {
        if (rel == null || !isTrustedDownloadUrl(rel.downloadUrl)) {
            throw new IOException("Untrusted release download URL");
        }
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File tmp = new File(dest.getPath() + ".part");
        HttpURLConnection conn = openFollowingTrustedRedirects(rel.downloadUrl, 5);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("APK download HTTP " + code);
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                long total = 0L;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 16L * 1024L * 1024L) throw new IOException("APK exceeds 16 MiB safety bound");
                    out.write(buf, 0, n);
                }
            }
        } finally {
            conn.disconnect();
        }
        if (!verifySha256(tmp, rel.sha256)) {
            tmp.delete();
            throw new IOException("Downloaded APK failed SHA-256 verification");
        }
        if (dest.exists()) dest.delete();
        if (!tmp.renameTo(dest)) throw new IOException("Could not finalize downloaded APK");
        return dest;
    }

    private static HttpURLConnection openFollowingTrustedRedirects(String startUrl, int maxHops) throws IOException {
        String current = startUrl;
        for (int hop = 0; hop <= maxHops; hop++) {
            if (!isTrustedDownloadUrl(current)) throw new IOException("Blocked untrusted redirect: " + current);
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Koma-Launcher");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("Empty redirect location");
                current = loc;
            } else {
                return c;
            }
        }
        throw new IOException("Too many redirects");
    }

    private static byte[] readAllBounded(InputStream in, int maxBytes) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (bos.size() + n > maxBytes) throw new IOException("Response too large");
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }
}
