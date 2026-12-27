package port.app;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** The player's layouts of the on-screen pad, one for each shape of screen, in a text file of the port's choice: a
 *  place the player's own backups include. No Android classes, so a PC can check it. */
public final class PadLayouts {
    private final File file;
    private final Map<String, String> lines = new LinkedHashMap<>();

    /** Reads the file; without one, or with one that cannot be read, every screen has the default layout. */
    public PadLayouts(File file) {
        this.file = file;
        if (!file.isFile()) return;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                int at = line.indexOf(':');
                if (at > 0) lines.put(line.substring(0, at).trim(), line.substring(at + 1).trim());
            }
        } catch (IOException ignored) { }
    }

    static String shape(int w, int h) {
        float ratio = Math.max(w, h) / (float) Math.max(1, Math.min(w, h));
        return (w < h ? "portrait-" : "landscape-") + (ratio < 1.55f ? "4x3" : ratio < 1.95f ? "16x9" : "long");
    }

    /** The layout for a screen of this size: the one made on such a screen, else one made on another. */
    PadLayout get(int w, int h) { return get(w, h, PadLayout.Places.STANDARD); }

    PadLayout get(int w, int h, PadLayout.Places places) {
        String line = lines.get(shape(w, h));
        if (line == null && !lines.isEmpty()) line = lines.values().iterator().next();
        return line != null ? PadLayout.read(line, places) : new PadLayout(places);
    }

    /** Keeps the layout for screens of this shape. False if the file could not be written; it lasts for this run then. */
    boolean put(int w, int h, PadLayout layout) {
        lines.put(shape(w, h), layout.write());
        File next = new File(file.getPath() + ".new");
        try {
            try (FileOutputStream out = new FileOutputStream(next); Writer text = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
                for (Map.Entry<String, String> line : lines.entrySet()) text.write(line.getKey() + ": " + line.getValue() + "\n");
                text.flush();
                out.getFD().sync();
            }
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException ignored) { }
        next.delete();
        return false;
    }
}
