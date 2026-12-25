package info.maxwellyoung.nova;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java read-only storage breakdown for Android handhelds.
 * Measures ROMs, save states/copies, box art/media, and legacy frontend leftovers off the UI
 * thread, surfacing exact byte totals, top space-eaters, and whether Nova currently reads a folder.
 * Never deletes or mutates files on its own.
 */
public final class StorageAudit {
    public static final class Entry {
        public final String label;
        public final String path;
        public final long bytes;
        public final int files;

        public Entry(String label, String path, long bytes, int files) {
            this.label = label;
            this.path = path;
            this.bytes = bytes;
            this.files = files;
        }
    }

    public static final class Bucket {
        public final String id;
        public final String title;
        public final long bytes;
        public final int files;
        public final String summary;
        public final String note;
        public final boolean safeToArchive;
        public final List<Entry> topItems;

        public Bucket(String id, String title, long bytes, int files, String summary, String note, boolean safeToArchive, List<Entry> topItems) {
            this.id = id;
            this.title = title;
            this.bytes = bytes;
            this.files = files;
            this.summary = summary;
            this.note = note;
            this.safeToArchive = safeToArchive;
            this.topItems = Collections.unmodifiableList(topItems);
        }
    }

    public static final class Report {
        public final long totalBytes;
        public final long freeBytes;
        public final long usedBytes;
        public final List<Bucket> buckets;

        public Report(long totalBytes, long freeBytes, List<Bucket> buckets) {
            this.totalBytes = Math.max(0L, totalBytes);
            this.freeBytes = Math.max(0L, freeBytes);
            this.usedBytes = Math.max(0L, this.totalBytes - this.freeBytes);
            this.buckets = Collections.unmodifiableList(buckets);
        }
    }

    private static final int MAX_DEPTH = 6;

    private StorageAudit() {}

    public static Report scan(long totalBytes, long freeBytes, File extRoot, File novaDir,
                              List<File> stateDirs, List<File> mediaDirs, boolean usesPegasusCatalogue) {
        return scan(totalBytes, freeBytes, extRoot, null, novaDir, stateDirs, mediaDirs, usesPegasusCatalogue);
    }

