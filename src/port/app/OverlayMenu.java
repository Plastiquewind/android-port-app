package port.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A settings menu over the running game, for touch and for a gamepad. The activity adds it on top of its other views
 *  once the game runs, and asks key() and motion() before the game's own input.
 *
 *  A swipe on its handle (MenuHandle) opens it, as do the gamepad's Select held and Android's Back key. The handle
 *  always shows and can be moved, since a phone's own edge panel may sit on the same spot; Back works wherever the
 *  handle is. The panel comes from the handle's side. Back, B, Select, the cross, a tap beside the panel or a swipe
 *  back to the edge close it.
 *
 *  While open it takes every key, stick and touch. Fingers and sticks already held when it opens are the activity's to
 *  release (Host.opened). A change takes effect at once and is handed to Host.save when the menu closes or the activity
 *  stops. */
public final class OverlayMenu extends FrameLayout {
    public interface Host {
        /** The menu opened (release the game's input, pause the game) or closed. True: the game is paused, and the
         *  menu says so. */
        boolean opened(boolean open);
        /** Whether apply() changes this option in the running game; the menu leaves the others out. */
        boolean live(String key);
        /** Puts an option's new value into effect; called for every step of a slider. */
        void apply(String key, String value);
        /** Keeps the value for the next start: Launch.setOption, or a port's own storage for its own entries. */
        void save(String key, String value);
        /** While an option changes (on), show what it does behind the menu, which fades meanwhile: TouchPad.preview.
         *  Only for an option that is set by eye, such as the pad's opacity; false leaves the menu as it is. */
        default boolean preview(String key, boolean on) { return false; }
        /** A gamepad key held back until it was clear that it is the game's: treat it as if it had just arrived, past
         *  the menu's key(). */
        void gameKey(KeyEvent event);
        /** The on-screen pad whose layout the player may edit from the menu, one with TouchPad.Options.layouts; null
         *  leaves the entry out. */
        default TouchPad pad() { return null; }
        /** Whether the handle may rest on this part of the view: TouchPad.free. */
        default boolean free(int left, int top, int right, int bottom) { return true; }
    }

    private static final int ROW = 0x14FFFFFF, SELECTED = 0x40FFFFFF;
    private static final long REPEAT_FIRST_MS = 400, REPEAT_MS = 110, SELECT_HOLD_MS = 500, TAP_MS = 60, PREVIEW_MS = 900,
        SLIDE_MS = 180;
    /** After a swipe opened the menu, a Back this soon is Android reading the same swipe. */
    private static final long SAME_SWIPE_MS = 600;

    /** The handle's place, kept by the menu itself in the app's preferences. */
    private static final String STORE = "overlay_menu", SIDE = "handle_side", HEIGHT = "handle_height",
        OPACITY = "handle_opacity", LAYOUT = "pad_layout", SHOWN = "handle_shown";
    private static final String RIGHT = "right", LEFT = "left";

    private static final int T_TITLE = 0, T_CLOSE = 1, T_PAUSED = 2, T_ON = 3, T_OFF = 4, T_SIDE = 5, T_RIGHT = 6,
        T_LEFT = 7, T_HEIGHT = 8, T_HANDLE = 9, T_PLACE = 10, T_OPACITY = 11, T_LAYOUT = 12, T_PAD = 13,
        T_SHOWN = 14, T_WAYS = 15;
    private static final String[] LANGUAGES = {"en", "ru", "de", "pl"};
    private static final String[][] TEXTS = {
        {"Settings", "Настройки", "Einstellungen", "Ustawienia"},
        {"Close", "Закрыть", "Schließen", "Zamknij"},
        {"Game paused", "Игра на паузе", "Spiel pausiert", "Gra wstrzymana"},
        {"On", "Вкл.", "An", "Wł."},
        {"Off", "Выкл.", "Aus", "Wył."},
        {"Side", "Сторона", "Seite", "Strona"},
        {"Right", "Справа", "Rechts", "Po prawej"},
        {"Left", "Слева", "Links", "Po lewej"},
        {"Height", "Высота", "Höhe", "Wysokość"},
        {"Settings: swipe inwards. Press and hold to move", "Настройки: проведите от края. Удерживайте, чтобы переместить",
         "Einstellungen: nach innen wischen. Zum Verschieben gedrückt halten",
         "Ustawienia: przesuń palcem do środka. Przytrzymaj, aby przenieść"},
        {"Menu handle", "Ручка меню", "Menügriff", "Uchwyt menu"},
        {"Opacity", "Непрозрачность", "Deckkraft", "Krycie"},
        {"Edit on-screen controls layout", "Изменить раскладку экранных кнопок", "Layout der Bildschirmtasten bearbeiten",
         "Edytuj układ przycisków ekranowych"},
        {"On-screen controls", "Экранное управление", "Bildschirmtasten", "Sterowanie ekranowe"},
        {"Show handle", "Показывать ручку", "Griff anzeigen", "Pokazuj uchwyt"},
        {"Open the menu with Back or by holding Select", "Меню открывается кнопкой «Назад» или удержанием Select",
         "Das Menü öffnet sich mit „Zurück“ oder durch Halten von Select",
         "Menu otwiera przycisk Wstecz lub przytrzymanie Select"},
    };

