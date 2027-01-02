package info.maxwellyoung.nova;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.Map;

/**
 * Decides whether a catalogue entry can start, says why not when it can't, and starts it.
 * Play needs all of: the catalogue marks a validated local route, the route parses, the target
 * app is installed and resolves, and the referenced file exists. Each failure has its own reason.
 */
public final class Launcher {
    public static final class Readiness {
        public final boolean ready;
        public final String reason;
        final Intent intent;

        Readiness(boolean ready, String reason, Intent intent) {
            this.ready = ready;
            this.reason = reason;
            this.intent = intent;
        }
    }

    /** Result of a launch attempt; error is null only once Android accepted the game intent. */
    public interface LaunchCallback {
        void onResult(String error);
    }

    /** Placeholder while the background pass hasn't checked an entry yet: not offered Play. */
    static Readiness checking() { return new Readiness(false, "Checking…", null); }

    private static final String NETHERSX2 = "xyz.aethersx2.android";
    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean launching;
    private Runnable pendingLaunch;

    /** Cancels any pending delayed warm-up launch (e.g. on Activity destroy). */
    public void cancel() {
        if (pendingLaunch != null) main.removeCallbacks(pendingLaunch);
        pendingLaunch = null;
        launching = false;
    }

    public Launcher(Context context) { this.context = context.getApplicationContext(); }

