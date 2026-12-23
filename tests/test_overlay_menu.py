"""HOST-check the overlay menu's keys (src/port/app/MenuInput.java) and entries (MenuOption.java): plain Java, run on
a PC; android.view.KeyEvent is a stand-in with Android's key codes. No device."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

KEY_EVENT = '''package android.view; public class KeyEvent {
    public static final int KEYCODE_BACK = 4, KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21,
        KEYCODE_DPAD_RIGHT = 22, KEYCODE_DPAD_CENTER = 23, KEYCODE_VOLUME_UP = 24, KEYCODE_VOLUME_DOWN = 25,
        KEYCODE_ENTER = 66, KEYCODE_BUTTON_A = 96, KEYCODE_BUTTON_B = 97, KEYCODE_BUTTON_START = 108,
        KEYCODE_BUTTON_SELECT = 109, KEYCODE_ESCAPE = 111, KEYCODE_VOLUME_MUTE = 164; }'''

CHECK = r'''
package port.app;
import static android.view.KeyEvent.*;
import static port.app.MenuInput.*;
import java.util.HashMap;
import java.util.Map;
public class OverlayMenuCheck {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static final int X = 99;
    final MenuInput in = new MenuInput(); boolean open;
    int press(int code, int repeat) { return did(in.key(open, code, true, repeat)); }
    int press(int code) { return press(code, 0); }
    int lift(int code) { return did(in.key(open, code, false, 0)); }
    int did(int c) { if (c == OPEN) { check(!open, "opens once"); open = true; } if (c == CLOSE) { check(open, "closes once"); open = false; } return c; }
    void is(int want, int got, String what) { check(want == got, what + ": " + got + ", want " + want); }

    static void closed() {
        OverlayMenuCheck c = new OverlayMenuCheck();
        for (int code : new int[]{KEYCODE_BUTTON_A, KEYCODE_BUTTON_START, KEYCODE_ESCAPE, KEYCODE_DPAD_UP}) {
            c.is(PASS, c.press(code), "a press passes"); c.is(PASS, c.press(code, 1), "a repeat passes"); c.is(PASS, c.lift(code), "a lift passes");
        }
    }
    static void back() {
        OverlayMenuCheck c = new OverlayMenuCheck();
        c.is(USED, c.press(KEYCODE_BACK), "Back goes down"); c.is(USED, c.press(KEYCODE_BACK, 1), "Back is held");
        c.is(OPEN, c.lift(KEYCODE_BACK), "Back opens");
        c.is(USED, c.press(KEYCODE_BACK), "Back again"); c.is(CLOSE, c.lift(KEYCODE_BACK), "Back closes");
    }
    static void select() {
        final int S = KEYCODE_BUTTON_SELECT;
        OverlayMenuCheck c = new OverlayMenuCheck();
        c.is(HOLD, c.press(S), "Select waits"); c.is(USED, c.press(S, 1), "a repeat waits on"); c.is(TAP, c.lift(S), "a short press is the game's");
        check(!c.in.held() && !c.in.combined(), "and nothing waits any more");
        c.is(HOLD, c.press(S), "again"); check(c.in.combined() && !c.in.held(), "another key: the game's combination");
        c.is(PASS, c.press(X), "the other key passes"); c.is(PASS, c.press(S, 2), "a repeat passes"); c.is(PASS, c.lift(S), "Select's lift passes");
        c.is(HOLD, c.press(S), "and again"); check(c.in.held(), "held"); c.open = true;
        c.is(USED, c.press(S, 1), "still held"); c.is(USED, c.lift(S), "its lift does not close"); check(c.open, "open");
        c.is(USED, c.press(S), "pressed in the menu"); c.is(CLOSE, c.lift(S), "closes"); c.is(HOLD, c.press(S), "and it waits again");
        c.in.reset(); check(!c.in.held(), "focus lost: no longer");
    }
    static void places() {
        check(nearest(50, 100, y -> true) == 50 && nearest(150, 100, y -> true) == 100 && nearest(-5, 100, y -> true) == 0, "inside");
        check(nearest(50, 100, y -> y < 40 || y > 55) == 56 && nearest(42, 100, y -> y < 40 || y > 55) == 39, "the nearer side");
        check(nearest(50, 100, y -> false) == 50, "nowhere free");
    }
    static void holds() {
        OverlayMenuCheck c = new OverlayMenuCheck();
        c.is(PASS, c.press(X), "held from play"); c.press(KEYCODE_BACK); c.lift(KEYCODE_BACK); check(c.open, "open");
        c.is(USED, c.press(X, 3), "its repeats stop"); c.is(PASS, c.lift(X), "its lift reaches the game");
        c.is(USED, c.lift(98), "a lift whose press nobody saw is not the game's"); c.is(USED, c.press(X), "a new press does not"); c.is(USED, c.lift(X), "nor its lift");
        c.is(PASS, c.press(KEYCODE_VOLUME_UP), "volume works");
        c.is(USED, c.press(KEYCODE_BUTTON_B), "B waits"); c.is(USED, c.press(X), "held while closing"); c.is(CLOSE, c.lift(KEYCODE_BUTTON_B), "B closes on its lift");
        c.is(USED, c.press(X, 1), "no leak by repeat"); c.is(USED, c.lift(X), "nor by lift"); c.is(PASS, c.press(X), "the next press plays");
        c.press(KEYCODE_BACK); c.in.reset(); c.is(PASS, c.lift(KEYCODE_BACK), "focus lost: Back forgotten"); check(!c.open, "closed");
    }
    static void moves() {
        OverlayMenuCheck c = new OverlayMenuCheck(); c.open = true;
        c.is(UP, c.press(KEYCODE_DPAD_UP), "up"); c.is(UP, c.press(KEYCODE_DPAD_UP, 1), "up repeats"); c.is(RIGHT, c.press(KEYCODE_DPAD_RIGHT), "right");
        c.is(ACTIVATE, c.press(KEYCODE_BUTTON_A), "A"); c.is(USED, c.press(KEYCODE_BUTTON_A, 1), "A does not repeat");
        c.is(LEFT, direction(-1, 0.4f), "left"); c.is(DOWN, direction(0.2f, 0.9f), "down"); c.is(USED, direction(0.3f, -0.4f), "rest");
    }
    static void entries() {
        MenuOption r = MenuOption.range("a", "A", 10, 100, 5, "%", 95);
        check(r.move(1) && r.value().equals("100") && !r.move(1) && r.shown("", "").equals("100%"), "a range stops at its end");
        check(r.slide(0) && r.value().equals("10") && !r.move(-1) && r.positions() == 18, "and at its start");
        MenuOption c = MenuOption.choice("b", "B", new String[]{"x", "y"}, new String[]{"Ex", "Why"}, "y");
        check(c.shown("", "").equals("Why") && c.move(1) && c.value().equals("x") && c.move(-1) && c.value().equals("y"), "a choice goes round");
        check(MenuOption.choice("b", "B", new String[]{"x"}, new String[]{"Ex"}, "gone").shown("", "").equals("Ex"), "a value no longer offered shows the first");
        Map<String, Object> m = new HashMap<>();
        m.put("key", "k"); m.put("type", "range"); m.put("title", "T"); m.put("value", "junk");
        m.put("min", 50); m.put("max", 100); m.put("step", 10); m.put("unit", "%");
        MenuOption o = MenuOption.of(m);
        check(o.position() == 0 && o.move(1) && o.value().equals("60"), "a broken saved value starts at the minimum");
        m.put("type", "bool"); m.put("value", "1");
        check(MenuOption.of(m).shown("on", "off").equals("on"), "a switch");
        check(MenuOption.of(m).section().equals(""), "no section");
        m.put("section", "Controls"); check(MenuOption.of(m).section().equals("Controls"), "the launcher's section");
        MenuOption s = MenuOption.bool("s", "S", true).hint("line");
        check(s.hint().equals("line") && s.move(1) && s.hint().equals("line"), "a switch's line stays, on or off");
        check(MenuOption.bool("s", "S", false).hint().isEmpty() && c.hint().isEmpty(), "no line without one");
        m.put("type", "text"); check(MenuOption.of(m) == null, "a type the menu does not know");
    }
    public static void main(String[] a) throws Exception { OverlayMenuCheck.class.getDeclaredMethod(a[0]).invoke(null); }
}
'''


class OverlayMenuTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = tempfile.TemporaryDirectory(prefix='port-overlay-menu-')
        cls.addClassCleanup(temporary.cleanup)
        cls.folder = Path(temporary.name)
        home = os.environ.get('JAVA_HOME')
        path = str(Path(home) / 'bin') if home else None
        javac, cls.java = shutil.which('javac', path=path), shutil.which('java', path=path)
        sources = [ROOT / 'src/port/app/MenuInput.java', ROOT / 'src/port/app/MenuOption.java']
        for name, text in (('KeyEvent.java', KEY_EVENT), ('OverlayMenuCheck.java', CHECK)):
            (cls.folder / name).write_text(text, encoding='utf-8')
            sources.append(cls.folder / name)
        result = subprocess.run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', cls.folder / 'out', *sources],
                                capture_output=True)
        if result.returncode:
            raise AssertionError(result.stderr.decode('utf-8', 'replace'))

    def test_checks(self):
        for name in ('closed', 'back', 'select', 'places', 'holds', 'moves', 'entries'):
            with self.subTest(name):
                result = subprocess.run([self.java, '-cp', self.folder / 'out', 'port.app.OverlayMenuCheck', name],
                                        capture_output=True, timeout=60)
                self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))


if __name__ == '__main__':
    unittest.main()
