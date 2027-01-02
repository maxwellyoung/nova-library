package info.maxwellyoung.nova;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The catalogue plus history and pins, arranged the way the screens need it. */
public final class Library {
    private static final Map<String, String> SHORT = new HashMap<>();
    static {
        String[][] names = {{"snes", "SNES"}, {"n64", "N64"}, {"gc", "GameCube"}, {"wii", "Wii"}, {"switch", "Switch"},
            {"ps2", "PS2"}, {"psx", "PS1"}, {"psvita", "PS Vita"}, {"dreamcast", "Dreamcast"}, {"saturn", "Saturn"},
            {"nds", "DS"}, {"3ds", "3DS"}, {"psp", "PSP"}, {"gbc", "GBC"}, {"gba", "GBA"}, {"gb", "Game Boy"},
            {"xbox", "Xbox"}, {"pc", "PC"}, {"nes", "NES"}, {"genesis", "Mega Drive"}, {"sms", "Master System"},
            {"gg", "Game Gear"}, {"pce", "PC Engine"}, {"arcade", "Arcade"}, {"pico8", "PICO-8"}};
        for (String[] n : names) SHORT.put(n[0], n[1]);
    }

    private final Catalogue catalogue;
    private final History history;
    private final Shelves shelves;
    private final File artDir;
    private final boolean droidDeck;
    private final Map<String, List<Catalogue.Game>> bySystem = new LinkedHashMap<>();
    private final Map<String, String> systemNames = new HashMap<>();
    private final Map<String, Catalogue.Game> byEdition = new HashMap<>();
    private final List<Catalogue.Game> apps = new ArrayList<>();
    private final List<String> systems = new ArrayList<>();

    public Library(Catalogue catalogue, History history, Shelves shelves, File artDir, boolean droidDeckInstalled) {
        this.catalogue = catalogue;
        this.history = history;
        this.shelves = shelves;
        this.artDir = artDir;
        this.droidDeck = droidDeckInstalled;
        for (Catalogue.Game g : catalogue.games) {
            if (!g.editionId().isEmpty()) byEdition.put(g.editionId(), g);
            if (g.isApp()) {
                apps.add(g);
                continue;
            }
            bySystem.computeIfAbsent(g.systemId(), k -> new ArrayList<>()).add(g);
            systemNames.put(g.systemId(), g.systemName());
        }
        for (List<Catalogue.Game> list : bySystem.values())
            list.sort((a, b) -> a.displayTitle().compareToIgnoreCase(b.displayTitle()));
        apps.sort((a, b) -> a.displayTitle().compareToIgnoreCase(b.displayTitle()));
        systems.addAll(bySystem.keySet());
        // Consoles with the most games first. PC leads when DroidDeck can start it, and trails when nothing can.
        final int pcSide = droidDeckInstalled ? -1 : 1;
        systems.sort((a, b) -> {
            if (a.equals("pc") != b.equals("pc")) return a.equals("pc") ? pcSide : -pcSide;
            return Integer.compare(bySystem.get(b).size(), bySystem.get(a).size());
        });
    }

    /** A console's games with each tagged disc set as one entry (its lowest disc), for browsing. */
    public List<Catalogue.Game> browse(String system) {
        List<Catalogue.Game> out = new ArrayList<>();
        java.util.Set<String> sets = new java.util.HashSet<>();
        for (Catalogue.Game g : games(system)) {
            if (g.discSet().isEmpty()) out.add(g);
            else if (sets.add(g.discSet())) out.add(discs(g).get(0));
        }
        return out;
    }

    /** Every disc in g's set, lowest first; just g when it isn't part of a set. Exact editions are kept. */
    public List<Catalogue.Game> discs(Catalogue.Game g) {
        List<Catalogue.Game> out = new ArrayList<>();
        if (g.discSet().isEmpty()) {
            out.add(g);
            return out;
        }
        for (Catalogue.Game o : games(g.systemId())) if (g.discSet().equals(o.discSet())) out.add(o);
        out.sort((a, b) -> Integer.compare(a.discNumber(), b.discNumber()));
        return out;
    }

    public Catalogue catalogue() { return catalogue; }
    public File artDir() { return artDir; }
    public boolean droidDeckInstalled() { return droidDeck; }

    /** Every game DroidDeck has installed, most recently played first, then by name. */
    public List<Catalogue.Game> droidDeckGames() {
        List<Catalogue.Game> out = new ArrayList<>();
        for (Catalogue.Game g : games("pc")) if (DroidDeck.isRoute(g)) out.add(g);
        out.sort((a, b) -> Long.compare(lastStarted(b.editionId()), lastStarted(a.editionId())));
        return out;
    }
    public List<String> systems() { return systems; }
    public List<Catalogue.Game> games(String system) { return bySystem.getOrDefault(system, Collections.emptyList()); }
    public List<Catalogue.Game> apps() { return apps; }
    public Catalogue.Game byEdition(String id) { return byEdition.get(id); }

    /** Every game (not apps), disc sets as one entry, for search. */
    public List<Catalogue.Game> allGames() {
        List<Catalogue.Game> out = new ArrayList<>();
        for (String system : bySystem.keySet()) out.addAll(browse(system));
        return out;
    }

