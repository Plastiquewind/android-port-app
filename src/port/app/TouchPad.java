package port.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import java.util.ArrayList;
import java.util.List;

/** An on-screen Xbox 360 pad: XInput controller 0 through Host.pad (the host's touch_pad.c merges it into
 *  controller 0). Shown unless a controller is in use (a real gamepad attached, or any controller pressed or moved
 *  since the last touch on the screen), everywhere except the game's menus (Host.gameState: PORT_STATE_MENU or
 *  PORT_STATE_PAUSED), where a finger moves the mouse cursor and its release clicks there instead; an up/down swipe
 *  there turns the mouse wheel. A button between LS and RS (a double chevron) hides the pad by hand. Hidden, the
 *  pad takes no touches in play, so a view below it gets them.
 *
 *  Options.mode is the launcher's touch_controls value: "auto" (the above), "visible" or "always" (shown with a
 *  controller too, and in the menus, where its buttons press, the move stick works from its home circle and any
 *  other finger works the mouse) or "hidden" (never shown; the menus still take touches). Options.alphaPercent
 *  sets its opacity, and Options.layouts keeps the player's own places and sizes (PadLayout).
 *
 *  Left side: a floating move stick where the thumb lands. Right side: the camera, by Options.camera: CAMERA_STICK
 *  a floating right stick where the finger lands, CAMERA_SWIPE the right stick deflected by how fast the finger
 *  moves (SwipeCamera), so the view turns with the finger and stops when it rests. While Host.gameState has
 *  PORT_STATE_MINIGAME (a minigame or screen that wants the stick held at an angle) the camera finger is a floating
 *  right stick with either camera. The face buttons, triggers, bumpers, d-pad, Start/Back and the stick clicks are
 *  buttons. A finger may slide between the face buttons; one in a corner between two face buttons presses both
 *  where it lands, one in a d-pad corner its two directions.
 *  Options.latch (off by default) names a button a double tap keeps held until its next tap, unless
 *  Options.latchBlockedBy is held; with Options.latchOneTap a single tap does. Options.places moves the default places, Options.lookButtons names buttons whose
 *  finger also swipes the camera, and Options.menuButtons keeps those buttons in the menus. */
public final class TouchPad extends View {
    /** What the pad sends and asks: the game's JNI, in the game's activity. */
    public interface Host {
        /** PORT_STATE_* bits (port_game_state), -1 before the game can tell: GameActivity.nativeTouchPadState. */
        int gameState();
        /** The pad's XINPUT_GAMEPAD, merged into controller 0 while active: GameActivity.nativeTouchPad. */
        void pad(boolean active, int buttons, int leftTrigger, int rightTrigger, int lx, int ly, int rx, int ry);
        /** The mouse cursor at a fraction of the screen, in the menus: GameActivity.nativePointer(x, y, false). */
        void pointer(float x, float y);
        /** The left mouse button: GameActivity.nativeButton. */
        void mouseButton(boolean down);
        /** The mouse wheel, WHEEL_DELTA (120) a notch, positive away from the user: GameActivity.nativeMouseWheel. */
        void mouseWheel(int delta);
        /** In swipe mode, a look finger's movement in pixels since its last sample (y down positive) at the event's
            time in ms, for a game that turns the camera by mouse-like deltas: true takes the movement, and the right
            stick stays centred. A stick has a top speed, a mouse-like turn has none. The default returns false: the
            swipe drives the right stick. Not asked during PORT_STATE_MINIGAME, where the finger holds the stick. */
        default boolean look(float dx, float dy, long timeMs) { return false; }
    }

    public static final int CAMERA_STICK = 0, CAMERA_SWIPE = 1;

    /** The pad's settings, from the launcher's options. The defaults are the pad as it was before they existed. */
    public static final class Options {
        /** touch_controls: "auto", "visible" (or "always") or "hidden". */
        public String mode = "auto";
        /** touch_controls_alpha: 10 to 100. */
        public int alphaPercent = 100;
        /** CAMERA_STICK or CAMERA_SWIPE (touch_camera: "stick" or "swipe"). */
        public int camera = CAMERA_STICK;
        /** The game's inner dead zone on the right stick, as a fraction of full deflection: a swipe starts just past
         *  it, so the slowest finger still turns the view. XInput's XINPUT_GAMEPAD_RIGHT_THUMB_DEADZONE by default. */
        public float swipeDeadZone = 8689f / 32767f;
        /** A button (LT, RT or an XInput button mask) a double tap keeps held until its next tap; 0: none. */
        public int latch;
        /** Buttons that, held, turn the latch's taps into plain presses. */
        public int latchBlockedBy;
        /** One tap keeps the latch button held, the next lets go. false: a double tap keeps it, a single one is a press. */
        public boolean latchOneTap;
        /** A quick tap that is not on a button (on the move stick's or the camera's side) clicks the mouse where it
         *  lands, for games whose menus Host.gameState cannot tell from play. */
        public boolean tapClicks;
        /** The player's own layouts of the pad (OverlayMenu's editor changes them); null: the default one. */
        public PadLayouts layouts;
        /** The port's own default places; null: the standard ones. Read when the pad is made. */
        public PadLayout.Places places;
        /** Triggers and bumpers (LT, RT, LB, RB; others are ignored) whose finger, while it holds them, turns the camera as a swipe does, so one
         *  thumb fires and aims. Only with CAMERA_SWIPE; 0: none. */
        public int lookButtons;
        /** Buttons that stay on screen while the game reports a menu, where the rest of the pad goes: for a game whose
         *  menus have no way back by touch. Any other finger works the mouse there. "auto" still hides them while a
         *  controller is in use. 0: "auto" hides the pad in the menus, "visible" keeps all of it. */
        public int menuButtons;

        /** CAMERA_SWIPE for "swipe", else CAMERA_STICK. */
        public static int camera(String option) {
            return option != null && "swipe".equals(option.trim()) ? CAMERA_SWIPE : CAMERA_STICK;
        }
    }

