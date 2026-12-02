package info.maxwellyoung.nova;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Zero-config ROM & artwork auto-discovery for any Android handheld (Retroid, Odin, Anbernic, etc.).
 * Only used when no Pegasus personal-library/metadata.txt is present, so existing curated libraries
 * stay untouched. Discovers standard /ROMs/<system> folders, matches existing ES-DE or local box art,
 * builds launch routes only for emulators actually installed on the device, and offers a built-in
 * Showcase catalogue when a fresh device has no ROMs yet. Pure Java so it is tested on the Mac.
 */
public final class AutoScan {
    public static final class SystemDef {
        public final String id, name;
        public final String[] dirs, exts;
        public final String retroCore, retroLabel, standalonePkg, standaloneClass, standaloneLabel, standaloneAction;

        SystemDef(String id, String name, String[] dirs, String[] exts,
                  String retroCore, String retroLabel,
                  String standalonePkg, String standaloneClass, String standaloneLabel, String standaloneAction) {
            this.id = id;
            this.name = name;
            this.dirs = dirs;
            this.exts = exts;
            this.retroCore = retroCore;
            this.retroLabel = retroLabel;
            this.standalonePkg = standalonePkg;
            this.standaloneClass = standaloneClass;
            this.standaloneLabel = standaloneLabel;
            this.standaloneAction = standaloneAction;
        }
    }

    public static final SystemDef[] SYSTEMS = {
        new SystemDef("snes", "Nintendo SNES (Super Nintendo)", new String[] {"snes", "snesna", "sfc", "superfamicom"},
            new String[] {"sfc", "smc", "zip", "7z"}, "snes9x_libretro_android.so", "RetroArch (SNES)", null, null, null, null),
        new SystemDef("nes", "Nintendo Entertainment System", new String[] {"nes", "fc", "famicom"},
            new String[] {"nes", "zip", "7z"}, "nestopia_libretro_android.so", "RetroArch (NES)", null, null, null, null),
        new SystemDef("n64", "Nintendo 64", new String[] {"n64"},
            new String[] {"z64", "n64", "v64", "zip", "7z"}, "mupen64plus_next_gles3_libretro_android.so", "RetroArch (Mupen64Plus-Next)", null, null, null, null),
        new SystemDef("gc", "Nintendo GameCube", new String[] {"gc", "gamecube", "ngc"},
            new String[] {"rvz", "iso", "ciso", "gcz", "gcm"}, null, null,
            "org.dolphinemu.dolphinemu", "org.dolphinemu.dolphinemu.ui.main.MainActivity", "Dolphin (Standalone)", "android.intent.action.VIEW"),
        new SystemDef("wii", "Nintendo Wii", new String[] {"wii"},
            new String[] {"rvz", "wbfs", "iso", "gcz"}, null, null,
            "org.dolphinemu.dolphinemu", "org.dolphinemu.dolphinemu.ui.main.MainActivity", "Dolphin (Standalone)", "android.intent.action.VIEW"),
        new SystemDef("gb", "Nintendo Game Boy", new String[] {"gb", "gameboy"},
            new String[] {"gb", "zip", "7z"}, "gambatte_libretro_android.so", "RetroArch (Gambatte)", null, null, null, null),
        new SystemDef("gbc", "Nintendo Game Boy Color", new String[] {"gbc", "gameboycolor"},
            new String[] {"gbc", "zip", "7z"}, "gambatte_libretro_android.so", "RetroArch (Gambatte)", null, null, null, null),
        new SystemDef("gba", "Nintendo Game Boy Advance", new String[] {"gba"},
            new String[] {"gba", "zip", "7z"}, "mgba_libretro_android.so", "RetroArch (mGBA)", null, null, null, null),
        new SystemDef("nds", "Nintendo DS", new String[] {"nds", "ds"},
            new String[] {"nds", "zip", "7z"}, "melondsds_libretro_android.so", "RetroArch (melonDS)",
            "me.magnum.melonds", "me.magnum.melonds.ui.emulator.EmulatorActivity", "melonDS (Standalone)", "android.intent.action.VIEW"),
        new SystemDef("psx", "Sony PlayStation", new String[] {"psx", "ps1", "playstation"},
            new String[] {"chd", "m3u", "cue", "pbp", "iso"}, "swanstation_libretro_android.so", "RetroArch (SwanStation)",
            "com.github.stenzek.duckstation", "com.github.stenzek.duckstation.EmulationActivity", "DuckStation", "android.intent.action.MAIN"),
        new SystemDef("ps2", "Sony PlayStation 2", new String[] {"ps2", "playstation2"},
            new String[] {"chd", "iso", "cso", "gz"}, null, null,
            "xyz.aethersx2.android", "xyz.aethersx2.android.EmulationActivity", "NetherSX2 (Standalone)", "android.intent.action.MAIN"),
        new SystemDef("psp", "Sony PlayStation Portable", new String[] {"psp"},
            new String[] {"chd", "iso", "cso"}, null, null,
            "org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity", "PPSSPP", "android.intent.action.VIEW"),
        new SystemDef("dreamcast", "Sega Dreamcast", new String[] {"dreamcast", "dc"},
            new String[] {"chd", "cdi", "gdi"}, "flycast_libretro_android.so", "RetroArch (Flycast)", null, null, null, null),
        new SystemDef("genesis", "Sega Mega Drive", new String[] {"genesis", "megadrive", "md"},
            new String[] {"md", "gen", "bin", "zip", "7z"}, "genesis_plus_gx_libretro_android.so", "RetroArch (Genesis Plus GX)", null, null, null, null),
    };