    /** Newest start of this game, or of any disc in its set. */
    public History.Event lastStart(Catalogue.Game g) {
        History.Event best = null;
        for (Catalogue.Game d : discs(g)) {
            History.Event e = history.lastStart(d.editionId());
            if (e != null && (best == null || e.at > best.at)) best = e;
        }
        return best;
    }

    public long lastStarted(String edition) {
        Catalogue.Game g = byEdition.get(edition);
        History.Event e = g != null ? lastStart(g) : history.lastStart(edition);
        return e == null ? 0 : e.at;
    }

    /** Total tracked away duration across this game (or all discs in its set). */
    public long totalPlayMs(Catalogue.Game g) {
        if (g == null) return 0L;
        long sum = 0L;
        for (Catalogue.Game d : discs(g)) sum += history.totalPlayMs(d.editionId());
        return sum;
    }

    /** Total recorded starts across this game (or all discs in its set). */
    public int starts(Catalogue.Game g) {
        if (g == null) return 0;
        int n = 0;
        for (Catalogue.Game d : discs(g)) n += history.starts(d.editionId());
        return n;
    }

    public History history() { return history; }

    /** True when the game, or some disc in its set, can start. */
    public boolean anyReady(Catalogue.Game g, NovaView.Host host) {
        return playableDisc(g, host) != null;
    }

    /** This game if ready, else the first ready disc in its set, else null. */
    public Catalogue.Game playableDisc(Catalogue.Game g, NovaView.Host host) {
        if (host.readiness(g).ready) return g;
        for (Catalogue.Game d : discs(g)) if (host.readiness(d).ready) return d;
        return null;
    }

    /** Canonical edition representing a game or multi-disc set for favourites. */
    public Catalogue.Game canonical(Catalogue.Game g) {
        List<Catalogue.Game> ds = discs(g);
        return ds.isEmpty() ? g : ds.get(0);
    }

    /** True when this game, or any disc in its set, is favourited. */
    public boolean isFavourite(Catalogue.Game g, Shelves sh) {
        for (Catalogue.Game d : discs(g)) if (sh.isFavourite(d.editionId())) return true;
        return false;
    }

    public String shortName(String system) {
        String s = SHORT.get(system);
        return s != null ? s : systemNames.getOrDefault(system, system);
    }

    public String longName(String system) { return systemNames.getOrDefault(system, shortName(system)); }

    public boolean hasHistory() {
        for (String id : history.recent(20)) {
            Catalogue.Game g = byEdition.get(id);
            if (g != null && !g.isApp()) return true;
        }
        return false;
    }

    /** Recently started games (plus any Home-pinned Android games/apps); with no history, pins then Home picks. */
    public List<Catalogue.Game> continueRow(int limit) {
        List<Catalogue.Game> out = new ArrayList<>();
        java.util.Set<String> sets = new java.util.HashSet<>();
        for (String id : history.recent(64)) {
            Catalogue.Game g = byEdition.get(id);
            boolean allowApp = g != null && g.isApp() && shelves.isPinned(g.editionId());
            // One cover per disc set: the disc started most recently stands for the set.
            if (g != null && (!g.isApp() || allowApp) && out.size() < limit && (g.discSet().isEmpty() || sets.add(g.discSet()))) out.add(g);
        }
        // Always include explicitly Home-pinned Android games/streaming apps if not already in recent history.
        for (Shelves.Entry pin : shelves.pins) {
            Catalogue.Game g = byEdition.get(pin.edition);
            if (g != null && g.isApp() && !out.contains(g) && out.size() < limit) out.add(g);
        }
        if (!out.isEmpty()) return out;
        for (Shelves.Entry pin : shelves.pins) {
            Catalogue.Game g = byEdition.get(pin.edition);
            if (g != null && !out.contains(g) && out.size() < limit) out.add(g);
        }
        List<Catalogue.Game> picks = new ArrayList<>();
        for (Catalogue.Game g : catalogue.games) if (g.home() && !g.isApp()) picks.add(g);
        picks.sort((a, b) -> Integer.compare(a.homeOrder(), b.homeOrder()));
        for (Catalogue.Game g : picks) if (!out.contains(g) && out.size() < limit) out.add(g);
        return out;
    }

    public int readyCount(String system, NovaView.Host host) {
        int n = 0;
        for (Catalogue.Game g : browse(system)) if (anyReady(g, host)) n++;
        return n;
    }

    /** Short suffix for the Home caption: when the game was last started, if known. */
    public String lastLine(Catalogue.Game g) {
        History.Event e = lastStart(g);
        return e == null ? "" : " · last started " + day(e.at);
    }

    /** History as Details shows it: concise and honest (no play time is fabricated). */
    public String historyText(Catalogue.Game g) {
        History.Event e = lastStart(g);
        if (e == null) return "No recorded starts";
        StringBuilder s = new StringBuilder("Last started " + day(e.at));
        if (!e.source.startsWith("nova-")) s.append(" (Pegasus)");
        int starts = 0;
        for (Catalogue.Game d : discs(g)) starts += history.starts(d.editionId());
        if (starts > 1) s.append(" · ").append(starts).append(" starts");
        return s.toString();
    }

    private static final SimpleDateFormat DAY_FMT = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
    private static final Date DAY_BUF = new Date();

    private static synchronized String day(long ms) {
        DAY_BUF.setTime(ms);
        return DAY_FMT.format(DAY_BUF);
    }
}
