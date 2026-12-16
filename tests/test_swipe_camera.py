"""HOST-check the touch pad's swipe camera (src/port/app/SwipeCamera.java): finger travel per display frame
becomes a right stick deflection past the game's dead zone, centred when the finger rests or lifts. Plain Java,
javac --release 8. No device."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]

CHECK = r'''
package port.app;
public class SwipeCameraCheck {
    /* args: percent deadZone unit, then frames as "dx,dy" pixels moved during a 16.6 ms frame, "up" to lift */
    public static void main(String[] args) {
        SwipeCamera c = new SwipeCamera(Integer.parseInt(args[0]), Float.parseFloat(args[1]));
        c.setUnit(Float.parseFloat(args[2]));
        c.begin();
        long t = 1_000_000_000L;
        StringBuilder out = new StringBuilder();
        out.append(c.frame(t)).append(' ').append(c.x()).append(' ').append(c.y()).append('\n');
        for (int i = 3; i < args.length; ++i) {
            if (args[i].equals("up")) { c.release(); out.append(c.frame(t += 16_666_667L)).append(" 0 0\n"); continue; }
            String[] d = args[i].split(",");
            c.move(Float.parseFloat(d[0]), Float.parseFloat(d[1]));
            boolean more = c.frame(t += 16_666_667L);
            out.append(more).append(' ').append(c.x()).append(' ').append(c.y()).append('\n');
        }
        System.out.print(out);
    }
}
'''


class SwipeCameraTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = Path(tempfile.mkdtemp(prefix="port-swipe-camera-"))
        java = Path(os.environ["JAVA_HOME"]) / "bin"
        source = cls.folder / "SwipeCameraCheck.java"
        source.write_text(CHECK, encoding="utf-8")
        subprocess.run([java / "javac.exe", "--release", "8", "-encoding", "UTF-8", "-d", cls.folder,
                        ROOT / "src/port/app/SwipeCamera.java", source], check=True, capture_output=True)
        cls.java = java / "java.exe"

    def frames(self, percent, dead_zone, unit, *moves):
        result = subprocess.run([self.java, "-cp", self.folder, "port.app.SwipeCameraCheck", str(percent), str(dead_zone),
                                 str(unit), *moves], capture_output=True, timeout=60)
        self.assertEqual(result.returncode, 0, result.stderr.decode("utf-8", "replace"))
        rows = []
        for line in result.stdout.decode().splitlines():
            more, x, y = line.split()
            rows.append((more == "true", float(x), float(y)))
        return rows

    def test_first_frame_is_centred(self):
        self.assertEqual(self.frames(100, 0.25, 2.0)[0], (True, 0.0, 0.0))

    def test_steady_swipe_settles_at_its_speed(self):
        # 180 units/s at unit 2 is 360 px/s; a quarter of that, 90 px/s, is 1.5 px a 60 Hz frame.
        rows = self.frames(100, 0.0, 2.0, *(["1.5,0"] * 12))
        self.assertAlmostEqual(rows[-1][1], 0.25, places=2)
        self.assertEqual(rows[-1][2], 0.0)
        # A steady drag holds one tilt from its first frame: no ramp, no overshoot.
        for r in rows[1:]:
            self.assertAlmostEqual(r[1], 0.25, places=4)

    def test_dead_zone_and_full_deflection(self):
        slow = self.frames(100, 0.25, 2.0, *(["0.2,0"] * 12))[-1][1]
        self.assertGreater(slow, 0.25)
        self.assertLess(slow, 0.3)
        fast = self.frames(100, 0.25, 2.0, *(["100,0"] * 12))[-1][1]
        self.assertAlmostEqual(fast, 1.0, places=5)

    def test_up_is_positive_and_direction_kept(self):
        x, y = self.frames(100, 0.0, 2.0, *(["3.3333,-3.3333"] * 12))[-1][1:]
        self.assertGreater(y, 0)
        self.assertAlmostEqual(x, y, places=4)

    def test_speed_percent(self):
        # Half the speed needs twice the travel for the same deflection.
        full = self.frames(100, 0.0, 2.0, *(["1,0"] * 12))[-1][1]
        half = self.frames(50, 0.0, 2.0, *(["1,0"] * 12))[-1][1]
        self.assertAlmostEqual(full, 2 * half, places=3)

    def test_travel_before_first_frame_counts(self):
        # Travel between touch-down and the first frame is not lost: it shows in the frame after.
        rows = self.frames(100, 0.0, 2.0, "3,0")
        self.assertGreater(rows[1][1], 0)

    def test_slow_drag_with_sparse_touch_reports_is_steady(self):
        # A slow finger reports every third frame (20 Hz at 60 Hz): once the window is full the stick holds one
        # tilt, past the dead zone, instead of jumping between a tilt and none (the stutter).
        rows = self.frames(100, 0.25, 2.7, *(["0.6,0", "0,0", "0,0"] * 8))
        tail = [r[1] for r in rows[-12:]]
        self.assertTrue(all(x > 0.25 for x in tail), tail)
        self.assertLess(max(tail) - min(tail), 0.01, tail)

    def test_sub_pixel_travel_turns(self):
        # 0.1 px a frame (6 px/s, about 2.2 pad units/s at unit 2.7): slow, but a drag, so it turns.
        x = self.frames(100, 0.25, 2.7, *(["0.1,0"] * 12))[-1][1]
        self.assertGreater(x, 0.25)

    def test_jitter_is_rest(self):
        # A resting finger's jitter (back and forth by a fraction of a pixel) does not creep the camera.
        rows = self.frames(100, 0.25, 2.7, *(["0.3,0", "-0.3,0"] * 6))
        self.assertEqual([r[1] for r in rows[-4:]], [0.0] * 4)

    def test_rest_and_release_centre(self):
        rows = self.frames(100, 0.25, 2.0, *(["5,0"] * 6), *(["0,0"] * 8), "up")
        self.assertEqual(rows[-2][1:], (0.0, 0.0))   # resting finger: centred
        self.assertEqual(rows[-1][0], False)         # lifted: no more frames


if __name__ == "__main__":
    unittest.main()
