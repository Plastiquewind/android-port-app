package port.app;

import java.util.Locale;

/** Where TouchPad's buttons and sticks are, how big, and which are hidden: no Android classes, so a PC can check it.
 *
 *  A place is kept as a distance from the nearer edges in pad units (1/400 of the screen's short side), so that a
 *  layout made on one screen lands at the same corner of another. The face buttons and the d-pad are one item each: a
 *  finger slides between their buttons and presses two at once, which rests on their spacing. */
public final class PadLayout {
    static final int STICK = 0, DPAD = 1, FACE = 2, LT = 3, LB = 4, RT = 5, RB = 6, BACK = 7, START = 8, LS = 9, RS = 10, COUNT = 11;
    private static final String[] KEYS = {"stick", "dpad", "face", "lt", "lb", "rt", "rb", "back", "start", "ls", "rs"};
    /** The edge x and y count from (left, right or the centre; top or bottom), and half an item's width and height. */
    private static final char[] FROM_X = {'l', 'l', 'r', 'l', 'l', 'r', 'r', 'c', 'c', 'l', 'r'},
        FROM_Y = {'b', 't', 'b', 't', 't', 't', 't', 't', 't', 'b', 'b'};
    private static final float[] X = {115, 80, 100, 60, 155, 60, 155, -50, 50, 235, 230}, Y = {110, 165, 110, 50, 44, 50, 44, 24, 24, 40, 40},
        HALF_W = {52, 51, 77, 40, 40, 40, 40, 35, 35, 18, 18}, HALF_H = {52, 51, 77, 22, 16, 22, 16, 13, 13, 18, 18};

    /** A port's own default places, for a game whose picture the standard ones would cover: TouchPad.Options.places. */
    public static final class Places {
        static final Places STANDARD = new Places();
        final char[] fromX = FROM_X.clone(), fromY = FROM_Y.clone();
        final float[] x = X.clone(), y = Y.clone(), halfW = HALF_W.clone(), halfH = HALF_H.clone();
        final boolean[] round = new boolean[COUNT];

        /** The standard places, to be changed with at() and circle(). */
        public Places() { round[LS] = round[RS] = true; }

        /** Puts an item ("rt", "rb", "ls"..., the names in write()) x and y pad units (1/400 of the screen's short side)
         *  from an edge: 'l' or 'r', or 'c' for the middle; 't' or 'b'. */
        public Places at(String item, char fromX, float x, char fromY, float y) {
            int i = java.util.Arrays.asList(KEYS).indexOf(item);
            if (i < 0 || "lrc".indexOf(fromX) < 0 || "tb".indexOf(fromY) < 0) throw new IllegalArgumentException(item);
            this.fromX[i] = fromX; this.fromY[i] = fromY; this.x[i] = x; this.y[i] = y;
            return this;
        }

        /** Makes a trigger or a bumper a round button of this radius. */
        public Places circle(String item, float radius) {
            int i = java.util.Arrays.asList(KEYS).indexOf(item);
            if (i < LT || i > RB) throw new IllegalArgumentException(item);
            halfW[i] = halfH[i] = radius;
            round[i] = true;
            return this;
        }
    }

    static final int MIN_SIZE = 50, MAX_SIZE = 200, MIN_SPLIT = 15, MAX_SPLIT = 85, SPLIT = 42;

    private final Places places;
    private final char[] fromX, fromY;
    private final float[] x, y;
    private final int[] size = new int[COUNT];
    private final boolean[] hidden = new boolean[COUNT];
    private int split = SPLIT;

    public PadLayout() { this(Places.STANDARD); }

    PadLayout(Places places) {
        this.places = places;
        fromX = places.fromX.clone(); fromY = places.fromY.clone(); x = places.x.clone(); y = places.y.clone();
        java.util.Arrays.fill(size, 100);
    }

    PadLayout copy() { return read(write(), places); }

    boolean round(int item) { return places.round[item]; }

    /** The item's size in percent, 50 to 200. */
    int size(int item) { return size[item]; }
    void size(int item, int percent) { size[item] = Math.max(MIN_SIZE, Math.min(MAX_SIZE, percent)); }

    boolean hidden(int item) { return hidden[item]; }
    void hidden(int item, boolean on) { hidden[item] = on; }

    /** The move stick's part of the screen's width, from the left, in percent; the camera has the rest. */
    int split() { return split; }
    void split(int percent) { split = Math.max(MIN_SPLIT, Math.min(MAX_SPLIT, percent)); }

    boolean isDefault() {
        for (int i = 0; i < COUNT; ++i) if (hidden[i] || edited(i)) return false;
        return split == SPLIT;
    }

