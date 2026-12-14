package ro.ioan.s9tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/**
 * "Butoane telecomandă": press any button, see its code, give it an action.
 * Key capture happens in VoiceKeyService (it sees keys before the system,
 * including Home / Assist), which broadcasts what it learned.
 */
public class RemoteActivity extends Activity {

    static final String ACTION_LEARNED = "ro.ioan.s9tv.KEY_LEARNED";

    private Prefs prefs;
    private LinearLayout list;
    private TextView live, learnText;
    private View first;
    private boolean pickerOpen;

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int code = i.getIntExtra("code", 0);
            if (code == 0) return;
            if (ACTION_LEARNED.equals(i.getAction())) onLearned(code);
            else showLive(code);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Ui.dp(this, 40);
        root.setPadding(pad, Ui.dp(this, 28), pad, Ui.dp(this, 20));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, "🎛️", 48, Ui.TEXT, false));
        left.addView(Ui.text(this, "Butoane\ntelecomandă", 28, Ui.TEXT, true));
        TextView sub = Ui.text(this,
                "1. Apasă „Adaugă buton”\n2. Apasă butonul de pe telecomandă\n3. Alege ce să facă", 14, Ui.TEXT_DIM, false);
        sub.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 18));
        left.addView(sub);
        left.addView(Ui.text(this, "Ultimul buton apăsat:", 13, Ui.TEXT_FAINT, false));
        live = Ui.text(this, "—", 18, Ui.ACCENT, true);
        left.addView(live);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 0.35f));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 40));
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(0, -1, 0.65f));
        setContentView(root);

        IntentFilter f = new IntentFilter();
        f.addAction(ACTION_LEARNED);
        f.addAction(VoiceKeyService.ACTION_KEY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, 4 /* RECEIVER_NOT_EXPORTED */);
        else registerReceiver(rx, f);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.immersive(getWindow(), prefs.hideSystemBars());
        build();
        if (first != null) first.requestFocus();
    }

    @Override
    protected void onPause() {
        prefs.setLearnAny(false);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(rx); } catch (Exception ignored) {}
        super.onDestroy();
    }

    /** Fallback when the service is off: we still see ordinary keys here. */
    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            showLive(e.getKeyCode());
            if (prefs.learnAny() && !VoiceKeyService.isNavKey(e.getKeyCode())) {
                prefs.setLearnAny(false);
                onLearned(e.getKeyCode());
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private void showLive(int code) {
        String act = prefs.actionFor(code);
        live.setText(KeyActions.keyName(code) + (act != null ? "\n→ " + KeyActions.label(this, act) : ""));
    }

    // ------------------------------------------------------------------ list

    private void build() {
        list.removeAllViews();
        first = null;

        if (!ServiceState.on(this)) {
            LinearLayout warn = row("⚠️  Activează serviciul „S9 TV – Telecomandă”");
            warn.addView(Ui.text(this, "↗", 18, Ui.ACCENT, true));
            warn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.start(RemoteActivity.this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                }
            });
            TextView note = Ui.text(this,
                    "Fără serviciu nu pot fi prinse Home, microfonul și alte butoane speciale.", 13, Ui.TEXT_DIM, false);
            note.setPadding(Ui.dp(this, 10), 0, 0, Ui.dp(this, 10));
            list.addView(note);
        }

        LinearLayout add = row("➕  Adaugă / schimbă un buton");
        learnText = Ui.text(this, "OK", 16, Ui.TEXT_DIM, true);
        add.addView(learnText);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.setLearnAny(true);
                learnText.setText("Apasă acum butonul…");
            }
        });

        Map<Integer, String> map = prefs.keymap();
        TextView h = Ui.text(this, map.isEmpty() ? "NICIUN BUTON CONFIGURAT" : "BUTOANE CONFIGURATE", 13, Ui.ACCENT, true);
        h.setLetterSpacing(0.12f);
        h.setPadding(Ui.dp(this, 6), Ui.dp(this, 18), 0, Ui.dp(this, 6));
        list.addView(h);

        for (final Map.Entry<Integer, String> e : map.entrySet()) {
            LinearLayout r = row(KeyActions.keyName(e.getKey()));
            TextView v = Ui.text(this, KeyActions.label(this, e.getValue()) + "  ›", 15, Ui.TEXT_DIM, true);
            v.setGravity(Gravity.END);
            r.addView(v);
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { pickAction(e.getKey()); }
            });
            r.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View view) { confirmDelete(e.getKey()); return true; }
            });
        }

        TextView tip = Ui.text(this,
                "Implicit: Home trimis de telecomandă duce mereu acasă; SEARCH/ASSIST pornesc dictarea.\n"
                        + "OK pe un buton = schimbă acțiunea • Ține apăsat OK = șterge.",
                13, Ui.TEXT_FAINT, false);
        tip.setPadding(Ui.dp(this, 10), Ui.dp(this, 16), 0, 0);
        list.addView(tip);
    }

    private LinearLayout row(String title) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 16);
        r.setPadding(Ui.dp(this, 20), p, Ui.dp(this, 20), p);
        r.addView(Ui.text(this, title, 18, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        Ui.applyFocusStyle(r, 14, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 4);
        lp.bottomMargin = Ui.dp(this, 4);
        list.addView(r, lp);
        if (first == null) first = r;
        return r;
    }

    // --------------------------------------------------------------- dialogs

    private void onLearned(int code) {
        showLive(code);
        if (learnText != null) learnText.setText("OK");
        if (!pickerOpen) pickAction(code);
    }

    private void pickAction(final int code) {
        pickerOpen = true;
        String[] items = new String[KeyActions.LABELS.length + 1];
        System.arraycopy(KeyActions.LABELS, 0, items, 0, KeyActions.LABELS.length);
        items[items.length - 1] = "📱  Deschide o aplicație…";
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Ce face butonul " + KeyActions.keyName(code) + "?")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which < KeyActions.IDS.length) {
                            prefs.mapKey(code, KeyActions.IDS[which]);
                            build();
                        } else {
                            pickApp(code);
                        }
                    }
                })
                .setNegativeButton("Anulează", null)
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface d) { pickerOpen = false; }
                })
                .show();
    }

    private void pickApp(final int code) {
        final List<Apps.App> apps = Apps.load(this);
        String[] names = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) names[i] = apps.get(i).label;
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Alege aplicația")
                .setItems(names, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        prefs.mapKey(code, KeyActions.APP_PREFIX + apps.get(which).pkg);
                        build();
                    }
                })
                .setNegativeButton("Anulează", null)
                .show();
    }

    private void confirmDelete(final int code) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Șterg setarea pentru " + KeyActions.keyName(code) + "?")
                .setPositiveButton("Șterge", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { prefs.unmapKey(code); build(); }
                })
                .setNegativeButton("Anulează", null)
                .show();
    }
}