    public static Report scan(long totalBytes, long freeBytes, File extRoot, List<File> extraStorageRoots, File novaDir,
                              List<File> stateDirs, List<File> mediaDirs, boolean usesPegasusCatalogue) {
        List<Bucket> buckets = new ArrayList<>();

        // 1. ROMs (per-console breakdown across internal + external microSD; canonicalize roots so case-insensitive FUSE/APFS never double-counts)
        List<File> storageRoots = new ArrayList<>();
        if (extRoot != null) storageRoots.add(extRoot);
        if (extraStorageRoots != null) {
            for (File r : extraStorageRoots) {
                if (r != null) storageRoots.add(r);
            }
        }
        List<File> romRoots = new ArrayList<>();
        Set<String> seenRoots = new HashSet<>();
        for (File vol : storageRoots) {
            for (String name : new String[] {"ROMs", "Roms", "Games"}) {
                File f = new File(vol, name);
                if (!f.isDirectory()) continue;
                String key = canonKey(f);
                if (seenRoots.add(key)) romRoots.add(f);
            }
        }
        long romBytes = 0;
        int romFiles = 0;
        java.util.Map<String, long[]> bySystem = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> sysPath = new java.util.LinkedHashMap<>();
        Set<String> seenRomDirs = new HashSet<>();
        for (File root : romRoots) {
            File[] kids = root.listFiles();
            if (kids == null) continue;
            for (File sub : kids) {
                if (!sub.isDirectory()) continue;
                if (!seenRomDirs.add(canonKey(sub))) continue;
                String lower = sub.getName().toLowerCase(Locale.ROOT);
                if (lower.equals("media") || lower.equals("covers") || lower.equals("screenshots") || lower.equals("bios")) continue;
                long[] acc = new long[2]; // [bytes, files]
                walk(sub, 0, acc, true);
                if (acc[0] > 0) {
                    romBytes += acc[0];
                    romFiles += (int) acc[1];
                    String label = sub.getName().toUpperCase(Locale.ROOT);
                    long[] tot = bySystem.get(label);
                    if (tot == null) {
                        tot = new long[2];
                        bySystem.put(label, tot);
                        sysPath.put(label, sub.getAbsolutePath());
                    }
                    tot[0] += acc[0];
                    tot[1] += acc[1];
                }
            }
        }
        List<Entry> romTop = new ArrayList<>(bySystem.size());
        for (java.util.Map.Entry<String, long[]> me : bySystem.entrySet()) {
            long[] tot = me.getValue();
            romTop.add(new Entry(me.getKey(), sysPath.get(me.getKey()), tot[0], (int) tot[1]));
        }
        sortDesc(romTop);
        boolean multiVol = seenRoots.size() > 1;
        buckets.add(new Bucket(
            "roms", "Game ROMs", romBytes, romFiles,
            romTop.size() + (romTop.size() == 1 ? " system folder" : " system folders"),
            multiVol
                ? "Scanned across internal storage and microSD ROM folders. Top bar reflects internal capacity."
                : "Scanned under /sdcard/ROMs, Roms, Games. Archive large PS2/GC ISOs with tools/nova_tidy.py.",
            false,
            trim(romTop, 32)
        ));

        // 2. Save states & Nova save copies / notes
        long saveBytes = 0;
        int saveFiles = 0;
        List<Entry> saveTop = new ArrayList<>();
        Set<String> seenSave = new HashSet<>();
        if (stateDirs != null) {
            for (File d : stateDirs) {
                if (d == null || !d.isDirectory() || !seenSave.add(d.getAbsolutePath())) continue;
                long[] acc = new long[2];
                walk(d, 0, acc, false);
                if (acc[0] > 0 || acc[1] > 0) {
                    saveBytes += acc[0];
                    saveFiles += (int) acc[1];
                    saveTop.add(new Entry(shortLabel(d), d.getAbsolutePath(), acc[0], (int) acc[1]));
                }
            }
        }
        if (novaDir != null && novaDir.isDirectory()) {
            for (String subName : new String[] {"save-copies-v1", "notes"}) {
                File d = new File(novaDir, subName);
                if (!d.isDirectory()) continue;
                long[] acc = new long[2];
                walk(d, 0, acc, false);
                saveBytes += acc[0];
                saveFiles += (int) acc[1];
                if (acc[0] > 0 || acc[1] > 0) {
                    saveTop.add(new Entry("Koma " + subName, d.getAbsolutePath(), acc[0], (int) acc[1]));
                }
            }
        }
        sortDesc(saveTop);
        buckets.add(new Bucket(
            "saves", "Saves & Notes", saveBytes, saveFiles,
            saveFiles + (saveFiles == 1 ? " file" : " files"),
            "Protected user progress across emulators and Koma stopping notes. Never auto-deleted.",
            false,
            trim(saveTop, 8)
        ));

        // 3. Artwork & screenshots
        long artBytes = 0;
        int artFiles = 0;
        List<Entry> artTop = new ArrayList<>();
        Set<String> seenArt = new HashSet<>();
        if (mediaDirs != null) {
            for (File d : mediaDirs) {
                if (d == null || !d.isDirectory() || !seenArt.add(d.getAbsolutePath())) continue;
                long[] acc = new long[2];
                walk(d, 0, acc, false);
                if (acc[0] > 0) {
                    artBytes += acc[0];
                    artFiles += (int) acc[1];
                    artTop.add(new Entry(shortLabel(d), d.getAbsolutePath(), acc[0], (int) acc[1]));
                }
            }
        }
        sortDesc(artTop);
        buckets.add(new Bucket(
            "media", "Artwork & Snaps", artBytes, artFiles,
            artFiles + (artFiles == 1 ? " image" : " images"),
            "Box covers and screenshots read by Koma for the shelf and L2 3D flip.",
            false,
            trim(artTop, 8)
        ));

        // 4. Legacy frontend folders (ES-DE non-media, Pegasus, Daijisho, Cocoon, Beacon)
        long legBytes = 0;
        int legFiles = 0;
        List<Entry> legTop = new ArrayList<>();
        if (extRoot != null) {
            // ES-DE non-media subfolders (themes, gamelists, logs, settings)
            File esde = new File(extRoot, "ES-DE");
            if (esde.isDirectory()) {
                File[] kids = esde.listFiles();
                if (kids != null) {
                    for (File k : kids) {
                        if (k.getName().equalsIgnoreCase("downloaded_media")) continue;
                        long[] acc = new long[2];
                        walk(k, 0, acc, false);
                        if (acc[0] > 0) {
                            legBytes += acc[0];
                            legFiles += (int) acc[1];
                            legTop.add(new Entry("ES-DE / " + k.getName(), k.getAbsolutePath(), acc[0], (int) acc[1]));
                        }
                    }
                }
            }
            for (String[] pair : new String[][] {
                {"pegasus-frontend", usesPegasusCatalogue ? "Pegasus (active catalogue)" : "Pegasus leftovers"},
                {"Daijisho", "Daijisho data"},
                {"Cocoon", "Cocoon data"},
                {"Beacon", "Beacon data"}
            }) {
                File d = new File(extRoot, pair[0]);
                if (!d.isDirectory()) continue;
                long[] acc = new long[2];
                walk(d, 0, acc, false);
                if (acc[0] > 0) {
                    legBytes += acc[0];
                    legFiles += (int) acc[1];
                    legTop.add(new Entry(pair[1], d.getAbsolutePath(), acc[0], (int) acc[1]));
                }
            }
        }
        sortDesc(legTop);
        String legNote = usesPegasusCatalogue
            ? "Koma currently reads metadata.txt from pegasus-frontend. Run tools/nova_tidy.py --archive before removing old frontends."
            : "Other frontend folders found on internal storage. Review and archive safely with tools/nova_tidy.py.";
        buckets.add(new Bucket(
            "legacy", "Other Frontends", legBytes, legFiles,
            legTop.isEmpty() ? "Clean" : legTop.size() + (legTop.size() == 1 ? " folder" : " folders"),
            legNote,
            !legTop.isEmpty() && !usesPegasusCatalogue,
            trim(legTop, 8)
        ));

        return new Report(totalBytes, freeBytes, buckets);
    }