    public static final int MODE_AUTO = 0, MODE_ALWAYS = 1, MODE_HIDDEN = 2;

    public static final int DPAD_UP = 0x1, DPAD_DOWN = 0x2, DPAD_LEFT = 0x4, DPAD_RIGHT = 0x8, START = 0x10, BACK = 0x20,
        LTHUMB = 0x40, RTHUMB = 0x80, LB = 0x100, RB = 0x200, A = 0x1000, B = 0x2000, X = 0x4000, Y = 0x8000;
    /** Pseudo masks for the triggers, which XInput reports as axes. */
    public static final int LT = 0x10000, RT = 0x20000;
    private static final int STATE_MENU = 32, STATE_PAUSED = 64, STATE_MINIGAME = 128;
    private static final int KIND_STICK = 1, KIND_LOOK = 2, KIND_BUTTON = 3, KIND_TOGGLE = 4;

    private static final class Button {
        final int mask; final String label; final int color; final boolean face;
        boolean round;
        final int item;     // its place in PadLayout
        float x, y, w, h;   // centre and size in pixels
        float scale = 1;
        Button(int mask, String label, int color, boolean round, boolean face) {
            this.mask = mask; this.label = label; this.color = color; this.round = round; this.face = face;
            item = face ? PadLayout.FACE : (mask & (DPAD_UP | DPAD_DOWN | DPAD_LEFT | DPAD_RIGHT)) != 0 ? PadLayout.DPAD
                : mask == LT ? PadLayout.LT : mask == LB ? PadLayout.LB : mask == RT ? PadLayout.RT : mask == RB ? PadLayout.RB
                : mask == BACK ? PadLayout.BACK : mask == START ? PadLayout.START : mask == LTHUMB ? PadLayout.LS : PadLayout.RS;
        }
        boolean hit(float px, float py, float slop) {
            if (round) { float dx = px - x, dy = py - y, r = w / 2 + slop; return dx * dx + dy * dy <= r * r; }
            return Math.abs(px - x) <= w / 2 + slop && Math.abs(py - y) <= h / 2 + slop;
        }
    }

    private final Button[] buttons = {
        new Button(A, "A", 0xFF5DBB3A, true, true), new Button(B, "B", 0xFFE0453A, true, true),
        new Button(X, "X", 0xFF3C82E0, true, true), new Button(Y, "Y", 0xFFF0C030, true, true),
        new Button(LT, "LT", 0xFFE6E6E6, false, false), new Button(RT, "RT", 0xFFE6E6E6, false, false),
        new Button(LB, "LB", 0xFFE6E6E6, false, false), new Button(RB, "RB", 0xFFE6E6E6, false, false),
        new Button(DPAD_UP, "▲", 0xFFE6E6E6, false, false), new Button(DPAD_DOWN, "▼", 0xFFE6E6E6, false, false),
        new Button(DPAD_LEFT, "◀", 0xFFE6E6E6, false, false), new Button(DPAD_RIGHT, "▶", 0xFFE6E6E6, false, false),
        new Button(BACK, "BACK", 0xFFE6E6E6, false, false), new Button(START, "START", 0xFFE6E6E6, false, false),
        new Button(LTHUMB, "LS", 0xFFE6E6E6, true, false), new Button(RTHUMB, "RS", 0xFFE6E6E6, true, false),
    };

    /** One finger: what it drives, where it started, the button under it and the XInput buttons it holds (two
     *  between a pair of face buttons or in a d-pad corner). plain: a latch button press that may start a double tap. */
    private static final class Touch {
        int id = -1, kind, mask; Button button; boolean plain, moved; long downTime;
        float startX, startY, downX, downY, x, y, lastX, lastY;
    }
    private static final int FACE = A | B | X | Y, DPAD = DPAD_UP | DPAD_DOWN | DPAD_LEFT | DPAD_RIGHT;
    /** Face button pairs a finger presses together from the corner between them (B+Y, A+X...). */
    private static final int[][] FACE_PAIRS = {{A, B}, {A, X}, {Y, B}, {Y, X}};
    /** Options.latch: a double tap (or one, Options.latchOneTap) keeps it held until it is tapped again. */
    private static final long LATCH_TAP_MS = 300;
    private boolean latched, latchOneTap;
    private long latchUpTime;
    private float dpadX, dpadY, dpadStep, faceX, faceY, faceStep, faceSize;
    private final Touch[] touches = new Touch[10];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final android.graphics.Path path = new android.graphics.Path();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int mode, camera, latch, latchBlockedBy, lookButtons, menuButtons;
    private boolean tapClicks, running, preview;
    /** Longest tap that clicks (Options.tapClicks), and how far it may move, in pad units. */
    private static final long TAP_MS = 350;
    private static final float TAP_SLOP = 8;
    private final Host host;
    private final SwipeCamera swipe;
    /** Swipe camera: the finger's travel since the last frame becomes the right stick's deflection each frame. */
    private final Choreographer.FrameCallback swipeFrame = new Choreographer.FrameCallback() {
        @Override public void doFrame(long frameTimeNanos) {
            swipeScheduled = false;
            if (!swipe.frame(frameTimeNanos)) return;
            lookX = swipe.x(); lookY = swipe.y();
            send();
            scheduleSwipe();
        }
    };
    private boolean swipeScheduled;
    private PadLayouts layouts;
    private final PadLayout.Places places;
    private PadLayout layout;
    private float[][] cutouts = {};
    /** The layout editor shows the whole pad, what is hidden faintly, over the dimmed game. */
    private boolean editing, faint;
    private int alphaPercent;
    private float unit = 2.7f, stickRadius, lookRadius, stickHomeX, stickHomeY, stickSplit;
    private boolean shown, menu;
    /** PORT_STATE_MINIGAME: the camera finger holds the right stick, in swipe mode too. */
    private boolean minigame;
    /** A controller is in use, and its device. A real gamepad (Gamepads.fullGamepad: A/B buttons and a
     *  stick, like a handheld's built-in pad) counts from the start and when it is connected. Some phones have
     *  built-in devices that only report a joystick or gamepad source: those count once they are used. A touch
     *  on the screen in play brings the pad back either way. */
    private int padDevice = Gamepads.fullGamepadId();
    private boolean padInUse = padDevice >= 0;
    /** Hidden by hand with the hide/show button (only the button stays); for this run of the game. */
    private boolean userHidden;
    private float toggleX, toggleY, toggleW, toggleH;
    private int toggleId = -1;
    /* A menu touch. A tap moves the cursor and its release clicks there; a sideways drag holds the mouse
       button from where it started (a slider's knob); an up/down swipe turns the mouse wheel (lists). */
    private static final int MENU_PENDING = 0, MENU_DRAG = 1, MENU_SCROLL = 2;
    private int menuId = -1, menuKind;
    private boolean menuPressed;
    private float menuStartX, menuStartY, menuX, menuY, menuScroll;
    /* Through mouseButton(): a field initializer may not read the final host before the constructor sets it. */
    private final Runnable menuPress = () -> mouseButton(true);
    private final Runnable menuRelease = () -> mouseButton(false);
    /** A drag's press: the cursor has rested on the start point for a few frames, then follows the finger. */
    private final Runnable menuDragPress = () -> {
        mouseButton(true);
        menuPressed = true;
        menuPointer(menuX, menuY);
    };
    // Move stick: its centre while held and the deflection, -1..1, up positive.
    private float stickX, stickY, moveX, moveY;
    // Camera: the right stick's deflection, -1..1, up positive.
    private float lookX, lookY;
    private int sentButtons = -1, sentLX, sentLY, sentRX, sentRY;
    private boolean sentActive;

