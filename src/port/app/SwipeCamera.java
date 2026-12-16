package port.app;

/** The touch pad's swipe camera (TouchPad.CAMERA_SWIPE): a finger's travel turned into a right stick deflection,
 *  so a game that only turns its camera with the stick follows the finger and stops when it rests. Full deflection
 *  is FULL_UNITS_PER_S pad units a second (a unit is 1/400 of the screen's short side) at 100%; a lower percentage
 *  needs more travel for the same turn.
 *
 *  Slow drags are what a stick mapping gets wrong, so two things keep them smooth:
 *  - The speed is the finger's travel over the last WINDOW_NS, not over one frame. Touch events and display frames
 *    do not line up, and a slow finger reports less often than the display draws; a per-frame speed then jumps
 *    between some tilt and none, and the camera stutters. Travel is kept in floats (sub-pixel), never rounded.
 *  - Any speed above REST_UNITS_PER_S deflects past the game's inner dead zone, so the slowest drag still turns
 *    instead of landing inside the dead zone, where the camera would stop.
 *  Plain Java, so tests/test_swipe_camera.py runs it on a PC. */
public final class SwipeCamera {
    /** Finger speed for full deflection at 100%, in pad units a second: 3 units a 60 Hz frame. */
    static final float FULL_UNITS_PER_S = 180;
    /** The speed is averaged over this much of the latest travel: a few touch reports even for a slow finger. */
    static final long WINDOW_NS = 100_000_000L;
    /** Slower than this the finger counts as resting (touch jitter), in pad units a second. */
    static final float REST_UNITS_PER_S = 1.5f;
    /** A frame interval longer than this (a dropped frame) counts as this long. */
    static final long MAX_FRAME_NS = 50_000_000L, MIN_FRAME_NS = 1_000_000L;
    private static final int FRAMES = 128;   // more than WINDOW_NS of frames at any refresh rate

    private final float percent, deadZone;
    private final long[] frameDt = new long[FRAMES];
    private final float[] frameX = new float[FRAMES], frameY = new float[FRAMES];
    private int head, count;
    private float unit = 1, travelX, travelY, x, y;
    private long lastNs = -1;
    private boolean active;

    /** percent: speed, 10 to 400 (100: full speed); deadZone: the game's inner dead zone, 0 to 0.9 of full
     *  deflection. */
    public SwipeCamera(int percent, float deadZone) {
        this.percent = Math.max(10, Math.min(400, percent));
        this.deadZone = Math.max(0, Math.min(0.9f, deadZone));
    }

    /** Pixels per pad unit. */
    public void setUnit(float pixelsPerUnit) { unit = pixelsPerUnit > 0 ? pixelsPerUnit : 1; }

    /** A finger starts turning the camera. */
    public void begin() {
        if (!active) reset();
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
        reset();
    }

    private void reset() {
        travelX = travelY = x = y = 0;
        head = count = 0;
        lastNs = -1;
    }

    /** One display frame at frameNs: the deflection from the travel over the last WINDOW_NS. false once no finger
     *  turns the camera (stop calling). */
    public boolean frame(long frameNs) {
        if (!active) return false;
        if (lastNs < 0) { lastNs = frameNs; return true; }   // the travel so far counts in the next frame
        long dt = Math.max(MIN_FRAME_NS, Math.min(MAX_FRAME_NS, frameNs - lastNs));
        lastNs = frameNs;
        frameDt[head] = dt; frameX[head] = travelX; frameY[head] = travelY;
        head = (head + 1) % FRAMES;
        if (count < FRAMES) ++count;
        travelX = travelY = 0;
        /* The newest frames back to WINDOW_NS; right after touch-down only the frames there are, so a swipe
           answers at once. */
        long covered = 0;
        float sumX = 0, sumY = 0;
        for (int i = 0, k = head; i < count && covered < WINDOW_NS; ++i) {
            k = (k + FRAMES - 1) % FRAMES;
            covered += frameDt[k];
            sumX += frameX[k];
            sumY += frameY[k];
        }
        float pixelsPerSecond = FULL_UNITS_PER_S * unit * 100f / percent;   // full deflection
        float seconds = covered / 1e9f;
        float speedX = sumX / seconds, speedY = -sumY / seconds;
        float speed = (float) Math.hypot(speedX, speedY);
        if (speed < REST_UNITS_PER_S * unit) { x = y = 0; return true; }
        float shaped = deadZone + (1 - deadZone) * Math.min(1, speed / pixelsPerSecond);
        x = speedX / speed * shaped;
        y = speedY / speed * shaped;
        return true;
    }

    /** The right stick's deflection, -1..1, right and up positive. */
    public float x() { return x; }
    public float y() { return y; }
}
