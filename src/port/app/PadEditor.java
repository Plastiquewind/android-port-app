package port.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The editor of TouchPad's layout, over the held game: OverlayMenu shows it in place of its panel. A finger picks an
 *  item and drags it, a second one pinches it; the small toolbar resizes and hides it, and keeps to where it covers the
 *  least. The line between the move stick's side and the camera's is dragged the same way. On a gamepad LB and RB pick,
 *  the d-pad moves, X and Y resize, A hides, Start keeps and B drops the changes. */
final class PadEditor extends FrameLayout {
    interface Listener { void done(boolean keep); }

    /** After PadLayout's items: the line between the two sides. */
    private static final int LINE = PadLayout.COUNT, NONE = -1;
    private static final int SIZE_STEP = 10, SPLIT_STEP = 2;

    private static final String[][] NAMES = {
        {"Move stick", "Стик движения", "Bewegungsstick", "Gałka ruchu"},
        {"D-pad", "Крестовина", "Steuerkreuz", "Krzyżak"},
        {"Face buttons", "Кнопки A B X Y", "Tasten A B X Y", "Przyciski A B X Y"},
        {"LT", "LT", "LT", "LT"}, {"LB", "LB", "LB", "LB"}, {"RT", "RT", "RT", "RT"}, {"RB", "RB", "RB", "RB"},
        {"Back", "Back", "Back", "Back"}, {"Start", "Start", "Start", "Start"}, {"LS", "LS", "LS", "LS"}, {"RS", "RS", "RS", "RS"},
        {"Move stick area", "Зона движения", "Bewegungsbereich", "Obszar ruchu"},
    };
    private static final int T_PICK = 0, T_HIDE = 1, T_SHOW = 2, T_RESET = 3, T_CANCEL = 4, T_DONE = 5, T_SMALLER = 6, T_BIGGER = 7,
        T_KEYS = 8, T_MOVE = 9, T_CAMERA = 10;
    private static final String[][] TEXTS = {
        {"Tap a button", "Выберите кнопку", "Taste antippen", "Dotknij przycisku"},
        {"Hide", "Скрыть", "Ausblenden", "Ukryj"},
        {"Show", "Показать", "Einblenden", "Pokaż"},
        {"Reset", "Сбросить", "Zurücksetzen", "Resetuj"},
        {"Cancel", "Отмена", "Abbrechen", "Anuluj"},
        {"Done", "Готово", "Fertig", "Gotowe"},
        {"Smaller", "Меньше", "Kleiner", "Mniejszy"},
        {"Bigger", "Больше", "Größer", "Większy"},
        {"LB/RB: pick · D-pad: move · X/Y: size · A: hide · Start: done · B: cancel",
         "LB/RB: выбор · Крестовина: сдвиг · X/Y: размер · A: скрыть · Start: готово · B: отмена",
         "LB/RB: wählen · Steuerkreuz: bewegen · X/Y: Größe · A: ausblenden · Start: fertig · B: abbrechen",
         "LB/RB: wybór · Krzyżak: ruch · X/Y: rozmiar · A: ukryj · Start: gotowe · B: anuluj"},
        {"Move", "Движение", "Bewegen", "Ruch"},
        {"Camera", "Камера", "Kamera", "Kamera"},
    };

    private final TouchPad pad;
    private final Listener listener;
    private final int language, accent;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dashes;
    private final LinearLayout bar;
    private final TextView name, size, hide, keys;
    private PadLayout layout;
    private int selected = NONE;
    /** The dragging finger, and where it holds the item; the distance and size a pinch began with. */
    private int finger = -1, pinchSize;
    private float holdX, holdY, pinch;

