package port.app;

/** The touch pad's swipe camera (TouchPad.CAMERA_SWIPE): a finger's travel turned into a right stick deflection,
 *  so a game that only turns its camera with the stick follows the finger and stops when it rests. Each display
 *  frame takes the travel since the last one as a speed; full deflection is FULL_UNITS_PER_S pad units a second
 *  (a unit is 1/400 of the screen's short side) at 100%, and a lower percentage needs more travel for the same
 *  turn. A moving finger always deflects past the game's inner dead zone, so slow swipes still turn. Plain Java, so tests/test_swipe_camera.py runs it
 *  on a PC. */
public final class SwipeCamera {
    /** Finger speed for full deflection at 100%, in pad units a second: 3 units a 60 Hz frame. */
    static final float FULL_UNITS_PER_S = 180;
    /** Below this deflection (before the dead zone) the finger counts as resting: touch jitter. */
    static final float REST = 0.02f;
    /** A frame interval longer than this (a dropped frame, the first one) counts as this long. */
    static final long MAX_FRAME_NS = 50_000_000L, MIN_FRAME_NS = 4_000_000L;

    private final float percent, deadZone;
    private float unit = 1, travelX, travelY, outX, outY, x, y;
    private long lastNs = -1;
    private boolean active;

    /** percent: speed, 10 to 400 (100: full speed); deadZone: the game's inner dead zone, 0 to 0.9 of full deflection. */
    public SwipeCamera(int percent, float deadZone) {
        this.percent = Math.max(10, Math.min(400, percent));
        this.deadZone = Math.max(0, Math.min(0.9f, deadZone));
    }

    /** Pixels per pad unit. */
    public void setUnit(float pixelsPerUnit) { unit = pixelsPerUnit > 0 ? pixelsPerUnit : 1; }

    /** A finger starts turning the camera. */
    public void begin() {
        if (!active) { travelX = travelY = outX = outY = x = y = 0; lastNs = -1; }
        active = true;
    }

    /** The finger moved by (dx, dy) pixels, y down. */
    public void move(float dx, float dy) {
        if (!active) return;
        travelX += dx;
        travelY += dy;
    }

    /** The last finger lifted: the stick centres. */
    public void release() {
        active = false;
        travelX = travelY = outX = outY = x = y = 0;
        lastNs = -1;
    }

    /** One display frame at frameNs: the deflection from the travel since the last frame. false once no finger
     *  turns the camera (stop calling). */
    public boolean frame(long frameNs) {
        if (!active) return false;
        if (lastNs < 0) { lastNs = frameNs; return true; }   // the travel so far counts in the next frame
        long dt = Math.max(MIN_FRAME_NS, Math.min(MAX_FRAME_NS, frameNs - lastNs));
        lastNs = frameNs;
        float full = FULL_UNITS_PER_S * unit * 100f / percent * dt / 1e9f;   // pixels this frame for full deflection
        float tx = travelX / full, ty = -travelY / full;
        travelX = travelY = 0;
        /* Half the new speed, half the last: touch events and frames do not line up. */
        outX = 0.5f * outX + 0.5f * tx;
        outY = 0.5f * outY + 0.5f * ty;
        float length = (float) Math.hypot(outX, outY);
        if (length < REST) { x = y = 0; return true; }
        float shaped = deadZone + (1 - deadZone) * Math.min(1, length);
        x = outX / length * shaped;
        y = outY / length * shaped;
        return true;
    }

    /** The right stick's deflection, -1..1, right and up positive. */
    public float x() { return x; }
    public float y() { return y; }
}