    private final Runnable poll = new Runnable() {
        @Override public void run() { pollState(); handler.postDelayed(this, 100); }
    };

    public TouchPad(Context context, Host host, Options options) {
        super(context);
        this.host = host;
        places = options.places != null ? options.places : PadLayout.Places.STANDARD;
        layout = new PadLayout(places);
        read(options);
        swipe = new SwipeCamera(100, options.swipeDeadZone);
        for (int i = 0; i < touches.length; ++i) touches[i] = new Touch();
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        setHapticFeedbackEnabled(true);
    }

    private void read(Options options) {
        String option = options.mode;
        mode = "always".equals(option) || "visible".equals(option) ? MODE_ALWAYS
            : "hidden".equals(option) ? MODE_HIDDEN : MODE_AUTO;
        camera = options.camera;
        latch = options.latch;
        latchBlockedBy = options.latchBlockedBy;
        latchOneTap = options.latchOneTap;
        tapClicks = options.tapClicks;
        lookButtons = options.lookButtons & (LT | RT | LB | RB);   // a finger slides between the others
        menuButtons = options.menuButtons;
        alphaPercent = Math.max(10, Math.min(100, options.alphaPercent));
        layouts = options.layouts;
        setAlpha((editing ? Math.max(70, alphaPercent) : alphaPercent) / 100f);
    }

    /** New settings while the game runs, all but swipeDeadZone: whatever the fingers held lets go. */
    public void apply(Options options) {
        releaseAll();
        send();
        menuCancel();
        read(options);
        if (running) pollState();
        if (layouts != null && !editing && getWidth() > 0) { layout = layouts.get(getWidth(), getHeight(), places); placeAll(getWidth(), getHeight()); }
        invalidate();
    }

    /** Draws the pad while it is stopped or hidden, so a setting can be seen while it changes; it takes no touches. */
    public void preview(boolean on) { if (preview != on) { preview = on; invalidate(); } }

    /** Whether no button and no stick at rest, shown or not, is in this part of the view, a finger's slop included. */
    public boolean free(int left, int top, int right, int bottom) {
        float slop = 6 * unit, dx = stickHomeX - Math.max(left, Math.min(right, stickHomeX)),
            dy = stickHomeY - Math.max(top, Math.min(bottom, stickHomeY));
        if (!layout.hidden(PadLayout.STICK) && Math.hypot(dx, dy) < stickRadius + slop) return false;
        for (Button b : buttons)
            if (!layout.hidden(b.item) && b.x + b.w / 2 + slop > left && b.x - b.w / 2 - slop < right
                && b.y + b.h / 2 + slop > top && b.y - b.h / 2 - slop < bottom) return false;
        return true;
    }

    public void start() { running = true; handler.removeCallbacks(poll); handler.post(poll); }
    public void stop() {
        running = false;
        handler.removeCallbacks(poll);
        show(false);
        menu = false;
        menuCancel();
        Choreographer.getInstance().removeFrameCallback(swipeFrame);
        swipeScheduled = false;
    }

    /** The pad is on screen (its buttons, or only the hide/show button) and takes the touches. */
    public boolean showing() { return shown; }

    /** The pad drives controller 0: shown and not hidden by hand. */
    public boolean isActive() { return shown && !userHidden; }

    /** For a game that routes touches itself while the pad is not showing: a finger landed. In "auto" with a
     *  controller in use the pad comes back and the touch is spent on that (true); otherwise false. */
    public boolean wake() {
        if (mode != MODE_AUTO || !padInUse) return false;
        padInUse = false;
        pollState();
        return true;
    }
    /** A controller was used (the game's gamepad input): the pad hides at once. */
    public void padUsed(int deviceId) {
        padDevice = deviceId;
        if (!padInUse) { padInUse = true; pollState(); }
    }
    /** A real gamepad was connected: the pad hides at once. */
    public void deviceAdded(int deviceId) {
        if (Gamepads.fullGamepad(android.view.InputDevice.getDevice(deviceId))) padUsed(deviceId);
    }
    /** A device went away: if it was the controller in use, another real gamepad takes over, or the pad comes back. */
    public void deviceRemoved() {
        if (!padInUse || android.view.InputDevice.getDevice(padDevice) != null) return;
        padDevice = Gamepads.fullGamepadId();
        padInUse = padDevice >= 0;
        pollState();
    }

