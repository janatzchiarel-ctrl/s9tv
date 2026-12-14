package ro.ioan.s9tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lists launchable apps (phone + Android TV ones), one entry per package. */
final class Apps {
    static final class App {
        final String pkg;
        final String label;
        final Drawable icon;
        final ComponentName component;
        final boolean tvApp;

        App(String pkg, String label, Drawable icon, ComponentName cn, boolean tv) {
            this.pkg = pkg; this.label = label; this.icon = icon; this.component = cn; this.tvApp = tv;
        }

        Intent launchIntent() {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(tvApp ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
            i.setComponent(component);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            return i;
        }
    }

    private Apps() {}

    static List<App> load(Context c) {
        PackageManager pm = c.getPackageManager();
        Map<String, App> byPkg = new LinkedHashMap<>();

        // Prefer the Android TV entry point when an app has one (better UI for remotes).
        addAll(c, pm, Intent.CATEGORY_LEANBACK_LAUNCHER, true, byPkg);
        addAll(c, pm, Intent.CATEGORY_LAUNCHER, false, byPkg);

        List<App> out = new ArrayList<>(byPkg.values());
        final Collator col = Collator.getInstance(new Locale("ro", "RO"));
        Collections.sort(out, new Comparator<App>() {
            @Override public int compare(App a, App b) { return col.compare(a.label, b.label); }
        });
        return out;
    }

    private static void addAll(Context c, PackageManager pm, String category, boolean tv, Map<String, App> into) {
        Intent q = new Intent(Intent.ACTION_MAIN);
        q.addCategory(category);
        List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
        for (ResolveInfo ri : list) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || into.containsKey(pkg)) continue;
            String label = String.valueOf(ri.loadLabel(pm));
            Drawable icon;
            try { icon = ri.loadIcon(pm); } catch (Exception e) { icon = null; }
            ComponentName cn = new ComponentName(pkg, ri.activityInfo.name);
            into.put(pkg, new App(pkg, label, icon, cn, tv));
        }
    }

    static App find(List<App> apps, String pkg) {
        for (App a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }
}
