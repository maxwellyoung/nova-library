package info.maxwellyoung.nova;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The catalogue's launch routes are written as `am start` command lines. This parses the subset
 * the catalogue actually uses into a plain description of an Intent, and refuses anything it does
 * not understand: an unknown option means the route is not understood, so Play stays off with that
 * reason, instead of launching something half-parsed. Pure Java; MainActivity turns it into an Intent.
 */
public final class LaunchSpec {
    public String component;       // "pkg/.Activity" or "pkg/full.Activity"
    public String action;
    public String data;
    public String mimeType;
    public final List<String> categories = new ArrayList<>();
    /** Extras in order: value is String, Boolean, Integer, Long or null (for --esn). */
    public final Map<String, Object> extras = new LinkedHashMap<>();
    public final List<String> flags = new ArrayList<>(); // names like "activity-clear-top"
    public boolean grantRead;
    public String error;

    /** Resolves a placeholder such as "file.uri"; returns null when it is unknown. */
    public interface Resolver {
        String resolve(String name);
    }

    public boolean ok() { return error == null && (component != null || action != null); }

    public String packageName() {
        if (component == null) return null;
        int slash = component.indexOf('/');
        return slash > 0 ? component.substring(0, slash) : component;
    }

    public String className() {
        if (component == null) return null;
        int slash = component.indexOf('/');
        if (slash < 0) return null;
        String cls = component.substring(slash + 1);
        return cls.startsWith(".") ? packageName() + cls : cls;
    }

    public static LaunchSpec parse(String command) {
        LaunchSpec s = new LaunchSpec();
        List<String> t;
        try {
            t = tokenize(command == null ? "" : command.trim());
        } catch (IllegalArgumentException e) {
            s.error = e.getMessage();
            return s;
        }
        if (t.size() < 2 || !t.get(0).equals("am") || !t.get(1).equals("start")) {
            s.error = "not an `am start` command";
            return s;
        }
        for (int i = 2; i < t.size(); i++) {
            String o = t.get(i);
            try {
                switch (o) {
                    case "--user": i++; break; // always the current user here
                    case "-n": s.component = t.get(++i); break;
                    case "-a": s.action = t.get(++i); break;
                    case "-d": s.data = t.get(++i); break;
                    case "-t": s.mimeType = t.get(++i); break;
                    case "-c": s.categories.add(t.get(++i)); break;
                    case "-e": case "--es": s.extras.put(t.get(++i), t.get(++i)); break;
                    case "--esn": s.extras.put(t.get(++i), null); break;
                    case "--ez": {
                        String k = t.get(++i), v = t.get(++i);
                        if (!v.equals("true") && !v.equals("false")) throw new IllegalArgumentException("--ez needs true/false");
                        s.extras.put(k, Boolean.valueOf(v));
                        break;
                    }
                    case "--ei": { String k = t.get(++i); s.extras.put(k, Integer.valueOf(t.get(++i))); break; }
                    case "--el": { String k = t.get(++i); s.extras.put(k, Long.valueOf(t.get(++i))); break; }
                    case "-W": case "-S": break; // wait/stop flags for the shell; meaningless for an Intent
                    case "--grant-read-uri-permission": s.grantRead = true; break;
                    default:
                        if (o.startsWith("--activity-")) { s.flags.add(o.substring(2)); break; }
                        if (o.startsWith("-")) throw new IllegalArgumentException("unsupported option " + o);
                        if (s.data == null && i == t.size() - 1) { s.data = o; break; } // trailing URI
                        throw new IllegalArgumentException("unexpected argument " + o);
                }
            } catch (IndexOutOfBoundsException e) {
                s.error = "option " + o + " is missing its value";
                return s;
            } catch (IllegalArgumentException e) {
                s.error = e.getMessage();
                return s;
            }
        }
        if (s.component == null && s.action == null) s.error = "no component or action";
        return s;
    }

    /**
     * Replace Pegasus placeholders ({file.path}, {file.uri}, ...) in every value. Expansion happens
     * after tokenising, so a path with spaces stays one argument. An unknown placeholder is an error,
     * never left in place.
     */
    public LaunchSpec expand(Resolver r) {
        if (!ok()) return this;
        try {
            component = sub(component, r);
            action = sub(action, r);
            data = sub(data, r);
            mimeType = sub(mimeType, r);
            for (Map.Entry<String, Object> e : extras.entrySet())
                if (e.getValue() instanceof String) e.setValue(sub((String) e.getValue(), r));
        } catch (IllegalArgumentException e) {
            error = e.getMessage();
        }
        return this;
    }

    private static String sub(String v, Resolver r) {
        if (v == null || v.indexOf('{') < 0) return v;
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < v.length()) {
            int open = v.indexOf('{', i);
            if (open < 0) { out.append(v, i, v.length()); break; }
            int close = v.indexOf('}', open);
            if (close < 0) { out.append(v, i, v.length()); break; }
            String name = v.substring(open + 1, close);
            String value = r.resolve(name);
            if (value == null) throw new IllegalArgumentException("unknown placeholder {" + name + "}");
            out.append(v, i, open).append(value);
            i = close + 1;
        }
        return out.toString();
    }

    /** Shell-like split: whitespace separates; '…' is literal; "…" allows \" and \\ escapes. */
    static List<String> tokenize(String in) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean any = false;
        for (int i = 0; i < in.length(); i++) {
            char c = in.charAt(i);
            if (c == '\'') {
                int end = in.indexOf('\'', i + 1);
                if (end < 0) throw new IllegalArgumentException("unclosed quote");
                cur.append(in, i + 1, end);
                i = end;
                any = true;
            } else if (c == '"') {
                i++;
                for (; i < in.length() && in.charAt(i) != '"'; i++) {
                    char d = in.charAt(i);
                    if (d == '\\' && i + 1 < in.length() && (in.charAt(i + 1) == '"' || in.charAt(i + 1) == '\\')) d = in.charAt(++i);
                    cur.append(d);
                }
                if (i >= in.length()) throw new IllegalArgumentException("unclosed quote");
                any = true;
            } else if (c == '\\' && i + 1 < in.length()) {
                cur.append(in.charAt(++i));
                any = true;
            } else if (Character.isWhitespace(c)) {
                if (any) { out.add(cur.toString()); cur.setLength(0); any = false; }
            } else {
                cur.append(c);
                any = true;
            }
        }
        if (any) out.add(cur.toString());
        return out;
    }
}
