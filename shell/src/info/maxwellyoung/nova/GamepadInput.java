package info.maxwellyoung.nova;

/**
 * Pure-Java handheld input arbiter for Android controllers (Xbox/HAT mode, Retro/KEY mode,
 * dual KEY+HAT controllers, left analog stick, and analog L2/R2 triggers).
 *
 * Many Android handhelds (including the Retroid Pocket Nova in Xbox Wireless Controller mode)
 * report the physical D-pad via MotionEvent AXIS_HAT_X/AXIS_HAT_Y rather than KEYCODE_DPAD_*.
 * Handling HAT directly with short deduplication against KEYCODE_DPAD_* guarantees single-step
 * navigation and crisp hold-to-repeat in every controller mode.
 */
public final class GamepadInput {
    public interface Sink {
        void onMove(int dx, int dy);
        void onStartRepeat(int dx, int dy, long delayMs, boolean fromHat);
        void onCancelRepeat();
        void onEdgeReset();
        void onFlip();
        void onFlipPeek(float fraction);
        void onPalette();
    }

    static final long DPAD_DEDUPE_MS = 35L;
    static final long TRIGGER_DEDUPE_MS = 80L;
    static final float PEEK_START = 0.08f;
    static final float TRIGGER_PRESS = 0.65f;
    static final float TRIGGER_RELEASE = 0.25f;

    private final Sink sink;

    private int hatDx, hatDy;
    private int stickDx, stickDy;
    private long lastDpadKeyAt = Long.MIN_VALUE / 4;
    private int lastDpadKeyDx, lastDpadKeyDy;
    private long lastHatAt = Long.MIN_VALUE / 4;
    private int lastHatDx, lastHatDy;

    private boolean l2AnalogDown, r2AnalogDown;
    private float lastPeek;
    private long lastL2KeyAt = Long.MIN_VALUE / 4;
    private long lastR2KeyAt = Long.MIN_VALUE / 4;
    private long lastL2AnalogAt = Long.MIN_VALUE / 4;
    private long lastR2AnalogAt = Long.MIN_VALUE / 4;

    public GamepadInput(Sink sink) {
        this.sink = sink;
    }

    /** Handles KEYCODE_DPAD_LEFT/RIGHT/UP/DOWN ACTION_DOWN. */
    public void onDpadKeyDown(int dx, int dy, int repeatCount, long nowMs) {
        if (dx == 0 && dy == 0) return;
        // Stop stick repeat if the user switches to D-pad keys.
        if (stickDx != 0 || stickDy != 0) {
            stickDx = stickDy = 0;
            sink.onCancelRepeat();
        }
        // Dedupe dual-emitting controllers that send AXIS_HAT and KEYCODE_DPAD together.
        if (repeatCount == 0 && dx == lastHatDx && dy == lastHatDy && nowMs - lastHatAt <= DPAD_DEDUPE_MS) {
            return;
        }
        lastDpadKeyAt = nowMs;
        lastDpadKeyDx = dx;
        lastDpadKeyDy = dy;
        sink.onMove(dx, dy);
    }

    /** Handles KEYCODE_DPAD_* ACTION_UP. */
    public void onDpadKeyUp() {
        sink.onEdgeReset();
    }

    /** Handles KEYCODE_BUTTON_L2 / KEYCODE_BUTTON_R2 ACTION_DOWN (repeatCount == 0). */
    public boolean onTriggerKeyDown(boolean left, long nowMs) {
        if (left) {
            if (nowMs - lastL2AnalogAt <= TRIGGER_DEDUPE_MS) return false;
            lastL2KeyAt = nowMs;
            sink.onFlip();
            return true;
        } else {
            if (nowMs - lastR2AnalogAt <= TRIGGER_DEDUPE_MS) return false;
            lastR2KeyAt = nowMs;
            sink.onPalette();
            return true;
        }
    }

