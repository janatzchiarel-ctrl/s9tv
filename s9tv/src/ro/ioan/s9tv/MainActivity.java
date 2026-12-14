package ro.ioan.s9tv;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Fire-OS-style home: three big tiles (YouTube, Stremio, All apps),
 * clock + settings gear in the top-right corner, nothing else.
 */
public class MainActivity extends Activity {

    private static final Locale RO = new Locale("ro", "RO");

    static final String[] YOUTUBE_PKGS = {
            "com.teamsmart.videomanager.tv",   // SmartTube (no ads, TV UI)
            "com.google.android.youtube.tv",   // YouTube for Android TV
            "com.google.android.youtube"       // phone YouTube
    };
    static final String STREMIO_PKG = "com.stremio.one";

    private Prefs prefs;
    private TextView clock;
    private LinearLayout tilesRow;
    private View firstTile;
    private int lastFocusIndex = 0;
    private int builtVersion = -1;
    private final Handler h = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() { updateClock(); h.postDelayed(this, 1000); }
    };

    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { buildTiles(); }
    };

    /** False for the phone launcher icon (MainActivity), true for the TV home on DeX (TvActivity). */
    private boolean isTvHome() {
        return this instanceof TvActivity;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!isTvHome()) {
            // Phone icon: the phone stays a normal phone. With DeX running, show the TV
            // home on the TV; otherwise open the S9 TV settings.
            if (!DexAdapter.startTv(this)) Ui.start(this, new Intent(this, SettingsActivity.class));
            finish();
            return;
        }
        prefs = new Prefs(this);
        setContentView(buildRoot());

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui.immersive(getWindow(), prefs.hideSystemBars());
        if (builtVersion != prefs.version()) buildTiles();
        focusTile(lastFocusIndex);
        h.post(tick);
    }

    @Override
    protected void onPause() {
        h.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.immersive(getWindow(), prefs.hideSystemBars());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        focusTile(0);
    }

    @Override
    public void onBackPressed() {
        focusTile(0); // home never closes
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            Ui.start(this, new Intent(this, SettingsActivity.class));
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    // ------------------------------------------------------------------ layout

    private View buildRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);

        // Top-right: clock + gear
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        clock = Ui.text(this, "", 22, Ui.TEXT, true);
        top.addView(clock);

        final FrameLayout gear = new FrameLayout(this);
        int g = Ui.dp(this, 46);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(g, g);
        gl.leftMargin = Ui.dp(this, 18);
        final GradientDrawable gearBg = new GradientDrawable();
        gearBg.setShape(GradientDrawable.OVAL);
        gearBg.setColor(Color.TRANSPARENT);
        gear.setBackground(gearBg);
        ImageView gi = new ImageView(this);
        gi.setImageResource(R.drawable.ic_gear);
        gi.setAlpha(0.85f);
        int gp = Ui.dp(this, 10);
        gi.setPadding(gp, gp, gp, gp);
        gear.addView(gi, new FrameLayout.LayoutParams(-1, -1));
        gear.setFocusable(true);
        gear.setClickable(true);
        gear.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                gearBg.setColor(has ? Color.WHITE : Color.TRANSPARENT);
                ((ImageView) gear.getChildAt(0)).setColorFilter(has ? 0xFF10141C : Color.WHITE);
                v.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).setDuration(120).start();
            }
        });
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Ui.start(MainActivity.this, new Intent(MainActivity.this, SettingsActivity.class)); }
        });
        top.addView(gear, gl);

        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        tl.topMargin = Ui.dp(this, 26);
        tl.rightMargin = Ui.dp(this, 48);
        root.addView(top, tl);

        // Centre: the tiles
        tilesRow = new LinearLayout(this);
        tilesRow.setOrientation(LinearLayout.HORIZONTAL);
        tilesRow.setGravity(Gravity.CENTER);
        tilesRow.setClipChildren(false);
        tilesRow.setClipToPadding(false);
        root.addView(tilesRow, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        return root;
    }

    private void buildTiles() {
        builtVersion = prefs.version();
        tilesRow.removeAllViews();

        float wDp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        float tileW = Math.min(340f, (wDp - 2 * 64 - 2 * 36) / 3f);
        tileW = Math.max(150f, tileW * prefs.tileScale());
        float tileH = tileW * 9f / 16f;

        String yt = firstInstalled(YOUTUBE_PKGS);
        addAppTile(0, yt, yt == null ? "YouTube" : null, 0xFFCC1F1F,
                "https://github.com/yuliskov/SmartTube/releases", tileW, tileH);
        addAppTile(1, installed(STREMIO_PKG) ? STREMIO_PKG : null, installed(STREMIO_PKG) ? null : "Stremio", 0xFF5B3FC4,
                "https://www.stremio.com/downloads", tileW, tileH);
        addAllAppsTile(2, tileW, tileH);
    }

    private void addAppTile(final int index, final String pkg, String fallbackLabel, int color,
                            final String installUrl, float wDp, float hDp) {
        PackageManager pm = getPackageManager();
        String label = fallbackLabel;
        Drawable banner = null, icon = null;
        Intent launch = null;
        if (pkg != null) {
            try {
                ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                label = String.valueOf(pm.getApplicationLabel(ai));
                launch = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (launch != null) {
                    try { banner = pm.getActivityBanner(launch); } catch (Exception ignored) {}
                }
                if (banner == null) banner = pm.getApplicationBanner(ai);
                if (launch == null) launch = pm.getLaunchIntentForPackage(pkg);
                icon = pm.getApplicationIcon(ai);
            } catch (PackageManager.NameNotFoundException ignored) {}
        }

        final Intent toLaunch = launch;
        View.OnClickListener click = new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (toLaunch != null) {
                    toLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                    DexAdapter.launch(MainActivity.this, toLaunch);
                } else {
                    Ui.start(MainActivity.this, new Intent(Intent.ACTION_VIEW, Uri.parse(installUrl)));
                }
            }
        };
        String sub = toLaunch == null ? "Neinstalat – apasă OK pentru descărcare" : null;
        addTile(index, label, sub, color, banner, icon, 0, wDp, hDp, click);
    }

    private void addAllAppsTile(int index, float wDp, float hDp) {
        View.OnClickListener click = new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.start(MainActivity.this, new Intent(MainActivity.this, AllAppsActivity.class));
            }
        };
        addTile(index, "Toate aplicațiile", null, 0xFF2A3342, null, null, R.drawable.ic_apps, wDp, hDp, click);
    }

    private void addTile(final int index, String label, String sub, int color, Drawable banner, Drawable icon,
                         int iconRes, float wDp, float hDp, View.OnClickListener click) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.setClipChildren(false);
        column.setClipToPadding(false);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
        int gap = Ui.dp(this, 18);
        cl.setMargins(gap, 0, gap, 0);

        final FrameLayout tile = new FrameLayout(this);
        final GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(Ui.dp(this, 14));
        tile.setBackground(bg);
        tile.setClipToOutline(true);
        int w = Ui.dp(this, wDp), hh = Ui.dp(this, hDp);

        if (banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            ImageView iv = new ImageView(this);
            if (icon != null) iv.setImageDrawable(icon); else if (iconRes != 0) iv.setImageResource(iconRes);
            int s = (int) (hh * 0.48f);
            tile.addView(iv, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        }

        // Focus outline drawn on top so it also shows over banners
        final View outline = new View(this);
        final GradientDrawable ob = new GradientDrawable();
        ob.setColor(Color.TRANSPARENT);
        ob.setCornerRadius(Ui.dp(this, 14));
        outline.setBackground(ob);
        tile.addView(outline, new FrameLayout.LayoutParams(-1, -1));

        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setOnClickListener(click);
        final TextView title = Ui.text(this, label, 17, Ui.TEXT_DIM, true);
        title.setGravity(Gravity.CENTER);
        tile.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                ob.setStroke(has ? Ui.dp(MainActivity.this, 4) : 0, Color.WHITE);
                v.animate().scaleX(has ? 1.08f : 1f).scaleY(has ? 1.08f : 1f)
                        .translationZ(has ? Ui.dp(MainActivity.this, 12) : 0).setDuration(150).start();
                title.setTextColor(has ? Color.WHITE : Ui.TEXT_DIM);
                title.animate().translationY(has ? Ui.dp(MainActivity.this, 8) : 0).setDuration(150).start();
                if (has) lastFocusIndex = index;
            }
        });
        column.addView(tile, new LinearLayout.LayoutParams(w, hh));

        LinearLayout.LayoutParams ttl = new LinearLayout.LayoutParams(w, -2);
        ttl.topMargin = Ui.dp(this, 14);
        column.addView(title, ttl);
        if (sub != null) {
            TextView st = Ui.text(this, sub, 12, Ui.TEXT_FAINT, false);
            st.setGravity(Gravity.CENTER);
            column.addView(st, new LinearLayout.LayoutParams(w, -2));
        }
        tilesRow.addView(column, cl);
        if (index == 0) firstTile = tile;
    }

    private void focusTile(int index) {
        if (tilesRow == null || tilesRow.getChildCount() == 0) return;
        int i = Math.max(0, Math.min(index, tilesRow.getChildCount() - 1));
        final View t = ((LinearLayout) tilesRow.getChildAt(i)).getChildAt(0);
        t.post(new Runnable() { @Override public void run() { t.requestFocus(); } });
    }

    // ----------------------------------------------------------------- helpers

    private boolean installed(String pkg) {
        try { getPackageManager().getApplicationInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private String firstInstalled(String[] pkgs) {
        for (String p : pkgs) if (installed(p)) return p;
        return null;
    }

    private void updateClock() {
        clock.setText(new SimpleDateFormat(prefs.clock24() ? "HH:mm" : "h:mm a", RO).format(new Date()));
    }
}
