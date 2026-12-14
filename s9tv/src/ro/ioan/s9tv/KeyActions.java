package ro.ioan.s9tv;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.util.List;

/** Everything a remote button can be mapped to. */
final class KeyActions {
    static final String NONE = "none", HOME = "home", BACK = "back", RECENTS = "recents",
            NOTIF = "notif", QUICK = "quick", LAUNCHER = "launcher", TV_SETTINGS = "tvsettings",
            VOICE = "voice", PLAY = "play", NEXT = "next", PREV = "prev", STOP = "stop",
            MUTE = "mute", VOL_UP = "volup", VOL_DOWN = "voldown", POWER_MENU = "power",
            LOCK = "lock", SCREENSHOT = "shot", APP_PREFIX = "app:";

    static final String[] IDS = {HOME, BACK, RECENTS, LAUNCHER, TV_SETTINGS, VOICE, PLAY, NEXT, PREV,
            STOP, MUTE, VOL_UP, VOL_DOWN, NOTIF, QUICK, POWER_MENU, LOCK, SCREENSHOT, NONE};

    static final String[] LABELS = {"🏠  Home (ecranul principal)", "◀  Înapoi", "🗂️  Aplicații recente",
            "📺  Deschide S9 TV", "⚙️  Setări TV", "🎤  Dictare vocală", "⏯️  Play / Pauză",
            "⏭️  Următorul", "⏮️  Anteriorul", "⏹️  Stop", "🔇  Mut", "🔊  Volum +", "🔉  Volum −",
            "🔔  Notificări", "🎚️  Setări rapide Android", "⏻  Meniu oprire", "🔒  Blochează ecranul",
            "📸  Captură de ecran", "🚫  Blochează butonul (nu face nimic)"};

    private KeyActions() {}

    static String label(Context c, String id) {
        if (id == null) return "—";
        if (id.startsWith(APP_PREFIX)) {
            String pkg = id.substring(APP_PREFIX.length());
            List<Apps.App> apps = Apps.load(c);
            Apps.App a = Apps.find(apps, pkg);
            return "📱  " + (a != null ? a.label : pkg);
        }
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return LABELS[i];
        return id;
    }

    static String keyName(int code) {
        String n = KeyEvent.keyCodeToString(code);
        if (n.startsWith("KEYCODE_")) n = n.substring(8);
        return n + " (" + code + ")";
    }

    /** Runs an action from the accessibility service. VOICE is handled by the service itself. */
    static void perform(AccessibilityService s, String id) {
        if (id == null || NONE.equals(id)) return;
        AudioManager am = (AudioManager) s.getSystemService(Context.AUDIO_SERVICE);
        switch (id) {
            case HOME:
                if (!DexAdapter.startTv(s)) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
                return;
            case BACK: s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); return;
            case RECENTS: s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS); return;
            case NOTIF: s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS); return;
            case QUICK: s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS); return;
            case POWER_MENU: s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG); return;
            case LOCK:
                if (Build.VERSION.SDK_INT >= 28) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                return;
            case SCREENSHOT:
                if (Build.VERSION.SDK_INT >= 28) s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT);
                return;
            case LAUNCHER: if (!DexAdapter.startTv(s)) open(s, new Intent(s, SettingsActivity.class)); return;
            case TV_SETTINGS: open(s, new Intent(s, SettingsActivity.class)); return;
            case PLAY: media(am, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); return;
            case NEXT: media(am, KeyEvent.KEYCODE_MEDIA_NEXT); return;
            case PREV: media(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS); return;
            case STOP: media(am, KeyEvent.KEYCODE_MEDIA_STOP); return;
            case MUTE: am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI); return;
            case VOL_UP: am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI); return;
            case VOL_DOWN: am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return;
            default:
                if (id.startsWith(APP_PREFIX)) {
                    List<Apps.App> apps = Apps.load(s);
                    Apps.App a = Apps.find(apps, id.substring(APP_PREFIX.length()));
                    if (a != null) open(s, a.launchIntent());
                }
        }
    }

    private static void open(Context c, Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { c.startActivity(i); } catch (Exception ignored) {}
    }

    private static void media(AudioManager am, int code) {
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
    }
}
