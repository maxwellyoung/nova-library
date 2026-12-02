package info.maxwellyoung.nova;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Single implicit, abstracted hotkey contract for the Retroid Pocket Nova.
 * Select is the universal in-game modifier across RetroArch, DuckStation, NetherSX2, Dolphin,
 * and PPSSPP (applied via tools/nova_hotkeys.py) so every emulator shares one muscle memory.
 */
public final class Hotkeys {
    public static final class Binding {
        public final String mod;     // e.g. "Select" or "" when single button
        public final String key;     // e.g. "R1", "L2", "Start"
        public final String action;  // short imperative action
        public final String detail;  // concise consequence

        public Binding(String mod, String key, String action, String detail) {
            this.mod = mod;
            this.key = key;
            this.action = action;
            this.detail = detail;
        }
    }

    public static final List<Binding> IN_GAME = Collections.unmodifiableList(Arrays.asList(
        new Binding("Select", "R1",    "Save state",    "Instant slot save + L2 thumbnail"),
        new Binding("Select", "L1",    "Load state",    "Restore current save slot"),
        new Binding("Select", "R2",    "Fast forward",  "Hold for speed boost"),
        new Binding("Select", "L2",    "Rewind",        "Step back on 8/16-bit cores"),
        new Binding("Select", "X",     "Quick menu",    "Core options & slot picker"),
        new Binding("Select", "Y",     "Screenshot",    "Captured for L2 box back"),
        new Binding("Select", "Start", "Quit to Nova",  "Clean autosave + return prompt")
    ));

    public static final List<Binding> SHELL = Collections.unmodifiableList(Arrays.asList(
        new Binding("", "D-Pad",  "Navigate", "Home shelf, Library & lists"),
        new Binding("", "L2",     "Flip box", "3D save frame & stopping note"),
        new Binding("", "Select", "Roulette", "Pick a ready game at random"),
        new Binding("", "R2",     "Palette",  "Skins, Storage, Hotkeys & jumps")
    ));

    private Hotkeys() {}
}
