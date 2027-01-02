package info.maxwellyoung.nova;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
 * Zero-config ROM, microSD, ES-DE gamelist.xml & RetroArch artwork auto-discovery for any Android handheld
 * (Retroid Pocket Nova, RP5, Odin, Anbernic, etc.). Discovers standard /ROMs/<system> folders across
 * internal storage AND mounted external microSD cards, imports existing ES-DE / RetroArch / local box art,
 * reads ES-DE gamelist.xml metadata, builds launch routes only for emulators actually installed on device,
 * and exposes per-system alternative emulator/core routes for on-device Details overrides.
 * Pure Java so all discovery and XML parsing rules are tested on the Mac.
 */
public final class AutoScan {
    public static final class RouteOption {
        public final String label;
        public final String launch;

        public RouteOption(String label, String launch) {
            this.label = label;
            this.launch = launch;
        }
    }

    public static final class GamelistMeta {
        public final String name;
        public final String desc;
        public final String developer;
        public final String genre;
        public final String releaseYear;

        GamelistMeta(String name, String desc, String developer, String genre, String releaseYear) {
            this.name = name;
            this.desc = desc;
            this.developer = developer;
            this.genre = genre;
            this.releaseYear = releaseYear;
        }
    }

    public static final class SystemDef {
        public final String id, name;
        public final String[] dirs, exts, retroThumbDirs;
        public final String[] retroCores, retroLabels;
        public final String[] standalonePkgs;

        SystemDef(String id, String name, String[] dirs, String[] exts, String[] retroThumbDirs,
                  String[] retroCores, String[] retroLabels, String[] standalonePkgs) {
            this.id = id;
            this.name = name;
            this.dirs = dirs;
            this.exts = exts;
            this.retroThumbDirs = retroThumbDirs;
            this.retroCores = retroCores;
            this.retroLabels = retroLabels;
            this.standalonePkgs = standalonePkgs;
        }
    }

    private static final String RETROARCH_64 = "com.retroarch.aarch64";
    private static final String RETROARCH_32 = "com.retroarch";