    private static String canonKey(File f) {
        try {
            return f.getCanonicalPath().toLowerCase(Locale.ROOT);
        } catch (java.io.IOException e) {
            return f.getAbsolutePath().toLowerCase(Locale.ROOT);
        }
    }

    private static void walk(File f, int depth, long[] acc, boolean skipEmptyRomMarkers) {
        if (f == null || depth > MAX_DEPTH) return;
        if (f.isFile()) {
            if (skipEmptyRomMarkers && "systeminfo.txt".equalsIgnoreCase(f.getName())) return;
            acc[0] += f.length();
            acc[1] += 1;
            return;
        }
        if (!f.isDirectory()) return;
        // Skip PPSSPP's embedded save/data folder (ROMs/psp/PSP/{SAVEDATA,PPSSPP_STATE,SYSTEM}) when counting ROMs.
        if (skipEmptyRomMarkers && depth == 1 && "PSP".equals(f.getName())
                && f.getParentFile() != null && "psp".equalsIgnoreCase(f.getParentFile().getName())) {
            return;
        }
        File[] kids = f.listFiles();
        if (kids == null) return;
        for (File k : kids) walk(k, depth + 1, acc, skipEmptyRomMarkers);
    }

    private static String shortLabel(File d) {
        File parent = d.getParentFile();
        if (parent == null) return d.getName();
        String pn = parent.getName();
        if (pn.equals("files") && parent.getParentFile() != null) {
            String pkg = parent.getParentFile().getName();
            if (pkg.contains("retroarch")) return "RetroArch " + d.getName();
            if (pkg.contains("aethersx2")) return "NetherSX2 " + d.getName();
            if (pkg.contains("duckstation")) return "DuckStation " + d.getName();
            if (pkg.contains("dolphin")) return "Dolphin " + d.getName();
            return pkg + "/" + d.getName();
        }
        return pn + "/" + d.getName();
    }

    private static void sortDesc(List<Entry> list) {
        Collections.sort(list, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                return Long.compare(b.bytes, a.bytes);
            }
        });
    }

    private static List<Entry> trim(List<Entry> list, int max) {
        return list.size() <= max ? list : new ArrayList<>(list.subList(0, max));
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "Unknown";
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024L * 1024L) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