    private boolean edited(int i) {
        return fromX[i] != places.fromX[i] || fromY[i] != places.fromY[i] || x[i] != places.x[i] || y[i] != places.y[i] || size[i] != 100;
    }

    /** The item's centre and half its width and height, in pixels, on a screen of w by h. An edited item stays on the
     *  screen and off its cutouts ({left, top, right, bottom} each) whatever screen it was edited on; the default
     *  places are left as they are. */
    float[] place(int i, float w, float h, float[][] cutouts) {
        float u = Math.min(w, h) / 400f;
        float cx = fromX[i] == 'l' ? x[i] * u : fromX[i] == 'r' ? w - x[i] * u : w / 2f + x[i] * u;
        float cy = fromY[i] == 't' ? y[i] * u : h - y[i] * u;
        float halfW = places.halfW[i] * u * size[i] / 100f, halfH = places.halfH[i] * u * size[i] / 100f;
        if (edited(i)) {
            cx = inside(cx, halfW, w);
            cy = inside(cy, halfH, h);
            for (float[] c : cutouts) {
                if (cx + halfW <= c[0] || cx - halfW >= c[2] || cy + halfH <= c[1] || cy - halfH >= c[3]) continue;
                /* Out by the shortest way that stays on the screen. */
                float[][] ways = {{c[0] - halfW, cy}, {c[2] + halfW, cy}, {cx, c[1] - halfH}, {cx, c[3] + halfH}};
                float[] best = null;
                float least = Float.MAX_VALUE;
                for (float[] way : ways) {
                    float far = Math.abs(way[0] - cx) + Math.abs(way[1] - cy);
                    if (inside(way[0], halfW, w) == way[0] && inside(way[1], halfH, h) == way[1] && far < least) { best = way; least = far; }
                }
                if (best != null) { cx = best[0]; cy = best[1]; }
            }
        }
        return new float[]{cx, cy, halfW, halfH};
    }

    private static float inside(float at, float half, float room) { return Math.max(half, Math.min(room - half, at)); }

    /** Puts the item's centre at (cx, cy), or as near as place() allows. */
    void move(int i, float cx, float cy, float w, float h, float[][] cutouts) {
        put(i, cx, cy, w, h);
        float[] at = place(i, w, h, cutouts);
        put(i, at[0], at[1], w, h);
    }

    private void put(int i, float cx, float cy, float w, float h) {
        float u = Math.min(w, h) / 400f;
        fromX[i] = cx < w / 3 ? 'l' : cx > w * 2 / 3 ? 'r' : 'c';
        fromY[i] = cy < h / 2 ? 't' : 'b';
        x[i] = tenth((fromX[i] == 'l' ? cx : fromX[i] == 'r' ? w - cx : cx - w / 2f) / u);
        y[i] = tenth((fromY[i] == 't' ? cy : h - cy) / u);
    }

    private static float tenth(float value) { return Math.round(value * 10) / 10f; }

    /** One line: "split=42;stick=l115.0,b110.0,100;...", with ",h" after a hidden item. */
    String write() {
        StringBuilder out = new StringBuilder("split=").append(split);
        for (int i = 0; i < COUNT; ++i)
            out.append(String.format(Locale.ROOT, ";%s=%c%.1f,%c%.1f,%d%s", KEYS[i], fromX[i], x[i], fromY[i], y[i], size[i], hidden[i] ? ",h" : ""));
        return out.toString();
    }

    /** What write() gave. A part that is missing or makes no sense keeps its default. */
    static PadLayout read(String text) { return read(text, Places.STANDARD); }

    static PadLayout read(String text, Places places) {
        PadLayout layout = new PadLayout(places);
        for (String part : text.split(";")) {
            int at = part.indexOf('=');
            if (at < 0) continue;
            String key = part.substring(0, at).trim(), value = part.substring(at + 1).trim();
            try {
                if (key.equals("split")) layout.split(Integer.parseInt(value));
                for (int i = 0; i < COUNT; ++i) if (key.equals(KEYS[i])) layout.item(i, value.split(","));
            } catch (RuntimeException ignored) { }   // a number that is none, or too few
        }
        return layout;
    }

    private void item(int i, String[] v) {
        char ax = v[0].charAt(0), ay = v[1].charAt(0);
        float px = Float.parseFloat(v[0].substring(1)), py = Float.parseFloat(v[1].substring(1));
        int percent = Integer.parseInt(v[2]);
        if ("lrc".indexOf(ax) < 0 || "tb".indexOf(ay) < 0 || !(Math.abs(px) < 10000) || !(Math.abs(py) < 10000)) return;
        fromX[i] = ax; fromY[i] = ay; x[i] = px; y[i] = py;
        size(i, percent);
        hidden[i] = v.length > 3 && v[3].equals("h");
    }
}