    public static final SystemDef[] SYSTEMS = {
        new SystemDef("snes", "Nintendo SNES (Super Nintendo)",
            new String[] {"snes", "snesna", "sfc", "superfamicom"},
            new String[] {"sfc", "smc", "zip", "7z"},
            new String[] {"Nintendo - Super Nintendo Entertainment System"},
            new String[] {"snes9x_libretro_android.so", "bsnes_libretro_android.so"},
            new String[] {"RetroArch (Snes9x)", "RetroArch (bsnes)"},
            null),
        new SystemDef("nes", "Nintendo Entertainment System",
            new String[] {"nes", "fc", "famicom"},
            new String[] {"nes", "zip", "7z"},
            new String[] {"Nintendo - Nintendo Entertainment System"},
            new String[] {"nestopia_libretro_android.so", "fceumm_libretro_android.so"},
            new String[] {"RetroArch (Nestopia)", "RetroArch (FCEUmm)"},
            null),
        new SystemDef("n64", "Nintendo 64",
            new String[] {"n64"},
            new String[] {"z64", "n64", "v64", "zip", "7z"},
            new String[] {"Nintendo - Nintendo 64"},
            new String[] {"mupen64plus_next_gles3_libretro_android.so", "parallel_n64_libretro_android.so"},
            new String[] {"RetroArch (Mupen64Plus-Next)", "RetroArch (ParaLLEl N64)"},
            new String[] {"org.mupen64plusae.v3.fzurita.pro", "org.mupen64plusae.v3.fzurita"}),
        new SystemDef("gc", "Nintendo GameCube",
            new String[] {"gc", "gamecube", "ngc"},
            new String[] {"rvz", "iso", "ciso", "gcz", "gcm"},
            new String[] {"Nintendo - GameCube"},
            null, null,
            new String[] {"org.dolphinemu.dolphinemu", "org.dolphinemu.mmjr"}),
        new SystemDef("wii", "Nintendo Wii",
            new String[] {"wii"},
            new String[] {"rvz", "wbfs", "iso", "gcz"},
            new String[] {"Nintendo - Wii"},
            null, null,
            new String[] {"org.dolphinemu.dolphinemu", "org.dolphinemu.mmjr"}),
        new SystemDef("wiiu", "Nintendo Wii U",
            new String[] {"wiiu"},
            new String[] {"wua", "wux", "wud", "rpx"},
            new String[] {"Nintendo - Wii U"},
            null, null,
            new String[] {"info.cemu.cemu"}),
        new SystemDef("switch", "Nintendo Switch",
            new String[] {"switch", "nsw"},
            new String[] {"nsp", "xci", "nca"},
            new String[] {"Nintendo - Switch"},
            null, null,
            new String[] {"dev.eden.eden_emulator", "org.sudachi.sudachi_emu.ea", "org.citron.citron_emu", "org.yuzu.yuzu_emu"}),
        new SystemDef("gb", "Nintendo Game Boy",
            new String[] {"gb", "gameboy"},
            new String[] {"gb", "zip", "7z"},
            new String[] {"Nintendo - Game Boy"},
            new String[] {"gambatte_libretro_android.so", "sameboy_libretro_android.so"},
            new String[] {"RetroArch (Gambatte)", "RetroArch (SameBoy)"},
            null),
        new SystemDef("gbc", "Nintendo Game Boy Color",
            new String[] {"gbc", "gameboycolor"},
            new String[] {"gbc", "zip", "7z"},
            new String[] {"Nintendo - Game Boy Color"},
            new String[] {"gambatte_libretro_android.so", "sameboy_libretro_android.so"},
            new String[] {"RetroArch (Gambatte)", "RetroArch (SameBoy)"},
            null),
        new SystemDef("gba", "Nintendo Game Boy Advance",
            new String[] {"gba"},
            new String[] {"gba", "zip", "7z"},
            new String[] {"Nintendo - Game Boy Advance"},
            new String[] {"mgba_libretro_android.so", "gpsp_libretro_android.so"},
            new String[] {"RetroArch (mGBA)", "RetroArch (gpSP)"},
            null),
        new SystemDef("nds", "Nintendo DS",
            new String[] {"nds", "ds"},
            new String[] {"nds", "zip", "7z"},
            new String[] {"Nintendo - Nintendo DS"},
            new String[] {"melondsds_libretro_android.so", "desmume_libretro_android.so"},
            new String[] {"RetroArch (melonDS)", "RetroArch (DeSmuME)"},
            new String[] {"me.magnum.melonds", "com.dsemu.drastic"}),
        new SystemDef("3ds", "Nintendo 3DS",
            new String[] {"3ds", "n3ds"},
            new String[] {"3ds", "cci", "cxi", "cia"},
            new String[] {"Nintendo - Nintendo 3DS"},
            new String[] {"citra_libretro_android.so"},
            new String[] {"RetroArch (Citra)"},
            new String[] {"org.azahar_emu.azahar", "io.github.lime3ds.android", "org.citra.citra_emu"}),
        new SystemDef("psx", "Sony PlayStation",
            new String[] {"psx", "ps1", "playstation"},
            new String[] {"chd", "m3u", "cue", "pbp", "iso"},
            new String[] {"Sony - PlayStation"},
            new String[] {"swanstation_libretro_android.so", "pcsx_rearmed_libretro_android.so"},
            new String[] {"RetroArch (SwanStation)", "RetroArch (PCSX ReARMed)"},
            new String[] {"com.github.stenzek.duckstation"}),
        new SystemDef("ps2", "Sony PlayStation 2",
            new String[] {"ps2", "playstation2"},
            new String[] {"chd", "iso", "cso", "gz"},
            new String[] {"Sony - PlayStation 2"},
            null, null,
            new String[] {"xyz.aethersx2.android"}),
        new SystemDef("psp", "Sony PlayStation Portable",
            new String[] {"psp"},
            new String[] {"chd", "iso", "cso"},
            new String[] {"Sony - PlayStation Portable"},
            new String[] {"ppsspp_libretro_android.so"},
            new String[] {"RetroArch (PPSSPP)"},
            new String[] {"org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"}),
        new SystemDef("psvita", "Sony PlayStation Vita",
            new String[] {"psvita", "vita"},
            new String[] {"zip", "vpk"},
            new String[] {"Sony - PlayStation Vita"},
            null, null,
            new String[] {"org.vita3k.emulator"}),
        new SystemDef("dreamcast", "Sega Dreamcast",
            new String[] {"dreamcast", "dc"},
            new String[] {"chd", "cdi", "gdi"},
            new String[] {"Sega - Dreamcast"},
            new String[] {"flycast_libretro_android.so"},
            new String[] {"RetroArch (Flycast)"},
            new String[] {"com.flycast.emulator", "io.recompiled.redream"}),
        new SystemDef("saturn", "Sega Saturn",
            new String[] {"saturn"},
            new String[] {"chd", "cue", "iso", "mds"},
            new String[] {"Sega - Saturn"},
            new String[] {"mednafen_saturn_libretro_android.so", "yabause_libretro_android.so"},
            new String[] {"RetroArch (Beetle Saturn)", "RetroArch (Yabause)"},
            new String[] {"org.devmiyax.yabasanshioro2.pro", "org.devmiyax.yabasanshioro2"}),
        new SystemDef("genesis", "Sega Mega Drive",
            new String[] {"genesis", "megadrive", "md"},
            new String[] {"md", "gen", "bin", "zip", "7z"},
            new String[] {"Sega - Mega Drive - Genesis"},
            new String[] {"genesis_plus_gx_libretro_android.so", "picodrive_libretro_android.so"},
            new String[] {"RetroArch (Genesis Plus GX)", "RetroArch (PicoDrive)"},
            null),
        new SystemDef("sms", "Sega Master System",
            new String[] {"mastersystem", "sms"},
            new String[] {"sms", "zip", "7z"},
            new String[] {"Sega - Master System - Mark III"},
            new String[] {"genesis_plus_gx_libretro_android.so"},
            new String[] {"RetroArch (Genesis Plus GX)"},
            null),
        new SystemDef("gg", "Sega Game Gear",
            new String[] {"gamegear", "gg"},
            new String[] {"gg", "zip", "7z"},
            new String[] {"Sega - Game Gear"},
            new String[] {"genesis_plus_gx_libretro_android.so"},
            new String[] {"RetroArch (Genesis Plus GX)"},
            null),
        new SystemDef("pce", "NEC PC Engine / TurboGrafx-16",
            new String[] {"pcengine", "tg16", "pce"},
            new String[] {"pce", "chd", "cue", "zip", "7z"},
            new String[] {"NEC - PC Engine - TurboGrafx 16"},
            new String[] {"mednafen_pce_fast_libretro_android.so"},
            new String[] {"RetroArch (Beetle PCE Fast)"},
            null),
        new SystemDef("arcade", "Arcade (FBNeo / MAME)",
            new String[] {"arcade", "fbneo", "mame", "neogeo"},
            new String[] {"zip", "7z"},
            new String[] {"FBNeo - Arcade Games", "MAME"},
            new String[] {"fbneo_libretro_android.so", "mame2003_plus_libretro_android.so"},
            new String[] {"RetroArch (FBNeo)", "RetroArch (MAME 2003-Plus)"},
            null),
        new SystemDef("pico8", "PICO-8",
            new String[] {"pico8", "pico-8"},
            new String[] {"p8", "png"},
            new String[] {"PICO-8"},
            new String[] {"fake08_libretro_android.so"},
            new String[] {"RetroArch (Fake-08)"},
            null),
        new SystemDef("windows", "PC / Windows",
            new String[] {"windows", "pc"},
            new String[] {"lnk", "desktop", "exe", "bat"},
            new String[] {"DOS"},
            null, null,
            new String[] {"com.winlator", "com.winlator.cmod", "com.xiaoji.egggame"}),
    };

