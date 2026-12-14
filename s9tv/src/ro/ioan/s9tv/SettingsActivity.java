package ro.ioan.s9tv;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.widget.EditText;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** TV-style settings: one big focusable row per option, values change with OK. */
public class SettingsActivity extends Activity {

    private Prefs prefs;
    private LinearLayout list;
    private View first;
    private TextView lastKeyView, micKeyView;

    private final BroadcastReceiver keySeen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showLastKey(i.getIntExtra("code", 0)); }
    };

    private interface Value { String get(); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        int pad = Ui.dp(this, 40);
        root.setPadding(pad, Ui.dp(this, 28), pad, Ui.dp(this, 20));

        // Left panel: big title, like Android TV settings
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, "⚙️", 48, Ui.TEXT, false));
        left.addView(Ui.text(this, "Setări TV", 30, Ui.TEXT, true));
        TextView sub = Ui.text(this, "Folosește săgețile și OK.\nÎnapoi pentru ieșire.", 14, Ui.TEXT_DIM, false);
        sub.setPadding(0, Ui.dp(this, 10), 0, 0);
        left.addView(sub);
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
        build();

        IntentFilter f = new IntentFilter(VoiceKeyService.ACTION_KEY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(keySeen, f, 4 /* RECEIVER_NOT_EXPORTED */);
        else registerReceiver(keySeen, f);
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(keySeen); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            prefs.setLastKey(e.getKeyCode());
            showLastKey(e.getKeyCode());
            if (prefs.learnMic() && !VoiceKeyService.isNavKey(e.getKeyCode())) {
                prefs.setMicKey(e.getKeyCode());
                prefs.setLearnMic(false);
                if (micKeyView != null) micKeyView.setText(micKeyLabel() + "  ›");
                android.widget.Toast.makeText(this, "Buton salvat: " + KeyEvent.keyCodeToString(e.getKeyCode()),
                        android.widget.Toast.LENGTH_LONG).show();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    private void showLastKey(int code) {
        if (lastKeyView != null && code != 0) lastKeyView.setText(KeyEvent.keyCodeToString(code) + " (" + code + ")");
    }

    private String micKeyLabel() {
        int k = prefs.micKey();
        return k == 0 ? "Automat (SEARCH / ASSIST)" : KeyEvent.keyCodeToString(k);
    }

    private boolean voiceServiceOn() { return ServiceState.on(this); }

    private boolean micGranted() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui.immersive(getWindow(), prefs.hideSystemBars());
        View keep = getCurrentFocus();
        int idx = keep == null ? -1 : list.indexOfChild(keep);
        build();
        View target = idx >= 0 && idx < list.getChildCount() ? list.getChildAt(idx) : first;
        if (target != null) target.requestFocus();
    }

    private void build() {
        list.removeAllViews();
        first = null;

        header("Interfață");
        toggle("Mărimea dalelor / cardurilor", new Value() { public String get() {
            switch (prefs.tileSize()) {
                case Prefs.SIZE_SMALL: return "Mici";
                case Prefs.SIZE_LARGE: return "Mari";
                default: return "Medii";
            }
        } }, new Runnable() { public void run() { prefs.setTileSize((prefs.tileSize() + 1) % 3); } });

        toggle("Format oră", new Value() { public String get() { return prefs.clock24() ? "24 de ore" : "12 ore"; } },
                new Runnable() { public void run() { prefs.setClock24(!prefs.clock24()); } });

        toggle("Ține ecranul aprins", new Value() { public String get() { return prefs.keepScreenOn() ? "Da" : "Nu"; } },
                new Runnable() { public void run() {
                    prefs.setKeepScreenOn(!prefs.keepScreenOn());
                    if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                } });

        toggle("Ascunde barele sistemului", new Value() { public String get() { return prefs.hideSystemBars() ? "Da" : "Nu"; } },
                new Runnable() { public void run() {
                    prefs.setHideSystemBars(!prefs.hideSystemBars());
                    Ui.immersive(getWindow(), prefs.hideSystemBars());
                } });


        header("Telecomandă");
        LinearLayout rr = row("🎛️  Butoane telecomandă (Home, media, aplicații…)");
        rr.addView(Ui.text(this, "›", 18, Ui.TEXT_DIM, false));
        rr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Ui.start(SettingsActivity.this, new Intent(SettingsActivity.this, RemoteActivity.class)); }
        });

        header("Microfon telecomandă (dictare)");
        final boolean svc = voiceServiceOn();
        LinearLayout r1 = row("1. Serviciu telecomandă + dictare");
        r1.addView(Ui.text(this, (svc ? "Activ ✅" : "Inactiv – apasă OK") + "  ↗", 16, svc ? Ui.TEXT_DIM : Ui.ACCENT, true));
        r1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.start(SettingsActivity.this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                android.widget.Toast.makeText(SettingsActivity.this,
                        "Caută „S9 TV – Telecomandă (butoane + dictare)” la Installed apps / Aplicații instalate și activează-l",
                        android.widget.Toast.LENGTH_LONG).show();
            }
        });

        final boolean mic = micGranted();
        LinearLayout r2 = row("2. Permisiune microfon");
        r2.addView(Ui.text(this, mic ? "Acordată ✅" : "Lipsește – apasă OK", 16, mic ? Ui.TEXT_DIM : Ui.ACCENT, true));
        r2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!micGranted()) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            }
        });

        LinearLayout r3 = row("3. Oprește Bixby / asistentul implicit");
        r3.addView(Ui.text(this, "↗", 18, Ui.TEXT_DIM, false));
        r3.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.start(SettingsActivity.this, new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                android.widget.Toast.makeText(SettingsActivity.this,
                        "Asistent digital / Digital assistant app → Niciunul / None",
                        android.widget.Toast.LENGTH_LONG).show();
            }
        });

        toggle("Limba dictării", new Value() { public String get() { return Prefs.LANG_NAMES[prefs.voiceLangIndex()]; } },
                new Runnable() { public void run() { prefs.cycleVoiceLang(); } });

        toggle("Apasă Enter după dictare (căutare directă)", new Value() { public String get() {
                    return prefs.autoEnter() ? "Da" : "Nu"; } },
                new Runnable() { public void run() { prefs.setAutoEnter(!prefs.autoEnter()); } });

        LinearLayout r4 = row("Butonul de microfon");
        micKeyView = Ui.text(this, micKeyLabel() + "  ›", 16, Ui.TEXT_DIM, true);
        r4.addView(micKeyView);
        r4.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.setLearnMic(true);
                micKeyView.setText("Apasă acum butonul de microfon…");
            }
        });
        r4.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                prefs.setMicKey(0); prefs.setLearnMic(false);
                micKeyView.setText(micKeyLabel() + "  ›");
                return true;
            }
        });

        LinearLayout r5 = row("Test telecomandă – ultima tastă");
        lastKeyView = Ui.text(this, "apasă orice buton", 16, Ui.TEXT_DIM, true);
        r5.addView(lastKeyView);
        if (prefs.lastKey() != 0) showLastKey(prefs.lastKey());

        EditText test = new EditText(this);
        test.setHint("Câmp de test: selectează-l și apasă butonul de microfon");
        test.setTextColor(Ui.TEXT);
        test.setHintTextColor(Ui.TEXT_FAINT);
        test.setTextSize(18);
        test.setSingleLine(false);
        int tp = Ui.dp(this, 16);
        test.setPadding(Ui.dp(this, 20), tp, Ui.dp(this, 20), tp);
        Ui.applyFocusStyle(test, 14, false);
        test.setFocusableInTouchMode(true);
        test.setClickable(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = Ui.dp(this, 4);
        list.addView(test, tl);

        header("Sistem");
        link("📶  Wi-Fi", new Intent(Settings.ACTION_WIFI_SETTINGS));
        link("🎮  Bluetooth și telecomandă", new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
        link("🖥️  Afișaj", new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        link("🔊  Sunet", new Intent(Settings.ACTION_SOUND_SETTINGS));
        link("🔋  Baterie (activează Protect battery)", new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
        link("🌙  Screensaver", new Intent(Settings.ACTION_DREAM_SETTINGS));
        link("🕒  Dată și oră", new Intent(Settings.ACTION_DATE_SETTINGS));
        link("📦  Aplicații", new Intent(Settings.ACTION_APPLICATION_SETTINGS));
        link("🏠  Alege launcher-ul implicit", new Intent(Settings.ACTION_HOME_SETTINGS));
        link("🔧  Toate setările Android", new Intent(Settings.ACTION_SETTINGS));

        header("Despre");
        String ver = "?";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            ver = pi.versionName;
        } catch (Exception ignored) {}
        info("S9 TV " + ver, Build.MANUFACTURER + " " + Build.MODEL + " • Android " + Build.VERSION.RELEASE);
    }

    private void header(String t) {
        TextView tv = Ui.text(this, t.toUpperCase(), 13, Ui.ACCENT, true);
        tv.setLetterSpacing(0.12f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, list.getChildCount() == 0 ? 0 : 20);
        lp.bottomMargin = Ui.dp(this, 6);
        lp.leftMargin = Ui.dp(this, 6);
        list.addView(tv, lp);
    }

    private LinearLayout row(String title) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 16);
        r.setPadding(Ui.dp(this, 20), p, Ui.dp(this, 20), p);
        TextView t = Ui.text(this, title, 18, Ui.TEXT, false);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Ui.applyFocusStyle(r, 14, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(this, 4);
        lp.bottomMargin = Ui.dp(this, 4);
        list.addView(r, lp);
        if (first == null) first = r;
        return r;
    }

    private void toggle(String title, final Value value, final Runnable change) {
        LinearLayout r = row(title);
        final TextView v = Ui.text(this, value.get() + "  ›", 16, Ui.TEXT_DIM, true);
        r.addView(v);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                change.run();
                v.setText(value.get() + "  ›");
            }
        });
    }

    private void link(String title, final Intent intent) {
        LinearLayout r = row(title);
        r.addView(Ui.text(this, "↗", 18, Ui.TEXT_DIM, false));
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { Ui.start(SettingsActivity.this, intent); }
        });
    }

    private void info(String title, String detail) {
        LinearLayout r = row(title);
        TextView d = Ui.text(this, detail, 14, Ui.TEXT_DIM, false);
        d.setGravity(Gravity.END);
        r.addView(d);
    }
}
