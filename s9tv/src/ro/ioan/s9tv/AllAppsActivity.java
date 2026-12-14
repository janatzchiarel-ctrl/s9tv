package ro.ioan.s9tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Fire-OS style "Your apps": a grid of cards, OK opens, hold OK / MENU for options. */
public class AllAppsActivity extends Activity {

    private Prefs prefs;
    private LinearLayout grid;
    private ScrollView scroller;
    private String lastFocus;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 48);
        col.setPadding(side, Ui.dp(this, 26), side, 0);

        TextView title = Ui.text(this, "Aplicațiile tale", 26, Ui.TEXT, true);
        col.addView(title);
        TextView sub = Ui.text(this, "OK = deschide  •  Ține apăsat OK = opțiuni  •  Înapoi = acasă", 13, Ui.TEXT_FAINT, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        col.addView(sub);

        scroller = new ScrollView(this);
        scroller.setVerticalScrollBarEnabled(false);
        scroller.setClipChildren(false);
        scroller.setClipToPadding(false);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        grid.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 40));
        scroller.addView(grid, new FrameLayout.LayoutParams(-1, -2));
        col.addView(scroller, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(col);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui.immersive(getWindow(), prefs.hideSystemBars());
        build();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.immersive(getWindow(), prefs.hideSystemBars());
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            if (f != null) f.performLongClick();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    private void build() {
        grid.removeAllViews();
        List<Apps.App> apps = Apps.load(this);
        float scale = prefs.tileScale();
        float widthDp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        int cols = Math.max(3, (int) ((widthDp - 96 - 10) / (150 * scale + 18)));

        View first = null, restore = null;
        LinearLayout line = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % cols == 0) {
                line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setClipChildren(false);
                line.setClipToPadding(false);
                grid.addView(line, new LinearLayout.LayoutParams(-2, -2));
            }
            final Apps.App a = apps.get(i);
            LinearLayout c = Ui.card(this, a.icon, null, a.label, scale);
            c.setTag(a.pkg);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { DexAdapter.launch(AllAppsActivity.this, a.launchIntent()); }
            });
            c.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { options(a); return true; }
            });
            Ui.chainFocus(c, new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) lastFocus = a.pkg; }
            });
            line.addView(c);
            if (first == null) first = c;
            if (a.pkg.equals(lastFocus)) restore = c;
        }
        final View target = restore != null ? restore : first;
        if (target != null) target.post(new Runnable() { @Override public void run() { target.requestFocus(); } });
    }

    private void options(final Apps.App a) {
        String[] items = {"▶  Deschide", "ℹ️  Informații aplicație", "🗑️  Dezinstalează"};
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) DexAdapter.launch(AllAppsActivity.this, a.launchIntent());
                        else if (which == 1) Ui.start(AllAppsActivity.this, new Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
                        else Ui.start(AllAppsActivity.this, new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                    }
                })
                .setNegativeButton("Închide", null)
                .show();
    }
}