    private void pollState() {
        int state = host.gameState();
        boolean inMenu = state > 0 && (state & (STATE_MENU | STATE_PAUSED)) != 0;
        if (inMenu != menu) {
            menu = inMenu;
            menuCancel();
            /* The pad stays across the switch ("visible"): a stick or button held in play lets go, since a
               menu has no sticks and play no mouse. */
            if (shown) { releaseAll(); send(); }
        }
        setMinigame(state > 0 && (state & STATE_MINIGAME) != 0);
        /* No pad while a controller is in use, nor in the menus (touch clicks their items there) unless the
           player asked for it always. */
        show(mode != MODE_HIDDEN && (mode == MODE_ALWAYS || (!padInUse && (!inMenu || menuButtons != 0))));
    }

    /** Only Options.menuButtons are there: over a menu. */
    private boolean menuOnly() { return menu && menuButtons != 0; }

    /** On screen and to be touched: not hidden by the player, and not left out over a menu. */
    private boolean usable(Button b) { return !layout.hidden(b.item) && (!menuOnly() || (b.mask & menuButtons) != 0); }

    /** The camera finger swipes: CAMERA_SWIPE, except in a minigame that wants the stick held. */
    private boolean swiping() { return camera == CAMERA_SWIPE && !minigame; }

    /** A minigame started or ended. In swipe mode a finger already on the camera goes on as the other kind from
     *  where it is now, with the stick centred: no jump, and no tilt left behind. */
    private void setMinigame(boolean on) {
        if (on == minigame) return;
        minigame = on;
        if (camera != CAMERA_SWIPE) return;
        boolean held = false;
        for (Touch t : touches) {
            if (t.id < 0) continue;
            if (t.kind == KIND_LOOK) { t.startX = t.x; t.startY = t.y; held = true; }
            else held |= t.kind == KIND_BUTTON && (t.mask & lookButtons) != 0;
        }
        if (!held) return;
        lookX = lookY = 0;
        if (on) swipe.release();
        else { swipe.begin(); scheduleSwipe(); }
        send();
        invalidate();
    }

    private void show(boolean visible) {
        if (visible == shown) return;
        shown = visible;
        releaseAll();
        invalidate();
        send();
    }

    private void releaseAll() {
        for (Touch t : touches) { t.id = -1; t.button = null; t.mask = 0; }
        latched = false;
        moveX = moveY = lookX = lookY = 0;
        swipe.release();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        unit = Math.min(w, h) / 400f;
        float u = unit;
        swipe.setUnit(u);
        if (layouts != null && !editing) layout = layouts.get(w, h, places);
        placeAll(w, h);
        // Between LS and RS, on the bottom edge: below the game's subtitles.
        toggleX = w / 2f; toggleY = h - 13 * u; toggleW = 40 * u; toggleH = 18 * u;
    }

    /** Puts everything where the layout has it. */
    private void placeAll(int w, int h) {
        float u = unit;
        lookRadius = 52 * u;
        float[] at = spot(PadLayout.STICK, w, h);
        stickRadius = at[2]; stickHomeX = at[0]; stickHomeY = at[1]; stickSplit = w * (layout.split() / 100f);
        at = spot(PadLayout.FACE, w, h);
        float s = layout.size(PadLayout.FACE) / 100f, gap = 52 * u * s, face = 50 * u * s;
        faceX = at[0]; faceY = at[1]; faceStep = gap; faceSize = face;
        place(A, faceX, faceY + gap, face, face); place(B, faceX + gap, faceY, face, face);
        place(X, faceX - gap, faceY, face, face); place(Y, faceX, faceY - gap, face, face);
        at = spot(PadLayout.DPAD, w, h);
        float d = 34 * u * layout.size(PadLayout.DPAD) / 100f;
        dpadX = at[0]; dpadY = at[1]; dpadStep = d;
        place(DPAD_UP, dpadX, dpadY - d, d, d); place(DPAD_DOWN, dpadX, dpadY + d, d, d);
        place(DPAD_LEFT, dpadX - d, dpadY, d, d); place(DPAD_RIGHT, dpadX + d, dpadY, d, d);
        for (Button b : buttons) {
            b.scale = layout.size(b.item) / 100f;
            if (!b.face) b.round = layout.round(b.item);
            if (b.item == PadLayout.FACE || b.item == PadLayout.DPAD) continue;
            at = spot(b.item, w, h);
            place(b.mask, at[0], at[1], at[2] * 2, at[3] * 2);
        }
    }

    private float[] spot(int item, int w, int h) { return layout.place(item, w, h, cutouts); }