    /** Handles joystick/gamepad/dpad MotionEvent axes. */
    public void onMotion(float hatX, float hatY, float stickX, float stickY, float l2, float r2, long nowMs) {
        // 1. Analog L2 half-flip peek (0.08..0.65) + detent flip (>= 0.65) with Schmitt hysteresis.
        if (!l2AnalogDown && l2 >= TRIGGER_PRESS) {
            l2AnalogDown = true;
            if (lastPeek > 0f) {
                lastPeek = 0f;
                sink.onFlipPeek(0f);
            }
            if (nowMs - lastL2KeyAt > TRIGGER_DEDUPE_MS) {
                lastL2AnalogAt = nowMs;
                sink.onFlip();
            }
        } else if (l2AnalogDown && l2 < TRIGGER_RELEASE) {
            l2AnalogDown = false;
            if (lastPeek > 0f) {
                lastPeek = 0f;
                sink.onFlipPeek(0f);
            }
        } else if (!l2AnalogDown) {
            float peek = l2 <= PEEK_START ? 0f : Math.min(1f, (l2 - PEEK_START) / (TRIGGER_PRESS - PEEK_START));
            if (Math.abs(peek - lastPeek) > 0.015f || (peek == 0f && lastPeek != 0f)) {
                lastPeek = peek;
                sink.onFlipPeek(peek);
            }
        }

        if (!r2AnalogDown && r2 >= TRIGGER_PRESS) {
            r2AnalogDown = true;
            if (nowMs - lastR2KeyAt > TRIGGER_DEDUPE_MS) {
                lastR2AnalogAt = nowMs;
                sink.onPalette();
            }
        } else if (r2AnalogDown && r2 < TRIGGER_RELEASE) {
            r2AnalogDown = false;
        }

        // 2. Physical D-pad via AXIS_HAT_X / AXIS_HAT_Y (priority over analog stick).
        int hdx = Math.abs(hatX) > 0.5f && Math.abs(hatX) >= Math.abs(hatY) ? (hatX > 0 ? 1 : -1) : 0;
        int hdy = Math.abs(hatY) > 0.5f && Math.abs(hatY) > Math.abs(hatX) ? (hatY > 0 ? 1 : -1) : 0;

        if (hdx != hatDx || hdy != hatDy) {
            hatDx = hdx;
            hatDy = hdy;
            stickDx = stickDy = 0;
            sink.onCancelRepeat();
            if (hdx != 0 || hdy != 0) {
                boolean dupKey = hdx == lastDpadKeyDx && hdy == lastDpadKeyDy && nowMs - lastDpadKeyAt <= DPAD_DEDUPE_MS;
                lastHatAt = nowMs;
                lastHatDx = hdx;
                lastHatDy = hdy;
                if (!dupKey) sink.onMove(hdx, hdy);
                sink.onStartRepeat(hdx, hdy, initialRepeatDelayMs(true), true);
            } else {
                sink.onEdgeReset();
            }
            return;
        }

        if (hatDx != 0 || hatDy != 0) {
            return;
        }

        // 3. Left analog stick fallback when D-pad HAT is centered.
        int sdx = Math.abs(stickX) > 0.6f && Math.abs(stickX) > Math.abs(stickY) ? (stickX > 0 ? 1 : -1) : 0;
        int sdy = Math.abs(stickY) > 0.6f && Math.abs(stickY) >= Math.abs(stickX) ? (stickY > 0 ? 1 : -1) : 0;
        if (sdx == stickDx && sdy == stickDy) return;

        stickDx = sdx;
        stickDy = sdy;
        sink.onCancelRepeat();
        if (sdx != 0 || sdy != 0) {
            sink.onMove(sdx, sdy);
            sink.onStartRepeat(sdx, sdy, initialRepeatDelayMs(false), false);
        } else {
            sink.onEdgeReset();
        }
    }

    public static long initialRepeatDelayMs(boolean fromHat) {
        return fromHat ? 260L : 340L;
    }

    public static long nextRepeatDelayMs(int repeatCount, boolean fromHat) {
        if (fromHat) return repeatCount < 5 ? 95L : repeatCount < 14 ? 65L : 45L;
        return repeatCount < 6 ? 125L : repeatCount < 16 ? 85L : 55L;
    }

    public void reset() {
        hatDx = hatDy = 0;
        stickDx = stickDy = 0;
        l2AnalogDown = r2AnalogDown = false;
        if (lastPeek > 0f) {
            lastPeek = 0f;
            sink.onFlipPeek(0f);
        }
        sink.onCancelRepeat();
    }
}
