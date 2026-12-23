package port.app;

import java.util.Map;

/** One setting in the overlay menu (OverlayMenu): a switch, a choice or a range, with its value as the launcher
 *  stores it ("1"/"0", a choice's value, a whole number). */
public final class MenuOption {
    static final int BOOL = 0, CHOICE = 1, RANGE = 2, ACTION = 3;

    public final String key;
    final int kind;
    final String title, unit;
    final String[] values, titles;
    final int min, max, step;
    private String value, section = "", hint = "";

    private MenuOption(String key, int kind, String title, String value, String[] values, String[] titles,
                       int min, int max, int step, String unit) {
        this.key = key; this.kind = kind; this.title = title;
        this.values = values; this.titles = titles; this.min = min; this.max = max; this.step = Math.max(1, step);
        this.unit = unit != null ? unit : ""; this.value = value != null ? value : "";
    }

    /** Puts the entry under a heading of the menu, which shows one above each run of entries that share it. */
    public MenuOption in(String section) {
        this.section = section != null ? section : "";
        return this;
    }

    String section() { return section; }

    /** A line under a switch's title. */
    MenuOption hint(String line) { hint = line; return this; }

    /** Empty for none. */
    String hint() { return hint; }

    /** An entry of the menu's own that opens something, with no value. */
    static MenuOption action(String key, String title) {
        return new MenuOption(key, ACTION, title, "", null, null, 0, 0, 1, "");
    }

    /** A switch. */
    public static MenuOption bool(String key, String title, boolean on) {
        return new MenuOption(key, BOOL, title, on ? "1" : "0", null, null, 0, 0, 1, "");
    }

    public static MenuOption choice(String key, String title, String[] values, String[] titles, String value) {
        if (values.length == 0 || values.length != titles.length) throw new IllegalArgumentException(key + ": choices");
        return new MenuOption(key, CHOICE, title, value, values, titles, 0, 0, 1, "");
    }

    /** A slider from min to max in steps; unit follows the number ("%"). */
    public static MenuOption range(String key, String title, int min, int max, int step, String unit, int value) {
        if (min >= max) throw new IllegalArgumentException(key + ": range");
        return new MenuOption(key, RANGE, title, Integer.toString(value), null, null, min, max, step, unit);
    }

    /** An option as the launcher describes it (Launch.overlayOptions); null for a type the menu does not know. */
    public static MenuOption of(Map<String, Object> o) {
        MenuOption option = read(o);
        return option != null ? option.in((String) o.get("section")) : null;
    }

    private static MenuOption read(Map<String, Object> o) {
        String key = (String) o.get("key"), title = (String) o.get("title");
        String value = (String) o.get("value"), type = (String) o.get("type");
        if ("bool".equals(type)) return bool(key, title, "1".equals(value));
        if ("choice".equals(type)) return choice(key, title, (String[]) o.get("values"), (String[]) o.get("titles"), value);
        if (!"range".equals(type)) return null;
        int min = (Integer) o.get("min");
        return range(key, title, min, (Integer) o.get("max"), (Integer) o.get("step"), (String) o.get("unit"), number(value, min));
    }

    public String value() { return value; }

    /** The value as the player reads it. */
    String shown(String on, String off) {
        if (kind == ACTION) return "";
        if (kind == BOOL) return "1".equals(value) ? on : off;
        return kind == CHOICE ? titles[index()] : number(value, min) + unit;
    }

    /** Left (-1) or right (1): a range stops at its ends, a choice and a switch go round. True if the value changed. */
    boolean move(int direction) {
        if (kind == ACTION) return false;
        if (kind == BOOL) return set("1".equals(value) ? "0" : "1");
        if (kind == CHOICE) return set(values[(index() + direction + values.length) % values.length]);
        return slide(position() + direction);
    }

    /** A range's position in steps from its minimum, and how many there are. */
    int position() { return Math.max(0, Math.min(positions(), Math.round((number(value, min) - min) / (float) step))); }
    int positions() { return (max - min) / step; }
    boolean slide(int position) { return set(Integer.toString(min + step * Math.max(0, Math.min(positions(), position)))); }

    /** False for the value it already has. */
    boolean set(String next) {
        if (next.equals(value)) return false;
        value = next;
        return true;
    }

    /** A choice's value by its place in the list. True if the value changed. */
    boolean pick(int index) { return set(values[index]); }

    /** The chosen value's place; the first for a value that is no longer offered. */
    int index() {
        for (int i = 0; i < values.length; ++i) if (values[i].equals(value)) return i;
        return 0;
    }

    private static int number(String text, int fallback) {
        try { return Integer.parseInt(text.trim()); }
        catch (NumberFormatException | NullPointerException e) { return fallback; }
    }
}