    /** An option's views. */
    private static final class Row { MenuOption option; LinearLayout view; TextView heading, value; SeekBar bar; Switch toggle; }

    private final Host host;
    private final int panelColour, listColour, accent, textColour, muted;
    private final Typeface titleFont, bold = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private final SharedPreferences store;
    private final int language;
    private final float density;
    private final MenuInput input = new MenuInput();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Row> rows = new ArrayList<>();
    private final Map<String, String> unsaved = new LinkedHashMap<>();
    private final MenuHandle handle;
    private final FrameLayout sheet;
    private final Panel panel;
    private final LinearLayout list;
    private final TextView paused;
    private final MenuOption shownOption, sideOption, heightOption, opacityOption;
    /** The panel's distance from the edges (cutouts and system bars), and the handle's: bars alone, since a cutout
     *  takes only a part of its edge. */
    private int insetLeft, insetTop, insetRight, insetBottom, barLeft, barTop, barRight, barBottom;
    private final List<Rect> cutouts = new ArrayList<>();
    private boolean open, panelRight;
    private long swipedAt = -SAME_SWIPE_MS;
    private int selected;
    /** The list of a choice's values, over the panel, while it is open: whose it is and the value it points at. Drawn
     *  in this view, since a popup window would take the keys and bring the system bars back. */
    private final FrameLayout drop;
    private final LinearLayout dropItems;
    private final ScrollView dropScroll;
    private Row dropRow;
    /** The editor of the pad's layout, null without one, and whether it is open in place of the panel. */
    private PadEditor editor;
    private boolean editing;
    private int dropAt;
    /** The option whose effect shows behind the faded panel. */
    private String previewed;
    private KeyEvent select;
    /** The direction a stick or hat holds, repeated like a held key. */
    private int held = MenuInput.USED;
    private final Runnable repeat = new Runnable() {
        @Override public void run() { act(held); handler.postDelayed(this, REPEAT_MS); }
    };
    private final Runnable selectHeld = () -> { if (input.held()) open(); };
    private final Runnable endPreview = () -> preview(null);
    private final Runnable place = this::place;
    private final Runnable endExclusion = () -> setSystemGestureExclusionRects(Collections.emptyList());

    /** language: "en", "ru", "de" or "pl" (Launch.language); anything else reads English. style: Launch.overlayStyle, or
     *  null; what it leaves out has a default. Null options are skipped. */
    public OverlayMenu(Activity activity, String language, Map<String, Object> style, List<MenuOption> options, Host host) {
        super(activity);
        this.host = host;
        panelColour = number(style, "panel", 0xF0141820);
        listColour = number(style, "list", 0xFF2A313D);
        accent = number(style, "accent", 0xFF80CBC4);
        textColour = number(style, "text", 0xFFFFFFFF);
        muted = number(style, "muted", 0xFFB4BCC8);
        Object font = style != null ? style.get("titleFont") : null;
        titleFont = font instanceof Typeface ? (Typeface) font : bold;
        store = activity.getSharedPreferences(STORE, 0);
        int at = 0;
        for (int i = 0; i < LANGUAGES.length; ++i) if (LANGUAGES[i].equals(language)) at = i;
        this.language = at;
        density = getResources().getDisplayMetrics().density;
        /* The menu keeps its own selection. A view that could take the focus would swallow the first D-pad press after
           a touch (Android spends it on leaving touch mode). */
        setFocusable(false);
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);