    /** An edited layout keeps off the screen's cutouts. */
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        List<Rect> rects = insets.getDisplayCutout() != null ? insets.getDisplayCutout().getBoundingRects() : new ArrayList<>();
        cutouts = new float[rects.size()][];
        for (int i = 0; i < cutouts.length; ++i) {
            Rect r = rects.get(i);
            cutouts[i] = new float[]{r.left, r.top, r.right, r.bottom};
        }
        if (getWidth() > 0) { placeAll(getWidth(), getHeight()); invalidate(); }
        return insets;
    }

    // ------------------------------------------------------------------ the layout editor (PadEditor)

    /** Whether the player may change the layout: the port gave a place to keep it. */
    boolean editable() { return layouts != null; }

    /** Shows the pad for the editor, on a copy of its layout that is changed in place; edited() after each change. */
    PadLayout edit() {
        editing = true;
        layout = layout.copy();
        setAlpha(Math.max(70, alphaPercent) / 100f);
        edited();
        return layout;
    }

    void edited() { placeAll(getWidth(), getHeight()); invalidate(); }

    /** Ends the editor: keeps the layout for this and later starts, or goes back to the kept one. */
    void endEdit(boolean keep) {
        editing = false;
        setAlpha(alphaPercent / 100f);
        if (keep) layouts.put(getWidth(), getHeight(), layout);
        else layout = layouts.get(getWidth(), getHeight(), places);
        edited();
    }

    float[] spot(int item) { return spot(item, getWidth(), getHeight()); }

    void move(int item, float x, float y) { layout.move(item, x, y, getWidth(), getHeight(), cutouts); edited(); }

    /** The default layout, in the editor. */
    PadLayout resetEdit() { layout = new PadLayout(places); edited(); return layout; }

    // ------------------------------------------------------------------ touches

    private boolean toggleHit(float x, float y) {
        return Math.abs(x - toggleX) <= toggleW / 2 + 8 * unit && Math.abs(y - toggleY) <= toggleH / 2 + 8 * unit;   // a finger's slop
    }

    /** The hide/show button: a finger that lands on it and lifts on it switches the pad. */
    private boolean toggleTouch(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if ((action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) && toggleId < 0 &&
            toggleHit(event.getX(index), event.getY(index))) {
            toggleId = event.getPointerId(index);
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            return true;
        }
        if (toggleId < 0 || event.getPointerId(index) != toggleId) return action == MotionEvent.ACTION_MOVE && toggleId >= 0 && event.getPointerCount() == 1;
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            toggleId = -1;
            if (toggleHit(event.getX(index), event.getY(index))) {
                userHidden = !userHidden;
                releaseAll();
                send();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) { toggleId = -1; return true; }
        return action == MotionEvent.ACTION_MOVE && event.getPointerCount() == 1;
    }

    private void place(int mask, float x, float y, float w, float h) {
        for (Button b : buttons) if (b.mask == mask) { b.x = x; b.y = y; b.w = w; b.h = h; }
    }

    private Button buttonAt(float x, float y, boolean faceOnly) {
        /* A player may put buttons side by side: the one under the finger, before a neighbour's slop. */
        if (!layout.isDefault())
            for (Button b : buttons) if (usable(b) && (!faceOnly || b.face) && b.hit(x, y, 0)) return b;
        for (Button b : buttons) if (usable(b) && (!faceOnly || b.face) && b.hit(x, y, faceOnly ? 0 : 6 * unit)) return b;
        return null;
    }

    private Button button(int mask) {
        for (Button b : buttons) if (b.mask == mask) return b;
        return null;
    }

    /** Two buttons from one finger. The d-pad and the face buttons are both a cross of four, and a corner of
     *  either (between two arms, outside the middle) presses the two arms beside it: up+left, B+Y... 0 elsewhere. */
    private int chordAt(float x, float y) {
        if (menuOnly()) return 0;   // a menu takes one button at a time
        int corner = corner(x - dpadX, y - dpadY, dpadStep / 2, dpadStep * 1.5f + 6 * unit);
        if (corner >= 0 && !layout.hidden(PadLayout.DPAD)) return (corner & 1) != 0 ? ((corner & 2) != 0 ? DPAD_RIGHT | DPAD_DOWN : DPAD_RIGHT | DPAD_UP)
            : ((corner & 2) != 0 ? DPAD_LEFT | DPAD_DOWN : DPAD_LEFT | DPAD_UP);
        corner = corner(x - faceX, y - faceY, faceSize / 2, faceStep + faceSize / 2 + 6 * unit);
        if (corner >= 0 && !layout.hidden(PadLayout.FACE)) return ((corner & 1) != 0 ? B : X) | ((corner & 2) != 0 ? A : Y);
        return 0;
    }

    /** On the move stick where it rests, which a player may have put on the camera's side. */
    private boolean onStick(float x, float y, float slop) {
        return !menuOnly() && !layout.hidden(PadLayout.STICK) && Math.hypot(x - stickHomeX, y - stickHomeY) <= stickRadius + slop;
    }

    /** Which corner of a cross a point is in (bit 0 right, bit 1 down), relative to the cross's middle: past
     *  half an arm's width on both axes and within reach of the middle; -1 otherwise. */
    private static int corner(float rx, float ry, float half, float reach) {
        if (Math.abs(rx) > reach || Math.abs(ry) > reach || Math.abs(rx) <= half || Math.abs(ry) <= half) return -1;
        return (rx > 0 ? 1 : 0) | (ry > 0 ? 2 : 0);
    }

    /** What a finger already on the d-pad or the face buttons holds where it is now: a button of that group
     *  (no slop, so the corners and gaps stay reachable) or a chord of it; 0 outside the group. */
    private int groupAt(int group, float x, float y) {
        for (Button b : buttons) if ((b.mask & group) != 0 && usable(b) && b.hit(x, y, 0)) return b.mask;
        int chord = chordAt(x, y);
        return (chord & group) == chord ? chord : 0;
    }

    /** Another finger than t still turns the camera. */
    private boolean looking(Touch t) {
        for (Touch o : touches) if (o != t && o.id >= 0 && (o.kind == KIND_LOOK || looks(o))) return true;
        return false;
    }

    /** Holds a button and turns the camera with it (Options.lookButtons). */
    private boolean looks(Touch t) { return t.kind == KIND_BUTTON && (t.mask & lookButtons) != 0 && swiping(); }

    private void swipeBy(Touch t, long timeMs) {
        if (!host.look(t.x - t.lastX, t.y - t.lastY, timeMs)) swipe.move(t.x - t.lastX, t.y - t.lastY);
    }

    private void scheduleSwipe() {
        if (swipeScheduled) return;
        swipeScheduled = true;
        Choreographer.getInstance().postFrameCallback(swipeFrame);
    }

    private Touch touch(int id) {
        for (Touch t : touches) if (t.id == id) return t;
        return null;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        /* A finger on the screen means touch again, in the menus too (a tap on the title brings the pad into
           play). In play the pad shows and this touch already drives it (the thumb that lands on the left moves
           at once); in a menu the tap still clicks there and the pad waits for play. */
        if (padInUse && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            padInUse = false;
            pollState();
        }
        if (!shown) return menu && menuTouch(event);
        if (toggleTouch(event)) { invalidate(); return true; }
        if (userHidden) return menu && menuTouch(event);
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (menu) {
            /* The pad over a menu ("visible"): a finger that lands on a button presses it and one on the move
               stick's home circle holds that stick (menus scroll and pick with it); any other finger is the
               mouse. The camera stick, which has no home, waits for play. */
            float x = event.getX(index), y = event.getY(index);
            boolean mouse = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN
                ? buttonAt(x, y, false) == null && chordAt(x, y) == 0
                    && !onStick(x, y, 6 * unit)
                : action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_CANCEL && touch(event.getPointerId(index)) == null;
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_CANCEL) menuTouch(event);
            if (mouse) { menuTouch(event); return true; }
        }
        switch (action) {
        case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN: {
            Touch t = touch(-1);
            if (t == null) break;
            float x = event.getX(index), y = event.getY(index);
            t.id = event.getPointerId(index); t.startX = t.downX = t.x = t.lastX = x; t.startY = t.downY = t.y = t.lastY = y;
            t.moved = false; t.downTime = event.getEventTime();
            Button b = buttonAt(x, y, false);
            int chord = b == null ? chordAt(x, y) : 0;
            if (b != null || chord != 0) {
                t.kind = KIND_BUTTON; t.button = b; t.mask = b != null ? b.mask : chord; t.plain = false;
                if (latch != 0 && t.mask == latch) {
                    long now = android.os.SystemClock.uptimeMillis();
                    /* While a latchBlockedBy button is held, quick presses never latch. */
                    boolean blocked = false;
                    for (Touch o : touches) blocked |= o != t && o.id >= 0 && (o.mask & latchBlockedBy) != 0;
                    if (latched) latched = false;   // this press holds the button until it lifts, then the latch ends
                    else if (blocked) latchUpTime = 0;
                    else if (latchOneTap || now - latchUpTime <= LATCH_TAP_MS) { latched = true; latchUpTime = 0; }
                    else t.plain = true;
                    performHapticFeedback(latched ? HapticFeedbackConstants.LONG_PRESS : HapticFeedbackConstants.VIRTUAL_KEY);
                } else performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (looks(t) && !looking(t)) { swipe.begin(); scheduleSwipe(); }
            } else if (x < stickSplit || onStick(x, y, 0)) {
                if (layout.hidden(PadLayout.STICK)) { t.id = -1; break; }   // the player has it off: nothing there
                t.kind = KIND_STICK; stickX = x; stickY = y; moveX = moveY = 0;
            } else {
                t.kind = KIND_LOOK;
                if (swiping()) { swipe.begin(); scheduleSwipe(); }
            }
            break;
        }
        case MotionEvent.ACTION_MOVE:
            for (int i = 0; i < event.getPointerCount(); ++i) {
                Touch t = touch(event.getPointerId(i));
                if (t == null) continue;
                t.x = event.getX(i); t.y = event.getY(i);
                if (Math.hypot(t.x - t.downX, t.y - t.downY) > TAP_SLOP * unit) t.moved = true;
                if (t.kind == KIND_STICK) {
                    float dx = (t.x - stickX) / stickRadius, dy = (t.y - stickY) / stickRadius, len = (float) Math.hypot(dx, dy);
                    /* Past the rim the stick follows the thumb, so turning back answers at once. */
                    if (len > 1) { stickX += (dx - dx / len) * stickRadius; stickY += (dy - dy / len) * stickRadius; dx /= len; dy /= len; }
                    moveX = dx; moveY = -dy;
                } else if (t.kind == KIND_LOOK && swiping()) {
                    swipeBy(t, event.getEventTime());
                } else if (looks(t)) {
                    swipeBy(t, event.getEventTime());
                } else if (t.kind == KIND_LOOK) {
                    /* A stick where the finger landed, held where the finger rests; past the rim it follows
                       the finger, like the move stick. */
                    float dx = (t.x - t.startX) / lookRadius, dy = (t.y - t.startY) / lookRadius, len = (float) Math.hypot(dx, dy);
                    if (len > 1) { t.startX += (dx - dx / len) * lookRadius; t.startY += (dy - dy / len) * lookRadius; dx /= len; dy /= len; }
                    lookX = dx; lookY = -dy;
                } else if (t.kind == KIND_BUTTON && t.mask != 0 && ((t.mask & FACE) == t.mask || (t.mask & DPAD) == t.mask)) {
                    /* A finger slides between the face buttons button to button: a pair there only from where
                     * the finger lands, so a slide from X to Y never passes X+Y (often a move of its own). Around
                     * the d-pad it slides through the corners too. */
                    if (t.button != null && t.button.hit(t.x, t.y, 4 * unit)) { t.lastX = t.x; t.lastY = t.y; continue; }
                    boolean face = (t.mask & FACE) != 0;
                    Button over = face ? buttonAt(t.x, t.y, true) : null;
                    int next = face ? (over != null ? over.mask : 0) : groupAt(DPAD, t.x, t.y);
                    if (next != 0 && next != t.mask) {
                        t.mask = next; t.button = button(next);
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                }
                t.lastX = t.x; t.lastY = t.y;
            }
            break;
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: {
            Touch t = touch(event.getPointerId(index));
            if (t != null) {
                if (t.kind == KIND_STICK) moveX = moveY = 0;
                else if (t.kind == KIND_LOOK) { lookX = lookY = 0; if (swiping() && !looking(t)) swipe.release(); }
                else if (looks(t) && !looking(t)) { lookX = lookY = 0; swipe.release(); }
                if (t.plain && latch != 0 && t.mask == latch) latchUpTime = android.os.SystemClock.uptimeMillis();
                /* Options.tapClicks: a quick tap off the buttons clicks where it landed. */
                if (tapClicks && (t.kind == KIND_STICK || t.kind == KIND_LOOK) && !t.moved
                    && event.getEventTime() - t.downTime < TAP_MS && getWidth() > 0 && getHeight() > 0) {
                    host.pointer(t.downX / getWidth(), t.downY / getHeight());
                    host.mouseButton(true);
                    host.mouseButton(false);
                }
                t.id = -1; t.button = null; t.mask = 0;
            }
            break;
        }
        case MotionEvent.ACTION_CANCEL:
            releaseAll();
            break;
        default: break;
        }
        send();
        invalidate();
        return true;
    }

    /** A finger over a menu. Presses come a few frames after the cursor's last move so the menu has seen
     *  where it is (menus often hit-test on their own tick). */
    private boolean menuTouch(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        if (getWidth() <= 0 || getHeight() <= 0) return false;
        switch (action) {
        case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN:
            /* One mouse finger at a time (a second comes with the pad over a menu: a button is held). */
            if (action == MotionEvent.ACTION_POINTER_DOWN && menuId >= 0) return true;
            menuFlush();
            menuId = event.getPointerId(index); menuKind = MENU_PENDING; menuPressed = false;
            menuStartX = menuX = event.getX(index); menuStartY = menuY = event.getY(index); menuScroll = 0;
            menuPointer(menuX, menuY);
            return true;
        case MotionEvent.ACTION_MOVE: {
            int i = event.findPointerIndex(menuId);
            if (i < 0) return true;
            float x = event.getX(i), y = event.getY(i), slop = 10 * unit;
            if (menuKind == MENU_PENDING && Math.hypot(x - menuStartX, y - menuStartY) > slop) {
                if (Math.abs(y - menuStartY) > Math.abs(x - menuStartX)) { menuKind = MENU_SCROLL; menuY = menuStartY; }
                else { menuKind = MENU_DRAG; handler.postDelayed(menuDragPress, 50); }
            }
            if (menuKind == MENU_SCROLL) {
                /* About one list row per 28 units of travel; a finger moving up scrolls the list on (wheel down). */
                menuScroll += y - menuY; menuY = y;
                float row = 28 * unit;
                while (Math.abs(menuScroll) >= row) {
                    int sign = menuScroll > 0 ? 1 : -1;
                    host.mouseWheel(120 * sign);
                    menuScroll -= sign * row;
                }
            } else {
                menuX = x; menuY = y;
                if (menuKind == MENU_PENDING || menuPressed) menuPointer(x, y);
            }
            return true;
        }
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: {
            if (event.getPointerId(index) != menuId) return true;
            menuId = -1;
            float x = event.getX(index), y = event.getY(index);
            if (menuKind == MENU_PENDING) {
                menuPointer(x, y);
                handler.postDelayed(menuPress, 50);
                handler.postDelayed(menuRelease, 100);
            } else if (menuKind == MENU_DRAG) {
                menuX = x; menuY = y;
                if (menuPressed) { menuPointer(x, y); handler.postDelayed(menuRelease, 50); }
                else handler.postDelayed(menuRelease, 100);   // after the pending press
            }
            return true;
        }
        case MotionEvent.ACTION_CANCEL: menuCancel(); return true;
        default: return true;
        }
    }

    private void mouseButton(boolean down) { host.mouseButton(down); }

    private void menuPointer(float x, float y) {
        host.pointer(x / getWidth(), y / getHeight());
    }

    /** A new finger while the last tap's click is still queued: the click happens now, where it was meant. */
    private void menuFlush() {
        if (handler.hasCallbacks(menuPress) || handler.hasCallbacks(menuDragPress)) {
            handler.removeCallbacks(menuPress); handler.removeCallbacks(menuDragPress);
            host.mouseButton(true);
            menuPressed = true;
        }
        if (handler.hasCallbacks(menuRelease) || menuPressed) {
            handler.removeCallbacks(menuRelease);
            host.mouseButton(false);
        }
        menuPressed = false;
    }

    /** Drops pending presses; a button already down (or about to be released) is released at once. */
    private void menuCancel() {
        menuId = -1;
        boolean pressPending = handler.hasCallbacks(menuPress) || handler.hasCallbacks(menuDragPress);
        boolean releasePending = handler.hasCallbacks(menuRelease);
        handler.removeCallbacks(menuPress); handler.removeCallbacks(menuDragPress); handler.removeCallbacks(menuRelease);
        if ((menuPressed || releasePending) && !pressPending) host.mouseButton(false);
        menuPressed = false;
    }

    private void send() {
        int mask = latched ? latch : 0;
        for (Touch t : touches) if (t.id >= 0) mask |= t.mask;
        int lx = Math.round(moveX * 32767), ly = Math.round(moveY * 32767);
        int rx = Math.round(lookX * 32767), ry = Math.round(lookY * 32767);
        boolean active = shown && !userHidden;
        if (active == sentActive && mask == sentButtons && lx == sentLX && ly == sentLY && rx == sentRX && ry == sentRY) return;
        sentActive = active; sentButtons = mask; sentLX = lx; sentLY = ly; sentRX = rx; sentRY = ry;
        host.pad(active, mask & 0xFFFF, (mask & LT) != 0 ? 255 : 0, (mask & RT) != 0 ? 255 : 0, lx, ly, rx, ry);
    }

    /** The view's alpha (the opacity option) then applies to each shape drawn, with no full-screen layer. */
    @Override public boolean hasOverlappingRendering() { return false; }

    @Override protected void onDraw(Canvas canvas) {
        if (!shown && !preview && !editing) return;
        if (editing) canvas.drawColor(0x66000000);
        drawToggle(canvas);
        if (userHidden && !preview && !editing) return;
        int held = latched ? latch : 0;
        for (Touch t : touches) if (t.id >= 0) held |= t.mask;
        drawSticks(canvas);
        for (Button b : buttons) if ((editing || preview || usable(b)) && visible(b.item)) drawButton(canvas, b, (held & b.mask) != 0);
        faint = false;
        Button held1 = latched ? button(latch) : null;
        if (held1 != null) {   // a dot under the latched button: it stays held
            paint.setStyle(Paint.Style.FILL); paint.setColor(0xE0FFFFFF);
            canvas.drawCircle(held1.x, held1.y + held1.h / 2 + 7 * unit, 3.5f * unit, paint);
        }
        if (layout.hidden(PadLayout.FACE) || menuOnly() && !preview && !editing) return;
        /* Faint dots in the corners between face buttons: a finger there presses both. */
        paint.setStyle(Paint.Style.FILL); paint.setColor(0x40FFFFFF);
        for (int[] pair : FACE_PAIRS) {
            Button p = button(pair[0]), q = button(pair[1]);
            canvas.drawCircle((p.x + q.x) / 2, (p.y + q.y) / 2, 2.5f * unit, paint);
        }
    }

    /** Whether to draw an item: not one the player hid, which the editor shows faintly. */
    private boolean visible(int item) { faint = layout.hidden(item); return !faint || editing; }

    private int tint(int color) { return faint ? (color & 0x00FFFFFF) | ((color >>> 24) / 3 << 24) : color; }

    /** The move stick (its base where the thumb holds it, or a faint home position) and the camera stick
     *  where its finger holds it. */
    private void drawSticks(Canvas canvas) {
        if (menuOnly() && !preview && !editing) return;
        boolean stickHeld = false;
        for (Touch t : touches) stickHeld |= t.id >= 0 && t.kind == KIND_STICK;
        float cx = stickHeld ? stickX : stickHomeX, cy = stickHeld ? stickY : stickHomeY;
        if (visible(PadLayout.STICK)) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(tint(stickHeld ? 0x40FFFFFF : 0x24FFFFFF));
            canvas.drawCircle(cx, cy, stickRadius, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * unit); paint.setColor(tint(0x60FFFFFF));
            canvas.drawCircle(cx, cy, stickRadius, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(tint(stickHeld ? 0xA0FFFFFF : 0x50FFFFFF));
            canvas.drawCircle(cx + moveX * stickRadius, cy - moveY * stickRadius, stickRadius * 0.45f, paint);
        }
        for (Touch t : touches) {
            if (t.id < 0 || t.kind != KIND_LOOK || swiping()) continue;
            paint.setStyle(Paint.Style.FILL); paint.setColor(0x40FFFFFF);
            canvas.drawCircle(t.startX, t.startY, lookRadius, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * unit); paint.setColor(0x60FFFFFF);
            canvas.drawCircle(t.startX, t.startY, lookRadius, paint);
            paint.setStyle(Paint.Style.FILL); paint.setColor(0xA0FFFFFF);
            canvas.drawCircle(t.startX + lookX * lookRadius, t.startY - lookY * lookRadius, lookRadius * 0.45f, paint);
        }
    }

    /** The hide/show button: a pad-styled pill with a double chevron, down to hide the pad, up to bring it back. */
    private void drawToggle(Canvas canvas) {
        boolean pressed = toggleId >= 0;
        rect.set(toggleX - toggleW / 2, toggleY - toggleH / 2, toggleX + toggleW / 2, toggleY + toggleH / 2);
        float radius = toggleH / 2;
        paint.setStyle(Paint.Style.FILL); paint.setColor(pressed ? 0x90FFFFFF : 0x38000000);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * unit); paint.setColor(0x80FFFFFF);
        canvas.drawRoundRect(rect, radius, radius, paint);
        paint.setColor(pressed ? 0xFFFFFFFF : 0xB0FFFFFF);
        paint.setStrokeWidth(2 * unit); paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        float half = 6 * unit, rise = 2.5f * unit, gap = 4 * unit, dir = userHidden ? -1 : 1;   // down: hide
        for (int k = 0; k < 2; ++k) {
            float tipY = toggleY + dir * (rise + (k == 0 ? -gap / 2 : gap / 2));   // the pair spans +-(rise + gap/2)
            float armY = tipY - dir * rise * 2;
            path.reset();
            path.moveTo(toggleX - half, armY); path.lineTo(toggleX, tipY); path.lineTo(toggleX + half, armY);
            canvas.drawPath(path, paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT); paint.setStrokeJoin(Paint.Join.MITER);
    }

    private void drawButton(Canvas canvas, Button b, boolean pressed) {
        int fill = pressed ? (b.face ? (b.color & 0x00FFFFFF) | 0xC0000000 : 0x90FFFFFF) : 0x38000000;
        paint.setStyle(Paint.Style.FILL); paint.setColor(tint(fill));
        if (b.round) canvas.drawCircle(b.x, b.y, b.w / 2, paint);
        else { rect.set(b.x - b.w / 2, b.y - b.h / 2, b.x + b.w / 2, b.y + b.h / 2); canvas.drawRoundRect(rect, 8 * unit, 8 * unit, paint); }
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * unit);
        paint.setColor(tint(b.face ? (b.color & 0x00FFFFFF) | 0xB0000000 : 0x80FFFFFF));
        if (b.round) canvas.drawCircle(b.x, b.y, b.w / 2, paint);
        else canvas.drawRoundRect(rect, 8 * unit, 8 * unit, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(tint(pressed ? 0xFFFFFFFF : b.face ? (b.color & 0x00FFFFFF) | 0xD0000000 : 0xB0FFFFFF));
        float size = b.label.length() > 2 ? 11 * unit : b.face ? 24 * unit : 15 * unit;
        size *= b.scale;
        paint.setTextSize(size);
        canvas.drawText(b.label, b.x, b.y + size * 0.36f, paint);
    }
}
