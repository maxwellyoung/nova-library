package info.maxwellyoung.nova;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Search, filters and sort for the All games view. Matching ignores case, accents and punctuation,
 * and every word must appear (in the title, developer, genre or console). Pure Java.
 */
public final class Query {
    public enum Status { ALL, READY, NOT_READY, FAVOURITES }
    public enum Sort { TITLE, RECENT, CONSOLE }

    public String text = "";
    public String system; // null = every console
    public Status status = Status.ALL;
    public Sort sort = Sort.TITLE;

    public static String fold(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim();
    }

    public boolean matches(Catalogue.Game g) {
        if (system != null && !system.equals(g.systemId())) return false;
        String words = fold(text);
        if (words.isEmpty()) return true;
        String hay = " " + fold(g.displayTitle() + " " + g.title + " " + g.get("developer") + " " + g.get("genre") + " " + g.systemName()) + " ";
        for (String w : words.split(" ")) if (!hay.contains(" " + w) && !hay.contains(w)) return false;
        return true;
    }

    /** ready/favourite tests and the recency key come from the caller, so this stays Android-free. */
    public List<Catalogue.Game> run(List<Catalogue.Game> games, Predicate<Catalogue.Game> ready,
                                    Predicate<Catalogue.Game> favourite, ToLongFunction<Catalogue.Game> lastStarted) {
        List<Catalogue.Game> out = new ArrayList<>();
        for (Catalogue.Game g : games) {
            if (!matches(g)) continue;
            if (status == Status.READY && !ready.test(g)) continue;
            if (status == Status.NOT_READY && ready.test(g)) continue;
            if (status == Status.FAVOURITES && !favourite.test(g)) continue;
            out.add(g);
        }
        switch (sort) {
            case RECENT:
                out.sort((a, b) -> {
                    int c = Long.compare(lastStarted.applyAsLong(b), lastStarted.applyAsLong(a));
                    return c != 0 ? c : a.displayTitle().compareToIgnoreCase(b.displayTitle());
                });
                break;
            case CONSOLE:
                out.sort((a, b) -> {
                    int c = a.systemName().compareToIgnoreCase(b.systemName());
                    return c != 0 ? c : a.displayTitle().compareToIgnoreCase(b.displayTitle());
                });
                break;
            default:
                out.sort((a, b) -> a.displayTitle().compareToIgnoreCase(b.displayTitle()));
        }
        return out;
    }
}
