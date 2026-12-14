package ro.ioan.s9tv;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Setările TV, în stilul ecranului principal (Acasa): fundal închis cu lumini colorate,
 * rânduri de sticlă, rândul selectat devine alb. În stânga, titlul și explicația rândului
 * selectat. Doar ce contează pe TV; restul rămâne în setările Android ale telefonului.
 */
public class SettingsActivity extends Activity {

    private static final int ORANGE = Color.rgb(255, 176, 32);
    private static final int INK = Color.rgb(24, 24, 40);
    private static final int GLASS = Color.argb(34, 255, 255, 255);
    private static final int DIM = Color.argb(160, 255, 255, 255);
    private static final Typeface TF_LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private static final Typeface TF_REG = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface TF_MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    /** DeX screen timeout choices (ms) – DeX setting timeout_dex, separate from the phone's. */
    private static final int[] TIMEOUTS = {600000, 1800000, 3600000, 7200000, 14400000};
    private static final String[] TIMEOUT_NAMES = {"10 minute", "30 de minute", "1 oră", "2 ore", "4 ore"};

    private Prefs prefs;
    private float s;                     // 1 at 1920 px wide, like HomeView
    private LinearLayout list;
    private ScrollView scroll;
    private TextView hintView;
    private Row first, micRow, lastKeyRow;