    public boolean installed(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public Readiness check(Catalogue.Game g) {
        return check(g, null);
    }

    public Readiness check(Catalogue.Game g, Overrides.Entry override) {
        String launchCmd = (override != null && !override.launch.isEmpty()) ? override.launch : g.launch();
        String routeLbl = (override != null && !override.label.isEmpty()) ? override.label : g.routeLabel();
        boolean declared = (override != null && !override.launch.isEmpty()) || g.declaredLaunchable();
        if (launchCmd.isEmpty() && DroidDeck.steamId(g.editionId()) > 0)
            return new Readiness(false, installed(DroidDeck.PKG) ? "Not installed in DroidDeck" : "Needs DroidDeck", null);
        if (!declared && !g.get("x-unavailable").isEmpty()) return new Readiness(false, g.get("x-unavailable"), null);
        if (!declared || launchCmd.isEmpty())
            return new Readiness(false, launchCmd.isEmpty() ? "No local launch route in the catalogue" : "The catalogue has not validated this route", null);
        final File file = g.file().isEmpty() ? null : new File(g.file());
        LaunchSpec s = LaunchSpec.parse(launchCmd).expand(name -> {
            if (file == null) return null;
            switch (name) {
                case "file.path": return file.getAbsolutePath();
                case "file.uri": return FilesProvider.uriFor(file).toString();
                case "file.dir": return file.getParent();
                case "file.name": return file.getName();
                case "file.basename": {
                    String n = file.getName();
                    int dot = n.lastIndexOf('.');
                    return dot > 0 ? n.substring(0, dot) : n;
                }
                default: return null;
            }
        });
        if (!s.ok()) return new Readiness(false, "Route not understood: " + s.error, null);
        String pkg = s.packageName();
        if (pkg != null && !installed(pkg)) return new Readiness(false, "Not installed: " + pkg, null);
        // Android apps point "file" at a placeholder entry, so only ROM-style routes need the file.
        if (!g.isApp() && file != null && !file.isFile()) return new Readiness(false, "File missing: " + file.getName(), null);
        Intent i = toIntent(s);
        if (i.resolveActivity(context.getPackageManager()) == null)
            return new Readiness(false, "Android can't resolve " + (s.component != null ? s.component : s.action), null);
        return new Readiness(true, routeLbl.isEmpty() ? "Ready" : routeLbl, i);
    }

    /** Builds a Time Machine launch Readiness targeting a specific RetroArch save-state slot. */
    public Readiness checkWithState(Catalogue.Game g, Overrides.Entry override, int stateSlot, boolean autoState) {
        Readiness base = check(g, override);
        if (!base.ready || base.intent == null) return base;
        ComponentName cn = base.intent.getComponent();
        if (cn == null || !cn.getPackageName().startsWith("com.retroarch")) return base;
        Intent copy = new Intent(base.intent);
        if (stateSlot >= 0) {
            copy.putExtra("STATE_SLOT", String.valueOf(stateSlot));
            copy.putExtra("AUTO_LOAD_STATE", "true");
        } else if (autoState) {
            copy.putExtra("AUTO_LOAD_STATE", "true");
        }
        String suffix = autoState ? " (Auto state)" : (stateSlot >= 0 ? (" (Slot " + stateSlot + ")") : "");
        return new Readiness(true, base.reason + suffix, copy);
    }

    static Intent toIntent(LaunchSpec s) {
        Intent i = new Intent(s.action != null ? s.action : Intent.ACTION_MAIN);
        if (s.component != null) i.setComponent(new ComponentName(s.packageName(), s.className()));
        Uri data = s.data != null ? Uri.parse(s.data) : null;
        if (data != null && s.mimeType != null) i.setDataAndType(data, s.mimeType);
        else if (data != null) i.setData(data);
        else if (s.mimeType != null) i.setType(s.mimeType);
        for (String c : s.categories) i.addCategory(c);
        for (Map.Entry<String, Object> e : s.extras.entrySet()) {
            Object v = e.getValue();
            if (v == null) i.putExtra(e.getKey(), (String) null);
            else if (v instanceof Boolean) i.putExtra(e.getKey(), (Boolean) v);
            else if (v instanceof Integer) i.putExtra(e.getKey(), (Integer) v);
            else if (v instanceof Long) i.putExtra(e.getKey(), (Long) v);
            else i.putExtra(e.getKey(), (String) v);
        }
        for (String f : s.flags) {
            switch (f) {
                case "activity-clear-top": i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP); break;
                case "activity-clear-task": i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK); break;
                case "activity-no-history": i.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY); break;
                case "activity-single-top": i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP); break;
                case "activity-reset-task-if-needed": i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED); break;
                case "activity-no-animation": i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION); break;
                default: break; // other activity flags are ordering hints Nova does not need
            }
        }
        // As Pegasus did: a new task, with read access to any granted file URI.
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return i;
    }

    /**
     * Start a ready route. Invokes done(null) only after Android accepts the game intent itself,
     * or done(reason) if anything fails. Allows only one delayed warm-up launch in flight at once.
     */
    public void start(Readiness r, Context from, LaunchCallback done) {
        if (!r.ready) {
            done.onResult(r.reason);
            return;
        }
        if (launching) {
            done.onResult("Already starting a game…");
            return;
        }
        final Intent game = r.intent;
        try {
            ComponentName c = game.getComponent();
            if (c != null && NETHERSX2.equals(c.getPackageName()) && c.getClassName().equals(NETHERSX2 + ".EmulationActivity")) {
                // Classic NetherSX2 sets up its native context in MainActivity; a cold
                // EmulationActivity start crashes. Warm it up behind Nova, then open the game.
                launching = true;
                Intent warm = new Intent(Intent.ACTION_MAIN);
                warm.setClassName(NETHERSX2, NETHERSX2 + ".MainActivity");
                warm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NEW_DOCUMENT
                    | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                from.startActivity(warm, ActivityOptions.makeTaskLaunchBehind().toBundle());
                pendingLaunch = () -> {
                    pendingLaunch = null;
                    launching = false;
                    try {
                        from.startActivity(game);
                        done.onResult(null);
                    } catch (RuntimeException e) {
                        done.onResult("Couldn't open the PS2 game.");
                    }
                };
                main.postDelayed(pendingLaunch, 1000);
            } else {
                from.startActivity(game);
                done.onResult(null);
            }
        } catch (RuntimeException e) {
            launching = false;
            done.onResult(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    /** Opens an installed app by package (used for "Open DroidDeck"). */
    public String openPackage(String pkg, Context from) {
        Intent i = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return "Not installed: " + pkg;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            from.startActivity(i);
            return null;
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }
}
