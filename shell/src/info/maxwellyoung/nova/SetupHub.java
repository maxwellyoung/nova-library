package info.maxwellyoung.nova;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Curated Late-2026 Android Handheld Ecosystem & Emulator Setup Hub.
 * 100% official upstream repositories and websites (zero mirrors, zero ROMs).
 * Pure Java so package matching, needed-system detection, and Obtainium pack export
 * are unit-tested on the host.
 */
public final class SetupHub {
    public static final String CAT_ECOSYSTEM = "Ecosystem & PC";
    public static final String CAT_RETRO = "Retro & Multi-System";
    public static final String CAT_MODERN = "3D & Modern Handhelds";

    public static final class Entry {
        public final String id;
        public final String name;
        public final String category;
        public final String role;
        public final String url;
        public final String obtainiumUrl;
        public final String[] packages;
        public final String[] systems;

        public Entry(String id, String name, String category, String role, String url,
                     String obtainiumUrl, String[] packages, String[] systems) {
            this.id = id;
            this.name = name;
            this.category = category;
            this.role = role;
            this.url = url;
            this.obtainiumUrl = obtainiumUrl;
            this.packages = packages;
            this.systems = systems;
        }

        public boolean isInstalled(Predicate<String> pkgCheck) {
            if (pkgCheck == null) return false;
            for (String p : packages) {
                if (pkgCheck.test(p)) return true;
            }
            return false;
        }

        public boolean isNeededBy(Set<String> presentSystems) {
            if (presentSystems == null || presentSystems.isEmpty()) return false;
            for (String s : systems) {
                if (presentSystems.contains(s)) return true;
            }
            return false;
        }
    }

    public static final class StatusItem {
        public final Entry entry;
        public final boolean installed;
        public final boolean needed;

        public StatusItem(Entry entry, boolean installed, boolean needed) {
            this.entry = entry;
            this.installed = installed;
            this.needed = needed;
        }

        public String badge() {
            if (installed) return "Installed";
            if (needed) return "Needed for your ROMs";
            return "Recommended";
        }
    }

    public static final List<Entry> CATALOG;
    static {
        List<Entry> list = new ArrayList<>();
        // Ecosystem, PC gaming & utilities (Late 2026 Android Handheld Essentials)
        list.add(new Entry(
            "droiddeck", "DroidDeck", CAT_ECOSYSTEM,
            "Native ARM64 Steam Big Picture, Proton & FEX for Android handhelds",
            "https://github.com/Droid-Deck/DroidDeck/releases",
            "https://github.com/Droid-Deck/DroidDeck",
            new String[] {"com.droiddeck.app", "dev.droiddeck.app"},
            new String[] {"windows", "pc"}
        ));
        list.add(new Entry(
            "obtainium", "Obtainium", CAT_ECOSYSTEM,
            "Automatic GitHub APK updates for Koma and every emulator below",
            "https://github.com/ImranR98/Obtainium/releases",
            "https://github.com/ImranR98/Obtainium",
            new String[] {"dev.imranr.obtainium", "dev.imranr.obtainium.fdroid"},
            new String[] {}
        ));
        list.add(new Entry(
            "syncthing", "Syncthing-Fork", CAT_ECOSYSTEM,
            "Sync saves and save states seamlessly across handhelds and PC",
            "https://github.com/Catfriend1/syncthing-android/releases",
            "https://github.com/Catfriend1/syncthing-android",
            new String[] {"com.github.catfriend1.syncthingandroid"},
            new String[] {}
        ));
        list.add(new Entry(
            "winlator", "Winlator CMOD", CAT_ECOSYSTEM,
            "Windows PC games via Wine / Box64 / Turnip drivers",
            "https://github.com/coffincolors/winlator/releases",
            "https://github.com/coffincolors/winlator",
            new String[] {"com.winlator.cmod", "com.winlator"},
            new String[] {"windows", "pc"}
        ));
        list.add(new Entry(
            "gamehub", "GameHub", CAT_ECOSYSTEM,
            "Plug-and-play Steam & PC game launcher for Snapdragon handhelds",
            "https://gamehub.xiaoji.com/",
            "",
            new String[] {"com.xiaoji.egggame"},
            new String[] {"windows", "pc"}
        ));

        // Retro & Multi-system
        list.add(new Entry(
            "retroarch", "RetroArch (64-bit)", CAT_RETRO,
            "SNES, NES, GBA, GB/GBC, Mega Drive, N64, Arcade, PICO-8 + save-state snaps",
            "https://buildbot.libretro.com/stable/",
            "",
            new String[] {"com.retroarch.aarch64", "com.retroarch"},
            new String[] {"snes", "nes", "gba", "gb", "gbc", "megadrive", "mastersystem", "gamegear", "pce", "arcade", "n64", "pico8"}
        ));
        list.add(new Entry(
            "duckstation", "DuckStation", CAT_RETRO,
            "PlayStation 1 with upscaling, PGXP, and instant save-state thumbnails",
            "https://github.com/stenzek/duckstation/releases",
            "https://github.com/stenzek/duckstation",
            new String[] {"com.github.stenzek.duckstation"},
            new String[] {"psx", "ps1"}
        ));
        list.add(new Entry(
            "flycast", "Flycast", CAT_RETRO,
            "Sega Dreamcast, Naomi & Atomiswave",
            "https://github.com/flyinghead/flycast/releases",
            "https://github.com/flyinghead/flycast",
            new String[] {"com.flycast.emulator"},
            new String[] {"dreamcast", "dc"}
        ));

        // 3D & Modern Handhelds (Late 2026 standard stack)
        list.add(new Entry(
            "nethersx2", "NetherSX2", CAT_MODERN,
            "PlayStation 2 (community patch of AetherSX2 with frontend intents)",
            "https://github.com/Trixarian/NetherSX2-patch/releases",
            "https://github.com/Trixarian/NetherSX2-patch",
            new String[] {"xyz.aethersx2.android"},
            new String[] {"ps2"}
        ));
        list.add(new Entry(
            "dolphin", "Dolphin Emulator", CAT_MODERN,
            "GameCube & Wii with Vulkan + per-game controller profiles",
            "https://dolphin-emu.org/download/",
            "https://github.com/dolphin-emu/dolphin",
            new String[] {"org.dolphinemu.dolphinemu", "org.dolphinemu.dolphinemu.debug"},
            new String[] {"gc", "gamecube", "wii"}
        ));
        list.add(new Entry(
            "ppsspp", "PPSSPP", CAT_MODERN,
            "PlayStation Portable at 4x resolution and 60fps",
            "https://www.ppsspp.org/download/",
            "https://github.com/hrydgard/ppsspp",
            new String[] {"org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"},
            new String[] {"psp"}
        ));
        list.add(new Entry(
            "azahar", "Azahar (3DS)", CAT_MODERN,
            "Nintendo 3DS (active Citra successor; dual-screen ready)",
            "https://github.com/azahar-emu/azahar/releases",
            "https://github.com/azahar-emu/azahar",
            new String[] {"org.azahar_emu.azahar", "io.github.lime3ds.android"},
            new String[] {"3ds", "n3ds"}
        ));
        list.add(new Entry(
            "melonds", "melonDS", CAT_MODERN,
            "Nintendo DS with dual-screen presentation support",
            "https://github.com/rafaelvcaetano/melonDS-android/releases",
            "https://github.com/rafaelvcaetano/melonDS-android",
            new String[] {"me.magnum.melonds", "me.magnum.melonds.nightly"},
            new String[] {"nds", "ds"}
        ));
        list.add(new Entry(
            "cemu", "Cemu (Android)", CAT_MODERN,
            "Nintendo Wii U with Vulkan and dual-screen GamePad support",
            "https://github.com/SSimco/Cemu/releases",
            "https://github.com/SSimco/Cemu",
            new String[] {"info.cemu.cemu"},
            new String[] {"wiiu"}
        ));
        list.add(new Entry(
            "eden", "Eden", CAT_MODERN,
            "Nintendo Switch (active community successor to Yuzu / Sudachi)",
            "https://git.eden-emu.dev/eden-emu",
            "",
            new String[] {"dev.eden.eden_emulator", "dev.legacy.eden_emulator"},
            new String[] {"switch"}
        ));
        list.add(new Entry(
            "vita3k", "Vita3K", CAT_MODERN,
            "PlayStation Vita with custom Turnip Vulkan driver support",
            "https://github.com/Vita3K/Vita3K-Android/releases",
            "https://github.com/Vita3K/Vita3K-Android",
            new String[] {"org.vita3k.emulator"},
            new String[] {"psvita", "vita"}
        ));
        CATALOG = Collections.unmodifiableList(list);
    }

