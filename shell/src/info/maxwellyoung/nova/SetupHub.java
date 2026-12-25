package info.maxwellyoung.nova;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Curated Android Handheld Ecosystem & Emulator Setup Hub.
 * Upstream project links only (zero mirrors, zero ROMs). Pure Java so package matching,
 * needed-system prioritization, and Obtainium bundle export are host-tested.
 */
public final class SetupHub {
    public static final String CAT_ECOSYSTEM = "Ecosystem & PC";
    public static final String CAT_RETRO = "Retro & Multi-System";
    public static final String CAT_MODERN = "3D & Modern Handhelds";

    public static final class Entry {
        public final String id;
        public final String name;
        public final String author;
        public final String category;
        public final String role;
        public final String url;
        public final String obtainiumUrl;
        public final String apkFilterRegEx;
        public final String[] packages;
        public final String[] systems;

        public Entry(String id, String name, String author, String category, String role, String url,
                     String obtainiumUrl, String apkFilterRegEx, String[] packages, String[] systems) {
            this.id = id;
            this.name = name;
            this.author = author;
            this.category = category;
            this.role = role;
            this.url = url;
            this.obtainiumUrl = obtainiumUrl;
            this.apkFilterRegEx = apkFilterRegEx == null ? "" : apkFilterRegEx;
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
        // Ecosystem, PC gaming & utilities
        list.add(new Entry(
            "gamenative", "GameNative", "utkarshdalal", CAT_ECOSYSTEM,
            "Steam client & PC runner with Frontend Sync to /ROMs/steam",
            "https://github.com/utkarshdalal/GameNative/releases",
            "",
            "",
            new String[] {"app.gamenative"},
            new String[] {"windows", "pc", "steam"}
        ));
        list.add(new Entry(
            "droiddeck", "DroidDeck", "Droid-Deck", CAT_ECOSYSTEM,
            "Native ARM64 Steam Big Picture, Proton & FEX for Android handhelds",
            "https://github.com/Droid-Deck/DroidDeck/releases",
            "https://github.com/Droid-Deck/DroidDeck",
            "^DroidDeck-[0-9.]+\\.apk$",
            new String[] {"com.droiddeck.launcher", "com.droiddeck.app", "dev.droiddeck.app"},
            new String[] {"windows", "pc", "steam"}
        ));
        list.add(new Entry(
            "obtainium", "Obtainium", "ImranR98", CAT_ECOSYSTEM,
            "Automatic GitHub APK updates for Koma and GitHub-hosted emulators",
            "https://github.com/ImranR98/Obtainium/releases",
            "https://github.com/ImranR98/Obtainium",
            "app-arm64-v8a-release\\.apk$",
            new String[] {"dev.imranr.obtainium", "dev.imranr.obtainium.fdroid"},
            new String[] {}
        ));
        list.add(new Entry(
            "syncthing", "Syncthing-Fork", "researchxxl", CAT_ECOSYSTEM,
            "Keep saves and save states in sync across handhelds and PC",
            "https://github.com/researchxxl/syncthing-android/releases",
            "https://github.com/researchxxl/syncthing-android",
            "arm64-v8a\\.apk$",
            new String[] {"com.github.catfriend1.syncthingfork", "com.github.catfriend1.syncthingandroid"},
            new String[] {}
        ));
        list.add(new Entry(
            "winlator", "Winlator CMOD", "coffincolors", CAT_ECOSYSTEM,
            "Windows PC games via Wine / Box64 / Turnip drivers",
            "https://github.com/coffincolors/winlator/releases",
            "https://github.com/coffincolors/winlator",
            "\\.apk$",
            new String[] {"com.winlator.cmod", "com.winlator"},
            new String[] {"windows", "pc"}
        ));
        list.add(new Entry(
            "gamehub", "GameHub", "GameSir", CAT_ECOSYSTEM,
            "Plug-and-play Steam & PC game launcher for Snapdragon handhelds",
            "https://gamehub.xiaoji.com/",
            "",
            "",
            new String[] {"com.xiaoji.egggame"},
            new String[] {"windows", "pc"}
        ));

        // Retro & Multi-system
        list.add(new Entry(
            "retroarch", "RetroArch (64-bit)", "Libretro", CAT_RETRO,
            "SNES, NES, GBA, GB/GBC, MD, N64, PS1, Dreamcast, Arcade + save-state snaps",
            "https://buildbot.libretro.com/stable/",
            "",
            "",
            new String[] {"com.retroarch.aarch64", "com.retroarch"},
            new String[] {"snes", "nes", "gba", "gb", "gbc", "megadrive", "mastersystem", "gamegear", "pce", "arcade", "n64", "pico8", "psx", "ps1", "dreamcast", "dc"}
        ));
        list.add(new Entry(
            "duckstation", "DuckStation", "stenzek", CAT_RETRO,
            "PlayStation 1 with upscaling and PGXP (Android releases via Google Play)",
            "https://play.google.com/store/apps/details?id=com.github.stenzek.duckstation",
            "",
            "",
            new String[] {"com.github.stenzek.duckstation"},
            new String[] {"psx", "ps1"}
        ));
        list.add(new Entry(
            "flycast", "Flycast", "flyinghead", CAT_RETRO,
            "Sega Dreamcast, Naomi & Atomiswave",
            "https://github.com/flyinghead/flycast/releases",
            "https://github.com/flyinghead/flycast",
            "\\.apk$",
            new String[] {"com.flycast.emulator"},
            new String[] {"dreamcast", "dc"}
        ));

        // 3D & Modern Handhelds (Only repos publishing direct vanilla Android APKs on GitHub Releases get obtainiumUrl)
        list.add(new Entry(
            "nethersx2", "NetherSX2", "Trixarian", CAT_MODERN,
            "PlayStation 2 (community patch of AetherSX2; open releases to choose build)",
            "https://github.com/Trixarian/NetherSX2-patch/releases",
            "",
            "",
            new String[] {"xyz.aethersx2.android"},
            new String[] {"ps2"}
        ));
        list.add(new Entry(
            "armsx2", "ARMSX2", "ARMSX2", CAT_MODERN,
            "Open-source PlayStation 2 emulator for Android (active successor)",
            "https://github.com/ARMSX2/ARMSX2/releases",
            "",
            "",
            new String[] {"xyz.armsx2.android", "com.armsx2.app"},
            new String[] {"ps2"}
        ));
        list.add(new Entry(
            "dolphin", "Dolphin Emulator", "Dolphin Team", CAT_MODERN,
            "GameCube & Wii with Vulkan + per-game controller profiles",
            "https://dolphin-emu.org/download/",
            "",
            "",
            new String[] {"org.dolphinemu.dolphinemu", "org.dolphinemu.dolphinemu.debug"},
            new String[] {"gc", "gamecube", "wii"}
        ));
        list.add(new Entry(
            "ppsspp", "PPSSPP", "Henrik Rydgard", CAT_MODERN,
            "PlayStation Portable at 4x resolution and 60fps",
            "https://www.ppsspp.org/download/",
            "",
            "",
            new String[] {"org.ppsspp.ppsspp", "org.ppsspp.ppssppgold"},
            new String[] {"psp"}
        ));
        list.add(new Entry(
            "azahar", "Azahar (3DS)", "azahar-emu", CAT_MODERN,
            "Nintendo 3DS (active Citra successor; dual-screen ready)",
            "https://github.com/azahar-emu/azahar/releases",
            "https://github.com/azahar-emu/azahar",
            "azahar-android-vanilla-.*\\.apk$",
            new String[] {"org.azahar_emu.azahar", "io.github.lime3ds.android"},
            new String[] {"3ds", "n3ds"}
        ));
        list.add(new Entry(
            "melonds", "melonDS", "rafaelvcaetano", CAT_MODERN,
            "Nintendo DS with dual-screen presentation support",
            "https://github.com/rafaelvcaetano/melonDS-android/releases",
            "https://github.com/rafaelvcaetano/melonDS-android",
            "\\.apk$",
            new String[] {"me.magnum.melonds", "me.magnum.melonds.nightly"},
            new String[] {"nds", "ds"}
        ));
        list.add(new Entry(
            "cemu", "Cemu (Android fork)", "SSimco", CAT_MODERN,
            "Nintendo Wii U community Android port with Vulkan support",
            "https://github.com/SSimco/Cemu/releases",
            "https://github.com/SSimco/Cemu",
            "\\.apk$",
            new String[] {"info.cemu.cemu"},
            new String[] {"wiiu"}
        ));
        list.add(new Entry(
            "eden", "Eden", "eden-emu", CAT_MODERN,
            "Nintendo Switch (active community successor to Yuzu / Sudachi)",
            "https://git.eden-emu.dev/eden-emu",
            "",
            "",
            new String[] {"dev.eden.eden_emulator", "dev.legacy.eden_emulator"},
            new String[] {"switch"}
        ));
        list.add(new Entry(
            "vita3k", "Vita3K", "Vita3K", CAT_MODERN,
            "PlayStation Vita with custom Turnip Vulkan driver support",
            "https://github.com/Vita3K/Vita3K-Android/releases",
            "https://github.com/Vita3K/Vita3K-Android",
            "\\.apk$",
            new String[] {"org.vita3k.emulator"},
            new String[] {"psvita", "vita"}
        ));
        CATALOG = Collections.unmodifiableList(list);
    }