    private static final String RETROARCH = "com.retroarch.aarch64";

    private AutoScan() {}

    /** Scans romRoots and builds a Catalogue in memory, linking ES-DE / local covers if present. */
    public static Catalogue scan(List<File> romRoots, List<File> mediaRoots, Predicate<String> isInstalled) {
        StringBuilder md = new StringBuilder("collection: Nova Auto-Library\nshortname: nova\n\n");
        boolean hasRetro = isInstalled.test(RETROARCH);
        Set<String> seenPaths = new HashSet<>();
        int count = 0;

        for (SystemDef sys : SYSTEMS) {
            Set<String> exts = new HashSet<>(Arrays.asList(sys.exts));
            Map<String, File> coverIndex = indexCovers(mediaRoots, sys);

            for (File root : romRoots) {
                if (root == null || !root.isDirectory()) continue;
                for (String dirName : sys.dirs) {
                    File dir = new File(root, dirName);
                    if (!dir.isDirectory()) continue;
                    File[] files = dir.listFiles();
                    if (files == null) continue;
                    Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                    for (File f : files) {
                        if (!f.isFile() || f.getName().startsWith(".")) continue;
                        String ext = extOf(f.getName());
                        if (!exts.contains(ext)) continue;
                        String abs = f.getAbsolutePath();
                        if (!seenPaths.add(abs)) continue;

                        String base = LastFrame.basename(abs);
                        String title = cleanRomTitle(base);
                        String editionId = "auto:" + sys.id + ":" + Notebook.sha(abs).substring(0, 16);
                        String route = buildRoute(sys, hasRetro, isInstalled);
                        String label = buildLabel(sys, hasRetro, isInstalled);

                        md.append("game: ").append(title).append('\n');
                        md.append("file: ").append(abs).append('\n');
                        md.append("x-edition-id: ").append(editionId).append('\n');
                        md.append("x-system-id: ").append(sys.id).append('\n');
                        md.append("x-system-name: ").append(sys.name).append('\n');
                        md.append("x-size-bytes: ").append(f.length()).append('\n');
                        if (count < 10) {
                            md.append("x-home: true\n");
                            md.append("x-home-order: ").append(count + 1).append('\n');
                        }
                        File cov = findCover(coverIndex, dir, base);
                        if (cov != null) md.append("assets.boxFront: ").append(cov.getAbsolutePath()).append('\n');
                        if (route != null) {
                            md.append("x-launchable: true\n");
                            md.append("x-route-label: ").append(label).append('\n');
                            md.append("launch: ").append(route).append('\n');
                        } else {
                            md.append("x-launchable: false\n");
                        }
                        md.append('\n');
                        count++;
                    }
                }
            }
        }
        return Catalogue.parse(md.toString());
    }

    /** Clean, curated Showcase catalogue so anyone on any device can test Nova's feel immediately. */
    public static Catalogue showcase() {
        String[][] items = {
            {"Chrono Trigger", "snes", "Nintendo SNES (Super Nintendo)", "Squaresoft", "Role Playing Game", "1995 timeless time-travel RPG. Press L2 to flip this cartridge in 3D, R2 to morph skins, or Select for Mechanical Roulette."},
            {"Super Metroid", "snes", "Nintendo SNES (Super Nintendo)", "Nintendo R&D1", "Action / Exploration", "Atmospheric sci-fi classic on Zebes. Demo entry in Showcase Mode — add ROMs to /sdcard/ROMs to play."},
            {"Metal Gear Solid", "psx", "Sony PlayStation", "Konami", "Tactical Espionage", "Shadow Moses Island. Try pressing L2 to flip the jewel case and see the back-of-box specs."},
            {"SSX 3", "ps2", "Sony PlayStation 2", "EA Sports BIG", "Snowboarding", "Peak 1 to Peak 3 seamless freeride. Demo entry in Showcase Mode."},
            {"F-Zero GX", "gc", "Nintendo GameCube", "Amusement Vision", "Futuristic Racing", "60fps high-velocity racing perfection. Demo entry in Showcase Mode."},
            {"Tetris DX", "gbc", "Nintendo Game Boy Color", "Nintendo", "Puzzle", "Switch to DMG Olive in the Command Palette (R2) for dot-matrix LCD mode."},
            {"Crazy Taxi", "dreamcast", "Sega Dreamcast", "Hitmaker", "Arcade Driving", "Hey hey hey, come on over have some fun! Demo entry in Showcase Mode."},
            {"The Legend of Zelda: Ocarina of Time", "n64", "Nintendo 64", "Nintendo EAD", "Action Adventure", "Hyrule in 4:3. Demo entry in Showcase Mode."},
        };
        StringBuilder md = new StringBuilder("collection: Nova Showcase\nshortname: showcase\n\n");
        for (int i = 0; i < items.length; i++) {
            String[] it = items[i];
            md.append("game: ").append(it[0]).append('\n');
            md.append("file: showcase/").append(it[1]).append('/').append(i).append(".demo\n");
            md.append("x-edition-id: showcase:").append(it[1]).append(':').append(i).append('\n');
            md.append("x-system-id: ").append(it[1]).append('\n');
            md.append("x-system-name: ").append(it[2]).append('\n');
            md.append("developer: ").append(it[3]).append('\n');
            md.append("genre: ").append(it[4]).append('\n');
            md.append("description: ").append(it[5]).append('\n');
            md.append("x-home: true\n");
            md.append("x-home-order: ").append(i + 1).append('\n');
            md.append("x-launchable: false\n\n");
        }
        return Catalogue.parse(md.toString());
    }

