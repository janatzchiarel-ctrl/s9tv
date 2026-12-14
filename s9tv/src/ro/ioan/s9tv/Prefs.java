package ro.ioan.s9tv;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Small wrapper over SharedPreferences for all launcher settings. */
final class Prefs {
    static final String FILE = "s9tv";

    static final int SIZE_SMALL = 0, SIZE_MEDIUM = 1, SIZE_LARGE = 2;

    private final Context ctx;

    Prefs(Context c) {
        ctx = c.getApplicationContext() != null ? c.getApplicationContext() : c;
    }

    /**
     * The TV screens run in process ":tv", the key service in the main process.
     * MODE_MULTI_PROCESS re-reads the file when the other process changed it.
     */
    @SuppressWarnings("deprecation")
    private SharedPreferences sp() {
        return ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE | Context.MODE_MULTI_PROCESS);
    }

    // ---- favorites (ordered) ----
    List<String> favorites() {
        String raw = sp().getString("favorites", "");
        List<String> out = new ArrayList<>();
        if (raw.isEmpty()) return out;
        out.addAll(Arrays.asList(raw.split("\\|")));
        return out;
    }

    void setFavorites(List<String> list) {
        StringBuilder b = new StringBuilder();
        for (String s : list) {
            if (s == null || s.isEmpty()) continue;
            if (b.length() > 0) b.append('|');
            b.append(s);
        }
        sp().edit().putString("favorites", b.toString()).commit();
        bump();
    }

    boolean isFavorite(String pkg) {
        return favorites().contains(pkg);
    }

    void toggleFavorite(String pkg) {
        List<String> f = favorites();
        if (f.contains(pkg)) f.remove(pkg); else f.add(pkg);
        setFavorites(f);
    }

    void moveFavorite(String pkg, int delta) {
        List<String> f = favorites();
        int i = f.indexOf(pkg);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= f.size()) return;
        f.remove(i);
        f.add(j, pkg);
        setFavorites(f);
    }

    // ---- UI settings ----
    int tileSize() { return sp().getInt("tileSize", SIZE_MEDIUM); }
    void setTileSize(int v) { sp().edit().putInt("tileSize", v).commit(); bump(); }

    float tileScale() {
        switch (tileSize()) {
            case SIZE_SMALL: return 0.85f;
            case SIZE_LARGE: return 1.2f;
            default: return 1f;
        }
    }

    boolean clock24() { return sp().getBoolean("clock24", true); }
    void setClock24(boolean v) { sp().edit().putBoolean("clock24", v).commit(); bump(); }

    boolean keepScreenOn() { return sp().getBoolean("keepOn", true); }
    void setKeepScreenOn(boolean v) { sp().edit().putBoolean("keepOn", v).commit(); bump(); }

    boolean showQuickRow() { return sp().getBoolean("quickRow", true); }
    void setShowQuickRow(boolean v) { sp().edit().putBoolean("quickRow", v).commit(); bump(); }

    boolean hideSystemBars() { return sp().getBoolean("immersive", true); }
    void setHideSystemBars(boolean v) { sp().edit().putBoolean("immersive", v).commit(); bump(); }

    // ---- voice / remote mic ----
    int micKey() { return sp().getInt("micKey", 0); }
    void setMicKey(int v) { sp().edit().putInt("micKey", v).commit(); }

    boolean learnMic() { return sp().getBoolean("learnMic", false); }
    void setLearnMic(boolean v) { sp().edit().putBoolean("learnMic", v).commit(); }

    int lastKey() { return sp().getInt("lastKey", 0); }
    void setLastKey(int v) { sp().edit().putInt("lastKey", v).commit(); }

    static final String[] LANGS = {"ro-RO", "en-US", "de-DE"};
    static final String[] LANG_NAMES = {"Română", "English", "Deutsch"};
    int voiceLangIndex() { return sp().getInt("voiceLang", 0); }
    String voiceLang() { return LANGS[Math.max(0, Math.min(LANGS.length - 1, voiceLangIndex()))]; }
    void cycleVoiceLang() { sp().edit().putInt("voiceLang", (voiceLangIndex() + 1) % LANGS.length).commit(); }

    boolean autoEnter() { return sp().getBoolean("autoEnter", false); }
    void setAutoEnter(boolean v) { sp().edit().putBoolean("autoEnter", v).commit(); }

    // ---- remote key mapping: keycode -> action id ("home", "app:pkg", ...) ----
    java.util.LinkedHashMap<Integer, String> keymap() {
        java.util.LinkedHashMap<Integer, String> m = new java.util.LinkedHashMap<>();
        String raw = sp().getString("keymap", "");
        if (raw.isEmpty()) return m;
        for (String part : raw.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            try { m.put(Integer.parseInt(part.substring(0, eq)), part.substring(eq + 1)); }
            catch (NumberFormatException ignored) {}
        }
        return m;
    }

    private void saveKeymap(java.util.Map<Integer, String> m) {
        StringBuilder b = new StringBuilder();
        for (java.util.Map.Entry<Integer, String> e : m.entrySet()) {
            if (b.length() > 0) b.append(';');
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        sp().edit().putString("keymap", b.toString()).commit();
    }

    String actionFor(int code) { return keymap().get(code); }

    void mapKey(int code, String action) {
        java.util.LinkedHashMap<Integer, String> m = keymap();
        m.put(code, action);
        saveKeymap(m);
    }

    void unmapKey(int code) {
        java.util.LinkedHashMap<Integer, String> m = keymap();
        m.remove(code);
        saveKeymap(m);
    }

    boolean learnAny() { return sp().getBoolean("learnAny", false); }
    void setLearnAny(boolean v) { sp().edit().putBoolean("learnAny", v).commit(); }

    /** Phone keyboard to restore when DeX ends (DexAdapter.tvKeyboard). */
    String phoneIme() { return sp().getString("phoneIme", null); }
    void setPhoneIme(String v) { sp().edit().putString("phoneIme", v).commit(); }

    /** Increments on every change so the home screen knows it must rebuild. */
    int version() { return sp().getInt("version", 0); }
    void bump() { sp().edit().putInt("version", version() + 1).commit(); }
}
