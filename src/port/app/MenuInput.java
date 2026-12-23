package port.app;

import android.view.KeyEvent;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;

/** Which keys belong to the overlay menu (OverlayMenu) and what they do there: no Android views, so a PC can check it.
 *
 *  Closed, everything passes to the game except the Back key (opens the menu when it lifts) and the gamepad's Select,
 *  which waits: held long enough it opens the menu, lifted before that it is the game's after all. Open, every new
 *  press is the menu's. A key pressed while the menu was open stays the menu's until it lifts, so the press that closes
 *  the menu never reaches the game; a key the game saw go down before still tells the game it lifted. */
final class MenuInput {
    /** What key() asks of its caller. PASS: not the menu's. USED: the menu's, nothing to do. HOLD: Select went down,
     *  call held() once it was held long enough. TAP: it lifted before that, the game gets the press now. */
    static final int PASS = 0, USED = 1, OPEN = 2, CLOSE = 3, UP = 4, DOWN = 5, LEFT = 6, RIGHT = 7, ACTIVATE = 8, HOLD = 9, TAP = 10;
    static final int HOLD_KEY = KeyEvent.KEYCODE_BUTTON_SELECT;

    /** Past this a stick or a hat points in a direction. */
    private static final float DEFLECTED = 0.5f;

    /** Keys down whose press went to the menu, and to the game. */
    private final Set<Integer> taken = new HashSet<>(), given = new HashSet<>();
    /** Select is down and nobody has it yet; it opened the menu and its lift does nothing more. */
    private boolean waiting, opener;

    int key(boolean open, int code, boolean down, int repeat) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
            || code == KeyEvent.KEYCODE_VOLUME_MUTE) return PASS;
        if (code == HOLD_KEY && waiting) {
            if (down) return USED;
            waiting = false;
            return TAP;
        }
        if (!down) {
            boolean game = given.remove(code);
            if (!taken.remove(code)) return game || !open ? PASS : USED;   // pressed before the menu opened: the game hears it lift
            if (code == HOLD_KEY && opener) { opener = false; return USED; }
            if (code == KeyEvent.KEYCODE_BACK) return open ? CLOSE : OPEN;
            return open && (code == KeyEvent.KEYCODE_BUTTON_B || code == KeyEvent.KEYCODE_ESCAPE || code == HOLD_KEY) ? CLOSE : USED;
        }
        if (taken.contains(code) && !open) return USED;
        if (repeat > 0 && !taken.contains(code)) return open ? USED : PASS;
        if (!open) {
            if (code == KeyEvent.KEYCODE_BACK) { taken.add(code); return USED; }
            if (code == HOLD_KEY) { waiting = true; return HOLD; }
            given.add(code);
            return PASS;
        }
        taken.add(code);
        switch (code) {
        case KeyEvent.KEYCODE_DPAD_UP: return UP;
        case KeyEvent.KEYCODE_DPAD_DOWN: return DOWN;
        case KeyEvent.KEYCODE_DPAD_LEFT: return LEFT;
        case KeyEvent.KEYCODE_DPAD_RIGHT: return RIGHT;
        case KeyEvent.KEYCODE_BUTTON_A: case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
            return repeat == 0 ? ACTIVATE : USED;
        default: return USED;
        }
    }

    /** Select was held long enough, or the menu opened another way meanwhile: it is the menu's. False if not waiting. */
    boolean held() {
        if (!waiting) return false;
        waiting = false;
        opener = true;
        taken.add(HOLD_KEY);
        return true;
    }

    /** Another key goes down while Select waits: the two are a combination of the game's. False if not waiting. */
    boolean combined() {
        if (!waiting) return false;
        waiting = false;
        given.add(HOLD_KEY);
        return true;
    }

    /** The window lost the focus: Android sends no further lifts. */
    void reset() { taken.clear(); given.clear(); waiting = opener = false; }

    /** The direction of a stick or hat (y down, as Android has it): UP, DOWN, LEFT, RIGHT, or USED at rest. */
    static int direction(float x, float y) {
        if (Math.max(Math.abs(x), Math.abs(y)) < DEFLECTED) return USED;
        if (Math.abs(x) > Math.abs(y)) return x < 0 ? LEFT : RIGHT;
        return y < 0 ? UP : DOWN;
    }

    /** The place nearest to wanted, from 0 to room, that is free; wanted itself (inside 0 to room) if none is. */
    static int nearest(int wanted, int room, IntPredicate free) {
        int start = Math.max(0, Math.min(room, wanted));
        for (int off = 0; off <= room; ++off) {
            if (start + off <= room && free.test(start + off)) return start + off;
            if (start - off >= 0 && free.test(start - off)) return start - off;
        }
        return start;
    }
}