    private static String buildRoute(SystemDef sys, boolean hasRetro, Predicate<String> isInstalled) {
        if (sys.standalonePkg != null && isInstalled.test(sys.standalonePkg)) {
            if ("xyz.aethersx2.android".equals(sys.standalonePkg)) {
                return "am start -n xyz.aethersx2.android/.EmulationActivity -e bootPath \"{file.uri}\" --grant-read-uri-permission";
            }
            if ("org.dolphinemu.dolphinemu".equals(sys.standalonePkg)) {
                return "am start -n org.dolphinemu.dolphinemu/.ui.main.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission --ez AutoStart true";
            }
            if ("org.ppsspp.ppsspp".equals(sys.standalonePkg)) {
                return "am start -n org.ppsspp.ppsspp/.PpssppActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission";
            }
            if ("com.github.stenzek.duckstation".equals(sys.standalonePkg)) {
                return "am start -n com.github.stenzek.duckstation/.EmulationActivity -e bootPath \"{file.uri}\" --grant-read-uri-permission";
            }
            if ("me.magnum.melonds".equals(sys.standalonePkg)) {
                return "am start -n me.magnum.melonds/.ui.emulator.EmulatorActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission";
            }
        }
        if (hasRetro && sys.retroCore != null) {
            return "am start --user 0 -n " + RETROARCH + "/com.retroarch.browser.retroactivity.RetroActivityFuture"
                + " -e ROM \"{file.path}\" -e LIBRETRO /data/user/0/" + RETROARCH + "/cores/" + sys.retroCore
                + " --esn QUITFOCUS --activity-clear-top --activity-clear-task --activity-no-history";
        }
        return null;
    }

    private static String buildLabel(SystemDef sys, boolean hasRetro, Predicate<String> isInstalled) {
        if (sys.standalonePkg != null && isInstalled.test(sys.standalonePkg)) return sys.standaloneLabel;
        if (hasRetro && sys.retroCore != null) return sys.retroLabel;
        return "";
    }

    private static Map<String, File> indexCovers(List<File> mediaRoots, SystemDef sys) {
        Map<String, File> map = new LinkedHashMap<>();
        if (mediaRoots == null) return map;
        String[] buckets = {"covers", "box2dfront", "boxart", "miximages"};
        for (File root : mediaRoots) {
            if (root == null || !root.isDirectory()) continue;
            for (String dirName : sys.dirs) {
                File sysDir = new File(root, dirName);
                if (!sysDir.isDirectory()) continue;
                for (String b : buckets) {
                    File bDir = new File(sysDir, b);
                    File[] files = bDir.isDirectory() ? bDir.listFiles() : null;
                    if (files == null) continue;
                    for (File f : files) {
                        if (!f.isFile()) continue;
                        String ext = extOf(f.getName());
                        if (!ext.equals("png") && !ext.equals("jpg") && !ext.equals("jpeg") && !ext.equals("webp")) continue;
                        String key = LastFrame.basename(f.getName()).toLowerCase(Locale.ROOT);
                        if (!map.containsKey(key)) map.put(key, f);
                    }
                }
            }
        }
        return map;
    }

    private static File findCover(Map<String, File> coverIndex, File romDir, String base) {
        File hit = coverIndex.get(base.toLowerCase(Locale.ROOT));
        if (hit != null) return hit;
        for (String sub : new String[] {"media/covers", "images", "boxart"}) {
            for (String ext : new String[] {".png", ".jpg", ".webp"}) {
                File f = new File(new File(romDir, sub), base + ext);
                if (f.isFile()) return f;
            }
        }
        return null;
    }

    /** Strips trailing ROM dump tags like (USA), [!], (Rev 1) cleanly for display. */
    public static String cleanRomTitle(String base) {
        if (base == null) return "";
        String cleaned = base.replaceAll("(\\s*(\\[[^\\]]*\\]|\\([^)]*\\)))+$", "").trim();
        return Catalogue.pretty(cleaned.isEmpty() ? base : cleaned);
    }

    private static String extOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
