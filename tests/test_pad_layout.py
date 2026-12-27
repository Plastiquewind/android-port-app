"""HOST-check the on-screen pad's layouts (src/port/app/PadLayout.java, PadLayouts.java): saving, loading, staying on
the screen, reset. Plain Java, run on a PC. No device."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

CHECK = r'''
package port.app;
import java.io.File;
import java.nio.file.Files;
public class PadLayoutCheck {
    static final float[][] NONE = {};
    static final int[][] SCREENS = {{1920, 1080}, {2400, 1080}, {1024, 768}, {1600, 1440}, {1080, 1920}, {800, 400}};
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static void at(PadLayout l, int item, int w, int h, float x, float y, String what) {
        float[] p = l.place(item, w, h, NONE);
        check(Math.abs(p[0] - x) < 0.5f && Math.abs(p[1] - y) < 0.5f, what + ": " + p[0] + ", " + p[1]);
    }
    static File file() throws Exception { File f = File.createTempFile("pad", ".txt"); f.delete(); return f; }

    /* The places the pad had before it could be edited. */
    static void defaults() {
        for (int[] s : SCREENS) {
            int w = s[0], h = s[1]; float u = Math.min(w, h) / 400f; PadLayout l = new PadLayout();
            at(l, PadLayout.STICK, w, h, 115 * u, h - 110 * u, "stick"); at(l, PadLayout.DPAD, w, h, 80 * u, 165 * u, "d-pad");
            at(l, PadLayout.FACE, w, h, w - 100 * u, h - 110 * u, "face"); at(l, PadLayout.LT, w, h, 60 * u, 50 * u, "LT");
            at(l, PadLayout.LB, w, h, 155 * u, 44 * u, "LB"); at(l, PadLayout.RT, w, h, w - 60 * u, 50 * u, "RT");
            at(l, PadLayout.RB, w, h, w - 155 * u, 44 * u, "RB"); at(l, PadLayout.BACK, w, h, w / 2f - 50 * u, 24 * u, "Back");
            at(l, PadLayout.START, w, h, w / 2f + 50 * u, 24 * u, "Start"); at(l, PadLayout.LS, w, h, 235 * u, h - 40 * u, "LS");
            at(l, PadLayout.RS, w, h, w - 230 * u, h - 40 * u, "RS");
            check(l.isDefault() && l.split() == 42 && l.split() / 100f == 0.42f, "the default");
        }
    }
    /* A port's own default places: the default there, kept through saving, and the standard ones stay as they were. */
    static void places() throws Exception {
        PadLayout.Places own = new PadLayout.Places().at("rt", 'r', 222, 'b', 128).circle("rt", 31);
        PadLayout l = new PadLayout(own);
        at(l, PadLayout.RT, 1920, 1080, 1920 - 222 * 2.7f, 1080 - 128 * 2.7f, "RT"); check(l.isDefault() && l.round(PadLayout.RT), "a default");
        check(l.copy().isDefault() && !new PadLayout().round(PadLayout.RT), "copied; the standard one is untouched");
        File f = file(); PadLayouts all = new PadLayouts(f);
        check(all.get(1920, 1080, own).isDefault(), "no file: the port's");
        l.size(PadLayout.LB, 150); all.put(1920, 1080, l);
        l = new PadLayouts(f).get(1920, 1080, own);
        at(l, PadLayout.RT, 1920, 1080, 1920 - 222 * 2.7f, 1080 - 128 * 2.7f, "RT read back"); check(l.size(PadLayout.LB) == 150, "with the change");
        f.delete();
    }
    static PadLayout edited() {
        PadLayout l = new PadLayout();
        l.move(PadLayout.FACE, 1500, 500, 1920, 1080, NONE); l.size(PadLayout.FACE, 130);
        l.hidden(PadLayout.BACK, true); l.split(55);
        return l;
    }
    static void saved() throws Exception {
        File f = file();
        PadLayouts all = new PadLayouts(f);
        check(all.get(1920, 1080).isDefault(), "no file: the default");
        check(all.put(1920, 1080, edited()), "written");
        PadLayout l = new PadLayouts(f).get(1920, 1080);
        check(l.write().equals(edited().write()) && !l.isDefault(), "read back: " + l.write());
        at(l, PadLayout.FACE, 1920, 1080, 1500, 500, "its place");
        check(l.size(PadLayout.FACE) == 130 && l.hidden(PadLayout.BACK) && !l.hidden(PadLayout.START) && l.split() == 55, "its rest");
        /* Another shape of screen has its own, and until then the one there is. */
        check(new PadLayouts(f).get(2400, 1080).size(PadLayout.FACE) == 130, "borrowed");
        PadLayout wide = new PadLayout(); wide.size(PadLayout.DPAD, 70);
        check(all.put(2400, 1080, wide), "a second"); all = new PadLayouts(f);
        check(all.get(2400, 1080).size(PadLayout.DPAD) == 70 && all.get(1920, 1080).size(PadLayout.DPAD) == 100, "one each");
        check(all.put(1280, 720, new PadLayout()) && new PadLayouts(f).get(1920, 1080).isDefault(), "reset, and it stays so");
        check(!new PadLayouts(new File(f, "no/such")).put(1, 1, wide), "a file that cannot be written");
        f.delete();
    }
    static void fits() {
        for (int[] s : SCREENS) for (int x = -500; x <= 3000; x += 250) for (int y = -500; y <= 2500; y += 250) for (int size : new int[]{50, 100, 200}) {
            PadLayout l = new PadLayout(); float[][] cut = {{0, 300, 90, 700}};
            for (int i = 0; i < PadLayout.COUNT; ++i) { l.size(i, size); l.move(i, x, y, 1920, 1080, NONE); }
            for (int i = 0; i < PadLayout.COUNT; ++i) {
                float[] p = l.place(i, s[0], s[1], cut);
                check(p[0] - p[2] > -0.1f && p[1] - p[3] > -0.1f && p[0] + p[2] < s[0] + 0.1f && p[1] + p[3] < s[1] + 0.1f, "on the screen " + i);
                if (s[0] > 1900) check(p[0] - p[2] > 89.9f || p[1] + p[3] < 300.1f || p[1] - p[3] > 699.9f, "off the cutout " + i);
            }
        }
        PadLayout l = new PadLayout();
        l.size(0, 5); l.size(1, 900); l.split(1);
        check(l.size(0) == 50 && l.size(1) == 200 && l.split() == 15, "limits");
    }
    static void broken() throws Exception {
        for (String s : new String[]{"", "junk", "face", "face=", "face=x1,b2,100", "face=l1,b2", "face=lNaN,b2,100", "split=abc", "face=l1e30,b2,100", ";;=;"})
            check(PadLayout.read(s).isDefault(), "ignored: " + s);
        check(PadLayout.read("later=1;split=60;lt=l100.0,t90.0,100").split() == 60, "the rest counts");
        File f = file(); Files.write(f.toPath(), new byte[]{0, 1, (byte) 0xFF, ':', 10, 58, 58});
        check(new PadLayouts(f).get(1920, 1080).isDefault(), "a file of nonsense"); f.delete();
    }
    public static void main(String[] a) throws Exception { PadLayoutCheck.class.getDeclaredMethod(a[0]).invoke(null); }
}
'''


class PadLayoutTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        temporary = tempfile.TemporaryDirectory(prefix='port-pad-layout-')
        cls.addClassCleanup(temporary.cleanup)
        cls.folder = Path(temporary.name)
        home = os.environ.get('JAVA_HOME')
        path = str(Path(home) / 'bin') if home else None
        javac, cls.java = shutil.which('javac', path=path), shutil.which('java', path=path)
        check = cls.folder / 'PadLayoutCheck.java'
        check.write_text(CHECK, encoding='utf-8')
        result = subprocess.run([javac, '--release', '8', '-encoding', 'UTF-8', '-d', cls.folder / 'out',
                                 ROOT / 'src/port/app/PadLayout.java', ROOT / 'src/port/app/PadLayouts.java', check],
                                capture_output=True)
        if result.returncode:
            raise AssertionError(result.stderr.decode('utf-8', 'replace'))

    def test_checks(self):
        for name in ('defaults', 'places', 'saved', 'fits', 'broken'):
            with self.subTest(name):
                result = subprocess.run([self.java, '-cp', self.folder / 'out', 'port.app.PadLayoutCheck', name],
                                        capture_output=True, timeout=60)
                self.assertEqual(result.returncode, 0, result.stderr.decode('utf-8', 'replace'))


if __name__ == '__main__':
    unittest.main()