        handle = new MenuHandle(activity, t(T_HANDLE), new MenuHandle.Listener() {
            @Override public void swiped() { swipedAt = SystemClock.uptimeMillis(); open(); }
            @Override public void dragged(float rawX, float rawY, boolean done) { moveHandle(rawX, rawY, done); }
        });
        addView(handle, new LayoutParams(dp(MenuHandle.WIDTH_DP), dp(MenuHandle.HEIGHT_DP), Gravity.TOP | Gravity.LEFT));

        sheet = new FrameLayout(activity);
        sheet.setBackgroundColor(0x66000000);
        sheet.setMotionEventSplittingEnabled(false);
        sheet.setOnClickListener(v -> close());
        sheet.setVisibility(GONE);
        addView(sheet, new LayoutParams(-1, -1));

        panel = new Panel(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(panelColour);
        panel.setClickable(true);   // a tap on the panel is not one beside it
        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(t(T_TITLE), 20, textColour);
        title.setTypeface(titleFont);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        paused = text(t(T_PAUSED), 12, muted);
        header.addView(paused);
        TextView cross = button("✕", t(T_CLOSE));
        cross.setOnClickListener(v -> close());
        header.addView(cross, new LinearLayout.LayoutParams(dp(48), dp(48)));
        panel.addView(header);
        list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        sheet.addView(panel, new LayoutParams(0, -1));

        drop = new FrameLayout(activity);
        drop.setVisibility(GONE);
        drop.setOnClickListener(v -> closeList());
        dropItems = new LinearLayout(activity);
        dropItems.setOrientation(LinearLayout.VERTICAL);
        dropScroll = new ScrollView(activity);
        dropScroll.setBackground(shape(listColour));
        dropScroll.setElevation(dp(8));
        dropScroll.setClipToOutline(true);
        dropScroll.setPadding(0, dp(4), 0, dp(4));
        dropScroll.addView(dropItems);
        drop.addView(dropScroll, new LayoutParams(0, 0, Gravity.TOP | Gravity.LEFT));
        sheet.addView(drop, new LayoutParams(-1, -1));

        /* The layout stands with the pad's other settings, the launcher's touch_ options. */
        TouchPad pad = host.pad();
        int after = -1;
        for (int i = 0; i < options.size(); ++i) {
            MenuOption option = options.get(i);
            if (option != null && option.key.startsWith("touch_") && host.live(option.key)) after = i;
        }
        boolean editable = pad != null && pad.editable();
        for (int i = 0; i < options.size(); ++i) {
            MenuOption option = options.get(i);
            if (option != null && host.live(option.key)) addRow(option);
            if (editable && i == after) addRow(MenuOption.action(LAYOUT, t(T_LAYOUT)).in(option.section()));
        }
        if (editable && after < 0) addRow(MenuOption.action(LAYOUT, t(T_LAYOUT)).in(t(T_PAD)));
        if (editable) {
            editor = new PadEditor(activity, pad, at, panelColour, accent, textColour, muted, this::endEdit);
            addView(editor, new LayoutParams(-1, -1));
        }
        shownOption = MenuOption.bool(SHOWN, t(T_SHOWN), store.getBoolean(SHOWN, true)).hint(t(T_WAYS)).in(t(T_PLACE));
        sideOption = MenuOption.choice(SIDE, t(T_SIDE), new String[]{RIGHT, LEFT}, new String[]{t(T_RIGHT), t(T_LEFT)},
            store.getString(SIDE, style != null && LEFT.equals(style.get("handleSide")) ? LEFT : RIGHT)).in(t(T_PLACE));
        heightOption = MenuOption.range(HEIGHT, t(T_HEIGHT), 0, 100, 5, "%", store.getInt(HEIGHT, number(style, "handleHeight", 35)))
            .in(t(T_PLACE));
        /* Never quite invisible by accident: only the switch hides it, and says what else opens the menu. */
        opacityOption = MenuOption.range(OPACITY, t(T_OPACITY), 10, 100, 5, "%", store.getInt(OPACITY, number(style, "handleOpacity", 55)))
            .in(t(T_PLACE));
        handle.opacity(Integer.parseInt(opacityOption.value()));
        addRow(shownOption);
        addRow(sideOption);
        addRow(heightOption);
        addRow(opacityOption);
        showHandle();
        if (Build.VERSION.SDK_INT >= 33) Back.register(activity, this);
    }

