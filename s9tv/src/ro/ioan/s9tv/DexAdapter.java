package ro.ioan.s9tv;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.widget.Toast;

/**
 * The only place that knows about Samsung DeX / external displays.
 * Everything else just calls launch(): apps open on the same screen as the
 * launcher (the TV), covering the whole screen.
 * Swap this class out later for plain-Android desktop mode or a custom ROM.
 */
final class DexAdapter {
    private DexAdapter() {}

    /** Samsung's documented way to detect DeX via Configuration fields. */
    static boolean isDex(Context c) {
        try {
            Configuration cfg = c.getResources().getConfiguration();
            Class<?> cl = cfg.getClass();
            int enabled = cl.getField("SEM_DESKTOP_MODE_ENABLED").getInt(cl);
            int current = cl.getField("semDesktopModeEnabled").getInt(cfg);
            return enabled == current;
        } catch (Throwable t) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    static int displayId(Activity a) {
        Display d = a.getWindowManager().getDefaultDisplay();
        return d == null ? Display.DEFAULT_DISPLAY : d.getDisplayId();
    }

    static boolean onExternalScreen(Activity a) {
        return isDex(a) || displayId(a) != Display.DEFAULT_DISPLAY;
    }

    /** Name Samsung gives the DeX desktop display (virtual, shown on HDMI). */
    private static final String DEX_DISPLAY_NAME = "Desktop";
    /** Samsung's flag on the DeX desktop display (seen on One UI 2 / Android 10). */
    private static final int SEM_FLAG_DESKTOP = 0x20000000;
    /** Display ids are reused low numbers; DeX got 2 in tests. */
    private static final int MAX_DISPLAY_ID = 64;
    private static int lastDexId = -1;

    private static boolean isDexDisplay(Display d) {
        return d != null && d.getDisplayId() != Display.DEFAULT_DISPLAY
                && (DEX_DISPLAY_NAME.equals(d.getName()) || (d.getFlags() & SEM_FLAG_DESKTOP) != 0);
    }

    /**
     * The DeX (TV) display, or null when DeX is not running.
     * Apps don't get it from getDisplays() (only the bare "HDMI Screen", which DeX
     * covers), but getDisplay(id) returns it, so probe the ids.
     */
    static Display dexDisplay(Context c) {
        DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) return null;
        if (lastDexId > 0) {
            Display d = dm.getDisplay(lastDexId);
            if (isDexDisplay(d)) return d;
        }
        for (int k = 1; k <= MAX_DISPLAY_ID; k++) {
            Display d = dm.getDisplay(k);
            if (isDexDisplay(d)) { lastDexId = k; return d; }
        }
        lastDexId = -1;
        return null;
    }

    static boolean dexRunning(Context c) {
        return dexDisplay(c) != null;
    }

    /**
     * Shows the TV home (TvActivity) full screen on the DeX display.
     * Returns false when DeX is not running (the phone stays a normal phone).
     */
    @SuppressWarnings("deprecation")
    static boolean startTv(Context c) {
        Display d = dexDisplay(c);
        if (d == null) return false;
        Intent i = new Intent(c, TvActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchDisplayId(d.getDisplayId());
        fullscreen(o);
        try {
            c.startActivity(i, o.toBundle());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Value of policy_control while DeX runs: every app immersive, so DeX hides its taskbar. */
    private static final String TV_POLICY = "immersive.full=*";

    /**
     * On the TV every app runs immersive (no DeX taskbar), like on a TV box; without DeX the
     * phone gets its normal bars back. Needs WRITE_SECURE_SETTINGS (granted over adb/root).
     */
    static void tvImmersive(Context c, boolean on) {
        try {
            String cur = android.provider.Settings.Global.getString(c.getContentResolver(), "policy_control");
            if (on && !TV_POLICY.equals(cur)) {
                android.provider.Settings.Global.putString(c.getContentResolver(), "policy_control", TV_POLICY);
            } else if (!on && TV_POLICY.equals(cur)) {
                android.provider.Settings.Global.putString(c.getContentResolver(), "policy_control", null);
            }
        } catch (Exception e) {
            android.util.Log.w("S9TV", "policy_control: " + e);
        }
    }

    /** WINDOWING_MODE_FULLSCREEN from android.app.WindowConfiguration (hidden). */
    private static final int WINDOWING_MODE_FULLSCREEN = 1;

    /**
     * DeX opens every app as a freeform window with a title bar. Asking for the
     * fullscreen windowing mode gives a real TV look (no title bar, no taskbar).
     * Hidden API: allowed because the S9 TV Magisk module sets hidden_api_policy=1.
     */
    private static void fullscreen(ActivityOptions o) {
        try {
            ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class)
                    .invoke(o, WINDOWING_MODE_FULLSCREEN);
        } catch (Throwable t) {
            // Not available: the app still opens maximized.
            android.util.Log.w("S9TV", "setLaunchWindowingMode: " + t);
        }
    }

    /** Start an app on the launcher's screen, full size. */
    @SuppressWarnings("deprecation")
    static void launch(Activity a, Intent i) {
        try {
            if (onExternalScreen(a)) {
                Display d = a.getWindowManager().getDefaultDisplay();
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setLaunchDisplayId(d.getDisplayId());
                fullscreen(o);
                a.startActivity(i, o.toBundle());
            } else {
                a.startActivity(i);
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(a, "Nu se poate deschide", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            // Some apps refuse custom bounds; fall back to a normal start.
            try { a.startActivity(i); } catch (Exception ignored) {
                Toast.makeText(a, "Nu se poate deschide", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
