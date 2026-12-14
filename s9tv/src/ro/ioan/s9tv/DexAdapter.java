package ro.ioan.s9tv;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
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

    /** Start an app on the launcher's screen, full size. */
    @SuppressWarnings("deprecation")
    static void launch(Activity a, Intent i) {
        try {
            if (onExternalScreen(a)) {
                Display d = a.getWindowManager().getDefaultDisplay();
                Point p = new Point();
                d.getRealSize(p);
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setLaunchDisplayId(d.getDisplayId());
                o.setLaunchBounds(new Rect(0, 0, p.x, p.y));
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