    private AutoScan() {}

    /** Discovers primary internal storage plus any mounted removable microSD volumes under /storage/. */
    public static List<File> discoverStorageRoots(File primaryExt, File storageDir) {
        List<File> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (primaryExt != null && primaryExt.isDirectory() && seen.add(primaryExt.getAbsolutePath())) {
            out.add(primaryExt);
        }
        if (storageDir != null && storageDir.isDirectory()) {
            File[] vols = storageDir.listFiles();
            if (vols != null) {
                Arrays.sort(vols, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                for (File v : vols) {
                    if (!v.isDirectory()) continue;
                    String n = v.getName();
                    if (n.equals("emulated") || n.equals("self") || n.startsWith(".")) continue;
                    if (v.canRead() && seen.add(v.getAbsolutePath())) out.add(v);
                }
            }
        }
        return out;
    }

    /** Returns every installed launch route for a system (standalones first, then RetroArch cores). */
    public static List<RouteOption> routesForSystem(String sysId, Predicate<String> isInstalled) {
        List<RouteOption> out = new ArrayList<>();
        if (sysId == null || isInstalled == null) return out;
        SystemDef def = byId(sysId);
        if (def == null) return out;
        if (def.standalonePkgs != null) {
            for (String pkg : def.standalonePkgs) {
                if (isInstalled.test(pkg)) {
                    RouteOption opt = standaloneRoute(pkg);
                    if (opt != null) out.add(opt);
                }
            }
        }
        String raPkg = isInstalled.test(RETROARCH_64) ? RETROARCH_64 : (isInstalled.test(RETROARCH_32) ? RETROARCH_32 : null);
        if (raPkg != null && def.retroCores != null) {
            for (int i = 0; i < def.retroCores.length; i++) {
                String lbl = (def.retroLabels != null && i < def.retroLabels.length) ? def.retroLabels[i] : ("RetroArch (" + def.retroCores[i] + ")");
                String cmd = "am start --user 0 -n " + raPkg + "/com.retroarch.browser.retroactivity.RetroActivityFuture"
                    + " -e ROM \"{file.path}\" -e LIBRETRO /data/user/0/" + raPkg + "/cores/" + def.retroCores[i]
                    + " --esn QUITFOCUS --activity-clear-top --activity-clear-task --activity-no-history";
                out.add(new RouteOption(lbl, cmd));
            }
        }
        return out;
    }

    public static SystemDef byId(String sysId) {
        if (sysId == null) return null;
        for (SystemDef s : SYSTEMS) if (s.id.equalsIgnoreCase(sysId)) return s;
        return null;
    }

    /** Scans romRoots across internal + microSD, linking ES-DE / RetroArch art & gamelist.xml metadata. */
    public static Catalogue scan(List<File> romRoots, List<File> mediaRoots, Predicate<String> isInstalled) {
        StringBuilder md = new StringBuilder("collection: Nova Auto-Library\nshortname: nova\n\n");
        Set<String> seenPaths = new HashSet<>();
        int count = 0;

        for (SystemDef sys : SYSTEMS) {
            Set<String> exts = new HashSet<>(Arrays.asList(sys.exts));
            Map<String, File> coverIndex = indexCovers(mediaRoots, sys);
            List<RouteOption> routes = routesForSystem(sys.id, isInstalled);
            RouteOption primary = routes.isEmpty() ? null : routes.get(0);

            for (File root : romRoots) {
                if (root == null || !root.isDirectory()) continue;
                for (String dirName : sys.dirs) {
                    File dir = new File(root, dirName);
                    if (!dir.isDirectory()) continue;
                    Map<String, GamelistMeta> gamelist = loadGamelist(dir, mediaRoots, dirName);
                    File[] files = dir.listFiles();
                    if (files == null) continue;
                    Arrays.sort(files, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                    for (File f : files) {
                        if (!f.isFile() || f.getName().startsWith(".")) continue;
                        String ext = extOf(f.getName());
                        if (!exts.contains(ext)) continue;
                        String abs = f.getAbsolutePath();
                        String dedupeKey = canonicalKey(f);
                        if (!seenPaths.add(dedupeKey)) continue;

                        String base = LastFrame.basename(abs);
                        GamelistMeta gm = gamelist.get(f.getName().toLowerCase(Locale.ROOT));
                        if (gm == null) gm = gamelist.get(base.toLowerCase(Locale.ROOT));
                        String title = (gm != null && !gm.name.isEmpty()) ? gm.name : cleanRomTitle(base);
                        String editionId = "auto:" + sys.id + ":" + Notebook.sha(abs).substring(0, 16);

                        md.append("game: ").append(oneLine(title)).append('\n');
                        md.append("file: ").append(abs).append('\n');
                        md.append("x-edition-id: ").append(editionId).append('\n');
                        md.append("x-system-id: ").append(sys.id).append('\n');
                        md.append("x-system-name: ").append(sys.name).append('\n');
                        md.append("x-size-bytes: ").append(f.length()).append('\n');
                        if (gm != null) {
                            if (!gm.developer.isEmpty()) md.append("developer: ").append(oneLine(gm.developer)).append('\n');
                            if (!gm.genre.isEmpty()) md.append("genre: ").append(oneLine(gm.genre)).append('\n');
                            if (!gm.releaseYear.isEmpty()) md.append("release: ").append(gm.releaseYear).append('\n');
                            if (!gm.desc.isEmpty()) md.append("description: ").append(oneLine(gm.desc)).append('\n');
                        }
                        if (count < 10) {
                            md.append("x-home: true\n");
                            md.append("x-home-order: ").append(count + 1).append('\n');
                        }
                        File cov = findCover(coverIndex, dir, base, title);
                        if (cov != null) md.append("assets.boxFront: ").append(cov.getAbsolutePath()).append('\n');
                        if (primary != null) {
                            md.append("x-launchable: true\n");
                            md.append("x-route-label: ").append(primary.label).append('\n');
                            md.append("launch: ").append(primary.launch).append('\n');
                        } else {
                            md.append("x-launchable: false\n");
                        }
                        md.append('\n');
                        count++;
                    }
                }
            }
        }
        md.append(DroidDeck.entries(romRoots, isInstalled, vol -> new File("/storage/" + vol).isDirectory()));
        return Catalogue.parse(md.toString());
    }

    /** Clean, curated Showcase catalogue so anyone on any device can test Nova's feel immediately. */
    public static Catalogue showcase() {
        String[][] items = {
            {"Chrono Trigger", "snes", "Nintendo SNES (Super Nintendo)", "Squaresoft", "Role Playing Game", "1995 timeless time-travel RPG. Press L2 to flip this cartridge in 3D, R2 to morph skins, or Select for Mechanical Roulette."},
            {"Super Metroid", "snes", "Nintendo SNES (Super Nintendo)", "Nintendo R&D1", "Action / Exploration", "Atmospheric sci-fi classic on Zebes. Demo entry in Showcase Mode; add ROMs to /sdcard/ROMs or your microSD card to play."},
            {"Metal Gear Solid", "psx", "Sony PlayStation", "Konami", "Tactical Espionage", "Shadow Moses Island. Try pressing L2 to flip the jewel case and see the back-of-box specs."},
            {"SSX 3", "ps2", "Sony PlayStation 2", "EA Sports BIG", "Snowboarding", "Peak 1 to Peak 3 seamless freeride. Demo entry in Showcase Mode."},
            {"F-Zero GX", "gc", "Nintendo GameCube", "Amusement Vision", "Futuristic Racing", "60fps high-velocity racing perfection. Demo entry in Showcase Mode."},
            {"Tetris DX", "gbc", "Nintendo Game Boy Color", "Nintendo", "Puzzle", "Switch to Pocket DMG in the Command Palette (R2) for authentic dot-matrix LCD mode."},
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

    private static RouteOption standaloneRoute(String pkg) {
        switch (pkg) {
            case "xyz.aethersx2.android":
                return new RouteOption("NetherSX2 (Standalone)",
                    "am start -n xyz.aethersx2.android/.EmulationActivity -a android.intent.action.MAIN -d \"{file.uri}\" --grant-read-uri-permission -e bootPath \"{file.uri}\"");
            case "org.dolphinemu.dolphinemu":
                return new RouteOption("Dolphin (Standalone)",
                    "am start -n org.dolphinemu.dolphinemu/.ui.main.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission --ez AutoStart true");
            case "org.dolphinemu.mmjr":
                return new RouteOption("Dolphin MMJR",
                    "am start -n org.dolphinemu.mmjr/.ui.main.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission --ez AutoStart true");
            case "org.ppsspp.ppsspp":
                return new RouteOption("PPSSPP (Standalone)",
                    "am start -n org.ppsspp.ppsspp/.PpssppActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.ppsspp.ppssppgold":
                return new RouteOption("PPSSPP Gold",
                    "am start -n org.ppsspp.ppssppgold/org.ppsspp.ppsspp.PpssppActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.github.stenzek.duckstation":
                return new RouteOption("DuckStation (Standalone)",
                    "am start -n com.github.stenzek.duckstation/.EmulationActivity -a android.intent.action.MAIN -d \"{file.uri}\" --grant-read-uri-permission -e bootPath \"{file.uri}\"");
            case "me.magnum.melonds":
                return new RouteOption("melonDS (Standalone)",
                    "am start -n me.magnum.melonds/.ui.emulator.EmulatorActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.dsemu.drastic":
                return new RouteOption("DraStic",
                    "am start -n com.dsemu.drastic/.DraSticActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.azahar_emu.azahar":
                return new RouteOption("Azahar (3DS)",
                    "am start -n org.azahar_emu.azahar/org.citra.citra_emu.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "io.github.lime3ds.android":
                return new RouteOption("Lime3DS",
                    "am start -n io.github.lime3ds.android/org.citra.citra_emu.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.citra.citra_emu":
                return new RouteOption("Citra (3DS)",
                    "am start -n org.citra.citra_emu/.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "dev.eden.eden_emulator":
                return new RouteOption("Eden (Switch)",
                    "am start -n dev.eden.eden_emulator/org.yuzu.yuzu_emu.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.sudachi.sudachi_emu.ea":
                return new RouteOption("Sudachi (Switch)",
                    "am start -n org.sudachi.sudachi_emu.ea/org.sudachi.sudachi_emu.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.citron.citron_emu":
                return new RouteOption("Citron (Switch)",
                    "am start -n org.citron.citron_emu/.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.yuzu.yuzu_emu":
                return new RouteOption("Yuzu (Switch)",
                    "am start -n org.yuzu.yuzu_emu/.activities.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.devmiyax.yabasanshioro2.pro":
                return new RouteOption("Yaba Sanshiro 2 Pro",
                    "am start -n org.devmiyax.yabasanshioro2.pro/org.uoyabause.android.Yabause -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.devmiyax.yabasanshioro2":
                return new RouteOption("Yaba Sanshiro 2",
                    "am start -n org.devmiyax.yabasanshioro2/org.uoyabause.android.Yabause -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.flycast.emulator":
                return new RouteOption("Flycast (Standalone)",
                    "am start -n com.flycast.emulator/.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "io.recompiled.redream":
                return new RouteOption("Redream",
                    "am start -n io.recompiled.redream/.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.mupen64plusae.v3.fzurita.pro":
                return new RouteOption("M64Plus FZ Pro",
                    "am start -n org.mupen64plusae.v3.fzurita.pro/paulscode.android.mupen64plusae.SplashActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.mupen64plusae.v3.fzurita":
                return new RouteOption("M64Plus FZ",
                    "am start -n org.mupen64plusae.v3.fzurita/paulscode.android.mupen64plusae.SplashActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "org.vita3k.emulator":
                return new RouteOption("Vita3K",
                    "am start -n org.vita3k.emulator/.Emulator -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "info.cemu.cemu":
                return new RouteOption("Cemu (Wii U)",
                    "am start -n info.cemu.cemu/.emulation.EmulationActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.winlator":
                return new RouteOption("Winlator",
                    "am start -n com.winlator/.XServerDisplayActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.winlator.cmod":
                return new RouteOption("Winlator CMOD",
                    "am start -n com.winlator.cmod/.XServerDisplayActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            case "com.xiaoji.egggame":
                return new RouteOption("GameHub",
                    "am start -n com.xiaoji.egggame/.MainActivity -a android.intent.action.VIEW -d \"{file.uri}\" --grant-read-uri-permission");
            default:
                return null;
        }
    }

    /** Parses an EmulationStation / ES-DE gamelist.xml into a filename/basename -> GamelistMeta map. */
    public static Map<String, GamelistMeta> parseGamelist(String xml) {
        Map<String, GamelistMeta> out = new HashMap<>();
        if (xml == null || xml.isEmpty()) return out;
        int pos = 0;
        while (true) {
            int open = xml.indexOf("<game", pos);
            if (open < 0) break;
            int gt = xml.indexOf('>', open);
            if (gt < 0) break;
            int close = xml.indexOf("</game>", gt);
            if (close < 0) break;
            String block = xml.substring(gt + 1, close);
            pos = close + 7;
            String path = xmlTag(block, "path");
            if (path.isEmpty()) continue;
            String name = xmlTag(block, "name");
            String desc = xmlTag(block, "desc");
            String dev = xmlTag(block, "developer");
            String genre = xmlTag(block, "genre");
            String rel = xmlTag(block, "releasedate");
            String year = rel.length() >= 4 ? rel.substring(0, 4) : "";
            GamelistMeta meta = new GamelistMeta(name, desc, dev, genre, year);
            String fname = new File(path).getName().toLowerCase(Locale.ROOT);
            if (!fname.isEmpty()) {
                out.put(fname, meta);
                String base = LastFrame.basename(fname).toLowerCase(Locale.ROOT);
                if (!base.isEmpty()) out.put(base, meta);
            }
        }
        return out;
    }

    private static Map<String, GamelistMeta> loadGamelist(File romDir, List<File> mediaRoots, String dirName) {
        List<File> candidates = new ArrayList<>();
        candidates.add(new File(romDir, "gamelist.xml"));
        if (mediaRoots != null) {
            for (File r : mediaRoots) {
                if (r == null) continue;
                File parent = r.getParentFile();
                if (parent != null) {
                    candidates.add(new File(new File(new File(parent, "gamelists"), dirName), "gamelist.xml"));
                }
            }
        }
        for (File xml : candidates) {
            if (!xml.isFile() || xml.length() == 0 || xml.length() > 4 * 1024 * 1024) continue;
            try {
                String raw = new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8);
                Map<String, GamelistMeta> parsed = parseGamelist(raw);
                if (!parsed.isEmpty()) return parsed;
            } catch (IOException ignored) {
                // Skip unreadable gamelist cleanly.
            }
        }
        return new HashMap<>();
    }

    private static String xmlTag(String block, String tag) {
        String open = "<" + tag + ">";
        String close = "</" + tag + ">";
        int s = block.indexOf(open);
        if (s < 0) return "";
        int e = block.indexOf(close, s + open.length());
        if (e < 0) return "";
        return unescapeXml(block.substring(s + open.length(), e).trim());
    }

    private static String unescapeXml(String s) {
        if (s.indexOf('&') < 0) return s;
        return s.replace("&amp;", "&")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&quot;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">");
    }

    private static String oneLine(String s) {
        return s == null ? "" : s.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private static Map<String, File> indexCovers(List<File> mediaRoots, SystemDef sys) {
        Map<String, File> map = new LinkedHashMap<>();
        if (mediaRoots == null) return map;
        String[] buckets = {"covers", "box2dfront", "boxart", "miximages"};
        for (File root : mediaRoots) {
            if (root == null || !root.isDirectory()) continue;
            // 1. Direct Nova boxart layout: <root>/<sysId>/*.png
            indexImageDir(new File(root, sys.id), map);
            // 2. ES-DE / Daijisho / local folder layout
            for (String dirName : sys.dirs) {
                File sysDir = new File(root, dirName);
                if (!sysDir.isDirectory()) continue;
                indexImageDir(sysDir, map);
                for (String b : buckets) {
                    indexImageDir(new File(sysDir, b), map);
                }
            }
            // 2. RetroArch thumbnails layout: <root>/<System Name>/Named_Boxarts/*.png
            if (sys.retroThumbDirs != null) {
                for (String tDir : sys.retroThumbDirs) {
                    File sysThumb = new File(root, tDir);
                    if (!sysThumb.isDirectory()) continue;
                    indexImageDir(new File(sysThumb, "Named_Boxarts"), map);
                }
            }
        }
        return map;
    }

    private static void indexImageDir(File dir, Map<String, File> map) {
        File[] files = dir.isDirectory() ? dir.listFiles() : null;
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile()) continue;
            String ext = extOf(f.getName());
            if (!ext.equals("png") && !ext.equals("jpg") && !ext.equals("jpeg") && !ext.equals("webp")) continue;
            String key = LastFrame.basename(f.getName()).toLowerCase(Locale.ROOT);
            if (!map.containsKey(key)) map.put(key, f);
        }
    }

    private static File findCover(Map<String, File> coverIndex, File romDir, String base, String title) {
        File hit = coverIndex.get(base.toLowerCase(Locale.ROOT));
        if (hit != null) return hit;
        if (title != null && !title.isEmpty()) {
            hit = coverIndex.get(title.toLowerCase(Locale.ROOT));
            if (hit != null) return hit;
        }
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

    private static String canonicalKey(File f) {
        try {
            return f.getCanonicalPath().toLowerCase(Locale.ROOT);
        } catch (IOException e) {
            return f.getAbsolutePath().toLowerCase(Locale.ROOT);
        }
    }

    private static String extOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