    private static int number(Map<String, Object> style, String key, int fallback) {
        Object value = style != null ? style.get(key) : null;
        return value instanceof Integer ? (Integer) value : fallback;
    }

    public boolean isOpen() { return open; }

    public void open() {
        if (open) return;
        open = true;
        handler.removeCallbacks(selectHeld);
        input.held();
        panelRight = onRight();
        place();
        select(Math.min(selected, rows.size() - 1));
        showHandle();
        handler.postDelayed(endExclusion, SAME_SWIPE_MS);
        sheet.setVisibility(VISIBLE);
        panel.animate().cancel();
        panel.setTranslationX(panelRight ? panel.getLayoutParams().width : -panel.getLayoutParams().width);
        panel.animate().translationX(0).setDuration(SLIDE_MS).start();
        paused.setVisibility(host.opened(true) ? VISIBLE : GONE);
    }

    public void close() {
        if (!open) return;
        if (editing) endEdit(false);
        open = false;
        steer(MenuInput.USED);
        closeList();
        handler.removeCallbacks(endPreview);
        preview(null);
        panel.animate().cancel();
        sheet.setVisibility(GONE);
        showHandle();
        exclude();
        save();
        host.opened(false);
    }

    /** Android's Back. */
    private void back() {
        if (!open) open();
        else if (SystemClock.uptimeMillis() - swipedAt >= SAME_SWIPE_MS) leave();
    }

    /** One level up: the editor (its changes dropped) or an open list first, then the menu. */
    private void leave() { if (editing) endEdit(false); else if (dropRow != null) closeList(); else close(); }

    private void edit() {
        editing = true;
        handler.removeCallbacks(endPreview);
        preview(null);
        sheet.setVisibility(GONE);
        editor.open();
    }

    /** Back to the panel, with the new layout or the old one. */
    private void endEdit(boolean keep) {
        if (!editing) return;
        editing = false;
        steer(MenuInput.USED);
        editor.close(keep);
        sheet.setVisibility(VISIBLE);
        placeHandle(true);   // clear of the buttons where they are now
    }

    /** For dispatchKeyEvent, before the game's own keys and gamepad: true when the key is the menu's. */
    public boolean key(KeyEvent event) {
        int action = event.getAction(), code = event.getKeyCode();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return open;
        /* Android turns an unused gamepad B into a Back of its own. */
        if (code == KeyEvent.KEYCODE_BACK && (event.getFlags() & KeyEvent.FLAG_FALLBACK) != 0) return open;
        boolean down = action == KeyEvent.ACTION_DOWN;
        if (down && Gamepads.controllerDevice(event.getDevice())) handle.quiet(true);
        if (down && code != MenuInput.HOLD_KEY && input.combined()) {
            handler.removeCallbacks(selectHeld);
            host.gameKey(select);
        }
        int command = input.key(open, code, down, event.getRepeatCount());
        if (editing && down && editor.key(code, event.getRepeatCount())) return true;
        switch (command) {
        case MenuInput.PASS: return false;
        case MenuInput.HOLD:
            select = new KeyEvent(event);
            handler.postDelayed(selectHeld, SELECT_HOLD_MS);
            return true;
        case MenuInput.TAP: {
            handler.removeCallbacks(selectHeld);
            /* Down long enough for a game that asks for the pad's state once a frame. */
            KeyEvent lift = new KeyEvent(event);
            host.gameKey(select);
            handler.postDelayed(() -> host.gameKey(lift), TAP_MS);
            return true;
        }
        case MenuInput.OPEN: open(); return true;
        case MenuInput.CLOSE: if (code == KeyEvent.KEYCODE_BACK) back(); else leave(); return true;
        default: act(command); return true;
        }
    }

