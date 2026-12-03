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
 * requires a verified SHA-256 digest matching the selected APK asset (via GitHub's native asset
 * digest field or a keyed "<sha256>  <filename>" release line), checks exact byte length when
 * reported, and fails closed if verification data is missing or mismatched.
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

    public static int compareSemver(String candidate, String current) {
        int[] a = parseSemver(candidate);
        int[] b = parseSemver(current);
        for (int i = 0; i < 3; i++) {
            if (a[i] != b[i]) return Integer.compare(a[i], b[i]);
        }
        return 0;
    }

    public static boolean isHex64(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    /** Extracts a 64-hex SHA-256 bound to an exact filename token (e.g. "<hex>  koma.apk" or "koma.apk: <hex>"). */
    public static String extractSha256ForAsset(String body, String assetName) {
        if (body == null || body.length() < 64 || assetName == null || assetName.isEmpty()) return "";
        String target = assetName.toLowerCase(Locale.ROOT);
        String[] lines = body.replace('\r', '\n').split("\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (!lineHasExactAssetToken(line, target)) continue;
            String hex = findFirstHex64(line);
            if (!hex.isEmpty()) return hex;
        }
        return "";
    }

    private static boolean lineHasExactAssetToken(String line, String targetLower) {
        String lower = line.toLowerCase(Locale.ROOT);
        int pos = 0;
        while ((pos = lower.indexOf(targetLower, pos)) >= 0) {
            boolean startOk = pos == 0 || isTokenBoundary(lower.charAt(pos - 1));
            int end = pos + targetLower.length();
            boolean endOk = end == lower.length() || isTokenBoundary(lower.charAt(end));
            if (startOk && endOk) return true;
            pos = end;
        }
        return false;
    }

    private static boolean isTokenBoundary(char c) {
        return Character.isWhitespace(c) || c == ':' || c == '`' || c == '*' || c == '"' || c == '\''
            || c == '(' || c == ')' || c == '[' || c == ']' || c == ',' || c == ';';
    }

    private static String findFirstHex64(String text) {
        int run = 0;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (hex) {
                run++;
            } else {
                if (run == 64) return text.substring(i - 64, i).toLowerCase(Locale.ROOT);
                run = 0;
            }
        }
        return "";
    }

    private static String parseAssetDigestField(String rawDigest) {
        if (rawDigest == null) return "";
        String s = rawDigest.trim();
        if (s.toLowerCase(Locale.ROOT).startsWith("sha256:")) {
            s = s.substring(7).trim();
        }
        return isHex64(s) ? s.toLowerCase(Locale.ROOT) : "";
    }

    public static boolean isTrustedDownloadUrl(String url) {
        if (url == null) return false;
        return url.startsWith("https://github.com/maxwellyoung/")
            || url.startsWith("https://objects.githubusercontent.com/")
            || url.startsWith("https://release-assets.githubusercontent.com/");
    }

    /** Parses GitHub /releases/latest JSON, preferring koma.apk over nova.apk and binding SHA-256 to that exact asset. */
    public static Release parseLatestRelease(String json, String currentVersion) {
        Map<String, Object> root = Json.obj(Json.parse(json));
        String tag = Json.str(root, "tag_name");
        String body = Json.str(root, "body");
        int[] v = parseSemver(tag);
        String ver = v[0] + "." + v[1] + "." + v[2];

        String bestName = "", bestUrl = "", bestDigest = "";
        long bestBytes = 0L;
        int bestRank = -1;
        Object rawAssets = root.get("assets");
        if (rawAssets instanceof List) {
            for (Object item : Json.arr(rawAssets)) {
                Map<String, Object> a = Json.obj(item);
                String name = Json.str(a, "name");
                String dl = Json.str(a, "browser_download_url");
                long sz = Json.num(a, "size");
                String dig = parseAssetDigestField(Json.str(a, "digest"));
                if (!isTrustedDownloadUrl(dl)) continue;
                int rank = name.equalsIgnoreCase("koma.apk") ? 2
                    : (name.equalsIgnoreCase("nova.apk") ? 1 : 0);
                if (rank <= 0) continue;
                if (rank > bestRank) {
                    bestRank = rank;
                    bestName = name;
                    bestUrl = dl;
                    bestBytes = Math.max(0L, sz);
                    bestDigest = dig;
                }
            }
        }
        if (bestUrl.isEmpty()) return null;
        String sha = !bestDigest.isEmpty() ? bestDigest : extractSha256ForAsset(body, bestName);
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

    /** Fails closed: returns false whenever expectedHex is missing, malformed, or does not match file SHA-256. */
    public static boolean verifySha256(File file, String expectedHex) throws IOException {
        if (file == null || !file.isFile() || !isHex64(expectedHex)) return false;
        return sha256File(file).equalsIgnoreCase(expectedHex.trim());
    }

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

    /** Downloads a release APK, requires a valid SHA-256 digest and matching byte length, and fails closed otherwise. */
    public static File downloadApk(Release rel, File dest) throws IOException {
        if (rel == null || !isTrustedDownloadUrl(rel.downloadUrl)) {
            throw new IOException("Untrusted release download URL");
        }
        if (!isHex64(rel.sha256)) {
            throw new IOException("Release is missing a SHA-256 checksum for " + rel.apkName);
        }
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File tmp = new File(dest.getPath() + ".part");
        HttpURLConnection conn = openFollowingTrustedRedirects(rel.downloadUrl, 5);
        long total = 0L;
        boolean finalized = false;
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("APK download HTTP " + code);
            try (InputStream in = new BufferedInputStream(conn.getInputStream());
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 16L * 1024L * 1024L) throw new IOException("APK exceeds 16 MiB safety bound");
                    out.write(buf, 0, n);
                }
            }
            if (rel.bytes > 0L && total != rel.bytes) {
                throw new IOException("Downloaded APK size mismatch (" + total + " vs " + rel.bytes + " B)");
            }
            if (!verifySha256(tmp, rel.sha256)) {
                throw new IOException("Downloaded APK failed SHA-256 verification");
            }
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) throw new IOException("Could not finalize downloaded APK");
            finalized = true;
            return dest;
        } finally {
            conn.disconnect();
            if (!finalized && tmp.exists()) tmp.delete();
        }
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
