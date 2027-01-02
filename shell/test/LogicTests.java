import info.maxwellyoung.nova.ArtFetcher;
import info.maxwellyoung.nova.AutoScan;
import info.maxwellyoung.nova.Beaten;
import info.maxwellyoung.nova.Catalogue;
import info.maxwellyoung.nova.CrashGuard;
import info.maxwellyoung.nova.DroidDeck;
import info.maxwellyoung.nova.DualScreenMath;
import info.maxwellyoung.nova.SelfUpdate;
import info.maxwellyoung.nova.SetupHub;
import info.maxwellyoung.nova.Focus;
import info.maxwellyoung.nova.GamepadInput;
import info.maxwellyoung.nova.History;
import info.maxwellyoung.nova.Hotkeys;
import info.maxwellyoung.nova.Json;
import info.maxwellyoung.nova.LastFrame;
import info.maxwellyoung.nova.Notebook;
import info.maxwellyoung.nova.Overrides;
import info.maxwellyoung.nova.Parked;
import info.maxwellyoung.nova.Prefs;
import info.maxwellyoung.nova.SaveCopies;
import info.maxwellyoung.nova.SessionTags;
import info.maxwellyoung.nova.LaunchSpec;
import info.maxwellyoung.nova.Query;
import info.maxwellyoung.nova.Shelves;
import info.maxwellyoung.nova.StorageAudit;
import info.maxwellyoung.nova.Themes;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Plain-Java tests for the shell's logic layer (no JUnit, no Android). Run by build.sh. */
public final class LogicTests {
    static int passed;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        passed++;
    }

    public static void main(String[] args) throws Exception {
        catalogue();
        discs();
        launch();
        focus();
        history();
        shelves();
        query();
        json();
        saveCopies();
        notebook();
        themes();
        lastFrame();
        autoScan();
        gamepadInput();
        hotkeysAndStorage();
        prefs();
        String saves = System.getenv("NOVA_REAL_SAVES");
        if (saves != null && new File(saves).isDirectory()) realSaves(new File(saves));
        String real = System.getenv("NOVA_REAL_CATALOGUE");
        if (real != null && new File(real).exists()) realCatalogue(new File(real));
        System.out.println("logic tests: " + passed + " checks passed");
    }

    static void discs() {
        Catalogue c = Catalogue.parse("game: Metal Gear Solid (USA) (Disc 2)\nx-edition-id: e:mgs2\nx-disc-set-id: s1\nx-disc-set-name: Metal Gear Solid (USA)\nx-disc-number: 2\n\n"
            + "game: Metal Gear Solid (USA) (Disc 1)\nx-edition-id: e:mgs1\nx-disc-set-id: s1\nx-disc-set-name: Metal Gear Solid (USA)\n\n"
            + "game: Tetris\nx-edition-id: e:tet\n");
        Catalogue.Game d2 = c.games.get(0), d1 = c.games.get(1), t = c.games.get(2);
        check(d2.discSet().equals("s1") && d2.discNumber() == 2, "disc set and explicit x-disc-number");
        check(d1.discNumber() == 1, "disc number fallback from title");
        check(d2.setTitle().equals("Metal Gear Solid"), "set title is prettified: " + d2.setTitle());
        check(d1.noteKey().equals(d2.noteKey()) && d1.noteKey().equals("set:s1"), "discs share one noteKey");
        check(t.discSet().isEmpty() && t.discNumber() == 0 && t.setTitle().equals("Tetris") && t.noteKey().equals("e:tet"), "single entries are their own set");
    }

    static void catalogue() {
        String text = "collection: Personal\nshortname: p\n\n"
            + "game: Legend of Zelda, The - A Link to the Past\nfile: /sdcard/ROMs/snes/z.zip\n"
            + "x-edition-id: nova:snes:1\nx-system-id: snes\nx-home: true\nx-home-order: 2\nx-launchable: true\n"
            + "description: first line\n  second line\n  .\n  fourth\n"
            + "assets.boxFront: art/z.png\n"
            + "launch: am start -n a.b/.C\n\n"
            + "game: Untitled\nfiles: /x\n";
        Catalogue c = Catalogue.parse(text);
        check(c.games.size() == 2, "two games, collection skipped");
        Catalogue.Game g = c.games.get(0);
        check(g.displayTitle().equals("The Legend of Zelda: A Link to the Past"), "pretty title");
        check(g.home() && g.declaredLaunchable() && g.homeOrder() == 2, "home fields");
        check(g.get("description").equals("first line\nsecond line\n\nfourth"), "continuation lines: " + g.get("description"));
        check(c.games.get(1).file().equals("/x"), "files alias");
        check(g.boxArt().equals("art/z.png"), "mixed-case keys are found");
        check(c.warnings.size() == 1 && c.warnings.get(0).contains("no x-edition-id"), "missing edition warned");
        check(c.games.get(1).homeOrder() == Integer.MAX_VALUE, "missing order sorts last");
    }

    static void launch() {
        LaunchSpec s = LaunchSpec.parse("am start --user 0 -n com.retroarch.aarch64/com.retroarch.browser.retroactivity.RetroActivityFuture "
            + "-e ROM \"/storage/emulated/0/ROMs/snesna/Chrono Trigger (U) [!].zip\" -e LIBRETRO /data/x.so --esn QUITFOCUS "
            + "--activity-clear-top --activity-clear-task --activity-no-history");
        check(s.ok(), "retroarch parses: " + s.error);
        check(s.packageName().equals("com.retroarch.aarch64"), "package");
        check(s.className().equals("com.retroarch.browser.retroactivity.RetroActivityFuture"), "class");
        check(s.extras.get("ROM").equals("/storage/emulated/0/ROMs/snesna/Chrono Trigger (U) [!].zip"), "quoted extra with spaces");
        check(s.extras.containsKey("QUITFOCUS") && s.extras.get("QUITFOCUS") == null, "--esn");
        check(s.flags.equals(Arrays.asList("activity-clear-top", "activity-clear-task", "activity-no-history")), "flags");
        LaunchSpec d = LaunchSpec.parse("am start -n org.dolphinemu.dolphinemu/.ui.main.MainActivity -a android.intent.action.VIEW -d 'file:///a b.iso' --ez autoStart true");
        check(d.ok() && d.className().equals("org.dolphinemu.dolphinemu.ui.main.MainActivity"), "relative class");
        check(d.data.equals("file:///a b.iso") && Boolean.TRUE.equals(d.extras.get("autoStart")), "data and --ez");
        check(!LaunchSpec.parse("am start -n a/.B --weird 1").ok(), "unknown option refused");
        check(!LaunchSpec.parse("am start -n").ok(), "missing value refused");
        check(!LaunchSpec.parse("rm -rf /").ok(), "non-am refused");
        check(!LaunchSpec.parse("am start -e K \"unclosed").ok(), "unclosed quote refused");
        LaunchSpec p = LaunchSpec.parse("am start -n x/.E -d \"{file.uri}\" --grant-read-uri-permission -e boot \"{file.dir}/{file.name}\"")
            .expand(n -> n.equals("file.uri") ? "content://f/1" : n.equals("file.dir") ? "/r/ps 2" : n.equals("file.name") ? "a b.chd" : null);
        check(p.ok() && p.grantRead && p.data.equals("content://f/1") && p.extras.get("boot").equals("/r/ps 2/a b.chd"), "placeholders: " + p.error);
        check(!LaunchSpec.parse("am start -n x/.E -d {file.nope}").expand(n -> null).ok(), "unknown placeholder refused");
        LaunchSpec v = LaunchSpec.parse("am start -a android.intent.action.VIEW https://example.org/");
        check(v.ok() && v.data.equals("https://example.org/"), "trailing uri");
    }

    static void focus() {
        // Two rows: three tiles on top, one wide button below the middle tile.
        List<Focus.Item> it = new ArrayList<>();
        it.add(new Focus.Item("a", 0, 0, 100, 100));
        it.add(new Focus.Item("b", 120, 0, 220, 100));
        it.add(new Focus.Item("c", 240, 0, 340, 100));
        it.add(new Focus.Item("d", 100, 140, 260, 180));
        check(Focus.move(it, 0, 1, 0) == 1, "right to b");
        check(Focus.move(it, 1, 1, 0) == 2, "right to c");
        check(Focus.move(it, 2, 1, 0) == -1, "right edge stays");
        check(Focus.move(it, 0, 0, 1) == 3, "down to d");
        check(Focus.move(it, 3, 0, -1) == 1, "up returns to the aligned tile");
        check(Focus.move(it, 3, 1, 0) == -1, "left/right never leaves the line");
        check(Focus.move(new ArrayList<>(), 0, 1, 0) == -1, "empty stays");
    }

    static void history() throws Exception {
        File dir = Files.createTempDirectory("nova-history").toFile();
        File f = new File(dir, "history.tsv");
        Catalogue c = Catalogue.parse("game: A\nfile: /r/a.zip\nx-edition-id: e:a\n\ngame: B\nfile: /r/b.zip\nx-edition-id: e:b\n");
        History h = new History(f);
        List<String[]> plays = new ArrayList<>();
        plays.add(new String[] {"/r/a.zip", "1000", "600"});
        plays.add(new String[] {"/r/b.zip", "2000", "60"});
        plays.add(new String[] {"/gone.zip", "3000", "60"});
        int[] r = h.importPegasus(plays, c);
        check(r[0] == 2 && r[1] == 1, "imported 2, unmatched 1");
        check(h.importPegasus(plays, c)[0] == 0, "second import adds nothing");
        h.append(5000_000, "e:a", "nova-launch", -1);
        check(h.recent(5).equals(Arrays.asList("e:a", "e:b")), "recent order, unique: " + h.recent(5));
        check(h.last("e:b").source.equals("pegasus-launch") && h.last("e:b").durationMs == -1, "pegasus rows are launches with unknown duration");
        h.append(5001_000, "e:a", "nova-away", 30_000);
        check(h.last("e:a").source.equals("nova-away") && h.lastStart("e:a").source.equals("nova-launch"), "lastStart skips time-away rows");
        History again = new History(f);
        check(again.events().size() == 4 && again.lastStart("e:a").source.equals("nova-launch"), "persisted");
        Files.write(f.toPath(), "garbage line\n1\te:x\tnova-launch\tNaN\n".getBytes(), java.nio.file.StandardOpenOption.APPEND);
        check(new History(f).events().size() == 4, "damaged lines skipped");
    }

    static void shelves() throws Exception {
        File dir = Files.createTempDirectory("nova-shelves").toFile();
        File f = new File(dir, "shelves.tsv");
        Shelves s = new Shelves(f);
        check(s.unreadable == null, "fresh store readable");
        check(s.toggleFavourite("e:1", "One") == null && s.isFavourite("e:1"), "favourite on");
        check(s.toggleFavourite("e:1", "One") == null && !s.isFavourite("e:1"), "favourite off");
        check(s.toggleFavourite("", "x") != null, "no edition id refused");
        for (int i = 0; i < 12; i++) check(s.toggleRotation("e:" + i, "G" + i) == null, "rotation add " + i);
        check(s.toggleRotation("e:99", "Extra") != null && s.rotation.size() == 12, "rotation limit refuses, displaces nothing");
        check(s.move(s.rotation, 0, 1) == null && s.rotation.get(1).edition.equals("e:0"), "reorder");
        check(s.newShelf("  Ten-minute   adrenaline ", "e:1", "One") == null, "new shelf");
        Shelves.Shelf sh = s.shelves.get(0);
        check(sh.name.equals("Ten-minute adrenaline") && s.onShelf(sh, "e:1"), "name collapsed, edition added");
        check(s.newShelf("TEN-MINUTE ADRENALINE", "e:2", "Two") != null, "duplicate name refused");
        check(s.newShelf("   ", "e:2", "Two") != null, "blank name refused");
        check(s.deleteShelf(sh) != null, "non-empty shelf not deleted");
        check(s.toggleOnShelf(sh, "e:1", "One") == null && s.deleteShelf(sh) == null && s.shelves.isEmpty(), "empty shelf deleted");
        check(s.newShelf("Dreamlike", "e:3", "Three\twith tab") == null, "second shelf");
        Shelves again = new Shelves(f);
        check(again.rotation.size() == 12 && again.rotation.get(1).edition.equals("e:0"), "rotation persisted in order");
        check(again.shelves.size() == 1 && again.shelves.get(0).id.equals("shelf:2"), "shelf ids never reused");
        check(again.shelves.get(0).members.get(0).title.equals("Three with tab"), "titles cleaned");
        Files.write(f.toPath(), "garbage\n".getBytes());
        Shelves bad = new Shelves(f);
        check(bad.unreadable != null && bad.toggleFavourite("e:1", "x") != null, "unreadable file refuses edits");
        check(new String(Files.readAllBytes(f.toPath())).equals("garbage\n"), "unreadable file left untouched");
        File seeded = new File(dir, "seed.tsv");
        Shelves sd = new Shelves(seeded);
        sd.seedPins(Arrays.asList("nova:snes:1"), e -> "Chrono Trigger");
        check(sd.isPinned("nova:snes:1"), "old pins seeded once");
        // Verify failed Shelves disk writes roll back in-memory mutations (so retries don't hit phantom duplicates).
        File blockDir = new File(dir, "blocked-file");
        Files.write(blockDir.toPath(), "not a dir".getBytes("UTF-8"));
        Shelves failS = new Shelves(new File(blockDir, "shelves.tsv"));
        boolean threwNew = false;
        try { failS.newShelf("Tonight", "e:1", "One"); } catch (java.io.IOException e) { threwNew = true; }
        check(threwNew && failS.shelves.isEmpty(), "failed newShelf rolls back memory");
        boolean threwFav = false;
        try { failS.toggleFavourite("e:1", "One"); } catch (java.io.IOException e) { threwFav = true; }
        check(threwFav && !failS.isFavourite("e:1"), "failed toggleFavourite rolls back memory");
        // Verify atomic setFavouriteSet removes multiple discs in one save.
        check(s.toggleFavourite("e:d1", "MGS") == null && s.toggleFavourite("e:d2", "MGS") == null, "two legacy disc favs");
        check(s.setFavouriteSet(Arrays.asList("e:d1", "e:d2"), "e:d1", "MGS", false) == null, "atomic set unfav");
        check(!s.isFavourite("e:d1") && !s.isFavourite("e:d2"), "both discs removed atomically");
    }

    static void query() {
        Catalogue c = Catalogue.parse("game: Pokémon Snap\nx-edition-id: a\nx-system-id: n64\nx-system-name: Nintendo 64\ngenre: Photography\n\n"
            + "game: Legend of Zelda, The - Ocarina of Time\nx-edition-id: b\nx-system-id: n64\nx-system-name: Nintendo 64\n\n"
            + "game: Chrono Trigger\nx-edition-id: c\nx-system-id: snes\nx-system-name: Super Nintendo\n");
        Query q = new Query();
        q.text = "pokemon";
        check(q.run(c.games, g -> true, g -> false, g -> 0).size() == 1, "accent-insensitive search");
        q.text = "zelda ocarina";
        check(q.run(c.games, g -> true, g -> false, g -> 0).size() == 1, "all words must match");
        q.text = "";
        q.system = "n64";
        check(q.run(c.games, g -> true, g -> false, g -> 0).size() == 2, "console filter");
        q.system = null;
        q.status = Query.Status.READY;
        check(q.run(c.games, g -> g.editionId().equals("c"), g -> false, g -> 0).size() == 1, "ready filter");
        q.status = Query.Status.ALL;
        q.sort = Query.Sort.RECENT;
        List<Catalogue.Game> r = q.run(c.games, g -> true, g -> false, g -> g.editionId().equals("b") ? 5 : 0);
        check(r.get(0).editionId().equals("b"), "recent sort");
        q.sort = Query.Sort.TITLE;
        check(q.run(c.games, g -> true, g -> false, g -> 0).get(1).editionId().equals("a"), "title sort uses display titles");
    }

    static void json() {
        java.util.Map<String, Object> m = Json.obj(Json.parse("{\"a\":[1,2.5,\"x\\n\\u00e9\"],\"b\":{\"c\":true,\"d\":null}}"));
        check(Json.arr(m.get("a")).get(0).equals(1L) && Json.arr(m.get("a")).get(1).equals(2.5), "numbers");
        check(Json.arr(m.get("a")).get(2).equals("x\né"), "escapes");
        check(Json.obj(m.get("b")).get("c").equals(Boolean.TRUE) && Json.obj(m.get("b")).containsKey("d"), "nested");
        for (String bad : new String[] {"{\"a\":1,\"a\":2}", "[1,]", "{} x", "\"open", "{\"a\" 1}"}) {
            boolean refused = false;
            try { Json.parse(bad); } catch (IllegalArgumentException e) { refused = true; }
            check(refused, "refuses " + bad);
        }
    }

    static void saveCopies() throws Exception {
        File dir = Files.createTempDirectory("nova-saves").toFile();
        File arch = new File(dir, "archives");
        arch.mkdirs();
        byte[] data = "save bytes".getBytes("UTF-8");
        String sha = hex(java.security.MessageDigest.getInstance("SHA-256").digest(data));
        Files.write(new File(arch, sha + ".nvs").toPath(), data);
        String entry = "{\"addedAt\":\"2026-11-10T01:00:00Z\",\"bytes\":" + data.length + ",\"capturedAt\":\"2026-11-09T01:00:00Z\",\"checkpointId\":\"c1\",\"files\":1,"
            + "\"identity\":{\"editionId\":\"e:1\",\"kind\":\"memory-card\",\"recipeId\":\"r\",\"runtime\":{\"core\":\"snes9x\",\"name\":\"RetroArch\",\"version\":\"1.20\"}},"
            + "\"name\":\"Before the boss\",\"payloadBytes\":10,\"pinned\":true,\"sha256\":\"" + sha + "\"}";
        Files.write(new File(dir, "catalogue.json").toPath(), ("{\"entries\":[" + entry + "],\"schemaVersion\":1,\"source\":\"verified-passport-export-v1\"}").getBytes("UTF-8"));
        SaveCopies sc = SaveCopies.open(dir);
        check(sc.unavailable == null && sc.forEdition("e:1").size() == 1 && sc.forEdition("e:2").isEmpty(), "edition filter: " + sc.unavailable);
        SaveCopies.Copy c = sc.forEdition("e:1").get(0);
        check(c.name.equals("Before the boss") && c.pinned && c.runtime.equals("RetroArch 1.20 snes9x"), "fields");
        check(sc.check(c) == null, "intact archive matches");
        Files.write(new File(arch, sha + ".nvs").toPath(), "save bytez".getBytes("UTF-8"));
        check(sc.check(c) != null && sc.check(c).startsWith("Changed"), "tampered archive caught");
        new File(arch, sha + ".nvs").delete();
        check(sc.check(c).startsWith("Missing"), "missing archive caught");
        check(SaveCopies.open(Files.createTempDirectory("none").toFile()).unavailable != null, "no bundle is explained");
        Files.write(new File(dir, "catalogue.json").toPath(), "{\"schemaVersion\":2,\"entries\":[]}".getBytes("UTF-8"));
        check(SaveCopies.open(dir).unavailable.contains("unknown schema"), "future schema refused");
    }

    static void notebook() throws Exception {
        File dir = Files.createTempDirectory("nova-notes").toFile();
        Notebook nb = new Notebook(dir, "e:1");
        check(nb.stopping() == null, "empty notebook");
        check(nb.add("  ", 1) != null, "empty note refused");
        check(nb.add("Stopped at the\tsewer\ngate", 1000) == null && nb.add("Beat the boss", 2000) == null, "two notes");
        check(nb.stopping().text.equals("Beat the boss"), "newest is the stopping note");
        check(nb.toggleCleared(nb.notes.get(0)) == null && nb.stopping().text.startsWith("Stopped at"), "clear falls back, text kept");
        Notebook again = new Notebook(dir, "e:1");
        check(again.notes.size() == 2 && again.notes.get(0).cleared && again.notes.get(1).text.equals("Stopped at the\tsewer\ngate"), "persisted with escapes");
        check(new Notebook(dir, "e:2").notes.isEmpty(), "other editions separate");
        check(nb.add("x", 1) == null && new Notebook(dir, "untagged:foo").add("x", 1) != null, "untagged refused");
        // Verify failed disk write rolls back in-memory mutation.
        File blocker = Files.createTempDirectory("nova-nb-fail").toFile();
        File blocked = new File(blocker, "as-file");
        Files.write(blocked.toPath(), "not a dir".getBytes("UTF-8"));
        Notebook failNb = new Notebook(blocked, "e:fail");
        boolean threw = false;
        try { failNb.add("Should rollback", 3000); } catch (java.io.IOException e) { threw = true; }
        check(threw && failNb.notes.isEmpty() && failNb.stopping() == null, "failed write rolls back memory");
    }

    static void themes() {
        check(Themes.ALL.length == 7, "seven architectural skins");
        for (Themes.Palette t : Themes.ALL) {
            check(Themes.byId(t.id) == t, "byId " + t.id);
            double inkC = Themes.contrast(t.ink, t.ground);
            double quietC = Themes.contrast(t.quiet, t.ground);
            double faintC = Themes.contrast(t.faint, t.ground);
            double faintSlabC = Themes.contrast(t.faint, t.slab);
            double okC = Themes.contrast(t.ok, t.ground);
            double okSlabC = Themes.contrast(t.ok, t.slab);
            double okRaisedC = Themes.contrast(t.ok, t.raised);
            double warnC = Themes.contrast(t.warn, t.ground);
            double warnSlabC = Themes.contrast(t.warn, t.slab);
            double warnRaisedC = Themes.contrast(t.warn, t.raised);
            double starC = Themes.contrast(t.star, t.ground);
            double starSlabC = Themes.contrast(t.star, t.slab);
            double starRaisedC = Themes.contrast(t.star, t.raised);
            check(inkC >= 10.0, t.id + " ink contrast: " + inkC);
            check(Themes.contrast(t.ink, t.raised) >= 7.0, t.id + " ink on raised contrast");
            check(Themes.contrast(t.ground, t.accent) >= 4.5, t.id + " ground on accent primary button contrast: " + Themes.contrast(t.ground, t.accent));
            check(quietC >= 5.0, t.id + " quiet contrast: " + quietC);
            check(faintC >= 4.5, t.id + " faint on ground contrast: " + faintC);
            check(faintSlabC >= 4.5, t.id + " faint on slab contrast: " + faintSlabC);
            check(okC >= 4.5 && okSlabC >= 4.5 && okRaisedC >= 4.5, t.id + " ok contrast: " + okC + "/" + okSlabC + "/" + okRaisedC);
            check(warnC >= 4.5 && warnSlabC >= 4.5 && warnRaisedC >= 4.5, t.id + " warn contrast: " + warnC + "/" + warnSlabC + "/" + warnRaisedC);
            check(starC >= 4.5 && starSlabC >= 4.5 && starRaisedC >= 4.5, t.id + " star contrast: " + starC + "/" + starSlabC + "/" + starRaisedC);
            check(t.specLine != null && !t.specLine.isEmpty(), t.id + " spec line present");
        }
        check(Themes.effective(Themes.RAMS, true, 2, false) == Themes.NOIR, "auto night switches to Noir at 2 AM");
        check(Themes.effective(Themes.RAMS, true, 2, true) == Themes.RAMS, "explicit late-night override preserves chosen skin");
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(2026, java.util.Calendar.DECEMBER, 3, 2, 15, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        long at2am = cal.getTimeInMillis();
        long until2am = Themes.nightOverrideUntil(at2am);
        cal.set(java.util.Calendar.HOUR_OF_DAY, 6);
        cal.set(java.util.Calendar.MINUTE, 0);
        check(until2am == cal.getTimeInMillis(), "2 AM override ends at 06:00 same morning");
        cal.set(2026, java.util.Calendar.DECEMBER, 3, 23, 30, 0);
        long at1130pm = cal.getTimeInMillis();
        long until1130pm = Themes.nightOverrideUntil(at1130pm);
        cal.set(2026, java.util.Calendar.DECEMBER, 4, 6, 0, 0);
        check(until1130pm == cal.getTimeInMillis(), "23:30 override ends at 06:00 next morning");
        cal.set(2026, java.util.Calendar.DECEMBER, 3, 14, 0, 0);
        check(Themes.nightOverrideUntil(cal.getTimeInMillis()) == 0L, "daytime pick sets no night override");
        check(Themes.byId("obsidian") == Themes.NOIR && Themes.byId("stealth") == Themes.NOIR, "legacy theme IDs map cleanly");
        check(Themes.next(Themes.FAMICOM) == Themes.NOIR, "theme cycle wraps");
        check(Themes.RAMS.ringStyle == Themes.RING_BRACKETS && !Themes.RAMS.monoMeta, "Field 01 brackets and clean sans");
        check(Themes.PAPER.ringStyle == Themes.RING_MAT && !Themes.PAPER.serifTitles, "Archival Paper mat and clean sans titles");
        check(Themes.PVM.surfaceStyle == Themes.SURF_SCANLINE && Themes.PVM.ringStyle == Themes.RING_TALLY && Themes.PVM.monoMeta, "PVM aperture grille, tally lamp, and monospace");
        check(Themes.MIDNIGHT.cardRadius == 6f && Themes.MIDNIGHT.surfaceStyle == Themes.SURF_GLASS && Themes.MIDNIGHT.bevelColor != 0, "PS2 Midnight bevel geometry and glass sheen");
        check(Themes.FAMICOM.surfaceStyle == Themes.SURF_NONE && Themes.FAMICOM.ringStyle == Themes.RING_MAT && Themes.FAMICOM.matInner != 0, "Famicom satin lacquer and brass mat");
        check(Themes.DMG.light && Themes.DMG.cardRadius == 2f && Themes.DMG.ringStyle == Themes.RING_SHARP, "Pocket DMG transflective LCD");
        check(Themes.mix(0xFF000000, 0xFFFFFFFF, 0f) == 0xFF000000 && Themes.mix(0xFF000000, 0xFFFFFFFF, 1f) == 0xFFFFFFFF, "mix endpoints");
    }

    static void lastFrame() throws Exception {
        check(LastFrame.basename("/sdcard/ROMs/snes/Chrono Trigger (U) [!].zip").equals("Chrono Trigger (U) [!]"), "basename strips ext");
        File root = Files.createTempDirectory("nova-lastframe").toFile();
        File states = new File(root, "states/Snes9x");
        File shots = new File(root, "screenshots");
        File manuals = new File(root, "manuals");
        states.mkdirs();
        shots.mkdirs();
        manuals.mkdirs();
        File older = new File(states, "Chrono Trigger (U) [!].state.png");
        File newer = new File(states, "Chrono Trigger (U) [!].state.auto.png");
        File newerShot = new File(shots, "Chrono Trigger (U) [!]-261202.png");
        File other = new File(states, "Super Mario World.state.auto.png");
        Files.write(older.toPath(), new byte[] {1, 2});
        Files.write(newer.toPath(), new byte[] {3, 4});
        Files.write(newerShot.toPath(), new byte[] {9, 9});
        Files.write(other.toPath(), new byte[] {5, 6});
        older.setLastModified(1_700_000_000_000L);
        newer.setLastModified(1_700_000_060_000L);
        newerShot.setLastModified(1_700_000_120_000L);
        LastFrame.Found found = LastFrame.find(Arrays.asList("Chrono Trigger (U) [!]"), Arrays.asList(new File(root, "states")), Arrays.asList(shots));
        check(found != null && found.image.equals(newer) && found.source.startsWith("Save state frame"), "save state outranks newer plain screenshot");
        LastFrame.Found shotFallback = LastFrame.find(Arrays.asList("Chrono Trigger (U) [!]"), Arrays.asList(new File(root, "empty-states")), Arrays.asList(shots));
        check(shotFallback != null && shotFallback.image.equals(newerShot) && shotFallback.source.startsWith("Screenshot"), "falls back to screenshot when no state exists");
        File esde = new File(root, "esde/snes/covers");
        esde.mkdirs();
        Files.write(new File(esde, "Chrono Trigger (U) [!].png").toPath(), new byte[] {8, 8});
        check(LastFrame.find(Arrays.asList("Chrono Trigger (U) [!]"), Arrays.asList(new File(root, "empty-states")), Arrays.asList(new File(root, "esde"))) == null, "never mistakes box covers for in-game screenshots");
        check(LastFrame.find(Arrays.asList("Unplayed Game"), Arrays.asList(new File(root, "states")), Arrays.asList(shots)) == null, "honest null when none");
        File mFile = new File(manuals, "Chrono Trigger.txt");
        Files.write(mFile.toPath(), "Codec: 140.15\nUse Luminaire on Magus.".getBytes("UTF-8"));
        String manual = LastFrame.readManual(manuals, "e:ct", "/r/ct.zip", "Chrono Trigger");
        check(manual != null && manual.contains("140.15"), "reads local field manual pamphlet");
    }

    static void autoScan() throws Exception {
        check(AutoScan.cleanRomTitle("Chrono Trigger (USA) [!]").equals("Chrono Trigger"), "cleanRomTitle strips tags");
        check(AutoScan.cleanRomTitle("Legend of Zelda, The - A Link to the Past (USA)").equals("The Legend of Zelda: A Link to the Past"), "cleanRomTitle prettifies");
        Catalogue demo = AutoScan.showcase();
        check(demo.games.size() == 8 && demo.games.get(0).home() && !demo.games.get(0).declaredLaunchable(), "showcase has 8 honest demo entries");

        File root = Files.createTempDirectory("nova-autoscan").toFile();
        File roms = new File(root, "ROMs");
        File snes = new File(roms, "snes");
        File ps2 = new File(roms, "ps2");
        File media = new File(root, "ES-DE/downloaded_media/snes/covers");
        snes.mkdirs();
        ps2.mkdirs();
        media.mkdirs();
        Files.write(new File(snes, "Chrono Trigger (USA).sfc").toPath(), new byte[] {1, 2, 3});
        Files.write(new File(ps2, "SSX 3 (USA).chd").toPath(), new byte[] {4, 5, 6});
        Files.write(new File(media, "Chrono Trigger (USA).png").toPath(), new byte[] {7, 8});

        Catalogue scanned = AutoScan.scan(Arrays.asList(roms), Arrays.asList(new File(root, "ES-DE/downloaded_media")),
            pkg -> pkg.equals("com.retroarch.aarch64"));
        check(scanned.games.size() == 2, "autoscan found both ROMs");
        Catalogue.Game ct = scanned.games.get(0), ssx = scanned.games.get(1);
        check(ct.displayTitle().equals("Chrono Trigger") && ct.declaredLaunchable() && ct.boxArt().endsWith("Chrono Trigger (USA).png"), "SNES ROM ready with ES-DE cover");
        check(LaunchSpec.parse(ct.launch()).ok(), "auto-generated RetroArch route parses");
        check(ssx.displayTitle().equals("SSX 3") && !ssx.declaredLaunchable(), "PS2 ROM honestly unlaunchable when NetherSX2 not installed");
    }

    static void gamepadInput() {
        List<String> log = new ArrayList<>();
        GamepadInput gp = new GamepadInput(new GamepadInput.Sink() {
            @Override public void onMove(int dx, int dy) { log.add("move:" + dx + "," + dy); }
            @Override public void onStartRepeat(int dx, int dy, long delayMs, boolean fromHat) {
                log.add("rep:" + dx + "," + dy + ":" + (fromHat ? "hat" : "stick"));
            }
            @Override public void onCancelRepeat() { log.add("cancel"); }
            @Override public void onEdgeReset() { log.add("edgeReset"); }
            @Override public void onFlip() { log.add("flip"); }
            @Override public void onFlipPeek(float fraction) { log.add(String.format(java.util.Locale.ROOT, "peek:%.2f", fraction)); }
            @Override public void onPalette() { log.add("palette"); }
        });

        // 1. Retroid Xbox-mode D-pad (AXIS_HAT_X = +1) moves right & schedules HAT repeat, release resets edge.
        gp.onMotion(1f, 0f, 0f, 0f, 0f, 0f, 1000L);
        check(log.contains("move:1,0") && log.contains("rep:1,0:hat"), "HAT right moves and schedules hat repeat");
        // Dual KEYCODE_DPAD_RIGHT within 35 ms must dedupe (never double-step).
        int beforeDedupe = log.size();
        gp.onDpadKeyDown(1, 0, 0, 1015L);
        check(log.size() == beforeDedupe, "dual KEY+HAT within dedupe window does not double-move");
        // Key repeat (repeatCount > 0) always moves.
        gp.onDpadKeyDown(1, 0, 1, 1020L);
        check(log.get(log.size() - 1).equals("move:1,0"), "key repeat moves cleanly");
        // Release HAT back to center cancels repeat and resets edge.
        log.clear();
        gp.onMotion(0f, 0f, 0f, 0f, 0f, 0f, 1200L);
        check(log.contains("cancel") && log.contains("edgeReset"), "HAT release cancels repeat and resets edge");

        // 2. Retro-mode KEYCODE_DPAD_DOWN followed immediately by HAT_Y=+1 dedupes cleanly.
        log.clear();
        gp.onDpadKeyDown(0, 1, 0, 2000L);
        gp.onMotion(0f, 1f, 0f, 0f, 0f, 0f, 2010L);
        int moveCount = 0;
        for (String s : log) if (s.equals("move:0,1")) moveCount++;
        check(moveCount == 1, "KEY then HAT within dedupe window moves exactly once");
        gp.onMotion(0f, 0f, 0f, 0f, 0f, 0f, 2100L);

        // 3. D-pad HAT has priority over simultaneous stick deflection.
        log.clear();
        gp.onMotion(-1f, 0f, 0.95f, 0f, 0f, 0f, 3000L);
        check(log.contains("move:-1,0") && !log.contains("move:1,0"), "HAT left wins over right stick deflection");
        gp.onMotion(0f, 0f, 0f, 0f, 0f, 0f, 3100L);

        // 4. Analog L2/R2 triggers fire with Schmitt hysteresis and dedupe against digital L2/R2 keys.
        log.clear();
        gp.onMotion(0f, 0f, 0f, 0f, 0.8f, 0f, 4000L);
        gp.onMotion(0f, 0f, 0f, 0f, 0.7f, 0f, 4020L); // still held -> no re-fire
        check(!gp.onTriggerKeyDown(true, 4030L), "digital L2 right after analog L2 dedupes");
        gp.onMotion(0f, 0f, 0f, 0f, 0.1f, 0.9f, 4200L); // release L2, pull R2
        int flips = 0, pals = 0;
        for (String s : log) {
            if (s.equals("flip")) flips++;
            if (s.equals("palette")) pals++;
        }
        check(flips == 1 && pals == 1, "analog L2 flips once and R2 opens palette once");

        // 5. Analog L2 half-squeeze emits smooth peek fraction without flipping, then resets on release.
        log.clear();
        gp.onMotion(0f, 0f, 0f, 0f, 0.36f, 0f, 5000L);
        gp.onMotion(0f, 0f, 0f, 0f, 0.02f, 0f, 5040L);
        boolean sawPeek = false, sawZero = false, flippedHalf = false;
        for (String s : log) {
            if (s.startsWith("peek:") && !s.equals("peek:0.00")) sawPeek = true;
            if (s.equals("peek:0.00")) sawZero = true;
            if (s.equals("flip")) flippedHalf = true;
        }
        check(sawPeek && sawZero && !flippedHalf, "L2 half-squeeze peeks smoothly and springs back without flipping");
    }

    static void hotkeysAndStorage() throws Exception {
        // Day/night automatic OLED Stealth skin shift
        check(Themes.effective(Themes.PAPER, true, 14) == Themes.PAPER, "daytime preserves Analogue Paper");
        check(Themes.effective(Themes.PAPER, true, 23) == Themes.STEALTH, "23:00 auto-shifts to OLED Stealth");
        check(Themes.effective(Themes.PAPER, true, 4) == Themes.STEALTH, "04:00 stays in OLED Stealth");
        check(Themes.effective(Themes.PAPER, false, 23) == Themes.PAPER, "disabled auto-night keeps preferred skin");

        // Atomic Park-to-Mac manifest roundtrip
        File parkFile = new File(Files.createTempDirectory("nova-parked").toFile(), "parked.tsv");
        Parked pk = new Parked(parkFile);
        check(pk.toggleWantPark("ps2:ssx3", "/sdcard/ROMs/ps2/SSX 3.chd", "SSX 3", 1800000000L), "toggle queues WANT_PARK");
        check(Parked.WANT_PARK.equals(pk.stateOf("ps2:ssx3")) && pk.countByState(Parked.WANT_PARK) == 1, "queued count is 1");
        Parked pk2 = new Parked(parkFile);
        check(Parked.WANT_PARK.equals(pk2.stateOf("ps2:ssx3")) && pk2.get("ps2:ssx3").bytes == 1800000000L, "parked.tsv persists atomically across reload");
        check(!pk2.toggleWantPark("ps2:ssx3", "/sdcard/ROMs/ps2/SSX 3.chd", "SSX 3", 1800000000L), "second toggle unparks cleanly");
        check(pk2.stateOf("ps2:ssx3") == null, "unparked item removed");

        // Atomic Beaten completion logbook roundtrip
        File beatFile = new File(Files.createTempDirectory("nova-beaten").toFile(), "beaten.tsv");
        Beaten bt = new Beaten(beatFile);
        check(bt.toggle("snes:ct", 1733100000000L, 7200000L, "Chrono Trigger"), "toggle stamps beaten");
        check(bt.isBeaten("snes:ct") && bt.count() == 1, "beaten count is 1");
        Beaten bt2 = new Beaten(beatFile);
        check(bt2.isBeaten("snes:ct") && bt2.get("snes:ct").awayMs == 7200000L, "beaten.tsv persists atomically");
        check(!bt2.toggle("snes:ct", 1733100000000L, 0L, "Chrono Trigger") && bt2.count() == 0, "second toggle clears beaten");

        // Multi-frame LastFrame.findAll timeline ordering (states before screenshots, newest first)
        File tl = Files.createTempDirectory("nova-timeline").toFile();
        File stDir = new File(tl, "states"), shDir = new File(tl, "shots");
        stDir.mkdirs(); shDir.mkdirs();
        File st1 = new File(stDir, "CT.state1.png"), st2 = new File(stDir, "CT.state2.png"), sh1 = new File(shDir, "CT-261202.png");
        Files.write(st1.toPath(), new byte[] {1}); st1.setLastModified(1000L);
        Files.write(st2.toPath(), new byte[] {2}); st2.setLastModified(3000L);
        Files.write(sh1.toPath(), new byte[] {3}); sh1.setLastModified(5000L);
        List<LastFrame.Found> timeline = LastFrame.findAll(Arrays.asList("CT"), Arrays.asList(stDir), Arrays.asList(shDir), 5);
        check(timeline.size() == 3 && timeline.get(0).image.equals(st2) && timeline.get(1).image.equals(st1) && timeline.get(2).image.equals(sh1),
            "findAll ranks newest state frames before screenshots");

        // Session pace classifier (Quick hit vs Deep campaign)
        Catalogue paceCat = AutoScan.showcase();
        check(Catalogue.sessionPace(paceCat.games.get(0)) == 2, "Chrono Trigger classifies as Deep session");
        check(Catalogue.sessionPace(paceCat.games.get(3)) == 1, "SSX 3 classifies as Quick hit");
        check(Hotkeys.IN_GAME.size() == 7, "7 unified in-game hotkeys");
        for (Hotkeys.Binding b : Hotkeys.IN_GAME) {
            check("Select".equals(b.mod) && !b.key.isEmpty() && !b.action.isEmpty(), "every in-game hotkey uses Select chord");
        }
        check(Hotkeys.SHELL.size() == 4, "4 core shell bindings");

        File root = Files.createTempDirectory("nova-storage-audit").toFile();
        File ps2 = new File(root, "ROMs/ps2");
        File snes = new File(root, "ROMs/snes");
        File psp = new File(root, "ROMs/psp");
        File pspSaves = new File(root, "ROMs/psp/PSP/SAVEDATA");
        File bios = new File(root, "ROMs/BIOS");
        File states = new File(root, "RetroArch/states");
        File esdeThemes = new File(root, "ES-DE/themes");
        File esdeMedia = new File(root, "ES-DE/downloaded_media/snes/covers");
        File pegasus = new File(root, "pegasus-frontend");
        ps2.mkdirs(); snes.mkdirs(); psp.mkdirs(); pspSaves.mkdirs(); bios.mkdirs(); states.mkdirs(); esdeThemes.mkdirs(); esdeMedia.mkdirs(); pegasus.mkdirs();
        Files.write(new File(ps2, "ssx3.chd").toPath(), new byte[4096]);
        Files.write(new File(snes, "ct.sfc").toPath(), new byte[1024]);
        Files.write(new File(psp, "pw.iso").toPath(), new byte[2048]);
        Files.write(new File(pspSaves, "INSTALL.DAT").toPath(), new byte[8192]);
        Files.write(new File(bios, "scph.bin").toPath(), new byte[4096]);
        Files.write(new File(states, "ct.state").toPath(), new byte[512]);
        Files.write(new File(esdeThemes, "theme.xml").toPath(), new byte[2048]);
        Files.write(new File(esdeMedia, "ct.png").toPath(), new byte[256]);
        Files.write(new File(pegasus, "metadata.txt").toPath(), new byte[128]);

        StorageAudit.Report r = StorageAudit.scan(
            128L * 1024 * 1024 * 1024, 60L * 1024 * 1024 * 1024,
            root, null, Arrays.asList(states), Arrays.asList(new File(root, "ES-DE/downloaded_media")), true
        );
        check(r.usedBytes == 68L * 1024 * 1024 * 1024, "storage arithmetic exact");
        check(r.buckets.size() == 4, "4 storage buckets");
        check(r.buckets.get(0).bytes == 7168 && r.buckets.get(0).files == 3 && r.buckets.get(0).topItems.get(0).label.equals("PS2"), "ROMs exclude BIOS and PSP/SAVEDATA and sort largest first");
        // Multi-volume microSD aggregation combines PS2 across internal + external SD without double-counting
        File sd = Files.createTempDirectory("nova-sd-audit").toFile();
        File sdPs2 = new File(sd, "ROMs/ps2");
        sdPs2.mkdirs();
        Files.write(new File(sdPs2, "mgs2.chd").toPath(), new byte[10240]);
        StorageAudit.Report rMulti = StorageAudit.scan(
            128L * 1024 * 1024 * 1024, 60L * 1024 * 1024 * 1024,
            root, Arrays.asList(root, sd), null, Arrays.asList(states), Arrays.asList(new File(root, "ES-DE/downloaded_media")), true
        );
        check(rMulti.buckets.get(0).bytes == 17408 && rMulti.buckets.get(0).files == 4
            && rMulti.buckets.get(0).topItems.get(0).label.equals("PS2")
            && rMulti.buckets.get(0).topItems.get(0).files == 2
            && rMulti.buckets.get(0).topItems.get(0).bytes == 14336,
            "StorageAudit aggregates internal + microSD ROMs per system without double-counting");
        check(r.buckets.get(1).bytes == 512, "saves measured");
        check(r.buckets.get(2).bytes == 256, "ES-DE downloaded_media counted as Artwork");
        check(r.buckets.get(3).bytes == 2176 && !r.buckets.get(3).safeToArchive, "legacy bucket excludes downloaded_media and guards active Pegasus catalogue");
        check(StorageAudit.formatBytes(135724).equals("133 KB") && StorageAudit.formatBytes(2L * 1024 * 1024 * 1024).equals("2.00 GB"), "byte formatter clean");
    }

    static void prefs() throws Exception {
        check(Prefs.formatClock(0, 5, false).equals("12:05 AM"), "12h midnight");
        check(Prefs.formatClock(12, 0, false).equals("12:00 PM"), "12h noon");
        check(Prefs.formatClock(20, 52, false).equals("8:52 PM"), "12h evening");
        check(Prefs.formatClock(9, 7, false).equals("9:07 AM"), "12h morning");
        check(Prefs.formatClock(0, 5, true).equals("00:05"), "24h midnight");
        check(Prefs.formatClock(20, 52, true).equals("20:52"), "24h evening");

        check(Prefs.cycleAudioMode(Prefs.AUDIO_ALL, 1) == Prefs.AUDIO_HAPTICS, "audio forward");
        check(Prefs.cycleAudioMode(Prefs.AUDIO_ALL, -1) == Prefs.AUDIO_MUTED, "audio backward wrap");
        check(Prefs.cycleAmbientGlow(Prefs.GLOW_VIVID, 1) == Prefs.GLOW_SUBTLE, "glow forward");
        check(Prefs.cycleAmbientGlow(Prefs.GLOW_OFF, 1) == Prefs.GLOW_VIVID, "glow wrap");
        check(Prefs.cycleCurtainSec(45, 1) == 120, "curtain 45 -> 120");
        check(Prefs.cycleCurtainSec(120, 1) == 0, "curtain 120 -> off");
        check(Prefs.cycleCurtainSec(0, -1) == 120, "curtain reverse");
        check(Prefs.clampCurtainFace(Prefs.FACE_FLAP) == Prefs.FACE_FLAP, "a saved Split-Flap choice survives");
        for (int old : new int[] {-1, 0, 2, 3, 4, 5, 6, 7, 99})
            check(Prefs.clampCurtainFace(old) == Prefs.FACE_FRAME, "saved clock face " + old + " becomes Last Frame");
        check(Prefs.cycleCurtainFace(Prefs.FACE_FRAME) == Prefs.FACE_FLAP
            && Prefs.cycleCurtainFace(Prefs.FACE_FLAP) == Prefs.FACE_FRAME, "clock faces swap");
        check(new Prefs().curtainFace == Prefs.FACE_FRAME, "Last Frame is the default clock");
        check(Prefs.clockNight(12 * 60) == 0f && Prefs.clockNight(21 * 60 + 30) == 0f, "clock is in day dress until 21:30");
        check(Math.abs(Prefs.clockNight(21 * 60 + 45) - 0.5f) < 0.001f
            && Math.abs(Prefs.clockNight(7 * 60 + 15) - 0.5f) < 0.001f, "clock fades at dusk and dawn");
        check(Prefs.clockNight(22 * 60) == 1f && Prefs.clockNight(0) == 1f && Prefs.clockNight(6 * 60 + 59) == 1f
            && Prefs.clockNight(7 * 60 + 30) == 0f, "clock is in night dress 22:00 to 07:00");
        check(Prefs.clockBrightness(0.8f, 0f) == 0.8f && Prefs.clockBrightness(-1f, 0f) == -1f, "day clock leaves brightness alone");
        check(Math.abs(Prefs.clockBrightness(0.8f, 1f) - Prefs.CLOCK_NIGHT_BRIGHTNESS) < 0.001f
            && Prefs.clockBrightness(0.01f, 1f) <= 0.01f, "night clock dims, and never brightens");
        check("08".equals(Prefs.clockLines(20, 7, false)[0]) && "07".equals(Prefs.clockLines(20, 7, false)[1])
            && "12".equals(Prefs.clockLines(0, 0, false)[0]) && "00".equals(Prefs.clockLines(0, 0, true)[0]), "clock lines keep two digits");
        check(java.util.Arrays.equals(Prefs.flapCards(21, 5, false), new String[] {"9", "05", "PM"})
            && java.util.Arrays.equals(Prefs.flapCards(0, 30, false), new String[] {"12", "30", "AM"})
            && java.util.Arrays.equals(Prefs.flapCards(9, 5, true), new String[] {"09", "05", ""}), "flap cards print what the leaves would");
        int[] pic = new int[40 * 30];
        check(Prefs.clockCrop(pic, 40, 30) == null, "an all-black frame is no clock picture");
        java.util.Arrays.fill(pic, 240);
        check(Prefs.clockCrop(pic, 40, 30) == null, "nor is an all-white one");
        java.util.Arrays.fill(pic, 0);
        for (int y = 5; y < 25; y++) for (int x = 4; x < 36; x++) pic[y * 40 + x] = 40 + (x < 20 ? 0 : (x * 31 + y * 17) % 200);
        int[] crop = Prefs.clockCrop(pic, 40, 30);
        check(crop != null && crop[0] == 4 && crop[1] == 5 && crop[2] == 36 && crop[3] == 25, "black bars are trimmed");
        check(Prefs.clockFocus(pic, 40, crop, 16) >= 17, "the slice follows the action");
        java.util.Arrays.fill(pic, 90);
        check(Prefs.clockFocus(pic, 40, new int[] {0, 0, 40, 30}, 20) == 10, "and stays central when nothing stands out");
        int[] hist = new int[256];
        for (int i = 0; i < 60; i++) hist[i] = 100;
        int[] tone = Prefs.clockTone(hist, 6000);
        boolean rising = true;
        for (int i = 1; i < 256; i++) rising &= tone[i] >= tone[i - 1];
        check(rising && tone[0] >= 255 * Prefs.CLOCK_TONE_FLOOR - 1 && tone[30] > 105 && tone[255] <= 240, "a dark scene is lifted, in order, off black");
        float[] lab = new float[3];
        for (int rgb : new int[] {0xFF000000, 0xFFFFFFFF, 0xFFC9573A, 0xFF2040E0}) {
            Prefs.toLab(rgb, lab);
            check(Prefs.fromLab(lab[0], lab[1], lab[2], 0f) == rgb, "OKLab round trip " + Integer.toHexString(rgb));
        }
        check("Sat 2 January, PM  ·  81% charging  ·  SSX 3".equals(Prefs.clockReveal("Sat 2 January", "PM", 81, true, "SSX 3"))
            && "Sat 2 January".equals(Prefs.clockReveal("Sat 2 January", "", -1, false, "")), "clock reveal leaves out what it doesn't know");
        check("CART".equals(Prefs.mediaPrefix("snes")) && "DISC".equals(Prefs.mediaPrefix("ps2"))
            && "DISC".equals(Prefs.mediaPrefix("xbox")) && "LAST".equals(Prefs.mediaPrefix("arcade")),
            "truthful media prefix per console");
        check("CART".equals(Prefs.archivePrefix("snes")) && "DISC".equals(Prefs.archivePrefix("xbox"))
            && "ARCHIVE".equals(Prefs.archivePrefix("arcade")),
            "archive prefix never emits LAST on box backs");
        // Verify all pure-#000 OLED Desk Clock text tokens (including effective alpha on black) clear WCAG AA >= 4.5:1
        int[][] clockPairs = {
            {Prefs.CLOCK_INK, 255}, {Prefs.CLOCK_META, 255}, {Prefs.CLOCK_EMBER_INK, 255}
        };
        for (int ci = 0; ci < clockPairs.length; ci++) {
            int col = clockPairs[ci][0];
            int al = clockPairs[ci][1];
            int r = (((col >> 16) & 0xFF) * al) / 255;
            int g = (((col >> 8) & 0xFF) * al) / 255;
            int b = ((col & 0xFF) * al) / 255;
            int blended = 0xFF000000 | (r << 16) | (g << 8) | b;
            check(Themes.contrast(blended, 0xFF000000) >= 4.5,
                "OLED Desk Clock text token #" + ci + " clears 4.5:1 on #000");
        }

        Prefs p = new Prefs();
        p.clock24h = false;
        p.audioMode = Prefs.AUDIO_HAPTICS;
        p.curtainSec = 45;
        check(!p.soundEnabled() && p.hapticsEnabled(), "haptics-only mode disables sound only");
        check(p.summary().equals("12h · Haptics · 45s curtain"), "prefs summary compact");
        p.ambientGlow = Prefs.GLOW_SUBTLE;
        check(Math.abs(p.glowFactor() - 0.45f) < 0.01f, "subtle glow factor");
        check(Prefs.jumpLetter("The Legend of Zelda").equals("L"), "jump letter skips leading The");
        check(Prefs.jumpLetter("1942").equals("#"), "jump letter numeric bucket");
        check(Prefs.jumpLetter("Chrono Trigger").equals("C"), "jump letter alpha");

        check(Prefs.cycleSysFilter(Prefs.FILTER_ALL) == Prefs.FILTER_READY, "system filter cycles");
        check(Prefs.cycleSysFilter(Prefs.FILTER_BEATEN) == Prefs.FILTER_ALL, "system filter wraps");
        check(Prefs.sysFilterLabel(Prefs.FILTER_UNPLAYED).equals("Unplayed"), "filter label");
        check(Prefs.sysSortLabel(Prefs.SORT_RECENT).equals("Last played"), "sort label");
        check(Prefs.formatSessionWrap(45_000L) == null, "session wrap hidden under 1 min");
        check(Prefs.formatSessionWrap(24L * 60_000L).equals("+24m just now"), "session wrap minutes");
        check(Prefs.formatSessionWrap(72L * 60_000L).equals("+1h 12m just now"), "session wrap hours+minutes");
        check(Prefs.formatSessionWrap(120L * 60_000L).equals("+2h just now"), "session wrap exact hours");

        check(Prefs.cycleBrightnessPct(0, 1) == 20, "brightness system -> 20%");
        check(Prefs.cycleBrightnessPct(100, 1) == 0, "brightness 100% -> system");
        check(Prefs.cycleBrightnessPct(0, -1) == 100, "brightness reverse wrap");
        check(Prefs.MOOD_PRESETS.length == 5, "five signature mood shelf presets");

        check(Catalogue.pretty("F-Zero GX (EU) (2003) (Racing) (GameCube)").equals("F-Zero GX"), "strips noisy ROM tags");
        check(Catalogue.pretty("Hotel Dusk - Room 215 (USA)").equals("Hotel Dusk: Room 215"), "keeps subtitle and strips USA");
        check(Catalogue.pretty("Luigi's Mansion (USA).nkit").equals("Luigi's Mansion"), "strips trailing .nkit and USA");
        check(Catalogue.pretty("Metal Gear Solid (USA) (Disc 1)").equals("Metal Gear Solid (USA) (Disc 1)"), "preserves Disc tag");

        // History play-time totals & Play Log summaries
        File hTmp = Files.createTempFile("nova-hist-", ".tsv").toFile();
        hTmp.deleteOnExit();
        History hh = new History(hTmp);
        hh.append(1000L, "nova:ps2:ssx3", "nova-launch", -1);
        hh.append(2000L, "nova:ps2:ssx3", "nova-away", 4980_000L); // 83m
        hh.append(3000L, "nova:ps2:ssx3", "nova-launch", -1);
        hh.append(4000L, "nova:ps2:ssx3", "nova-away", 780_000L);  // 13m -> total 96m = 1h 36m
        hh.append(5000L, "nova:snes:ct", "nova-launch", -1);
        hh.append(6000L, "nova:snes:ct", "nova-away", 900_000L);   // 15m
        hh.append(7000L, "nova:snes:ct", "nova-away", 20L * 3600_000L); // >12h outlier ignored
        check(hh.totalPlayMs("nova:ps2:ssx3") == 5760_000L, "sums away time cleanly");
        check(hh.totalPlayMs("nova:snes:ct") == 900_000L, "ignores >12h outlier row");
        check(hh.uniquePlayedCount() == 2, "counts distinct played editions accurately");
        check(History.formatPlayTime(5760_000L).equals("1h 36m"), "formats hours and minutes");
        check(History.formatPlayTime(900_000L).equals("15m"), "formats minutes");
        List<History.PlaySummary> top = hh.topPlayed(5);
        check(top.size() == 2 && top.get(0).edition.equals("nova:ps2:ssx3") && top.get(0).launches == 2, "topPlayed ranks SSX 3 first");
        check(hh.recentSessions(5).size() == 3 && hh.recentSessions(5).get(0).edition.equals("nova:snes:ct"), "recentSessions newest first");

        // SessionTags atomic round-trip
        File stTmp = Files.createTempFile("nova-st-", ".tsv").toFile();
        stTmp.deleteOnExit();
        SessionTags st = new SessionTags(stTmp);
        check(st.get("nova:ps2:ssx3") == SessionTags.NONE, "default unlabelled");
        check(st.cycle("nova:ps2:ssx3") == SessionTags.QUICK_5, "cycle -> 5 min");
        check(st.cycle("nova:ps2:ssx3") == SessionTags.MID_20, "cycle -> 20 min");
        SessionTags st2 = new SessionTags(stTmp);
        check(st2.get("nova:ps2:ssx3") == SessionTags.MID_20 && SessionTags.label(st2.get("nova:ps2:ssx3")).equals("20 min"), "SessionTags persisted atomically");
        st2.set("nova:ps2:ssx3", SessionTags.NONE);
        check(new SessionTags(stTmp).get("nova:ps2:ssx3") == SessionTags.NONE, "SessionTags clears cleanly");

        // Pack A & B tests: 25 handheld systems, microSD discovery, ES-DE gamelist.xml, RetroArch thumbnails,
        // per-game Overrides, Time Machine save-state slot parsing, and hardware telemetry formatting.
        check(AutoScan.SYSTEMS.length == 25, "AutoScan covers 25 handheld systems");
        check(AutoScan.byId("switch") != null && AutoScan.byId("3ds") != null && AutoScan.byId("saturn") != null
            && AutoScan.byId("arcade") != null && AutoScan.byId("psvita") != null && AutoScan.byId("pico8") != null
            && AutoScan.byId("wiiu") != null && AutoScan.byId("windows") != null,
            "AutoScan includes Switch, 3DS, Saturn, Arcade, Vita, PICO-8, Wii U, Windows");

        List<AutoScan.RouteOption> psxRoutes = AutoScan.routesForSystem("psx",
            pkg -> pkg.equals("com.github.stenzek.duckstation") || pkg.equals("com.retroarch.aarch64"));
        check(psxRoutes.size() == 3 && psxRoutes.get(0).label.contains("DuckStation"), "PSX routes list standalone + 2 RetroArch cores");
        List<AutoScan.RouteOption> snes32 = AutoScan.routesForSystem("snes", pkg -> pkg.equals("com.retroarch"));
        check(snes32.size() == 2 && snes32.get(0).launch.contains("com.retroarch/"), "RetroArch 32-bit fallback works");
        List<AutoScan.RouteOption> swRoutes = AutoScan.routesForSystem("switch", pkg -> pkg.equals("dev.eden.eden_emulator"));
        check(swRoutes.size() == 1 && swRoutes.get(0).label.contains("Eden"), "Switch Eden route detected");

        File tmpStore = Files.createTempDirectory("nova-storage-").toFile();
        tmpStore.deleteOnExit();
        File prim = new File(tmpStore, "internal");
        File fakeStorage = new File(tmpStore, "storage");
        File sdCard = new File(fakeStorage, "9C33-6BBD");
        File emulated = new File(fakeStorage, "emulated");
        prim.mkdirs(); sdCard.mkdirs(); emulated.mkdirs();
        List<File> vols = AutoScan.discoverStorageRoots(prim, fakeStorage);
        check(vols.size() == 2 && vols.get(1).getName().equals("9C33-6BBD"), "discovers mounted microSD card and skips emulated");

        String sampleXml = "<gameList><game><path>./Metroid Zero Mission (USA).gba</path>"
            + "<name>Metroid: Zero Mission &amp; Classic</name><developer>Nintendo R&amp;D1</developer>"
            + "<genre>Action</genre><releasedate>20040209T000000</releasedate>"
            + "<desc>Samus&apos;s first mission.</desc></game></gameList>";
        Map<String, AutoScan.GamelistMeta> gm = AutoScan.parseGamelist(sampleXml);
        AutoScan.GamelistMeta mzm = gm.get("metroid zero mission (usa).gba");
        check(mzm != null && mzm.name.equals("Metroid: Zero Mission & Classic")
            && mzm.developer.equals("Nintendo R&D1") && mzm.releaseYear.equals("2004")
            && mzm.desc.equals("Samus's first mission."), "parses ES-DE gamelist.xml cleanly");

        // End-to-end AutoScan with microSD ROM + gamelist.xml + RetroArch Named_Boxarts cover
        File sdGba = new File(sdCard, "ROMs/gba");
        File raThumb = new File(sdCard, "RetroArch/thumbnails/Nintendo - Game Boy Advance/Named_Boxarts");
        sdGba.mkdirs(); raThumb.mkdirs();
        Files.write(new File(sdGba, "Metroid Zero Mission (USA).gba").toPath(), new byte[] {1, 2, 3});
        Files.write(new File(sdGba, "gamelist.xml").toPath(), sampleXml.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(raThumb, "Metroid Zero Mission (USA).png").toPath(), new byte[] {9, 9});
        Catalogue sdCat = AutoScan.scan(
            java.util.Arrays.asList(new File(sdCard, "ROMs")),
            java.util.Arrays.asList(new File(sdCard, "RetroArch/thumbnails")),
            pkg -> pkg.equals("com.retroarch.aarch64"));
        check(sdCat.games.size() == 1 && sdCat.games.get(0).title.equals("Metroid: Zero Mission & Classic")
            && sdCat.games.get(0).get("release").equals("2004")
            && !sdCat.games.get(0).get("assets.boxfront").isEmpty(), "microSD AutoScan imports gamelist.xml + RetroArch thumbnails");

        File ovTmp = Files.createTempFile("nova-ov-", ".tsv").toFile();
        ovTmp.deleteOnExit();
        Overrides ov = new Overrides(ovTmp);
        ov.set("nova:snes:ct", "RetroArch (bsnes)", "am start -n com.retroarch.aarch64/.Main");
        Overrides ov2 = new Overrides(ovTmp);
        check(ov2.count() == 1 && ov2.get("nova:snes:ct").label.equals("RetroArch (bsnes)"), "Overrides atomic roundtrip");
        ov2.clear("nova:snes:ct");
        check(new Overrides(ovTmp).count() == 0, "Overrides clears cleanly");

        check(LastFrame.parseStateSlot("f-zero.state.auto.png") == -2, "parses RetroArch auto state");
        check(LastFrame.parseStateSlot("f-zero.state.png") == 0, "parses RetroArch slot 0");
        check(LastFrame.parseStateSlot("f-zero.state4.png") == 4, "parses RetroArch slot 4");
        check(LastFrame.parseStateSlot("f-zero_slot2.png") == 2, "parses standalone slot 2");
        check(LastFrame.parseStateSlot("f-zero-261203.png") == -1, "plain screenshot returns -1");

        check(Prefs.computeChargeWatts(3_000_000, 4200) == 13, "computes charge watts from uA and mV");
        check(Prefs.computeChargeWatts(0, 4200) == 0, "zero current returns 0W");
        String tel = Prefs.formatHwTelemetry(120, 314, 84, true, 13);
        check(tel.equals("120Hz · 31°C · 84% · 13W"), "formats live hardware telemetry: " + tel);
        check("CART".equals(Prefs.mediaPrefix("switch")) && "CART".equals(Prefs.mediaPrefix("pico8")), "Switch and PICO-8 use CART media prefix");

        // Multi-handheld aspect ratio, A/B swap, Wii U / Winlator routes, zero-key ArtFetcher, and AYN Thor DualScreenMath
        check(Math.abs(Prefs.logicalWidthForViewport(1280, 960) - 1280f) < 0.5f, "4:3 Retroid Nova logical width is 1280");
        check(Math.abs(Prefs.logicalWidthForViewport(1920, 1080) - 1706.67f) < 1f, "16:9 Retroid Pocket 6 / AYN Thor top width is ~1706.7");
        check(Math.abs(Prefs.logicalWidthForViewport(1240, 1080) - 1102.22f) < 1f, "8:7 AYN Thor bottom width is ~1102.2");
        check(Math.abs(Prefs.logicalWidthForViewport(720, 720) - 960f) < 0.5f, "1:1 RG Cube / Pocket DMG width clamps to 960");
        check(Math.abs(Prefs.logicalWidthForViewport(960, 640) - 1440f) < 0.5f, "3:2 Pocket Micro width is 1440");
        check("16:9".equals(Prefs.aspectLabel(1920, 1080)) && "4:3".equals(Prefs.aspectLabel(1280, 960))
            && "8:7".equals(Prefs.aspectLabel(1240, 1080)) && "1:1".equals(Prefs.aspectLabel(720, 720))
            && "3:2".equals(Prefs.aspectLabel(960, 640)), "aspectLabel classifies all handheld ratios");

        Prefs swapP = new Prefs();
        check(!swapP.swapAB && "Xbox (A/B)".equals(swapP.buttonLayoutLabel()), "default button layout is Xbox (A/B)");
        swapP.swapAB = true;
        check("Nintendo (B/A)".equals(swapP.buttonLayoutLabel()), "swapped button layout is Nintendo (B/A)");

        List<AutoScan.RouteOption> wiiuRoutes = AutoScan.routesForSystem("wiiu", pkg -> pkg.equals("info.cemu.cemu"));
        check(wiiuRoutes.size() == 1 && wiiuRoutes.get(0).label.contains("Cemu"), "Wii U Cemu route detected");
        List<AutoScan.RouteOption> winRoutes = AutoScan.routesForSystem("windows",
            pkg -> pkg.equals("com.winlator.cmod") || pkg.equals("com.xiaoji.egggame"));
        check(winRoutes.size() == 2 && winRoutes.get(0).label.contains("Winlator") && winRoutes.get(1).label.contains("GameHub"),
            "Windows Winlator + GameHub routes detected");

        check("Nintendo - Super Nintendo Entertainment System".equals(ArtFetcher.libretroRepo("snes")), "ArtFetcher maps snes");
        check("Sega - Mega Drive - Genesis".equals(ArtFetcher.libretroRepo("megadrive")), "ArtFetcher maps Pegasus megadrive alias");
        check("Sony - PlayStation 2".equals(ArtFetcher.libretroRepo("ps2")), "ArtFetcher maps ps2");
        check("Metroid_ Zero Mission _ Classic".equals(ArtFetcher.sanitizeLibretroName("Metroid: Zero Mission & Classic")),
            "ArtFetcher sanitizes Libretro special characters");
        List<String> urls = ArtFetcher.candidateUrls("snes", "Chrono Trigger", "Chrono Trigger (USA)");
        check(urls.size() >= 5 && urls.get(0).endsWith("/Named_Boxarts/Chrono%20Trigger%20(USA).png"),
            "ArtFetcher builds ordered Libretro CDN candidate URLs");
        byte[] goodPng = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        check(ArtFetcher.isPngBytes(goodPng) && !ArtFetcher.isPngBytes(new byte[] {1, 2, 3}), "ArtFetcher verifies PNG magic header");

        check(DualScreenMath.shelfGridCols(1240, 1080) == 4, "AYN Thor 1240x1080 bottom uses 4-column cartridge shelf");
        check(DualScreenMath.systemGridCols(1240, 1080) == 3, "AYN Thor 1240x1080 bottom uses 3-column system grid");
        check(DualScreenMath.systemGridCols(1920, 1080) == 4, "16:9 secondary display uses 4-column system grid");
        check(DualScreenMath.hitTab(150, 1010, 1240, 1080) == DualScreenMath.TAB_SHELF, "Thor bottom dock hits SHELF tab");
        check(DualScreenMath.hitTab(460, 1010, 1240, 1080) == DualScreenMath.TAB_SAVES, "Thor bottom dock hits SAVES tab");
        check(DualScreenMath.hitTab(780, 1010, 1240, 1080) == DualScreenMath.TAB_GUIDE, "Thor bottom dock hits GUIDE tab");
        check(DualScreenMath.hitTab(1090, 1010, 1240, 1080) == DualScreenMath.TAB_DOCK, "Thor bottom dock hits DOCK tab");
        check(DualScreenMath.hitTab(620, 400, 1240, 1080) == -1, "mid-screen tap outside dock returns -1");
        check(DualScreenMath.hitSystemCell(100, 150, 40, 100, 1200, 800, 3, 9, 14) == 0, "system grid hits cell 0");
        check(DualScreenMath.hitAlphaJump(50, 40, 1200) == '#', "alpha jump left edge hits #");
        check(DualScreenMath.hitAlphaJump(1190, 40, 1200) == 'Z', "alpha jump right edge hits Z");
        // Lossless Shelf pagination: 16 games on 8-slot grid -> 0..7, 7..14, 14..16 (zero games skipped)
        int[] pg0 = DualScreenMath.shelfPageRange(16, 8, 0);
        int[] pg1 = DualScreenMath.shelfPageRange(16, 8, 1);
        int[] pg2 = DualScreenMath.shelfPageRange(16, 8, 2);
        check(pg0[0] == 0 && pg0[1] == 7 && pg1[0] == 7 && pg1[1] == 14 && pg2[0] == 14 && pg2[1] == 16 && pg0[2] == 3,
            "shelfPageRange paginates losslessly with zero skipped games");
        int[] pgFit = DualScreenMath.shelfPageRange(8, 8, 0);
        check(pgFit[0] == 0 && pgFit[1] == 8 && pgFit[5] == 0, "shelfPageRange uses all 8 slots when total <= 8");
        check(DualScreenMath.findLetterIndex(Arrays.asList("Chrono Trigger", "Metal Gear Solid", "Super Metroid"), 'S') == 2,
            "findLetterIndex finds exact letter in filtered shelf");
        check(Math.abs(DualScreenMath.sliderFraction(150f, 100f, 300f) - 0.25f) < 0.01f, "sliderFraction maps horizontal touch");
        check(DualScreenMath.supportsStateLaunch("snes") && !DualScreenMath.supportsStateLaunch("ps2")
            && !DualScreenMath.supportsStateLaunch("gc"), "supportsStateLaunch matches RetroArch vs standalone routes");
        check(DualScreenMath.scrubPeekFraction(220f, 800f) >= 0.49f && DualScreenMath.scrubPeekFraction(0f, 800f) == 0f,
            "saves 3D case scrub maps drag delta to normalized peek fraction");
        check(Math.abs(DualScreenMath.standbyDriftX(90_000L)) <= 18.01f
            && Math.abs(DualScreenMath.standbyDriftY(60_000L)) <= 12.01f, "dual standby OLED drift stays bounded");

        // SelfUpdate pure-Java semver, keyed SHA-256 / GitHub asset digest, fail-closed verification
        check(SelfUpdate.compareSemver("v0.2.2", "0.2.1") > 0, "SelfUpdate detects newer patch semver");
        check(SelfUpdate.compareSemver("v0.1.0-nova-shell", "0.1.0") == 0, "SelfUpdate detects equal semver");
        check(SelfUpdate.compareSemver("v0.0.9", "0.1.0") < 0, "SelfUpdate detects older semver");
        String fakeSha = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        check(fakeSha.equals(SelfUpdate.extractSha256ForAsset("Release notes\n" + fakeSha + "  koma.apk\n", "koma.apk")),
            "SelfUpdate extracts keyed SHA-256 bound to exact asset token");
        check("".equals(SelfUpdate.extractSha256ForAsset("Release notes\n" + fakeSha + "  fake-koma.apk\n", "koma.apk")),
            "SelfUpdate rejects substring filename match for SHA-256");
        check("".equals(SelfUpdate.extractSha256ForAsset("Release notes\n" + fakeSha + "  other.zip\n", "koma.apk")),
            "SelfUpdate ignores SHA-256 for a different asset");
        String fakeRelJson = "{\"tag_name\":\"v0.2.2\",\"body\":\"notes\",\"assets\":["
            + "{\"name\":\"koma.apk\",\"size\":240000,\"digest\":\"sha256:" + fakeSha + "\",\"browser_download_url\":\"https://github.com/maxwellyoung/nova-library/releases/download/v0.2.2/koma.apk\"}"
            + "]}";
        SelfUpdate.Release rel = SelfUpdate.parseLatestRelease(fakeRelJson, "0.2.1");
        check(rel != null && rel.isNewer && "koma.apk".equals(rel.apkName) && fakeSha.equals(rel.sha256),
            "SelfUpdate prefers GitHub asset digest and koma.apk");
        String unrelatedApkJson = "{\"tag_name\":\"v0.2.2\",\"body\":\"notes\",\"assets\":["
            + "{\"name\":\"random-tool.apk\",\"size\":100,\"digest\":\"sha256:" + fakeSha + "\",\"browser_download_url\":\"https://github.com/maxwellyoung/nova-library/releases/download/v0.2.2/random-tool.apk\"}"
            + "]}";
        check(SelfUpdate.parseLatestRelease(unrelatedApkJson, "0.2.1") == null,
            "SelfUpdate rejects unrelated non-koma APK asset names");
        check(!SelfUpdate.isTrustedDownloadUrl("https://evil.example.com/koma.apk"), "SelfUpdate blocks untrusted hosts");
        File shaTmp = File.createTempFile("koma-sha-", ".bin");
        shaTmp.deleteOnExit();
        java.nio.file.Files.write(shaTmp.toPath(), "koma".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String computedSha = SelfUpdate.sha256File(shaTmp);
        check(SelfUpdate.verifySha256(shaTmp, computedSha)
            && !SelfUpdate.verifySha256(shaTmp, fakeSha)
            && !SelfUpdate.verifySha256(shaTmp, ""),
            "SelfUpdate verifies SHA-256 and fails closed on empty digest");

        // CrashGuard pure-Java rapid + true rolling 2-minute window Safe Mode state machine
        File cgDir = java.nio.file.Files.createTempDirectory("koma-cg-").toFile();
        File cgState = new File(cgDir, "crash-guard.tsv");
        File cgLog = new File(cgDir, "crash-latest.txt");
        CrashGuard.State s0 = CrashGuard.load(cgState);
        check(!s0.safeMode && s0.rapidCrashes == 0, "CrashGuard starts clean");
        // True rolling window check: 0s, 65s, 130s must NOT trigger Safe Mode (span = 130s > 120s)
        CrashGuard.recordCrash(cgState, cgLog, 100_000L, "0.2.2", 33, new RuntimeException("gap1"));
        CrashGuard.recordCrash(cgState, cgLog, 165_000L, "0.2.2", 33, new RuntimeException("gap2"));
        CrashGuard.State sGap = CrashGuard.recordCrash(cgState, cgLog, 230_000L, "0.2.2", 33, new RuntimeException("gap3"));
        check(!sGap.safeMode && sGap.windowCrashes == 2,
            "three crashes at 0/65/130s do NOT trip rolling 2-min Safe Mode");
        CrashGuard.exitSafeMode(cgState);
        CrashGuard.State s1 = CrashGuard.recordCrash(cgState, cgLog, 500_000L, "0.2.2", 33, new RuntimeException("bad bitmap"));
        check(!s1.safeMode && s1.rapidCrashes == 1 && cgLog.isFile(), "single crash writes log without forcing Safe Mode");
        CrashGuard.State s1b = CrashGuard.recordCrash(cgState, cgLog, 550_000L, "0.2.2", 33, new RuntimeException("bad cover 2"));
        check(!s1b.safeMode && s1b.windowCrashes == 2, "two crashes 50s apart track rolling window");
        CrashGuard.State s1c = CrashGuard.recordCrash(cgState, cgLog, 610_000L, "0.2.2", 33, new RuntimeException("bad cover 3"));
        check(s1c.safeMode && s1c.windowCrashes == 3, "three crashes within 110s enter Safe Mode");
        CrashGuard.exitSafeMode(cgState);
        CrashGuard.recordCrash(cgState, cgLog, 800_000L, "0.2.2", 33, new IllegalStateException("boot1"));
        CrashGuard.State s2 = CrashGuard.recordCrash(cgState, cgLog, 812_000L, "0.2.2", 33, new IllegalStateException("boot2"));
        check(s2.safeMode && s2.rapidCrashes == 2 && s2.lastError.contains("IllegalStateException"),
            "two crashes within 30s automatically enter Safe Mode");
        CrashGuard.State s3 = CrashGuard.exitSafeMode(cgState);
        check(!s3.safeMode && s3.rapidCrashes == 0, "exitSafeMode clears Safe Mode cleanly");
        // markStable clears recentCrashMs without letting load() resurrect lastCrashMs
        CrashGuard.recordCrash(cgState, cgLog, 900_000L, "0.2.3", 33, new RuntimeException("once"));
        CrashGuard.markStable(cgState);
        CrashGuard.State afterStable = CrashGuard.load(cgState);
        check(!afterStable.safeMode && afterStable.recentCrashMs.length == 0,
            "CrashGuard.load does not resurrect cleared recentCrashMs after markStable");

        // SetupHub ecosystem catalog, Syncthing-Fork ID, DuckStation Play URL, and double-parsed Obtainium pack
        java.util.Set<String> mySys = new java.util.HashSet<>(Arrays.asList("snes", "ps2", "3ds", "windows"));
        List<SetupHub.StatusItem> hub = SetupHub.evaluate(
            pkg -> pkg.equals("com.retroarch.aarch64")
                || pkg.equals("com.droiddeck.launcher")
                || pkg.equals("com.github.catfriend1.syncthingfork"), mySys);
        check(hub.size() >= 15, "SetupHub includes complete modern handheld stack");
        boolean droidInstalled = false, syncInstalled = false, duckPlay = false, hasEden = false;
        for (SetupHub.StatusItem it : hub) {
            if ("droiddeck".equals(it.entry.id)) droidInstalled = it.installed;
            if ("syncthing".equals(it.entry.id)) syncInstalled = it.installed;
            if ("duckstation".equals(it.entry.id)) duckPlay = it.entry.url.contains("play.google.com") && it.entry.obtainiumUrl.isEmpty();
            if ("eden".equals(it.entry.id)) hasEden = true;
        }
        check(droidInstalled && syncInstalled && duckPlay && hasEden,
            "SetupHub detects DroidDeck + Syncthing-Fork ID and points DuckStation to Google Play");
        check(hub.get(0).needed && !hub.get(0).installed, "SetupHub prioritizes missing emulators needed by present ROMs first");
        // Coverage suppression: installed RetroArch + GameNative + NetherSX2 suppress competing Needed warnings
        java.util.Set<String> coveredSys = new java.util.HashSet<>(Arrays.asList("psx", "dreamcast", "ps2", "windows", "steam"));
        List<SetupHub.StatusItem> hubCovered = SetupHub.evaluate(
            pkg -> pkg.equals("com.retroarch.aarch64")
                || pkg.equals("app.gamenative")
                || pkg.equals("xyz.aethersx2.android"), coveredSys);
        boolean anyFalseNeeded = false;
        for (SetupHub.StatusItem it : hubCovered) {
            if (!it.installed && it.needed) anyFalseNeeded = true;
        }
        check(!anyFalseNeeded, "SetupHub suppresses competing Needed warnings once an installed app covers each system");

        // Catalogue.merge appends new AutoScan ROMs without duplicating existing curated entries or disturbing Home
        Catalogue curated = Catalogue.parse(
            "game: Metal Gear Solid 2\n"
            + "file: /storage/399A-C000/ROMs/ps2/Metal Gear Solid 2 - Sons of Liberty (USA).chd\n"
            + "x-edition-id: nova:ps2:mgs2\n"
            + "x-system-id: ps2\n"
            + "x-home: true\n"
            + "x-home-order: 1\n\n"
            + "game: Chrono Trigger\n"
            + "file: /storage/emulated/0/ROMs/snesna/Chrono Trigger (U) [!].zip\n"
            + "x-edition-id: nova:snes:ct\n"
            + "x-system-id: snes\n\n"
        );
        Catalogue scanned = Catalogue.parse(
            "game: Chrono Trigger\n"
            + "file: /sdcard/ROMs/snesna/Chrono Trigger (U) [!].zip\n"
            + "x-edition-id: auto:snes:ct\n"
            + "x-system-id: snes\n"
            + "x-home: true\n\n"
            + "game: Policenauts\n"
            + "file: /storage/emulated/0/ROMs/psx/Policenauts (T).chd\n"
            + "x-edition-id: auto:psx:poli\n"
            + "x-system-id: psx\n"
            + "x-home: true\n"
            + "x-home-order: 1\n\n"
        );
        Catalogue mergedCat = Catalogue.merge(curated, scanned);
        check(mergedCat.games.size() == 3, "Catalogue.merge deduplicates /sdcard vs /storage/emulated/0 and appends new ROMs");
        check("auto:psx:poli".equals(mergedCat.games.get(2).editionId()) && !mergedCat.games.get(2).home(),
            "Catalogue.merge appends new ROM without hijacking curated Home shelf");

        // DroidDeck: only games in its own inventory are offered, and they light up matching curated Steam entries
        File ddRoot = Files.createTempDirectory("nova-droiddeck").toFile();
        File ddDir = new File(ddRoot, "ROMs/droiddeck"), gnDir = new File(ddRoot, "ROMs/steam");
        check(ddDir.mkdirs() && gnDir.mkdirs(), "DroidDeck fixture folders");
        for (String[] f : new String[][] {{"Portal 2.steam", "620"}, {"Hitman_ Blood Money.steam", "6860"}, {"Hades.epic", "18446744073709551615"}, {"Stray.steam", "1332010"}})
            Files.write(new File(ddDir, f[0]).toPath(), f[1].getBytes(StandardCharsets.UTF_8));
        Files.write(new File(gnDir, "Celeste.steam").toPath(), "504230".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(ddDir, ".droiddeck-sync.json").toPath(), ("{\"format\":\"droiddeck-game-files-v1\",\"games\":{"
            + "\"Portal 2.steam\":\"620\",\"Hitman_ Blood Money.steam\":\"6860\",\"Hades.epic\":\"18446744073709551615\",\"Gone.steam\":\"70\"},"
            + "\"libraries\":{\"Portal 2.steam\":\"/storage/399A-C000/DroidDeck\",\"Hitman_ Blood Money.steam\":\"/storage/0000-0000/DroidDeck\"}}")
            .getBytes(StandardCharsets.UTF_8));
        List<File> ddRoms = Arrays.asList(new File(ddRoot, "ROMs"));
        check(DroidDeck.entries(ddRoms, none -> false, any -> true).isEmpty(), "no DroidDeck, no DroidDeck games");
        Catalogue dd = Catalogue.parse(DroidDeck.entries(ddRoms, DroidDeck.PKG::equals, "399A-C000"::equals));
        check(dd.games.size() == 3, "only inventoried files that exist are listed (not Stray, Gone or GameNative's Celeste)");
        Map<String, Catalogue.Game> ddBy = new java.util.HashMap<>();
        for (Catalogue.Game g : dd.games) ddBy.put(g.editionId(), g);
        Catalogue.Game portal = ddBy.get("steam:620"), hitman = ddBy.get("steam:6860"), hades = ddBy.get("droiddeck:18446744073709551615");
        check(portal != null && portal.declaredLaunchable() && "microSD".equals(portal.get("x-storage")), "a game on the inserted card is ready");
        check(hitman != null && !hitman.declaredLaunchable() && hitman.get("x-unavailable").contains("microSD")
            && "Hitman: Blood Money".equals(hitman.title), "a game on a missing card says so");
        LaunchSpec ddSpec = LaunchSpec.parse(hades.launch());
        check(ddSpec.ok() && "com.droiddeck.launcher.FrontEndActivity".equals(ddSpec.className())
            && "com.droiddeck.launcher.LAUNCH_GAME".equals(ddSpec.action) && "EPIC".equals(ddSpec.extras.get("game_source"))
            && "18446744073709551615".equals(ddSpec.extras.get("app_id")), "DroidDeck launch follows its documented intent");
        Catalogue ddMerged = Catalogue.merge(Catalogue.parse("game: Portal 2 (curated)\nfile: catalog/steam-620.catalog\nx-edition-id: steam:620\n"
            + "x-system-id: pc\nx-launchable: false\nx-route-label: Nova route not configured\nassets.boxFront: art/steam-620.jpg\n\n"), dd);
        Catalogue.Game both = ddMerged.games.get(0);
        check(ddMerged.games.size() == 3 && both.declaredLaunchable() && both.title.equals("Portal 2 (curated)")
            && both.boxArt().equals("art/steam-620.jpg") && both.routeLabel().equals("DroidDeck") && both.file().endsWith("Portal 2.steam"),
            "an installed Steam game lights up its curated entry, keeping its art");
        Files.write(new File(ddDir, ".droiddeck-sync.json").toPath(), "{\"format\":".getBytes(StandardCharsets.UTF_8));
        check(DroidDeck.entries(ddRoms, DroidDeck.PKG::equals, any -> true).isEmpty(), "a half-written inventory is skipped, not fatal");
        check(DroidDeck.volumeOf("/storage/emulated/0/Games").isEmpty() && DroidDeck.volumeOf("/data/user/0/x").isEmpty()
            && "399A-C000".equals(DroidDeck.volumeOf("/mnt/media_rw/399A-C000/Steam")), "internal and card paths are told apart");
        check(ArtFetcher.canFetch(portal) && ArtFetcher.targetFile(new File("/b"), portal).getName().equals("Portal 2.jpg")
            && ArtFetcher.steamCoverUrls(620).get(0).contains("/620/library_600x900"), "Steam covers come from Steam");
        check(ArtFetcher.sceneUrls(portal).get(0).endsWith("/620/library_hero.jpg")
            && ArtFetcher.sceneFile(new File("/b"), portal).getName().equals("Portal 2.scene.jpg"), "a PC game's scene is its Steam banner");

        // AutoScan deduplicates case-equivalent ROM roots (ROMs vs Roms on case-insensitive Android FUSE/exFAT)
        File dupRoot = Files.createTempDirectory("nova-autoscan-dedupe").toFile();
        File dupPsx = new File(dupRoot, "ROMs/psx");
        dupPsx.mkdirs();
        Files.write(new File(dupPsx, "Snatcher (USA).chd").toPath(), new byte[128]);
        Catalogue dedupedScan = AutoScan.scan(
            Arrays.asList(new File(dupRoot, "ROMs"), new File(dupRoot, "Roms")),
            java.util.Collections.emptyList(),
            pkg -> pkg.equals("com.github.stenzek.duckstation")
        );
        check(dedupedScan.games.size() == 1, "AutoScan deduplicates case-equivalent ROMs/Roms roots cleanly");
        check(dedupedScan.games.get(0).launch().contains("-d \"{file.uri}\""),
            "AutoScan DuckStation route passes -d {file.uri} alongside bootPath for URI read grant");
        String packJson = SetupHub.buildObtainiumPackJson();
        Map<String, Object> parsedPack = Json.obj(Json.parse(packJson));
        List<Object> packApps = Json.arr(parsedPack.get("apps"));
        check(packApps.size() >= 8, "SetupHub exports valid parseable Obtainium pack JSON");
        boolean allValidInner = true, badRepo = false, anyPrerelease = false;
        boolean droidFilterOk = false, obtFilterOk = false, azaharFilterOk = false, syncFilterOk = false;
        for (Object o : packApps) {
            Map<String, Object> app = Json.obj(o);
            String add = Json.str(app, "additionalSettings");
            if (Json.str(app, "author").isEmpty() || add.isEmpty()) {
                allValidInner = false;
                continue;
            }
            Map<String, Object> inner = Json.obj(Json.parse(add));
            if (inner.isEmpty() || Json.str(inner, "appName").isEmpty()) allValidInner = false;
            if (Boolean.TRUE.equals(inner.get("includePrereleases"))) anyPrerelease = true;
            String rx = Json.str(inner, "apkFilterRegEx");
            String id = Json.str(app, "id");
            if ("com.droiddeck.launcher".equals(id)) {
                droidFilterOk = java.util.regex.Pattern.compile(rx).matcher("DroidDeck-0.7.11.apk").find()
                    && !java.util.regex.Pattern.compile(rx).matcher("DroidDeck-0.7.11-antutu.apk").find();
            } else if ("dev.imranr.obtainium".equals(id)) {
                obtFilterOk = java.util.regex.Pattern.compile(rx).matcher("app-arm64-v8a-release.apk").find()
                    && !java.util.regex.Pattern.compile(rx).matcher("app-arm64-v8a-fdroid-release.apk").find();
            } else if ("org.azahar_emu.azahar".equals(id)) {
                azaharFilterOk = java.util.regex.Pattern.compile(rx).matcher("azahar-android-vanilla-2127.1.apk").find()
                    && !java.util.regex.Pattern.compile(rx).matcher("azahar-android-googleplay-2127.1.apk").find();
            } else if ("com.github.catfriend1.syncthingfork".equals(id)) {
                syncFilterOk = java.util.regex.Pattern.compile(rx).matcher("com.github.catfriend1.syncthingfork_v2.1.7.1_arm64-v8a.apk").find()
                    && !java.util.regex.Pattern.compile(rx).matcher("com.github.catfriend1.syncthingfork_v2.1.7.1_x86.apk").find()
                    && !java.util.regex.Pattern.compile(rx).matcher("com.github.catfriend1.syncthingfork_v2.1.7.1_armeabi-v7a.apk").find();
            }
            String u = Json.str(app, "url");
            if (u.contains("dolphin-emu/dolphin") || u.contains("hrydgard/ppsspp") || u.contains("stenzek/duckstation")) {
                badRepo = true;
            }
        }
        check(allValidInner && !badRepo && !anyPrerelease && droidFilterOk && obtFilterOk && azaharFilterOk && syncFilterOk,
            "Obtainium pack inner additionalSettings parses cleanly with exact APK filters and stable channel");
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    static void realSaves(File dir) {
        SaveCopies sc = SaveCopies.open(dir);
        int ok = 0;
        for (SaveCopies.Copy c : sc.copies) if (sc.check(c) == null) ok++;
        System.out.println("real save copies: " + sc.copies.size() + " listed, " + ok + " intact" + (sc.unavailable != null ? " (" + sc.unavailable + ")" : ""));
        check(sc.unavailable == null && ok == sc.copies.size(), "real bundle reads and verifies");
    }

    static void realCatalogue(File f) throws Exception {
        Catalogue c = Catalogue.read(f);
        int withLaunch = 0, parsed = 0;
        List<String> failures = new ArrayList<>();
        for (Catalogue.Game g : c.games) {
            if (g.launch().isEmpty()) continue;
            withLaunch++;
            LaunchSpec s = LaunchSpec.parse(g.launch());
            if (s.ok()) parsed++;
            else failures.add(g.title + ": " + s.error);
        }
        System.out.println("real catalogue: " + c.games.size() + " entries, " + parsed + "/" + withLaunch
            + " launch routes understood" + (failures.isEmpty() ? "" : "; not understood: " + failures));
        check(c.games.size() > 0, "real catalogue has entries");
    }
}
