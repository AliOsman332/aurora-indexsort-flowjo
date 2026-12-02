package aurora;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Remembered choices (folders, axes, display options), stored with java.util.prefs so they survive
 * FlowJo restarts. Every access is guarded: if preferences are unavailable the viewer still works.
 */
final class Settings {
    private static final int MAX_FOLDERS = 8;

    private static Preferences node() {
        try {
            return Preferences.userRoot().node("aurora-indexsort-viewer");
        } catch (Throwable t) {
            return null;
        }
    }

    static String get(String key, String def) {
        try {
            Preferences p = node();
            return p == null ? def : p.get(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    static void put(String key, String value) {
        try {
            Preferences p = node();
            if (p == null) return;
            if (value == null) p.remove(key);
            else p.put(key, value);
            p.flush();
        } catch (Throwable ignored) {
        }
    }

    static int getInt(String key, int def) {
        try {
            return Integer.parseInt(get(key, "" + def));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static boolean getBool(String key, boolean def) {
        return Boolean.parseBoolean(get(key, "" + def));
    }

    static File folder(String key) {
        String s = get(key, null);
        if (s == null) return null;
        File f = new File(s);
        return f.isDirectory() ? f : null;
    }

    static void folder(String key, File dir) {
        if (dir != null) put(key, dir.getAbsolutePath());
    }

    /** Folders the user chose to search for SPR files, most recent first. */
    static List<File> sprFolders() {
        List<File> out = new ArrayList<File>();
        String s = get("sprFolders", "");
        for (String line : s.split("\n")) {
            if (line.trim().isEmpty()) continue;
            File f = new File(line.trim());
            if (f.isDirectory() && !out.contains(f)) out.add(f);
        }
        return out;
    }

    static void rememberSprFolder(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        List<File> list = sprFolders();
        list.remove(dir);
        list.add(0, dir.getAbsoluteFile());
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < list.size() && i < MAX_FOLDERS; i++) s.append(list.get(i).getPath()).append('\n');
        put("sprFolders", s.toString());
    }

    static void clearSprFolders() {
        put("sprFolders", null);
    }
}