    private SetupHub() {}

    /** Evaluates installation and ROM-folder need for every item, prioritizing missing-but-needed apps first. */
    public static List<StatusItem> evaluate(Predicate<String> pkgCheck, Set<String> presentSystems) {
        List<StatusItem> neededMissing = new ArrayList<>();
        List<StatusItem> optionalMissing = new ArrayList<>();
        List<StatusItem> installed = new ArrayList<>();
        for (Entry e : CATALOG) {
            boolean inst = e.isInstalled(pkgCheck);
            boolean need = e.isNeededBy(presentSystems);
            StatusItem item = new StatusItem(e, inst, need);
            if (inst) installed.add(item);
            else if (need) neededMissing.add(item);
            else optionalMissing.add(item);
        }
        List<StatusItem> ordered = new ArrayList<>(CATALOG.size());
        ordered.addAll(neededMissing);
        ordered.addAll(optionalMissing);
        ordered.addAll(installed);
        return ordered;
    }

    /** Generates a valid Obtainium multi-app export JSON covering Koma + every GitHub-hosted 2026 tool. */
    public static String buildObtainiumPackJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"apps\": [\n");
        sb.append("    {\n");
        sb.append("      \"id\": \"info.maxwellyoung.nova\",\n");
        sb.append("      \"url\": \"https://github.com/maxwellyoung/nova-library\",\n");
        sb.append("      \"author\": \"maxwellyoung\",\n");
        sb.append("      \"name\": \"Koma\",\n");
        sb.append("      \"preferredApkIndex\": 0\n");
        sb.append("    }");
        for (Entry e : CATALOG) {
            if (e.obtainiumUrl == null || e.obtainiumUrl.isEmpty()) continue;
            String pkg = e.packages.length > 0 ? e.packages[0] : ("app." + e.id);
            sb.append(",\n    {\n");
            sb.append("      \"id\": \"").append(escape(pkg)).append("\",\n");
            sb.append("      \"url\": \"").append(escape(e.obtainiumUrl)).append("\",\n");
            sb.append("      \"name\": \"").append(escape(e.name)).append("\",\n");
            sb.append("      \"preferredApkIndex\": 0\n");
            sb.append("    }");
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