    private final BroadcastReceiver keySeen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { showLastKey(i.getIntExtra("code", 0)); }
    };

    private interface Value { String get(); }

    // ------------------------------------------------------------------ setup

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        s = Math.max(0.5f, getResources().getDisplayMetrics().widthPixels / 1920f);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackground(new Backdrop());
        root.setPadding(px(120), 0, px(96), 0);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setGravity(Gravity.CENTER_VERTICAL);
        TextView kicker = text("S9 TV", 24, ORANGE, TF_MED);
        kicker.setLetterSpacing(0.25f);
        left.addView(kicker);
        TextView title = text("Setări", 96, Color.WHITE, TF_MED);
        title.setShadowLayer(px(24), 0, 0, Color.argb(120, 255, 255, 255));
        left.addView(title);
        hintView = text("", 30, DIM, TF_LIGHT);
        hintView.setPadding(0, px(18), px(60), 0);
        hintView.setLineSpacing(px(6), 1f);
        left.addView(hintView);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 0.40f));

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.setFadingEdgeLength(px(80));
        scroll.setVerticalFadingEdgeEnabled(true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(px(40), px(90), px(40), px(120));
        list.setClipToPadding(false);
        list.setClipChildren(false);
        scroll.setClipChildren(false);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(0, -1, 0.60f));

        setContentView(root);
        build();

        IntentFilter f = new IntentFilter(VoiceKeyService.ACTION_KEY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(keySeen, f, 4 /* RECEIVER_NOT_EXPORTED */);
        else registerReceiver(keySeen, f);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Ui.immersive(getWindow(), true);
        View keep = getCurrentFocus();
        int idx = keep == null ? -1 : list.indexOfChild(keep);
        build();
        View target = idx >= 0 && idx < list.getChildCount() ? list.getChildAt(idx) : first;
        if (target != null) target.requestFocus();
    }

    @Override
    protected void onDestroy() {
        try { unregisterReceiver(keySeen); } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        build();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            prefs.setLastKey(e.getKeyCode());
            showLastKey(e.getKeyCode());
            if (prefs.learnMic() && !VoiceKeyService.isNavKey(e.getKeyCode())) {
                prefs.setMicKey(e.getKeyCode());
                prefs.setLearnMic(false);
                if (micRow != null) micRow.value.setText(micKeyLabel());
                Toast.makeText(this, "Buton salvat: " + KeyEvent.keyCodeToString(e.getKeyCode()),
                        Toast.LENGTH_LONG).show();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- content

    private void build() {
        list.removeAllViews();
        first = null;

        header("Imagine și sunet");
        choice("Stinge ecranul TV după", "Cât timp fără nicio apăsare pe telecomandă până se stinge TV-ul. "
                + "Un film care rulează ține ecranul aprins. Telefonul își păstrează setarea lui.",
                new Value() { public String get() { return timeoutName(); } },
                new Runnable() { public void run() { nextTimeout(); } });
        link("Rezoluție și afișaj", "Setările Samsung DeX: rezoluția ecranului TV și mărimea textului.",
                new Intent().setComponent(new ComponentName("com.sec.android.app.desktoplauncher",
                        "com.android.launcher3.settings.DesktopSettingsActivity")));
        link("Sunet", "Volum și sunete de sistem. Sunetul merge automat pe HDMI.",
                new Intent(Settings.ACTION_SOUND_SETTINGS));

        header("Telecomandă");
        Row rr = row("Butoane telecomandă", "Dă oricărui buton o acțiune: Home, Înapoi, media, "
                + "volum, dictare sau o aplicație.", "›");
        rr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.start(SettingsActivity.this, new Intent(SettingsActivity.this, RemoteActivity.class));
            }
        });
        micRow = row("Butonul de microfon", "OK, apoi apasă butonul de microfon al telecomenzii. "
                + "Ține OK apăsat ca să revii la automat.", micKeyLabel());
        micRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.setLearnMic(true);
                micRow.value.setText("Apasă butonul…");
            }
        });
        micRow.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                prefs.setMicKey(0);
                prefs.setLearnMic(false);
                micRow.value.setText(micKeyLabel());
                return true;
            }
        });
        choice("Limba dictării", "Limba în care vorbești la butonul de microfon.",
                new Value() { public String get() { return Prefs.LANG_NAMES[prefs.voiceLangIndex()]; } },
                new Runnable() { public void run() { prefs.cycleVoiceLang(); } });
        // Enter from an accessibility service exists only from Android 11 (ACTION_IME_ENTER).
        if (Build.VERSION.SDK_INT >= 30) choice("Caută imediat după dictare", "Da: după ce ai vorbit, apasă singur Enter, ca să caute direct.",
                new Value() { public String get() { return prefs.autoEnter() ? "Da" : "Nu"; } },
                new Runnable() { public void run() { prefs.setAutoEnter(!prefs.autoEnter()); } });
        lastKeyRow = row("Ultima tastă apăsată", "Test: apasă orice buton al telecomenzii și vezi aici ce cod trimite.",
                "apasă un buton");
        if (prefs.lastKey() != 0) showLastKey(prefs.lastKey());
        testField();

        header("Rețea");
        link("Wi-Fi", "Rețeaua wireless.", new Intent(Settings.ACTION_WIFI_SETTINGS));
        link("Bluetooth", "Telecomenzi, căști și boxe Bluetooth.", new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));

        header("Stare");
        final boolean svc = ServiceState.on(this);
        Row r1 = row("Serviciul S9 TV", svc
                ? "Primește tastele telecomenzii și pornește ecranul TV când conectezi HDMI."
                : "Oprit: Home, microfonul și pornirea automată pe TV nu merg. OK, apoi activează "
                + "„S9 TV” la Aplicații instalate.", svc ? "Activ" : "Oprit – OK");
        r1.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.start(SettingsActivity.this, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });
        final boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        Row r2 = row("Microfon", mic ? "S9 TV poate asculta pentru dictare."
                : "Fără permisiune nu merge dictarea. OK ca s-o acorzi.", mic ? "Permis" : "Lipsește – OK");
        r2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
            }
        });
        final boolean kb = DexAdapter.tvKeyboardActive(this);
        Row r3 = row("Tastatura TV", kb ? "LeanKey apare singură în câmpurile de text și se folosește cu săgețile."
                : "Pe TV e altă tastatură. OK ca să pui LeanKey.", kb ? "LeanKey" : "Alta – OK");
        r3.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                DexAdapter.tvKeyboard(SettingsActivity.this, true);
                build();
            }
        });
        info("Baterie", "Încărcarea se oprește la 85% și repornește sub 80%, ca bateria să țină mult "
                + "cât stă mereu în priză.", battery());
        String ver = "?";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            ver = pi.versionName;
        } catch (Exception ignored) {}
        info("Despre", Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + ".",
                "S9 TV " + ver);

        header("Avansat");
        link("Aplicații instalate", "Oprește, golește sau dezinstalează aplicații.",
                new Intent(Settings.ACTION_APPLICATION_SETTINGS));
        link("Toate setările Android", "Setările complete ale telefonului.", new Intent(Settings.ACTION_SETTINGS));
    }

    private String timeoutName() {
        int ms = DexAdapter.dexTimeout(this);
        for (int i = 0; i < TIMEOUTS.length; i++) if (TIMEOUTS[i] == ms) return TIMEOUT_NAMES[i];
        return ms <= 0 ? "?" : (ms / 60000) + " min";
    }

    private void nextTimeout() {
        int ms = DexAdapter.dexTimeout(this), next = TIMEOUTS[0];
        for (int i = 0; i < TIMEOUTS.length; i++) {
            if (TIMEOUTS[i] > ms) { next = TIMEOUTS[i]; break; }
        }
        if (!DexAdapter.setDexTimeout(this, next))
            Toast.makeText(this, "Samsung DeX nu a acceptat setarea", Toast.LENGTH_SHORT).show();
    }

    private String battery() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (b == null) return "?";
        int pct = Math.round(100f * b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
                / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)));
        int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        boolean plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        String what = st == BatteryManager.BATTERY_STATUS_CHARGING ? "se încarcă"
                : plugged ? "în priză, pauză" : "pe baterie";
        return pct + "% · " + what;
    }

    private String micKeyLabel() {
        int k = prefs.micKey();
        return k == 0 ? "Automat" : KeyEvent.keyCodeToString(k).replace("KEYCODE_", "");
    }

    private void showLastKey(int code) {
        if (lastKeyRow != null && code != 0)
            lastKeyRow.value.setText(KeyEvent.keyCodeToString(code).replace("KEYCODE_", "") + " (" + code + ")");
    }

    // ------------------------------------------------------------------ views

    private int px(float v) { return Math.round(v * s); }

    private TextView text(String t, float size, int color, Typeface tf) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * s);
        tv.setTextColor(color);
        tv.setTypeface(tf);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private void header(String t) {
        TextView tv = text(t.toUpperCase(), 22, ORANGE, TF_MED);
        tv.setLetterSpacing(0.2f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(list.getChildCount() == 0 ? 0 : 44);
        lp.bottomMargin = px(14);
        lp.leftMargin = px(8);
        list.addView(tv, lp);
    }

    /** A glass row: title left, value right; white with dark text while selected. */
    private final class Row extends LinearLayout {
        final TextView title, value;
        final String hint;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();

        Row(String t, String hint, String v) {
            super(SettingsActivity.this);
            this.hint = hint;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(px(34), px(26), px(34), px(26));
            fill.setColor(GLASS);
            setWillNotDraw(false);
            setDefaultFocusHighlightEnabled(false);
            setFocusable(true);
            setClickable(true);
            title = text(t, 30, Color.WHITE, TF_REG);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            addView(title, new LayoutParams(0, -2, 1));
            value = text(v, 26, DIM, TF_MED);
            value.setSingleLine(true);
            value.setPadding(px(24), 0, 0, 0);
            addView(value);
            setOnFocusChangeListener(new OnFocusChangeListener() {
                @Override public void onFocusChange(View view, boolean has) { focus(has); }
            });
        }

        void focus(boolean has) {
            fill.setColor(has ? Color.WHITE : GLASS);
            invalidate();
            title.setTextColor(has ? INK : Color.WHITE);
            title.setTypeface(has ? TF_MED : TF_REG);
            value.setTextColor(has ? Color.argb(200, 24, 24, 40) : DIM);
            animate().scaleX(has ? 1.03f : 1f).scaleY(has ? 1.03f : 1f)
                    .translationZ(has ? px(14) : 0).setDuration(150).start();
            if (has) hintView.setText(hint);
        }

        @Override protected void onDraw(Canvas c) {
            box.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(box, px(22), px(22), fill);
        }
    }

    private Row row(String title, String hint, String value) {
        Row r = new Row(title, hint, value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(7);
        lp.bottomMargin = px(7);
        list.addView(r, lp);
        if (first == null) first = r;
        return r;
    }

    private void choice(String title, String hint, final Value value, final Runnable change) {
        final Row r = row(title, hint, value.get() + "  ›");
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                change.run();
                r.value.setText(value.get() + "  ›");
            }
        });
    }

    private void link(String title, String hint, final Intent intent) {
        Row r = row(title, hint, "›");
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { Ui.start(SettingsActivity.this, intent); }
        });
    }

    private void info(String title, String hint, String value) {
        row(title, hint, value);
    }

    /** Text field to try dictation and the TV keyboard. */
    private void testField() {
        final EditText test = new EditText(this);
        test.setHint("Câmp de test: tastatură și dictare");
        test.setTextColor(Color.WHITE);
        test.setHintTextColor(Color.argb(110, 255, 255, 255));
        test.setTextSize(TypedValue.COMPLEX_UNIT_PX, 28 * s);
        test.setTypeface(TF_REG);
        test.setSingleLine(true);
        test.setPadding(px(34), px(26), px(34), px(26));
        final GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(px(22));
        bg.setColor(GLASS);
        test.setBackground(bg);
        test.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) {
                bg.setColor(has ? Color.argb(70, 255, 255, 255) : GLASS);
                bg.setStroke(has ? px(3) : 0, Color.WHITE);
                if (has) hintView.setText("Selectează câmpul: apare tastatura TV. Apasă butonul de "
                        + "microfon ca să încerci dictarea.");
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = px(7);
        lp.bottomMargin = px(7);
        list.addView(test, lp);
    }

    /** The home screen background: near black with soft red, purple and blue lights. */
    private final class Backdrop extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            c.drawColor(Color.rgb(8, 8, 16));
            glow(c, w * 0.78f, h * 0.10f, w * 0.60f, Color.rgb(170, 20, 40), 150);
            glow(c, w * 0.62f, h * 0.45f, w * 0.32f, Color.rgb(120, 10, 60), 80);
            glow(c, w * 0.08f, h * 0.95f, w * 0.45f, Color.rgb(20, 30, 150), 110);
            glow(c, w * 0.50f, h * 1.10f, w * 0.50f, Color.rgb(60, 20, 120), 80);
        }

        private void glow(Canvas c, float x, float y, float r, int rgb, int a) {
            p.setShader(new RadialGradient(x, y, r,
                    Color.argb(a, Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                    Color.argb(0, Color.red(rgb), Color.green(rgb), Color.blue(rgb)), Shader.TileMode.CLAMP));
            c.drawCircle(x, y, r, p);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
