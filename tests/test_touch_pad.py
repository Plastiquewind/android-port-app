"""HOST-check the touch pad's camera finger (src/port/app/TouchPad.java) in play and in a minigame that wants the
right stick held (PORT_STATE_MINIGAME), with the stick and the swipe camera. The real TouchPad and SwipeCamera run
on a PC against small stand-ins for the Android classes they use, javac --release 8. No device."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

# The parts of Android that TouchPad touches: enough to compile, and to drive frames, polls and touches by hand.
STUBS = {
    'android/content/Context.java': 'package android.content; public class Context {}',
    'android/graphics/Typeface.java': '''package android.graphics; public class Typeface {
        public static final Typeface DEFAULT = null; public static final int BOLD = 1;
        public static Typeface create(Typeface t, int s) { return null; } }''',
    'android/graphics/Rect.java': '''package android.graphics; public class Rect {
        public int left, top, right, bottom; public Rect(int l, int t, int r, int b) { left = l; top = t; right = r; bottom = b; } }''',
    'android/view/DisplayCutout.java': '''package android.view; public class DisplayCutout {
        final java.util.List<android.graphics.Rect> rects; public DisplayCutout(java.util.List<android.graphics.Rect> r) { rects = r; }
        public java.util.List<android.graphics.Rect> getBoundingRects() { return rects; } }''',
    'android/view/WindowInsets.java': '''package android.view; public class WindowInsets {
        final DisplayCutout cutout; public WindowInsets(DisplayCutout c) { cutout = c; }
        public DisplayCutout getDisplayCutout() { return cutout; } }''',
    'android/graphics/RectF.java': '''package android.graphics; public class RectF {
        public void set(float l, float t, float r, float b) {} }''',
    'android/graphics/Path.java': '''package android.graphics; public class Path {
        public void reset() {} public void moveTo(float x, float y) {} public void lineTo(float x, float y) {} }''',
    'android/graphics/Paint.java': '''package android.graphics; public class Paint {
        public static final int ANTI_ALIAS_FLAG = 1; public Paint(int f) {}
        public enum Style { FILL, STROKE } public enum Align { CENTER } public enum Cap { ROUND, BUTT }
        public enum Join { ROUND, MITER }
        public void setStyle(Style s) {} public void setColor(int c) {} public void setStrokeWidth(float w) {}
        public void setStrokeCap(Cap c) {} public void setStrokeJoin(Join j) {} public void setTextSize(float s) {}
        public Typeface setTypeface(Typeface t) { return t; } public void setTextAlign(Align a) {} }''',
    'android/graphics/Canvas.java': '''package android.graphics; public class Canvas {
        public final java.util.List<float[]> circles = new java.util.ArrayList<>();
        public void drawColor(int c) {}
        public void drawCircle(float x, float y, float r, Paint p) { circles.add(new float[]{x, y, r}); }
        public void drawRoundRect(RectF r, float x, float y, Paint p) {} public void drawPath(Path q, Paint p) {}
        public void drawText(String s, float x, float y, Paint p) {} }''',
    'android/os/Looper.java': '''package android.os; public class Looper {
        public static Looper getMainLooper() { return null; } }''',
    'android/os/SystemClock.java': '''package android.os; public class SystemClock {
        public static long now; public static long uptimeMillis() { return now; } }''',
    'android/os/Handler.java': '''package android.os; public class Handler {
        public static Runnable delayed; public Handler(Looper l) {}
        public boolean post(Runnable r) { r.run(); return true; }
        public boolean postDelayed(Runnable r, long ms) { delayed = r; return true; }
        public void removeCallbacks(Runnable r) { if (delayed == r) delayed = null; }
        public boolean hasCallbacks(Runnable r) { return false; } }''',
    'android/view/Choreographer.java': '''package android.view; public class Choreographer {
        public interface FrameCallback { void doFrame(long ns); }
        private static final Choreographer ONE = new Choreographer();
        public static final java.util.List<FrameCallback> posted = new java.util.ArrayList<>();
        public static Choreographer getInstance() { return ONE; }
        public void postFrameCallback(FrameCallback c) { posted.add(c); }
        public void removeFrameCallback(FrameCallback c) { posted.removeIf(o -> o == c); } }''',
    'android/view/HapticFeedbackConstants.java': '''package android.view; public class HapticFeedbackConstants {
        public static final int LONG_PRESS = 0, VIRTUAL_KEY = 1; }''',
    'android/view/InputDevice.java': '''package android.view; public class InputDevice {
        public static InputDevice getDevice(int id) { return null; } }''',
    'android/view/MotionEvent.java': '''package android.view; public class MotionEvent {
        public static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2, ACTION_CANCEL = 3,
            ACTION_POINTER_DOWN = 5, ACTION_POINTER_UP = 6;
        final int action, index; final float[][] fingers;   // {id, x, y} each
        public MotionEvent(int action, int index, float[]... fingers) { this.action = action; this.index = index; this.fingers = fingers; }
        public int getActionMasked() { return action; } public int getActionIndex() { return index; }
        public int getPointerCount() { return fingers.length; } public int getPointerId(int i) { return (int) fingers[i][0]; }
        public int findPointerIndex(int id) { for (int i = 0; i < fingers.length; ++i) if (fingers[i][0] == id) return i; return -1; }
        public float getX(int i) { return fingers[i][1]; } public float getY(int i) { return fingers[i][2]; }
        public long getEventTime() { return 0; } }''',
    'android/view/View.java': '''package android.view; public class View {
        public View(android.content.Context c) {} public int getWidth() { return 800; } public int getHeight() { return 400; }
        public void setAlpha(float a) {} public void setHapticFeedbackEnabled(boolean b) {} public void invalidate() {}
        public boolean performHapticFeedback(int k) { return true; }
        public WindowInsets onApplyWindowInsets(WindowInsets i) { return i; }
        protected void onSizeChanged(int w, int h, int ow, int oh) {} protected void onDraw(android.graphics.Canvas c) {}
        public boolean onTouchEvent(MotionEvent e) { return false; } public boolean hasOverlappingRendering() { return true; } }''',
    'port/app/Gamepads.java': '''package port.app; final class Gamepads {
        static int fullGamepadId() { return -1; } static boolean fullGamepad(android.view.InputDevice d) { return false; } }''',
}

CHECK = r'''
package port.app;
import android.graphics.Canvas;
import android.os.Handler;
import android.view.Choreographer;
import android.view.MotionEvent;
public class TouchPadCheck implements TouchPad.Host {
    static final int PLAY = 1, MENU = 32, MINIGAME = 128;
    /* The view is 800 x 400, so a pad unit is one pixel and the stick's radius 52; (450, 200) is camera side, no button. */
    static final float X = 450, Y = 200, R = 52;
    int state = PLAY, lx, rx, ry, looks, buttons, rt, clicks; float dx, dy; boolean mouseLike, active;
    long ns = 1_000_000_000L; float x, y;
    final TouchPad pad;
    TouchPadCheck(int camera) { this(camera, null); }
    TouchPadCheck(int camera, PadLayouts layouts) { this(options(camera, layouts)); }
    static TouchPad.Options options(int camera, PadLayouts layouts) {
        TouchPad.Options o = new TouchPad.Options(); o.camera = camera; o.layouts = layouts; return o;
    }
    TouchPadCheck(TouchPad.Options o) {
        Choreographer.posted.clear(); Handler.delayed = null;
        pad = new TouchPad(null, this, o); pad.onSizeChanged(800, 400, 0, 0); pad.start();
        check(pad.showing(), "shown in play");
    }
    public int gameState() { return state; }
    public void pad(boolean a, int b, int lt, int rt, int lx, int ly, int rx, int ry) { active = a; buttons = b; this.rt = rt; this.lx = lx; this.rx = rx; this.ry = ry; }
    public void pointer(float x, float y) { ++clicks; } public void mouseButton(boolean d) {} public void mouseWheel(int d) {}
    public boolean look(float dx, float dy, long t) { ++looks; this.dx += dx; this.dy += dy; return mouseLike; }

    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    void near(float want, int got, String what) { check(Math.abs(want - got / 32767f) < 0.01f, what + ": " + got / 32767f + ", want " + want); }
    void set(int s) { state = s; Runnable r = Handler.delayed; Handler.delayed = null; r.run(); }
    static float[] finger(int id, float x, float y) { return new float[]{id, x, y}; }
    void event(int action, int index, float[]... fingers) { pad.onTouchEvent(new MotionEvent(action, index, fingers)); }
    void down(float x, float y) { this.x = x; this.y = y; event(MotionEvent.ACTION_DOWN, 0, finger(7, x, y)); }
    void move(float dx, float dy) { x += dx; y += dy; event(MotionEvent.ACTION_MOVE, 0, finger(7, x, y)); }
    void up() { event(MotionEvent.ACTION_UP, 0, finger(7, x, y)); }
    void frames(int n) {
        while (n-- > 0) {
            check(Choreographer.posted.size() <= 1, "one frame callback at a time");
            ns += 16_666_667L;
            if (!Choreographer.posted.isEmpty()) Choreographer.posted.remove(0).doFrame(ns);
        }
    }
    void swipe(int n) { while (n-- > 0) { move(2, 0); frames(1); } }
    /* The camera stick's base circle, drawn at (x, y). */
    boolean drawn(float x, float y) {
        Canvas c = new Canvas(); pad.onDraw(c);
        for (float[] k : c.circles) if (Math.abs(k[0] - x) < 0.5f && Math.abs(k[1] - y) < 0.5f && Math.abs(k[2] - R) < 0.5f) return true;
        return false;
    }

    /* A held stick: keeps its tilt while the finger rests, centres when it lifts. */
    static void heldStick(int camera) {
        TouchPadCheck c = new TouchPadCheck(camera);
        c.set(PLAY | MINIGAME);
        c.down(X, Y); c.move(R / 2, -R / 4); c.frames(30);
        c.near(0.5f, c.rx, "held right"); c.near(0.25f, c.ry, "held up");
        check(c.drawn(X, Y), "the held stick is drawn where the finger landed");
        check(c.looks == 0, "Host.look is not asked");
        c.up(); c.frames(5);
        check(c.rx == 0 && c.ry == 0, "lifting centres");
    }
    /* Swipes in play: deflected while the finger moves, centred when it rests, no stick drawn. */
    static void swipeInPlay() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE);
        c.down(X, Y); c.frames(1); c.swipe(10);
        check(c.rx > 8689, "a swipe turns past the dead zone: " + c.rx);
        check(!c.drawn(X, Y), "no stick drawn");
        c.frames(12);
        check(c.rx == 0, "a resting finger stops: " + c.rx);
        c.up(); c.frames(2);
        check(Choreographer.posted.isEmpty(), "no frames after lifting");
    }
    /* The minigame starts and ends under a finger that stays down. */
    static void switchesUnderFinger() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE);
        c.down(X, Y); c.frames(1); c.swipe(10);
        float at = c.x;
        c.set(PLAY | MINIGAME);
        check(c.rx == 0 && c.ry == 0, "entering centres the stick");
        c.frames(3); check(c.rx == 0 && Choreographer.posted.isEmpty(), "the swipe stops");
        c.move(R / 2, 0); c.frames(20);
        c.near(0.5f, c.rx, "the tilt counts from where the finger was"); check(c.drawn(at, Y), "drawn there");
        c.set(PLAY);
        check(c.rx == 0 && c.ry == 0, "leaving leaves no tilt");
        c.frames(3); check(c.rx == 0, "a resting finger does not turn after it");
        c.swipe(10); check(c.rx > 8689, "the same finger swipes again: " + c.rx);
        c.up(); c.frames(2); check(c.rx == 0, "lifting centres");
    }
    /* In and out between two frames: one frame callback, and swiping goes on. */
    static void quickSwitch() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE);
        c.down(X, Y); c.frames(1); c.swipe(5);
        c.set(PLAY | MINIGAME); c.set(PLAY); c.frames(1); c.swipe(10);
        check(c.rx > 8689, "swipes after a quick switch: " + c.rx);
    }
    /* The left thumb keeps the move stick while the minigame starts and ends, and the camera finger holds beside it. */
    static void twoThumbs() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE);
        float mx = 200, my = 330;
        c.event(MotionEvent.ACTION_DOWN, 0, finger(1, mx, my));
        c.event(MotionEvent.ACTION_POINTER_DOWN, 1, finger(1, mx, my), finger(2, X, Y));
        c.event(MotionEvent.ACTION_MOVE, 0, finger(1, mx + R / 2, my), finger(2, X, Y));
        c.near(0.5f, c.lx, "walking");
        c.set(PLAY | MINIGAME);
        c.near(0.5f, c.lx, "the move stick stays");
        c.event(MotionEvent.ACTION_MOVE, 0, finger(1, mx + R / 2, my), finger(2, X - R / 2, Y)); c.frames(20);
        c.near(0.5f, c.lx, "left held"); c.near(-0.5f, c.rx, "right held");
        c.event(MotionEvent.ACTION_POINTER_UP, 1, finger(1, mx + R / 2, my), finger(2, X - R / 2, Y));
        c.near(0.5f, c.lx, "left still held"); check(c.rx == 0, "right centred");
        c.set(PLAY); c.near(0.5f, c.lx, "and after the minigame");
    }
    /* Where the menu's handle may rest: the right edge is free between RT and the bottom, not beside RT. */
    static void free() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_STICK);
        check(!c.pad.free(778, 20, 800, 92), "RT is in the way"); check(c.pad.free(778, 80, 800, 152), "below RT is free");
        check(!c.pad.free(700, 260, 800, 320), "the face buttons are not free");
        check(!c.pad.free(50, 260, 72, 332) && c.pad.free(0, 250, 22, 322), "the stick, and the edge beside it");
        c.pad.stop(); check(!c.pad.free(778, 20, 800, 92), "a hidden pad still counts");
        check(!c.drawn(115, 290), "a stopped pad draws nothing"); c.pad.preview(true); check(c.drawn(115, 290), "a preview draws it");
        check(!c.active && !c.pad.showing(), "but it drives nothing");
    }
    /* apply() in play: held fingers let go, the new settings hold, and a stopped pad stays hidden. */
    static void applies() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_STICK);
        c.down(X, Y); c.move(R / 2, 0); c.near(0.5f, c.rx, "held");
        TouchPad.Options o = new TouchPad.Options(); o.camera = TouchPad.CAMERA_SWIPE;
        c.pad.apply(o);
        check(c.rx == 0 && c.active, "lets go, still shown");
        c.up(); c.down(X, Y); c.frames(1); c.swipe(10); check(c.rx > 8689, "the swipe camera is on"); c.up();
        o.mode = "hidden"; c.pad.apply(o); check(!c.pad.showing() && !c.active, "hidden at once");
        c.pad.stop(); o.mode = "always"; c.pad.apply(o); check(!c.pad.showing(), "a stopped pad stays hidden");
        c.pad.start(); check(c.pad.showing(), "and shows when started");
    }
    /* The stick camera takes no notice of the state: a held tilt stays across it. */
    static void stickUnchanged() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_STICK);
        c.down(X, Y); c.move(R / 2, 0); c.near(0.5f, c.rx, "stick in play");
        c.set(PLAY | MINIGAME); c.near(0.5f, c.rx, "stick into a minigame");
        c.set(PLAY); c.near(0.5f, c.rx, "stick out of it");
        c.up(); check(c.rx == 0, "lifting centres");
    }
    /* A game that turns by mouse-like deltas (Host.look) gets them in play, not in a minigame. */
    static void mouseLikeGame() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE); c.mouseLike = true;
        c.down(X, Y); c.frames(1); c.swipe(5);
        check(c.looks == 5 && c.rx == 0, "deltas in play");
        c.set(PLAY | MINIGAME); c.move(R / 2, 0);
        check(c.looks == 5, "none in a minigame"); c.near(0.5f, c.rx, "the stick there");
    }
    /* A menu over a minigame lets go of everything, as before. */
    static void menuReleases() {
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_SWIPE);
        c.set(PLAY | MINIGAME); c.down(X, Y); c.move(R / 2, 0); c.set(MENU);
        check(c.rx == 0 && !c.pad.showing(), "a menu releases and hides the pad");
        c.set(PLAY); c.frames(3); check(c.rx == 0, "and nothing comes back");
    }
    int pressed(float x, float y) { down(x, y); int b = buttons; up(); return b; }

    /* The player's layout: moved, resized and hidden buttons, the sticks' sides; at once and in the next run. */
    static void layouts() throws Exception {
        java.io.File file = java.io.File.createTempFile("layout", ".txt"); file.delete();
        TouchPadCheck c = new TouchPadCheck(TouchPad.CAMERA_STICK, new PadLayouts(file));
        check(c.pressed(700, 342) == TouchPad.A && c.pressed(80, 131) == TouchPad.DPAD_UP, "the default places");
        PadLayout l = c.pad.edit();
        c.pad.move(PadLayout.FACE, 450, 200); l.size(PadLayout.FACE, 150);
        l.hidden(PadLayout.DPAD, true); l.split(30); c.pad.edited();
        c.pad.endEdit(true);
        for (int run = 0; run < 2; ++run) {
            check(c.pressed(450, 278) == TouchPad.A && c.pressed(528, 200) == TouchPad.B, "moved and bigger, at once and after a restart");
            check(c.pressed(489, 239) == (TouchPad.A | TouchPad.B), "the corner between them too");
            check(c.pressed(700, 342) == 0 && c.pressed(80, 131) == 0, "nothing at the old place, nor on a hidden item");
            c.down(300, 300); c.move(R / 2, 0); check(c.lx == 0, "right of the line the camera"); c.near(0.5f, c.rx, "turns"); c.up();
            c.down(200, 300); c.move(R / 2, 0); check(c.rx == 0, "left of it the move stick"); c.near(0.5f, c.lx, "moves"); c.up();
            c = new TouchPadCheck(TouchPad.CAMERA_STICK, new PadLayouts(file));
        }
        l = c.pad.edit(); l.hidden(PadLayout.STICK, true); c.pad.move(PadLayout.LS, 10, 10); c.pad.edited(); c.pad.endEdit(false);
        c.down(200, 300); c.move(R, 0); check(c.lx > 0, "cancelled"); c.up();
        l = c.pad.edit(); l.hidden(PadLayout.STICK, true); c.pad.endEdit(true);
        c.down(115, 290); c.move(R, 0); check(c.lx == 0 && c.rx == 0, "a hidden move stick takes no touch"); c.up();
        c.pad.edit(); c.pad.resetEdit(); c.pad.endEdit(true);
        c = new TouchPadCheck(TouchPad.CAMERA_STICK, new PadLayouts(file));
        check(c.pressed(700, 342) == TouchPad.A && c.pressed(80, 131) == TouchPad.DPAD_UP, "reset");
        c.pad.edit(); c.pad.move(PadLayout.STICK, 700, 200); c.pad.endEdit(true);
        c.down(700, 200); c.move(-R / 2, 0); c.near(-0.5f, c.lx, "a move stick on the camera's side works where it rests"); c.up();
        /* A button that a cutout would cover moves off it. */
        c.pad.edit(); c.pad.move(PadLayout.LT, 45, 200); c.pad.endEdit(true);
        c.pad.onApplyWindowInsets(new android.view.WindowInsets(new android.view.DisplayCutout(
            java.util.Collections.singletonList(new android.graphics.Rect(0, 150, 40, 250)))));
        float[] at = c.pad.spot(PadLayout.LT);
        check(at[0] - at[2] >= 40 && at[1] == 200, "beside the cutout: " + at[0]);
        file.delete();
    }
    /* Options.latch: LS stays held after a double tap, or after one with latchOneTap, until its next tap or a menu. */
    static void latches() {
        for (int one = 0; one < 2; ++one) {
            TouchPad.Options o = options(TouchPad.CAMERA_SWIPE, null);
            o.latch = TouchPad.LTHUMB; o.latchOneTap = one == 1; o.latchBlockedBy = TouchPad.LT;
            TouchPadCheck c = new TouchPadCheck(o); android.os.SystemClock.now = 1000;
            check(c.pressed(235, 360) == TouchPad.LTHUMB, "pressed");
            check(c.buttons == one * TouchPad.LTHUMB, "one tap: " + c.buttons);
            if (one == 0) { c.pressed(235, 360); check(c.buttons == TouchPad.LTHUMB, "two taps"); }
            check(c.pressed(700, 342) == (TouchPad.LTHUMB | TouchPad.A), "another button beside it");
            c.down(235, 360); check(c.buttons == TouchPad.LTHUMB, "held until the finger lifts"); c.up(); check(c.buttons == 0, "let go");
            if (one == 0) continue;
            c.pressed(235, 360); c.set(MENU); check(c.buttons == 0, "a menu lets go");
            c.set(PLAY); check(c.buttons == 0, "and it stays so");
            c.event(MotionEvent.ACTION_DOWN, 0, finger(1, 60, 50));
            c.event(MotionEvent.ACTION_POINTER_DOWN, 1, finger(1, 60, 50), finger(2, 235, 360));
            c.event(MotionEvent.ACTION_POINTER_UP, 1, finger(1, 60, 50), finger(2, 235, 360));
            check(c.buttons == 0, "blocked by LT");
        }
    }
    /* Options.lookButtons: the finger that holds RT also swipes the camera, by deltas or by the stick; not by default. */
    static void firesAndAims() {
        for (int on = 0; on < 2; ++on) for (int mouse = 0; mouse < 2; ++mouse) {
            TouchPad.Options o = options(TouchPad.CAMERA_SWIPE, null); o.lookButtons = on * TouchPad.RT;
            TouchPadCheck c = new TouchPadCheck(o); c.mouseLike = mouse == 1;
            c.down(740, 50); check(c.rt == 255, "RT pressed"); c.frames(1);
            for (int i = 0; i < 10; ++i) { c.move(-6, 3); c.frames(1); }
            check(c.rt == 255, "still held far from the button");
            check(c.looks == on * 10 && c.dx == on * -60 && c.dy == on * 30, "asked for each move: " + c.looks);
            check(on == 1 && mouse == 0 ? c.rx < -8689 : c.rx == 0, "the stick turns only without deltas: " + c.rx);
            c.up(); c.frames(3); check(c.rt == 0 && c.rx == 0 && Choreographer.posted.isEmpty(), "all let go");
            c.down(700, 342); c.move(5, 0); check(c.looks == on * 10, "another button does not turn"); c.up();
        }
    }
    /* A minigame starts or ends while only the button that aims is held: its stick is free, and aiming goes on after it. */
    static void firesIntoMinigame() {
        TouchPad.Options o = options(TouchPad.CAMERA_SWIPE, null); o.lookButtons = TouchPad.RT;
        TouchPadCheck c = new TouchPadCheck(o);
        c.down(740, 50); c.frames(1); c.move(-20, 0); c.frames(1);
        c.set(PLAY | MINIGAME); check(c.rx == 0 && c.rt == 255, "the camera stops, RT stays");
        c.up(); c.frames(3); check(Choreographer.posted.isEmpty(), "no frames left");
        c.down(X, Y); c.move(R / 2, 0); c.frames(5); c.near(0.5f, c.rx, "the minigame's stick holds"); c.up();
        c.down(740, 50); c.set(PLAY); c.frames(1);
        for (int i = 0; i < 10; ++i) { c.move(-6, 0); c.frames(1); }
        check(c.rx < -8689, "RT held since the minigame aims after it: " + c.rx); c.up();
    }
    /* Options.menuButtons: the d-pad, A and B stay over a menu, everything else there is the mouse. */
    static void menuButtons() {
        TouchPad.Options o = options(TouchPad.CAMERA_SWIPE, null);
        o.menuButtons = TouchPad.A | TouchPad.B | TouchPad.DPAD_UP | TouchPad.DPAD_DOWN | TouchPad.DPAD_LEFT | TouchPad.DPAD_RIGHT;
        TouchPadCheck c = new TouchPadCheck(o);
        c.set(MENU); check(c.pad.showing() && c.active, "stays in a menu");
        check(!c.drawn(115, 290), "without its stick");
        check(c.pressed(700, 342) == TouchPad.A && c.pressed(752, 290) == TouchPad.B && c.pressed(80, 131) == TouchPad.DPAD_UP, "its buttons press");
        check(c.clicks == 0, "and are no mouse");
        c.down(752, 290); c.set(PLAY); check(c.buttons == 0, "play starts with nothing held"); c.up();
        check(c.pressed(648, 290) == TouchPad.X && c.drawn(115, 290), "the whole pad is back in play");
        c.set(MENU);
        check(c.pressed(648, 290) == 0 && c.pressed(740, 50) == 0 && c.rt == 0 && c.pressed(115, 290) == 0, "X, RT and the stick are gone");
        check(c.clicks > 0, "a finger there is the mouse"); int at = c.clicks;
        check(c.pressed(726, 316) == 0 && c.pressed(105, 140) == 0, "no two at once"); check(c.clicks > at, "the corners are the mouse too");
        o = options(TouchPad.CAMERA_SWIPE, null); c = new TouchPadCheck(o); c.set(MENU); check(!c.pad.showing(), "not by default");
    }
    /* Options.places: a port's own default places and a round trigger. */
    static void places() {
        TouchPad.Options o = options(TouchPad.CAMERA_STICK, null);
        o.places = new PadLayout.Places().at("rt", 'r', 222, 'b', 128).circle("rt", 31);
        TouchPadCheck c = new TouchPadCheck(o);
        c.down(578, 272); check(c.rt == 255, "RT at its new place"); c.up();
        c.down(740, 50); check(c.rt == 0, "not at the old one"); c.up();
        c.down(606, 244 - 6); check(c.rt == 0, "round: nothing in its corner"); c.up();
        check(c.pressed(700, 342) == TouchPad.A, "the rest where it was");
    }
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
        case "held": heldStick(TouchPad.CAMERA_SWIPE); heldStick(TouchPad.CAMERA_STICK); break;
        case "play": swipeInPlay(); break;
        case "switch": switchesUnderFinger(); quickSwitch(); break;
        case "thumbs": twoThumbs(); break;
        case "stick": stickUnchanged(); break;
        case "look": mouseLikeGame(); break;
        case "menu": menuReleases(); break;
        case "free": free(); break;
        case "applies": applies(); break;
        case "layouts": layouts(); break;
        case "latches": latches(); break;
        case "fires": firesAndAims(); firesIntoMinigame(); break;
        case "menubuttons": menuButtons(); break;
        case "places": places(); break;
        default: throw new AssertionError(args[0]);
        }
    }
}
'''


class TouchPadTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = tempfile.TemporaryDirectory(prefix='port-touch-pad-')
        cls.addClassCleanup(temporary.cleanup)
        cls.folder = Path(temporary.name)
        java = Path(os.environ['JAVA_HOME']) / 'bin'
        sources = [ROOT / 'src/port/app/TouchPad.java', ROOT / 'src/port/app/SwipeCamera.java',
                   ROOT / 'src/port/app/PadLayout.java', ROOT / 'src/port/app/PadLayouts.java']
        for name, text in {**STUBS, 'port/app/TouchPadCheck.java': CHECK}.items():
            path = cls.folder / 'src' / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding='utf-8')
            sources.append(path)
        result = subprocess.run([java / 'javac.exe', '--release', '8', '-encoding', 'UTF-8', '-d', cls.folder / 'out',
                                 *sources], capture_output=True)
        if result.returncode:
            raise AssertionError(result.stderr.decode('utf-8', 'replace'))
        cls.java = java / 'java.exe'

    def check(self, name):
        result = subprocess.run([self.java, '-cp', self.folder / 'out', 'port.app.TouchPadCheck', name],
                                capture_output=True, timeout=60)
        self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))

    def test_minigame_holds_the_stick_with_either_camera(self):
        self.check('held')

    def test_swipes_in_play(self):
        self.check('play')

    def test_minigame_starts_and_ends_under_a_finger(self):
        self.check('switch')

    def test_both_thumbs_in_a_minigame(self):
        self.check('thumbs')

    def test_stick_camera_ignores_the_minigame(self):
        self.check('stick')

    def test_mouse_like_deltas_only_in_play(self):
        self.check('look')

    def test_free_places_and_preview(self):
        self.check('free')

    def test_new_settings_while_running(self):
        self.check('applies')

    def test_the_players_layout(self):
        self.check('layouts')

    def test_a_button_that_stays_held(self):
        self.check('latches')

    def test_a_button_that_also_aims(self):
        self.check('fires')

    def test_buttons_that_stay_in_menus(self):
        self.check('menubuttons')

    def test_the_ports_own_places(self):
        self.check('places')

    def test_menu_releases_the_stick(self):
        self.check('menu')


if __name__ == '__main__':
    unittest.main()