    /** For dispatchGenericMotionEvent, before the game's own sticks: true when the event is the menu's. */
    public boolean motion(MotionEvent event) {
        if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false;   // a mouse uses the views
        int direction = MenuInput.direction(event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y));
        if (direction == MenuInput.USED)
            direction = MenuInput.direction(event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y));
        if (direction != MenuInput.USED && Gamepads.controllerDevice(event.getDevice())) handle.quiet(true);
        if (!open) return false;
        steer(direction);
        return true;
    }

    /** Every touch on the screen comes by here first: with touch in use the handle is bright again. */
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) handle.quiet(false);
        return super.dispatchTouchEvent(event);
    }

    private void steer(int direction) {
        if (direction == held) return;
        handler.removeCallbacks(repeat);
        held = direction;
        if (direction == MenuInput.USED) return;
        act(direction);
        handler.postDelayed(repeat, REPEAT_FIRST_MS);
    }

    private void act(int command) {
        if (editing) {
            editor.nudge(command == MenuInput.LEFT ? -1 : command == MenuInput.RIGHT ? 1 : 0,
                command == MenuInput.UP ? -1 : command == MenuInput.DOWN ? 1 : 0);
            return;
        }
        if (dropRow != null) {
            if (command == MenuInput.UP) point(dropAt - 1);
            else if (command == MenuInput.DOWN) point(dropAt + 1);
            else if (command == MenuInput.ACTIVATE) pick(dropAt);
            return;
        }
        switch (command) {
        case MenuInput.UP: select(selected - 1); break;
        case MenuInput.DOWN: select(selected + 1); break;
        case MenuInput.LEFT: change(selected, -1); break;
        case MenuInput.RIGHT: change(selected, 1); break;
        case MenuInput.ACTIVATE:
            activate(selected);
            break;
        default: break;
        }
    }

    private void select(int index) {
        if (index < 0 || index >= rows.size() || rows.get(index).view.getVisibility() == GONE) return;
        selected = index;
        for (int i = 0; i < rows.size(); ++i) rows.get(i).view.setBackground(shape(i == index ? SELECTED : ROW));
        View view = rows.get(index).view, heading = rows.get(index).heading;
        view.post(() -> view.requestRectangleOnScreen(
            new Rect(0, heading != null ? -heading.getHeight() : 0, view.getWidth(), view.getHeight()), false));
    }

    /** A tap on a row, or A on the gamepad: a switch turns, a choice shows its list. */
    private void activate(int index) {
        if (index < 0 || index >= rows.size()) return;
        Row row = rows.get(index);
        if (row.option.kind == MenuOption.BOOL) change(index, 1);
        else if (row.option.kind == MenuOption.CHOICE) openList(row);
        else if (row.option.kind == MenuOption.ACTION) edit();
    }

    /** Below its row, or above it where there is more room; longer lists scroll. */
    private void openList(Row row) {
        dropRow = row;
        dropItems.removeAllViews();
        for (int i = 0; i < row.option.titles.length; ++i) {
            int index = i;
            TextView item = text(row.option.titles[i], 15, textColour);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setMinHeight(dp(44));
            item.setPadding(dp(14), dp(6), dp(14), dp(6));
            item.setOnClickListener(v -> pick(index));
            dropItems.addView(item, new LinearLayout.LayoutParams(-1, -2));
        }
        int[] origin = new int[2], at = new int[2];
        sheet.getLocationInWindow(origin);
        row.view.getLocationInWindow(at);
        int width = row.view.getWidth(), top = at[1] - origin[1], bottom = top + row.view.getHeight(), gap = dp(4);
        dropScroll.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED);
        int wanted = dropScroll.getMeasuredHeight();
        int below = getHeight() - insetBottom - bottom - 2 * gap, above = top - insetTop - 2 * gap;
        boolean under = wanted <= below || below >= above;
        LayoutParams place = (LayoutParams) dropScroll.getLayoutParams();
        place.width = width;
        place.height = Math.min(wanted, under ? below : above);
        place.leftMargin = at[0] - origin[0];
        place.topMargin = under ? bottom + gap : top - gap - place.height;
        dropScroll.setLayoutParams(place);
        drop.setVisibility(VISIBLE);
        point(row.option.index());
    }

    private void closeList() {
        dropRow = null;
        drop.setVisibility(GONE);
    }

    private void point(int index) {
        if (index < 0 || index >= dropItems.getChildCount()) return;
        dropAt = index;
        for (int i = 0; i < dropItems.getChildCount(); ++i) {
            TextView item = (TextView) dropItems.getChildAt(i);
            item.setBackgroundColor(i == index ? SELECTED : 0);
            item.setTextColor(i == dropRow.option.index() ? accent : textColour);
        }
        View item = dropItems.getChildAt(index);
        item.post(() -> item.requestRectangleOnScreen(new Rect(0, 0, item.getWidth(), item.getHeight()), true));
    }

    private void pick(int index) {
        Row row = dropRow;
        closeList();
        if (row != null && row.option.pick(index)) stepped(row);
    }

    /** One step, by a switch or an arrow key: its effect shows for a moment. */
    private void change(int index, int direction) {
        if (index < 0 || index >= rows.size() || !rows.get(index).option.move(direction)) return;
        stepped(rows.get(index));
    }

    private void stepped(Row row) {
        changed(row);
        handler.postDelayed(endPreview, PREVIEW_MS);
    }

    private void changed(Row row) {
        MenuOption option = row.option;
        show(row);
        handler.removeCallbacks(endPreview);
        if (ofHandle(option.key)) {
            keepHandle();
            handle.opacity(Integer.parseInt(opacityOption.value()));
            showHandle();
            place();
        } else {
            unsaved.put(option.key, option.value());
            host.apply(option.key, option.value());
        }
        preview(option == shownOption && !handleShown() ? null : option.key);
    }

    /** Fades the panel while an option's effect shows behind it; the handle's place shows over the panel instead.
     *  null: no longer. */
    private void preview(String key) {
        if (key == null ? previewed == null : key.equals(previewed)) return;
        if (previewed != null) {
            if (ofHandle(previewed)) {
                previewed = null;
                showHandle();
                handle.setTranslationZ(0);
                handle.preview(false);
            } else host.preview(previewed, false);
        }
        previewed = null;
        if (key != null) {
            if (ofHandle(key)) { handle.setVisibility(VISIBLE); handle.setTranslationZ(dp(1)); handle.preview(true); previewed = key; }
            else if (host.preview(key, true)) previewed = key;
        }
        boolean fade = previewed != null && !SHOWN.equals(previewed) && !SIDE.equals(previewed) && !HEIGHT.equals(previewed);
        panel.setAlpha(fade ? 0.15f : 1);
        sheet.getBackground().setAlpha(fade ? 0 : 255);   // times the colour's own
    }

    private static boolean ofHandle(String key) {
        return SHOWN.equals(key) || SIDE.equals(key) || HEIGHT.equals(key) || OPACITY.equals(key);
    }

    private void show(Row row) {
        String shown = row.option.shown(t(T_ON), t(T_OFF));
        row.value.setText(shown);
        String hint = row.option.hint();
        row.view.setContentDescription(row.option.kind == MenuOption.ACTION ? row.option.title
            : row.option.title + ": " + shown + (hint.isEmpty() ? "" : ". " + hint));
        if (row.toggle != null) row.toggle.setChecked("1".equals(row.option.value()));
        if (row.bar != null) row.bar.setProgress(row.option.position());
    }

    private void save() {
        for (Map.Entry<String, String> e : unsaved.entrySet()) host.save(e.getKey(), e.getValue());
        unsaved.clear();
    }

    // ------------------------------------------------------------------ the handle and the panel's place

    private boolean onRight() { return !LEFT.equals(sideOption.value()); }

    private boolean handleShown() { return "1".equals(shownOption.value()); }

    /** The handle hides behind the open menu, and always while the player has it switched off, as do its other entries. */
    private void showHandle() {
        int visible = previewed != null && ofHandle(previewed) || !open ? VISIBLE : INVISIBLE;
        handle.setVisibility(handleShown() ? visible : INVISIBLE);
        for (Row row : rows)
            if (row.option != shownOption && ofHandle(row.option.key)) row.view.setVisibility(handleShown() ? VISIBLE : GONE);
    }

    private void keepHandle() {
        store.edit().putBoolean(SHOWN, handleShown()).putString(SIDE, sideOption.value()).putInt(HEIGHT, Integer.parseInt(heightOption.value()))
            .putInt(OPACITY, Integer.parseInt(opacityOption.value())).apply();
    }

    /** The finger's place decides the edge and the height; let go, the handle settles on the nearest free spot. */
    private void moveHandle(float rawX, float rawY, boolean done) {
        int[] origin = new int[2];
        getLocationOnScreen(origin);
        int room = Math.max(1, getHeight() - barTop - barBottom - dp(MenuHandle.HEIGHT_DP));
        float y = rawY - origin[1] - barTop - dp(MenuHandle.HEIGHT_DP) / 2f;
        sideOption.set(rawX - origin[0] < getWidth() / 2f ? LEFT : RIGHT);
        heightOption.set(Integer.toString(Math.max(0, Math.min(100, Math.round(100 * y / room)))));
        if (done) keepHandle();
        placeHandle(done);
    }

    /** At the kept height, or as near to it as the pad's buttons allow (settle). */
    private void placeHandle(boolean settle) {
        int width = dp(MenuHandle.WIDTH_DP), height = dp(MenuHandle.HEIGHT_DP);
        int room = getHeight() - barTop - barBottom - height;
        if (room <= 0) return;
        boolean right = onRight();
        int x = right ? getWidth() - barRight - width : barLeft;
        int y = Math.round(room * Integer.parseInt(heightOption.value()) / 100f);
        if (settle) y = MenuInput.nearest(y, room, at -> free(x, barTop + at, x + width, barTop + at + height));
        LayoutParams at = (LayoutParams) handle.getLayoutParams();
        at.leftMargin = x;
        at.topMargin = barTop + y;
        handle.setLayoutParams(at);
        handle.side(right);
        exclude();
    }

    private boolean free(int left, int top, int right, int bottom) {
        for (Rect cutout : cutouts) if (cutout.intersects(left, top, right, bottom)) return false;
        return host.free(left, top, right, bottom);
    }

    /** Asks Android to read no Back gesture, and show no system bars, on the handle. The request is this view's: the
     *  handle hides in the middle of the swipe that opens the menu, and its own would go with it. */
    private void exclude() {
        if (open) return;   // endExclusion
        handler.removeCallbacks(endExclusion);
        if (!handleShown()) { setSystemGestureExclusionRects(Collections.emptyList()); return; }
        LayoutParams at = (LayoutParams) handle.getLayoutParams();
        setSystemGestureExclusionRects(Collections.singletonList(
            new Rect(at.leftMargin, at.topMargin, at.leftMargin + at.width, at.topMargin + at.height)));
    }

    private void place() {
        if (getWidth() == 0) return;
        placeHandle(true);
        int inset = panelRight ? insetRight : insetLeft;
        LayoutParams at = (LayoutParams) panel.getLayoutParams();
        at.width = inset + Math.min(dp(320), (getWidth() - insetLeft - insetRight) * 3 / 4);
        at.gravity = panelRight ? Gravity.RIGHT : Gravity.LEFT;
        panel.setLayoutParams(at);
        panel.setPadding(dp(12) + (panelRight ? 0 : insetLeft), dp(4) + insetTop, dp(12) + (panelRight ? insetRight : 0),
            dp(8) + insetBottom);
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        handler.post(place);   // layout parameters may not change during a layout
    }

    /** Clear of cutouts and any system bars that show. */
    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        DisplayCutout cutout = insets.getDisplayCutout();
        insetLeft = Math.max(insets.getSystemWindowInsetLeft(), cutout != null ? cutout.getSafeInsetLeft() : 0);
        insetTop = Math.max(insets.getSystemWindowInsetTop(), cutout != null ? cutout.getSafeInsetTop() : 0);
        insetRight = Math.max(insets.getSystemWindowInsetRight(), cutout != null ? cutout.getSafeInsetRight() : 0);
        insetBottom = Math.max(insets.getSystemWindowInsetBottom(), cutout != null ? cutout.getSafeInsetBottom() : 0);
        android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
        barLeft = bars.left; barTop = bars.top; barRight = bars.right; barBottom = bars.bottom;
        cutouts.clear();
        if (cutout != null) cutouts.addAll(cutout.getBoundingRects());
        handler.post(place);
        return insets;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) return;
        handler.removeCallbacks(selectHeld);
        input.reset();
        steer(MenuInput.USED);
    }

    /** The activity stops with the menu open: what was changed is kept. */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) save();
    }

    // ------------------------------------------------------------------ building

    private void addRow(MenuOption option) {
        int index = rows.size();
        Row row = new Row();
        row.option = option;
        row.view = new LinearLayout(getContext());
        row.view.setPadding(dp(12), dp(8), dp(12), dp(4));
        row.view.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = new LinearLayout(getContext());
        line.setGravity(Gravity.CENTER_VERTICAL);
        row.value = text("", 14, textColour);
        row.value.setGravity(Gravity.CENTER);
        if (option.kind == MenuOption.RANGE) {
            line.addView(name(option), new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(row.value);
            row.bar = new SeekBar(getContext());
            row.bar.setProgressTintList(ColorStateList.valueOf(accent));
            row.bar.setThumbTintList(ColorStateList.valueOf(accent));
            row.bar.setContentDescription(option.title);
            row.bar.setMax(option.positions());
            row.bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                    if (fromUser && option.slide(progress)) changed(row);
                }
                @Override public void onStartTrackingTouch(SeekBar bar) { select(index); }
                @Override public void onStopTrackingTouch(SeekBar bar) { preview(null); }
            });
            row.view.addView(line);
            row.view.addView(row.bar, new LinearLayout.LayoutParams(-1, dp(40)));
        } else {
            row.view.setMinimumHeight(dp(52));
            row.view.setGravity(Gravity.CENTER_VERTICAL);
            row.view.setPadding(dp(12), dp(6), dp(12), dp(6));
            row.view.setOnClickListener(v -> { select(index); activate(index); });
            LinearLayout words = new LinearLayout(getContext());
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(name(option));
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            if (option.kind == MenuOption.BOOL) {
                if (!option.hint().isEmpty()) words.addView(text(option.hint(), 12, muted));
                row.toggle = new Switch(getContext());
                int[][] states = {{android.R.attr.state_checked}, {}};
                row.toggle.setThumbTintList(new ColorStateList(states, new int[]{accent, muted}));
                row.toggle.setTrackTintList(new ColorStateList(states, new int[]{accent, muted}));   // Android draws it translucent
                row.toggle.setClickable(false);   // the row takes the tap
                line.addView(row.toggle);
            } else if (option.kind == MenuOption.ACTION) {
                line.addView(text("›", 22, muted));
            } else {
                row.value.setTextColor(accent);
                row.value.setGravity(Gravity.LEFT);
                words.addView(row.value);
                line.addView(text("▾", 20, muted));
            }
            row.view.addView(line);
        }
        String section = option.section();
        if (!section.isEmpty() && (index == 0 || !section.equals(rows.get(index - 1).option.section()))) {
            row.heading = heading(section, index == 0);
            list.addView(row.heading);
        }
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.bottomMargin = dp(6);
        list.addView(row.view, at);
        rows.add(row);
        show(row);
    }

    private String t(int id) { return TEXTS[id][language]; }
    private int dp(float value) { return Math.round(value * density); }

    private GradientDrawable shape(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(10));
        return shape;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setMaxLines(3);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    /** An entry's title, bolder than its value, and a section's heading: as the launcher writes them. */
    private TextView name(MenuOption option) {
        TextView view = text(option.title, 15, textColour);
        view.setTypeface(bold);
        return view;
    }

    private TextView heading(String section, boolean first) {
        TextView view = text(section.toUpperCase(Locale.getDefault()), 12, accent);
        view.setTypeface(bold);
        view.setLetterSpacing(0.08f);
        view.setPadding(dp(4), dp(first ? 2 : 10), 0, dp(6));
        view.setAccessibilityHeading(true);
        return view;
    }

    private TextView button(String label, String description) {
        TextView view = text(label, 16, textColour);
        view.setGravity(Gravity.CENTER);
        view.setContentDescription(description);
        return view;
    }

    /** The panel: a swipe back to its edge closes the menu. A slider keeps its own swipes. */
    private final class Panel extends LinearLayout {
        private float downX, downY;
        Panel(Activity activity) { super(activity); }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = event.getX(); downY = event.getY(); }
            return event.getActionMasked() == MotionEvent.ACTION_MOVE && outwards(event) > dp(32);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE && outwards(event) > dp(48)) close();
            return true;
        }
        /** How far the finger went towards the edge, 0 for a swipe that is rather up or down. */
        private float outwards(MotionEvent event) {
            float x = panelRight ? event.getX() - downX : downX - event.getX();
            return x > Math.abs(event.getY() - downY) ? x : 0;
        }
    }

    /** Android 13+ with predictive back on (the default for targetSdk 36+) sends no Back key, only this callback. */
    private static final class Back {
        static void register(Activity activity, OverlayMenu menu) {
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, menu::back);
        }
    }
}