    PadEditor(Context context, TouchPad pad, int language, int panel, int accent, int text, int muted, Listener listener) {
        super(context);
        this.pad = pad; this.listener = listener; this.language = language; this.accent = accent;
        density = getResources().getDisplayMetrics().density;
        dashes = new DashPathEffect(new float[]{dp(5), dp(4)}, 0);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(dp(13));
        setWillNotDraw(false);
        bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(8), dp(4), dp(8), dp(8));
        bar.setBackground(shape(panel | 0xFF000000, 12));
        bar.setClickable(true);
        name = label("", text);
        name.setTypeface(paint.getTypeface());
        size = label("", text);
        size.setGravity(Gravity.CENTER);
        LinearLayout first = new LinearLayout(context), second = new LinearLayout(context);
        first.setGravity(Gravity.CENTER_VERTICAL);
        first.addView(name, new LinearLayout.LayoutParams(0, dp(44), 1));
        first.addView(button("−", t(T_SMALLER), text, () -> resize(-1)), new LinearLayout.LayoutParams(dp(44), dp(40)));
        first.addView(size, new LinearLayout.LayoutParams(dp(52), dp(44)));
        first.addView(button("+", t(T_BIGGER), text, () -> resize(1)), new LinearLayout.LayoutParams(dp(44), dp(40)));
        hide = button("", null, text, this::hide);
        TextView done = button(t(T_DONE), null, 0xFF10141C, () -> listener.done(true));
        done.setBackground(shape(accent, 8));
        for (TextView b : new TextView[]{hide, button(t(T_RESET), null, text, this::reset),
                                         button(t(T_CANCEL), null, text, () -> listener.done(false)), done}) {
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, dp(40), 1);
            at.leftMargin = second.getChildCount() > 0 ? dp(6) : 0;
            second.addView(b, at);
        }
        bar.addView(first);
        bar.addView(second);
        keys = label(t(T_KEYS), muted);
        keys.setTextSize(11);
        keys.setMaxLines(3);
        keys.setPadding(dp(2), dp(6), dp(2), 0);
        keys.setVisibility(GONE);
        bar.addView(keys);
        addView(bar, new LayoutParams(dp(340), -2, Gravity.TOP | Gravity.LEFT));
        setVisibility(GONE);
    }

    void open() {
        layout = pad.edit();
        finger = -1;
        setVisibility(VISIBLE);
        select(NONE);
    }

    void close(boolean keep) {
        setVisibility(GONE);
        pad.endEdit(keep);
    }

    // ------------------------------------------------------------------ changes

    private void select(int item) {
        selected = item;
        changed();
        placeBar();
    }

    private void changed() {
        boolean line = selected == LINE, none = selected == NONE;
        name.setText(none ? t(T_PICK) : NAMES[selected][language]);
        size.setText(none ? "" : (line ? layout.split() : layout.size(selected)) + "%");
        hide.setText(t(!none && !line && layout.hidden(selected) ? T_SHOW : T_HIDE));
        hide.setAlpha(none || line ? 0.4f : 1);
        invalidate();
    }

    private void resize(int direction) {
        if (selected == NONE) return;
        if (selected == LINE) layout.split(layout.split() + direction * SPLIT_STEP);
        else sized(layout.size(selected) + direction * SIZE_STEP);
        pad.edited();
        changed();
        placeBar();
    }

    /** A bigger item may have to move in from the edge; it stays there when it shrinks again. */
    private void sized(int percent) {
        layout.size(selected, percent);
        float[] at = pad.spot(selected);
        pad.move(selected, at[0], at[1]);
    }

    private void hide() {
        if (selected == NONE || selected == LINE) return;
        layout.hidden(selected, !layout.hidden(selected));
        pad.edited();
        changed();
    }

    private void reset() {
        layout = pad.resetEdit();
        select(selected);
    }

    /** A gamepad key while the editor is open; false for one it has no use for. Back and B are the menu's. */
    boolean key(int code, int repeat) {
        keys.setVisibility(VISIBLE);
        switch (code) {
        case KeyEvent.KEYCODE_BUTTON_L1: select(selected <= 0 ? LINE : selected - 1); return true;
        case KeyEvent.KEYCODE_BUTTON_R1: select(selected >= LINE ? 0 : selected + 1); return true;
        case KeyEvent.KEYCODE_BUTTON_X: resize(-1); return true;
        case KeyEvent.KEYCODE_BUTTON_Y: resize(1); return true;
        case KeyEvent.KEYCODE_BUTTON_A: if (repeat == 0) hide(); return true;
        case KeyEvent.KEYCODE_BUTTON_START: if (repeat == 0) listener.done(true); return true;
        default: return false;
        }
    }

    /** A direction of the d-pad or a stick. */
    void nudge(int dx, int dy) {
        if (dx == 0 && dy == 0) return;
        if (selected == NONE) { select(0); return; }
        if (selected == LINE) { if (dx != 0) resize(dx); return; }
        float[] at = pad.spot(selected);
        float step = Math.min(getWidth(), getHeight()) / 400f * 5;
        pad.move(selected, at[0] + dx * step, at[1] + dy * step);
        changed();
        placeBar();
    }

    // ------------------------------------------------------------------ touch

    /** The item under a finger, the smallest of several; then the line; else NONE. */
    private int itemAt(float x, float y) {
        int found = NONE;
        float least = Float.MAX_VALUE;
        for (int i = 0; i < PadLayout.COUNT; ++i) {
            float[] at = pad.spot(i);
            float area = at[2] * at[3];
            if (Math.abs(x - at[0]) <= at[2] + dp(6) && Math.abs(y - at[1]) <= at[3] + dp(6) && area < least) { found = i; least = area; }
        }
        return found != NONE ? found : Math.abs(x - lineX()) <= dp(20) ? LINE : NONE;
    }

    private float lineX() { return getWidth() * layout.split() / 100f; }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
        case MotionEvent.ACTION_DOWN: {
            keys.setVisibility(GONE);
            finger = event.getPointerId(0);
            pinch = 0;
            select(itemAt(event.getX(), event.getY()));
            hold(event.getX(), event.getY());
            break;
        }
        case MotionEvent.ACTION_POINTER_DOWN:
            if (event.getPointerCount() == 2 && selected != NONE && selected != LINE) { pinch = Math.max(1, spread(event)); pinchSize = layout.size(selected); }
            break;
        case MotionEvent.ACTION_MOVE: {
            if (selected == NONE) break;
            if (pinch > 0) {
                if (event.getPointerCount() == 2) sized(Math.round(pinchSize * spread(event) / pinch / 5) * 5);
            } else {
                int i = event.findPointerIndex(finger);
                if (i < 0) break;
                float x = event.getX(i) - holdX, y = event.getY(i) - holdY;
                if (selected == LINE) { layout.split(Math.round(100 * x / getWidth())); pad.edited(); }
                else pad.move(selected, x, y);
            }
            changed();
            break;
        }
        case MotionEvent.ACTION_POINTER_UP: {
            /* The finger that stays goes on dragging, from where the item is now. */
            int left = event.getActionIndex() == 0 ? 1 : 0;
            finger = event.getPointerId(left);
            pinch = 0;
            hold(event.getX(left), event.getY(left));
            break;
        }
        case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
            finger = -1;
            pinch = 0;
            placeBar();
            break;
        default: break;
        }
        return true;
    }

    private void hold(float x, float y) {
        if (selected == NONE) return;
        float[] at = selected == LINE ? new float[]{lineX(), y} : pad.spot(selected);
        holdX = x - at[0]; holdY = y - at[1];
    }

    private static float spread(MotionEvent event) {
        return (float) Math.hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1));
    }

    // ------------------------------------------------------------------ the toolbar and the frames

    /** Not over the selected item, and over as little of the others as can be; it stays where it is if that is as good. */
    private void placeBar() {
        int w = getWidth(), h = getHeight();
        if (w == 0) { post(this::placeBar); return; }
        bar.measure(MeasureSpec.makeMeasureSpec(dp(340), MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED);
        int bw = dp(340), bh = bar.getMeasuredHeight();
        LayoutParams now = (LayoutParams) bar.getLayoutParams();
        int bestX = (w - bw) / 2, bestY = (h - bh) / 2;
        float least = Float.MAX_VALUE;
        for (int k = -1; k < 15; ++k) {
            int x = k < 0 ? now.leftMargin : (w - bw) * new int[]{2, 1, 3, 0, 4}[k % 5] / 4;
            int y = k < 0 ? now.topMargin : (h - bh) * new int[]{2, 1, 3}[k / 5] / 4;
            if (k < 0 && (x == 0 && y == 0 || x + bw > w || y + bh > h)) continue;   // not placed yet, or another screen
            float covered = k < 0 ? 0 : 1;
            for (int i = 0; i < PadLayout.COUNT; ++i) {
                float[] at = pad.spot(i);
                float over = Math.max(0, Math.min(x + bw, at[0] + at[2]) - Math.max(x, at[0] - at[2]))
                    * Math.max(0, Math.min(y + bh, at[1] + at[3]) - Math.max(y, at[1] - at[3]));
                covered += i == selected ? over * 100 : over;
            }
            if (covered < least) { least = covered; bestX = x; bestY = y; }
        }
        if (now.leftMargin == bestX && now.topMargin == bestY) return;
        now.leftMargin = bestX; now.topMargin = bestY;
        bar.setLayoutParams(now);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        post(this::placeBar);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (layout == null) return;
        float x = lineX();
        boolean line = selected == LINE;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor((accent & 0x00FFFFFF) | (line ? 0x28000000 : 0x10000000));
        canvas.drawRect(0, 0, x, getHeight(), paint);
        paint.setStyle(Paint.Style.STROKE);
        frame(line);
        canvas.drawLine(x, 0, x, getHeight(), paint);
        paint.setPathEffect(null);
        for (int i = 0; i < PadLayout.COUNT; ++i) {
            float[] at = pad.spot(i);
            frame(i == selected);
            canvas.drawRoundRect(at[0] - at[2] - dp(3), at[1] - at[3] - dp(3), at[0] + at[2] + dp(3), at[1] + at[3] + dp(3), dp(8), dp(8), paint);
        }
        paint.setPathEffect(null);
        /* The line's grip, and what lies on either side. */
        float y = getHeight() * 0.8f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(line ? accent : 0xFFD0D8E4);
        canvas.drawCircle(x, y, dp(11), paint);
        paint.setColor(0xFF10141C);
        for (int side = -1; side <= 1; side += 2) canvas.drawRect(x + side * dp(3) - dp(1), y - dp(5), x + side * dp(3) + dp(1), y + dp(5), paint);
        paint.setColor(0xD0FFFFFF);
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(t(T_MOVE), x - dp(18), y + dp(5), paint);
        paint.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(t(T_CAMERA), x + dp(18), y + dp(5), paint);
    }

    private void frame(boolean on) {
        paint.setStrokeWidth(dp(on ? 2 : 1));
        paint.setColor(on ? accent : 0x80FFFFFF);
        paint.setPathEffect(on ? null : dashes);
    }

    // ------------------------------------------------------------------ building

    private String t(int id) { return TEXTS[id][language]; }
    private int dp(float value) { return Math.round(value * density); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private TextView label(String value, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(14);
        view.setTextColor(color);
        view.setMaxLines(1);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    private TextView button(String value, String description, int color, Runnable press) {
        TextView view = label(value, color);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(13);
        view.setBackground(shape(0x24FFFFFF, 8));
        if (description != null) { view.setContentDescription(description); view.setTextSize(20); }
        view.setOnClickListener(v -> press.run());
        view.setFocusable(false);
        return view;
    }
}
