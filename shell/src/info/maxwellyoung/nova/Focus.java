package info.maxwellyoung.nova;

import java.util.List;

/**
 * Deterministic D-pad focus. Each screen lays out its focusable items as rectangles; a move picks
 * the nearest item wholly past the current one in that direction. Left/right stays on the same
 * line (items must overlap vertically); up/down changes lines and prefers horizontal alignment.
 * Pure Java so the behaviour is tested without a device.
 */
public final class Focus {
    public static final class Item {
        public final String id;
        public final float left, top, right, bottom;

        public Item(String id, float left, float top, float right, float bottom) {
            this.id = id;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
    }

    private Focus() {}

    /** Index of the item to move to, or -1 to stay. dx/dy are -1, 0 or 1 (one of them non-zero). */
    public static int move(List<Item> items, int current, int dx, int dy) {
        if (current < 0 || current >= items.size()) return items.isEmpty() ? -1 : 0;
        Item a = items.get(current);
        int best = -1;
        float bestScore = Float.MAX_VALUE;
        for (int i = 0; i < items.size(); i++) {
            if (i == current) continue;
            Item b = items.get(i);
            float gap = dx > 0 ? b.left - a.right : dx < 0 ? a.left - b.right : dy > 0 ? b.top - a.bottom : a.top - b.bottom;
            if (gap < -4) continue;
            float across = dx != 0 ? Math.max(0, Math.max(b.top - a.bottom, a.top - b.bottom))
                                   : Math.max(0, Math.max(b.left - a.right, a.left - b.right));
            if (dx != 0 && across > 0) continue;
            // Among items on the next line, prefer the one whose centre is nearest horizontally.
            float centre = dy != 0 ? Math.abs((b.left + b.right) / 2 - (a.left + a.right) / 2) * 0.25f : 0;
            float score = Math.max(gap, 0) + across * 2 + centre;
            if (score < bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }
}