    private SetupHub() {}

    public static List<StatusItem> evaluate(Predicate<String> pkgCheck, Set<String> presentSystems) {
        // First pass: systems already handled by an installed emulator do not trigger amber warnings on competing apps.
        java.util.Set<String> covered = new java.util.HashSet<>();
        boolean[] installedFlags = new boolean[CATALOG.size()];
        for (int i = 0; i < CATALOG.size(); i++) {
            Entry e = CATALOG.get(i);
            boolean inst = e.isInstalled(pkgCheck);
            installedFlags[i] = inst;
            if (inst) {
                for (String s : e.systems) covered.add(s);
            }
        }
        java.util.Set<String> uncovered = new java.util.HashSet<>();
        if (presentSystems != null) {
            for (String s : presentSystems) {
                if (!covered.contains(s)) uncovered.add(s);
            }
        }
        List<StatusItem> neededMissing = new ArrayList<>();
        List<StatusItem> optionalMissing = new ArrayList<>();
        List<StatusItem> installed = new ArrayList<>();
        for (int i = 0; i < CATALOG.size(); i++) {
            Entry e = CATALOG.get(i);
            boolean inst = installedFlags[i];
            boolean need = inst ? e.isNeededBy(presentSystems) : e.isNeededBy(uncovered);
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

    /** Generates a schema-valid Obtainium multi-app export JSON including required author & double-encoded additionalSettings. */
    public static String buildObtainiumPackJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"apps\": [\n");
        appendObtainiumApp(sb, "info.maxwellyoung.nova", "https://github.com/maxwellyoung/nova-library",
            "maxwellyoung", "Koma", "^koma\\.apk$", true);
        for (Entry e : CATALOG) {
            if (e.obtainiumUrl == null || e.obtainiumUrl.isEmpty()) continue;
            String pkg = e.packages.length > 0 ? e.packages[0] : ("app." + e.id);
            sb.append(",\n");
            appendObtainiumApp(sb, pkg, e.obtainiumUrl, e.author, e.name, e.apkFilterRegEx, true);
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    private static void appendObtainiumApp(StringBuilder sb, String id, String url, String author,
                                           String name, String apkRegex, boolean stableOnly) {
        String innerJson = "{\"includePrereleases\":" + (!stableOnly)
            + ",\"fallbackToOlderReleases\":true"
            + ",\"apkFilterRegEx\":\"" + escape(apkRegex) + "\""
            + ",\"appName\":\"" + escape(name) + "\"}";
        sb.append("    {\n");
        sb.append("      \"id\": \"").append(escape(id)).append("\",\n");
        sb.append("      \"url\": \"").append(escape(url)).append("\",\n");
        sb.append("      \"author\": \"").append(escape(author)).append("\",\n");
        sb.append("      \"name\": \"").append(escape(name)).append("\",\n");
        sb.append("      \"preferredApkIndex\": 0,\n");
        sb.append("      \"additionalSettings\": \"").append(escape(innerJson)).append("\"\n");
        sb.append("    }");
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
