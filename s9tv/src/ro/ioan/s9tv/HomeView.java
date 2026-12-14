package ro.ioan.s9tv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The whole home screen, drawn by hand: cheap on a Fire Stick and no layout files needed. */
public class HomeView extends View {
    /** Apps shown in the dock, in order. Anything not installed is skipped. */
    private static final String[] DOCK_PACKAGES = {
        "com.stremio.one", "org.smarttube.stable", "org.smarttube.beta", "org.xbmc.kodi",
        "com.android.chrome", "com.esaba.downloader" };

    /** Android 5.x boxes and projectors have little memory: no blurred backdrops, no fade-in layer. */
    private static final boolean LITE = android.os.Build.VERSION.SDK_INT < 23;

    /** Shadows go through RenderScript blur in the system renderer, which crashes on the XGIMI H1 (Android 5.1). */
    private static void shadowLayer(Paint p, float radius, float dx, float dy, int color) {
        if (LITE) return;
        p.setShadowLayer(radius, dx, dy, color);
    }

    /** Vendor apps that are not shown in "All apps" (they still exist; this only keeps the list clean). */
    private static final String[] HIDDEN_PREFIXES = {
        "com.xgimi.", "com.xgimiui.", "com.hunantv.", "com.gitvjimi.", "hk.reco.", "com.kuyun.",
        "com.jd.", "com.mstar.", "mstar.", "com.mediatek.", "com.loostone.", "com.waxrain.",
        "com.svox.", "com.sohu.", "com.dinhlap.", "de.szalkowski.", "r.vavy." };
    /** Exceptions to the list above that are useful. */
    private static final String[] SHOWN_ANYWAY = { "com.xgimi.filemanager", "com.android.newsettings" };

    private static boolean hiddenApp(String pkg) {
        for (String s : SHOWN_ANYWAY) if (pkg.equals(s)) return false;
        for (String p : HIDDEN_PREFIXES) if (pkg.startsWith(p)) return true;
        return false;
    }

    /** SmartTube comes as "stable" or "beta"; whichever is installed. */
    private String ytPackage() {
        try {
            ctx.getPackageManager().getPackageInfo("org.smarttube.stable", 0);
            return "org.smarttube.stable";
        } catch (PackageManager.NameNotFoundException e) {
            return "org.smarttube.beta";
        }
    }

    private static class Item {
        String label;
        Drawable icon;
        String pkg;
        int back = Color.WHITE;   // selection backing; dark for light icons
        Intent intent;       // null = the "all apps" button
    }

    private static class Poster {
        String title;
        String imageUri;
        Intent intent;
        float progress;
        long engaged;
        int action;          // 1 = the "sign in to Stremio" card
        boolean wide;        // 16:9 thumbnail instead of a portrait poster
        Bitmap bitmap;
        Bitmap blur;         // smooth blur of the poster, the fallback background
        String backdropUri;  // wide background picture, fetched when the card is focused
        volatile Bitmap backdrop;
        volatile boolean backdropLoading;
    }

    /** One horizontal row of cards: Stremio's "continue watching", or what another app publishes. */
    private static class Row {
        String name;
        String pkg;          // shown only while this dock app is selected
        boolean wide;
        int idx;
        final List<Poster> items = new ArrayList<Poster>();
    }

    /** What is faded in behind everything: the title's backdrop picture, or a smooth blur of its poster. */
    private static class Layer {
        Bitmap bmp;
        boolean sharp;       // true = a real 16:9 backdrop, drawn as it is
        float alpha;
    }

    private Layer layA, layB;
    private Bitmap layerSource;
    private float scrollPos;
    private boolean scrollSnap = true;
    private Paint fadeLeft, fadeRight, scrimLeft, scrimBottom;
    private final Paint blurPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    private float fade(float cur, float target) {
        return ease(cur, target, 6f, 0.01f);      // a slow, soft cross-fade
    }

    private void drawBlur(Canvas c, float w, float h) {
        if (LITE) return;                      // no large backdrops on a device with ~100 MB free
        Poster po = (!showAll && zone == 1 && !posters.isEmpty()) ? posters.get(posterIdx) : null;
        Bitmap want = null;
        boolean sharp = false;
        if (po != null) {
            ensureBackdrop(po);
            if (po.backdrop != null) {
                want = po.backdrop;
                sharp = true;
            } else {
                want = po.blur;
            }
        }
        if (layA == null || layerSource != want) {
            layB = layA;
            layerSource = want;
            layA = new Layer();
            layA.bmp = want;
            layA.sharp = sharp;
            pruneBackdrops();
        }
        layA.alpha = fade(layA.alpha, layA.bmp != null ? 1f : 0f);
        if (layB != null) {
            layB.alpha = fade(layB.alpha, 0f);
            if (layB.alpha <= 0.01f) layB = null;
        }
        boolean any = false;
        for (Layer l : new Layer[] { layB, layA }) {
            if (l == null || l.bmp == null || l.alpha <= 0.01f) continue;
            any = true;
            int bw = l.bmp.getWidth(), bh = l.bmp.getHeight();
            float da = w / h, sa = bw / (float) bh;
            Rect src = sa > da
                    ? new Rect((int) ((bw - bh * da) / 2), 0, (int) ((bw + bh * da) / 2), bh)
                    : new Rect(0, (int) ((bh - bw / da) / 2), bw, (int) ((bh + bw / da) / 2));
            blurPaint.setAlpha((int) ((l.sharp ? 235 : 215) * l.alpha));
            c.drawBitmap(l.bmp, src, new Rect(0, 0, (int) w, (int) h), blurPaint);
        }
        if (any && scrimLeft != null) {       // keep the left-hand text and the dock readable
            c.drawColor(Color.argb(70, 4, 4, 12));
            c.drawRect(0, 0, w, h, scrimLeft);
            c.drawRect(0, 0, w, h, scrimBottom);
        }
    }

    /** Fetches the wide backdrop of the focused title in the background; until it arrives the blur is shown. */
    private void ensureBackdrop(final Poster po) {
        if (po.backdropUri == null || po.backdrop != null || po.backdropLoading) return;
        po.backdropLoading = true;
        new Thread(new Runnable() {
            public void run() {
                Bitmap b = null;
                try {
                    b = decodeTo(po.backdropUri, 1280);
                } catch (Exception ignored) {
                }
                po.backdrop = b;
                if (b == null) po.backdropUri = null;       // none for this title: stay on the blur
                po.backdropLoading = false;
                postInvalidate();
            }
        }, "acasa-backdrop").start();
    }

    /** Only the focused title and its neighbours keep a large backdrop in memory. */
    private void pruneBackdrops() {
        Poster keepA = posters.isEmpty() ? null : posters.get(Math.min(posterIdx, posters.size() - 1));
        for (Row row : allRows) {
            for (int i = 0; i < row.items.size(); i++) {
                Poster q = row.items.get(i);
                if (q.backdrop == null) continue;
                boolean near = row.items == posters && Math.abs(i - posterIdx) <= 1;
                if (!near && q != keepA) {
                    q.backdrop = null;
                    q.backdropLoading = false;
                    if (q.backdropUri == null) continue;
                }
            }
        }
    }

    /** A smooth, strong blur of a small copy: scaling up a heavily reduced image is what looked pixelated. */
    private static Bitmap blurred(Bitmap src) {
        int bw = 192, bh = Math.max(24, 192 * src.getHeight() / src.getWidth());
        Bitmap t = Bitmap.createScaledBitmap(src, bw, bh, true).copy(Bitmap.Config.ARGB_8888, true);
        int[] px = new int[bw * bh];
        t.getPixels(px, 0, bw, 0, 0, bw, bh);
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, bw, bh, 9, true);
            boxBlur(px, bw, bh, 9, false);
        }
        t.setPixels(px, 0, bw, 0, 0, bw, bh);
        return t;
    }

    private static void boxBlur(int[] p, int w, int h, int r, boolean horizontal) {
        int len = horizontal ? w : h, lines = horizontal ? h : w;
        int[] line = new int[len];
        for (int l = 0; l < lines; l++) {
            for (int i = 0; i < len; i++) {
                int a = 0, g = 0, b = 0, rr = 0;
                for (int k = -r; k <= r; k++) {
                    int j = Math.min(len - 1, Math.max(0, i + k));
                    int c = horizontal ? p[l * w + j] : p[j * w + l];
                    rr += (c >> 16) & 255;
                    g += (c >> 8) & 255;
                    b += c & 255;
                    a++;
                }
                line[i] = 0xFF000000 | ((rr / a) << 16) | ((g / a) << 8) | (b / a);
            }
            for (int i = 0; i < len; i++) {
                if (horizontal) p[l * w + i] = line[i];
                else p[i * w + l] = line[i];
            }
        }
    }

    /** Shows only the rows that belong to the app selected in the dock. */
    private void refreshShown() {
        String pkg = dockIdx < dock.size() ? dock.get(dockIdx).pkg : null;
        rows.clear();
        for (Row row : allRows) if (row.pkg != null && row.pkg.equals(pkg)) rows.add(row);
        rowIdx = 0;
        scrollSnap = true;
        rowT = LITE ? 1f : 0f;
        if (rows.isEmpty()) {
            posters = new ArrayList<Poster>();
            posterIdx = 0;
            zone = 0;
        } else {
            posters = rows.get(0).items;
            Row first = rows.get(0);
            // land on the first title, not on the Search card in front of it
            posterIdx = first.idx > 0 ? Math.min(first.idx, posters.size() - 1)
                    : (posters.size() > 1 && posters.get(0).action == 2 ? 1 : 0);
        }
        posterT = new float[posters.size()];
        invalidate();
    }

    private void selectRow(int i) {
        scrollSnap = true;
        rowT = LITE ? 1f : 0f;
        if (rows.isEmpty()) return;
        rows.get(rowIdx).idx = posterIdx;
        rowIdx = Math.max(0, Math.min(rows.size() - 1, i));
        Row row = rows.get(rowIdx);
        posters = row.items;
        posterIdx = Math.min(row.idx, Math.max(0, posters.size() - 1));
        posterT = new float[posters.size()];
    }

    private android.content.SharedPreferences prefs() {
        return ctx.getSharedPreferences("acasa", Context.MODE_PRIVATE);
    }

    // ---- Stremio account -----------------------------------------------------------------

    /** The user types the e-mail and password into this dialog; only the session key is kept. */
    private void showLogin() {
        final android.app.Activity a = (android.app.Activity) ctx;
        final android.widget.EditText email = new android.widget.EditText(a);
        email.setHint("Stremio e-mail");
        email.setSingleLine(true);
        email.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        final android.widget.EditText pass = new android.widget.EditText(a);
        pass.setHint("Password");
        pass.setSingleLine(true);
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        android.widget.LinearLayout box = new android.widget.LinearLayout(a);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(48, 24, 48, 0);
        box.addView(email);
        box.addView(pass);
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(a)
                .setTitle("Sign in to Stremio")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();
        final Runnable go = new Runnable() {
            public void run() {
                final String e = email.getText().toString().trim();
                final String pw = pass.getText().toString();
                dialog.dismiss();
                new Thread(new Runnable() {
                    public void run() {
                        try {
                            String k = StremioApi.login(e, pw);
                            prefs().edit().putString("authKey", k).apply();
                            toast("Signed in");
                            loadPosters();
                        } catch (StremioApi.AuthException x) {
                            toast("Sign-in failed: " + x.getMessage());
                        } catch (Exception x) {
                            toast("Could not reach Stremio");
                        }
                    }
                }).start();
            }
        };
        email.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            public boolean onEditorAction(android.widget.TextView v, int actionId, KeyEvent e) {
                pass.requestFocus();                        // Next moves on to the password
                return true;
            }
        });
        pass.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            public boolean onEditorAction(android.widget.TextView v, int actionId, KeyEvent e) {
                go.run();                                   // Done signs in
                return true;
            }
        });
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) { hideKeyboard(email); }
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        email.requestFocus();
        email.postDelayed(new Runnable() {
            public void run() {
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                        ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(email, 0);
            }
        }, 200);
    }

    /** Opens the keyboard at once; Search/Next/Enter on the keyboard runs the search, no extra button to reach. */
    private void showSearch(final boolean youtube) {
        final android.app.Activity a = (android.app.Activity) ctx;
        final android.widget.EditText q = new android.widget.EditText(a);
        q.setHint(youtube ? "Video or channel" : "Movie or series");
        q.setSingleLine(true);
        q.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        android.widget.LinearLayout box = new android.widget.LinearLayout(a);
        box.setPadding(48, 24, 48, 0);
        box.addView(q, new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
        final android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(a)
                .setTitle(youtube ? "Search YouTube" : "Search Stremio")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();
        final Runnable go = new Runnable() {
            public void run() {
                String text = q.getText().toString().trim();
                dialog.dismiss();
                if (youtube) {
                    if (!text.isEmpty()) searchYoutube(text);
                    return;
                }
                if (text.isEmpty()) {
                    start(new Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///search")).setPackage("com.stremio.one"));
                } else {
                    searchStremio(text);
                }
            }
        };
        q.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener() {
            public boolean onEditorAction(android.widget.TextView v, int actionId, KeyEvent e) {
                boolean enter = e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER
                        && e.getAction() == KeyEvent.ACTION_DOWN;
                if (e == null || enter) {                  // Search, Next, Done, Go, or Enter
                    go.run();
                    return true;
                }
                return false;
            }
        });
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) { hideKeyboard(q); }
        });
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        q.requestFocus();
        q.postDelayed(new Runnable() {                      // the keyboard comes up by itself
            public void run() {
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                        ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(q, 0);
            }
        }, 200);
    }

    /** Closing a dialog must close the keyboard with it, or it stays over the next app. */
    private void hideKeyboard(android.view.View v) {
        android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    private void confirmSignOut() {
        if (prefs().getString("authKey", null) == null) return;
        new android.app.AlertDialog.Builder((android.app.Activity) ctx)
                .setTitle("Sign out of Stremio?")
                .setPositiveButton("Sign out", new android.content.DialogInterface.OnClickListener() {
                    public void onClick(android.content.DialogInterface d, int w) {
                        prefs().edit().remove("authKey").apply();
                        new Thread(new Runnable() {
                            public void run() {
                                loadPosters();
                            }
                        }).start();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void toast(final String s) {
        post(new Runnable() {
            public void run() {
                android.widget.Toast.makeText(ctx, s, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    private final Context ctx;
    private final List<Item> dock = new ArrayList<Item>();
    private final List<Item> all = new ArrayList<Item>();
    private final List<Row> allRows = new ArrayList<Row>();   // everything loaded
    private final List<Row> rows = new ArrayList<Row>();      // only the rows of the selected dock app
    private List<Poster> posters = new ArrayList<Poster>();   // the cards of the active row
    private int rowIdx;
    private volatile int generation;
    private final Map<String, Bitmap> cache = new HashMap<String, Bitmap>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, MMMM d", Locale.ENGLISH);
    private float[] dockT = new float[0];      // 0..1 focus animation per dock item
    private float[] posterT = new float[0];
    private boolean animating;

    private Bitmap background;
    private int zone;          // 0 dock, 1 posters
    private int dockIdx, posterIdx, allIdx;
    private boolean showAll;

    public HomeView(Context c) {
        super(c);
        ctx = c;
        current = this;
        setFocusable(true);
    }

    // ---- data ----------------------------------------------------------------------------

    public void reload() {
        intro = LITE ? 1f : 0.45f;         // the content glides in each time Home appears
        PackageManager pm = ctx.getPackageManager();
        dock.clear();
        for (String pkg : DOCK_PACKAGES) {
            Intent i = launchIntent(pm, pkg);
            if (i == null) continue;
            try {
                Item it = new Item();
                it.label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                it.icon = pm.getApplicationIcon(pkg);
                it.pkg = pkg;
                it.intent = i;
                dock.add(it);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        Item grid = new Item();
        grid.label = "All apps";
        dock.add(grid);
        if (dockIdx >= dock.size()) dockIdx = 0;
        dockT = new float[dock.size()];
        dockT[dockIdx] = 1f;
        invalidate();

        // Network and decoding wait until the screen has settled, at low priority, so Home itself is quick.
        postDelayed(new Runnable() {
            public void run() {
                Thread t = new Thread(new Runnable() {
                    public void run() {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                        loadPosters();
                    }
                }, "acasa-load");
                t.start();
            }
        }, 700);
    }

    private Intent launchIntent(PackageManager pm, String pkg) {
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i;
    }

    private void buildAll() {
        PackageManager pm = ctx.getPackageManager();
        all.clear();
        List<ResolveInfo> found = new ArrayList<ResolveInfo>();
        found.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0));
        found.addAll(pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER), 0));
        Map<String, Boolean> seen = new HashMap<String, Boolean>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (seen.containsKey(pkg) || pkg.equals(ctx.getPackageName()) || hiddenApp(pkg)) continue;
            seen.put(pkg, true);
            Item it = new Item();
            it.label = ri.loadLabel(pm).toString();
            it.icon = ri.loadIcon(pm);
            it.intent = launchIntent(pm, pkg);
            if (it.intent != null) all.add(it);
        }
        Collections.sort(all, new Comparator<Item>() {
            public int compare(Item a, Item b) {
                return a.label.compareToIgnoreCase(b.label);
            }
        });
    }

    private static final int MAX_ROWS = 5, MAX_CARDS = 20;

    private void loadPosters() {
        final int gen = ++generation;
        List<Row> built = new ArrayList<Row>();
        String key = prefs().getString("authKey", null);
        boolean signedIn = key != null;
        Row stremio = new Row();
        stremio.name = "Continue watching";
        stremio.pkg = "com.stremio.one";
        Poster search = new Poster();
        search.title = "Search";
        search.action = 2;
        stremio.items.add(search);
        if (signedIn) {
            try {
                for (StremioApi.Entry e : StremioApi.continueWatching(key)) {
                    if (!e.started) continue;                  // only what is in progress
                    Row target = stremio;
                    if (target.items.size() > MAX_CARDS) continue;
                    Poster po = new Poster();
                    po.title = e.name;
                    po.imageUri = e.poster;
                    po.progress = e.progress;
                    if (e.id.startsWith("tt") && e.id.indexOf(':') < 0)      // IMDb titles have a public backdrop
                        po.backdropUri = "https://images.metahub.space/background/medium/" + e.id + "/img";
                    String link = "stremio:///detail/" + e.type + "/" + e.id
                            + (e.videoId != null && e.type.equals("series") ? "/" + e.videoId : "");
                    po.intent = new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage("com.stremio.one");
                    target.items.add(po);
                }
            } catch (StremioApi.AuthException e) {
                prefs().edit().remove("authKey").apply();      // session expired: ask again
                signedIn = false;
            } catch (Exception e) {
                return;                                        // offline: keep what is on screen
            }
        }
        // Whatever other apps publish through the Android TV provider: Watch Next, then channels.
        Map<String, Row> byApp = new java.util.LinkedHashMap<String, Row>();
        Row youtube = new Row();             // SmartTube has no library to read, so it gets a search card
        youtube.name = "YouTube";
        youtube.pkg = ytPackage();
        Poster ytSearch = new Poster();
        ytSearch.title = "Search";
        ytSearch.action = 3;
        youtube.items.add(ytSearch);
        byApp.put("YouTube", youtube);
        readProvider("watch_next_program", signedIn ? "com.stremio.one" : null, byApp, stremio);
        readProvider("preview_program", "com.stremio.one", byApp, stremio);
        if (!signedIn && stremio.items.size() == 1) {
            Poster card = new Poster();
            card.title = "Sign in to Stremio";
            card.action = 1;
            stremio.items.add(card);
        }
        built.add(stremio);
        for (Row r2 : byApp.values()) {
            if (built.size() >= MAX_ROWS) break;
            if (!r2.items.isEmpty()) built.add(r2);
        }
        for (Row row : built) {
            row.wide = !row.items.isEmpty() && row.items.get(0).wide;
            android.util.Log.i("Acasa", "row '" + row.name + "': " + row.items.size() + " cards");
        }

        final List<Row> done = built;
        post(new Runnable() {
            public void run() {
                if (gen != generation) return;
                allRows.clear();
                allRows.addAll(done);
                refreshShown();
            }
        });
        // Images arrive one by one so the rows show up at once.
        int n = 0;
        for (Row row : done) {
            for (Poster po : row.items) {
                if (gen != generation) return;
                if (po.imageUri != null && po.bitmap == null) po.bitmap = fetch(po.imageUri);
                if (po.bitmap != null && po.blur == null) po.blur = blurred(po.bitmap);
                if (++n % 2 == 0) postInvalidate();
            }
        }
        postInvalidate();
    }

    /** Reads one table of the TV provider into rows named after the app or channel. */
    private void readProvider(String table, String skipPackage, Map<String, Row> byApp, Row stremio) {
        PackageManager pm = ctx.getPackageManager();
        Map<Long, String> channelNames = new HashMap<Long, String>();
        boolean channels = table.equals("preview_program");
        Cursor c = null;
        try {
            if (channels) {
                c = ctx.getContentResolver().query(Uri.parse("content://android.media.tv/channel"),
                        new String[] { "_id", "display_name" }, null, null, null);
                while (c != null && c.moveToNext()) channelNames.put(c.getLong(0), c.getString(1));
                if (c != null) c.close();
            }
            c = ctx.getContentResolver().query(Uri.parse("content://android.media.tv/" + table),
                    new String[] { "title", "poster_art_uri", "intent_uri", "last_playback_position_millis",
                            "duration_millis", "package_name", "poster_art_aspect_ratio",
                            channels ? "channel_id" : "last_engagement_time_utc_millis" }, null, null, null);
            while (c != null && c.moveToNext()) {
                String pkg = c.getString(5);
                if (pkg == null || pkg.startsWith("com.amazon.") || pkg.equals(ctx.getPackageName())) continue;
                String title = c.getString(0), image = c.getString(1);
                if (title == null || image == null) continue;
                Poster po = new Poster();
                po.title = title;
                po.imageUri = image;
                long pos = c.getLong(3), dur = c.getLong(4);
                po.progress = dur > 0 ? Math.min(1f, pos / (float) dur) : 0f;
                int ratio = c.isNull(6) ? 0 : c.getInt(6);
                po.wide = ratio <= 2;                         // 16:9, 3:2, 4:3 are landscape
                try {
                    po.intent = Intent.parseUri(c.getString(2), Intent.URI_INTENT_SCHEME);
                } catch (Exception e) {
                    continue;
                }
                Row row;
                if (pkg.equals("com.stremio.one") && !channels && skipPackage == null) {
                    row = stremio;
                } else if (pkg.equals(skipPackage)) {
                    continue;
                } else {
                    String name;
                    if (channels) {
                        String ch = channelNames.get(c.getLong(7));
                        name = ch != null ? ch : appName(pm, pkg);
                    } else {
                        name = appName(pm, pkg);
                    }
                    row = byApp.get(name);
                    if (row == null) {
                        row = new Row();
                        row.name = name;
                        row.pkg = pkg;
                        byApp.put(name, row);
                    }
                }
                if (row.items.size() < MAX_CARDS) row.items.add(po);
            }
        } catch (Exception e) {
            // no permission or no provider: those rows simply stay hidden
        } finally {
            if (c != null) c.close();
        }
    }

    private String appName(PackageManager pm, String pkg) {
        if (pkg.startsWith("org.smarttube.")) return "YouTube";
        try {
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private Bitmap fetch(String uri) {
        synchronized (cache) {
            if (cache.containsKey(uri)) return cache.get(uri);
        }
        Bitmap b = null;
        try {
            b = decodeTo(uri, 400);
            if (b == null) b = null;
        } catch (Exception ignored) {
        }
        synchronized (cache) {
            cache.put(uri, b);
        }
        return b;
    }

    /** Decodes at the smallest size that is still at least targetW wide. */
    private Bitmap decodeTo(String uri, int targetW) throws Exception {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        InputStream in = open(uri);
        BitmapFactory.decodeStream(in, null, o);
        in.close();
        int s = 1;
        while (o.outWidth / (s * 2) >= targetW) s *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = s;
        in = open(uri);
        Bitmap b = BitmapFactory.decodeStream(in, null, o);
        in.close();
        return b;
    }

    private InputStream open(String uri) throws Exception {
        if (uri.startsWith("http")) {
            HttpURLConnection h = (HttpURLConnection) new URL(uri).openConnection();
            h.setConnectTimeout(8000);
            h.setReadTimeout(8000);
            return h.getInputStream();
        }
        return ctx.getContentResolver().openInputStream(Uri.parse(uri));
    }

    // ---- voice commands -------------------------------------------------------------------

    private static HomeView current;
    private String heard = "", heardNote = "";
    private long heardAt;

    static void deliver(String text) {
        if (current != null) current.voice(text);
    }

    // The voice button, as Dictare reports it: listening -> partial text -> final text (or an error).
    private boolean listening;
    private String partial = "";
    private long listenAt;

    static void voiceState(String state, String text) {
        if (current == null) return;
        HomeView v = current;
        if ("listening".equals(state)) {
            v.listening = true;
            v.partial = "";
            v.listenAt = android.os.SystemClock.uptimeMillis();
            v.heardAt = 0;
        } else if ("partial".equals(state)) {
            v.listening = true;
            v.partial = text == null ? "" : text;
        } else if ("error".equals(state)) {
            v.listening = false;
            v.say(text == null ? "Didn't catch that" : text);
            return;
        }
        v.invalidate();
    }

    /** While the button is held: a pill with a pulsing dot and the words as they are recognised. */
    private void drawVoice(Canvas c, float w, float s) {
        if (!listening || android.os.SystemClock.uptimeMillis() - listenAt > 16000) {
            listening = false;
            drawHeard(c, w, s);
            return;
        }
        animating = true;
        String line = partial.isEmpty() ? "Listening…" : partial;
        p.setTypeface(TF_MED);
        p.setTextSize(32 * s);
        while (line.length() > 8 && p.measureText(line) > 1100 * s) line = line.substring(line.indexOf(' ') + 1);
        float tw = p.measureText(line), bw = tw + 128 * s, bh = 76 * s, cx = w / 2, cy = 84 * s;
        float pulse = 0.5f + 0.5f * (float) Math.sin(android.os.SystemClock.uptimeMillis() / 160.0);
        r.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(170, 14, 14, 30));
        shadowLayer(p, 30 * s, 0, 10 * s, Color.argb(110, 0, 0, 0));
        c.drawRoundRect(r, bh / 2, bh / 2, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * s);
        p.setColor(Color.argb((int) (80 + 90 * pulse), 255, 176, 32));
        c.drawRoundRect(r, bh / 2, bh / 2, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (90 + 80 * pulse), 255, 176, 32));
        c.drawCircle(r.left + 40 * s, cy, (12 + 7 * pulse) * s, p);
        p.setColor(Color.rgb(255, 176, 32));
        c.drawCircle(r.left + 40 * s, cy, 9 * s, p);
        text(c, line, r.left + 72 * s, cy + 11 * s, 32 * s, Color.WHITE, TF_MED, Paint.Align.LEFT);
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.ENGLISH).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** True if what was heard is (close to) the name. Short names must match exactly. */
    private static boolean sameName(String heardName, String name) {
        String a = norm(heardName), b = norm(name);
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b) || (a.length() >= 4 && (b.contains(a) || a.contains(b)))) return true;
        // The recogniser often splits or fuses words ("stream io"), so compare without spaces too.
        String a2 = a.replace(" ", ""), b2 = b.replace(" ", "");
        if (a2.equals(b2) || (a2.length() >= 5 && (b2.contains(a2) || a2.contains(b2)))) return true;
        return Math.min(a2.length(), b2.length()) >= 5 && distance(a2, b2) <= 2;
    }

    private void say(String note) {
        heardNote = note;
        heardAt = android.os.SystemClock.uptimeMillis();
        invalidate();
    }

    /** The search pages of Stremio and SmartTube keep the keyboard open; Dictare closes it a moment later. */
    private void closeKeyboardLater() {
        postDelayed(new Runnable() {
            public void run() {
                ctx.sendBroadcast(new Intent("ro.ioan.dictare.HIDE_KEYBOARD")
                        .setComponent(new android.content.ComponentName("ro.ioan.dictare",
                                "ro.ioan.dictare.HideKeyboardReceiver")));
            }
        }, 2200);
    }

    private void searchYoutube(String query) {
        closeKeyboardLater();
        say("Searching YouTube for \"" + query + "\"");
        start(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
                .setPackage(ytPackage()));
    }

    private void searchStremio(String query) {
        closeKeyboardLater();
        say("Searching Stremio for \"" + query + "\"");
        start(new Intent(Intent.ACTION_VIEW, Uri.parse("stremio:///search?search=" + Uri.encode(query)))
                .setPackage("com.stremio.one"));
    }

    private boolean openApp(String name) {
        String n = norm(name);
        if (n.equals("youtube") || n.equals("you tube") || n.equals("yt")) n = "smarttube";
        buildAll();
        for (Item it : all) {
            if (sameName(n, it.label)) {
                say("Opening " + it.label);
                start(it.intent);
                return true;
            }
        }
        return false;
    }

    private Poster findContinue(String title) {
        for (Row row : allRows) {
            if (!"com.stremio.one".equals(row.pkg)) continue;
            for (Poster po : row.items) {
                if (po.action == 0 && po.title != null && sameName(title, po.title)) return po;
            }
        }
        return null;
    }

    /** Turns what was said into an action. Anything that is not a command becomes a Stremio search. */
    void voice(String raw) {
        listening = false;
        heard = raw;
        String q = norm(raw).replaceFirst("^(please|hey|ok|okay)\\s+", "");
        java.util.regex.Matcher m;
        if (q.isEmpty()) return;
        if (q.matches("(go )?home|go back|back")) {
            say("Home");
            goHome();
        } else if (q.matches("(open |show )?(the )?(fire tv )?settings?")) {
            say("Opening Settings");
            start(new Intent(Settings.ACTION_SETTINGS));
        } else if (q.matches("(open |show )?(all )?apps")) {
            say("All apps");
            buildAll();
            allIdx = 0;
            allSnap = true;
            allLensX = 0;
            showAll = true;
        } else if ((m = java.util.regex.Pattern.compile(
                "^(?:search youtube for|search youtube|youtube search|youtube)\\s+(.+)$").matcher(q)).find()
                || (m = java.util.regex.Pattern.compile(
                "^(?:search for|search|find|look for|look up)\\s+(.+?)\\s+(?:on|in)\\s+(?:youtube|you tube)$").matcher(q)).find()) {
            searchYoutube(m.group(1));
        } else if ((m = java.util.regex.Pattern.compile(
                "^(?:search for|search|find|look for|look up)\\s+(.+?)(?:\\s+(?:on|in)\\s+stremio)?$").matcher(q)).find()) {
            searchStremio(m.group(1));
        } else if ((m = java.util.regex.Pattern.compile("^(?:play|resume|continue|watch)\\s+(.+)$").matcher(q)).find()) {
            Poster po = findContinue(m.group(1));
            if (po != null) {
                say("Resuming " + po.title);
                start(po.intent);
            } else {
                searchStremio(m.group(1));
            }
        } else if ((m = java.util.regex.Pattern.compile("^(?:open|launch|start|go to|show)\\s+(.+)$").matcher(q)).find()) {
            if (!openApp(m.group(1))) say("No app called \"" + m.group(1) + "\"");
        } else if (openApp(q)) {
            // an app name on its own
        } else {
            Poster po = findContinue(q);
            if (po != null) {
                say("Resuming " + po.title);
                start(po.intent);
            } else {
                searchStremio(q);
            }
        }
        invalidate();
    }

    /** A small glass pill at the top: what was heard, and what Acasa did with it. */
    private void drawHeard(Canvas c, float w, float s) {
        long age = android.os.SystemClock.uptimeMillis() - heardAt;
        if (heardAt == 0 || age > 4200) return;
        float a = age < 200 ? age / 200f : age > 3700 ? Math.max(0f, (4200 - age) / 500f) : 1f;
        animating = true;
        int A = (int) (255 * a);
        String line = heardNote.isEmpty() ? heard : heardNote;
        p.setTypeface(TF_MED);
        p.setTextSize(32 * s);
        float tw = p.measureText(line), bw = tw + 128 * s, bh = 76 * s, cx = w / 2, cy = 84 * s + (1f - a) * -14 * s;
        r.set(cx - bw / 2, cy - bh / 2, cx + bw / 2, cy + bh / 2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (150 * a), 14, 14, 30));
        shadowLayer(p, 30 * s, 0, 10 * s, Color.argb((int) (110 * a), 0, 0, 0));
        c.drawRoundRect(r, bh / 2, bh / 2, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * s);
        p.setColor(Color.argb((int) (90 * a), 255, 255, 255));
        c.drawRoundRect(r, bh / 2, bh / 2, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(A, 255, 176, 32));                          // the "mic is live" dot
        c.drawCircle(r.left + 40 * s, cy, 9 * s, p);
        text(c, line, r.left + 72 * s, cy + 11 * s, 32 * s, Color.argb(A, 255, 255, 255), TF_MED, Paint.Align.LEFT);
    }


    // ---- keys ----------------------------------------------------------------------------

    public boolean key(int code) {
        if (showAll) return keyAll(code);
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (zone == 0) {
                    dockIdx = Math.max(0, dockIdx - 1);
                    refreshShown();
                } else if (zone == 1) {
                    posterIdx = Math.max(0, posterIdx - 1);
                }
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (zone == 0) {
                    dockIdx = Math.min(dock.size() - 1, dockIdx + 1);
                    refreshShown();
                } else if (zone == 1) {
                    posterIdx = Math.min(posters.size() - 1, posterIdx + 1);
                }
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (zone == 0) {
                    zone = rows.isEmpty() ? 2 : 1;
                } else if (zone == 1) {
                    if (rowIdx > 0) selectRow(rowIdx - 1);
                    else zone = 2;                      // the settings button, top right
                }
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (zone == 2) zone = rows.isEmpty() ? 0 : 1;
                else if (zone == 1 && rowIdx < rows.size() - 1) selectRow(rowIdx + 1);
                else zone = 0;
                break;
            case KeyEvent.KEYCODE_MENU:
                confirmSignOut();
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (zone == 2) {
                    start(new Intent(Settings.ACTION_SETTINGS));
                } else if (zone == 1) {
                    Poster po = posters.get(posterIdx);
                    if (po.action == 1) showLogin();
                    else if (po.action == 2) showSearch(false);
                    else if (po.action == 3) showSearch(true);
                    else start(po.intent);
                } else if (dock.get(dockIdx).intent == null) {
                    buildAll();
                    allIdx = 0;
                    allSnap = true;
                    allLensX = 0;
                    showAll = true;
                } else {
                    start(dock.get(dockIdx).intent);
                }
                break;
            default:
                return false;
        }
        invalidate();
        return true;
    }

    private boolean keyAll(int code) {
        int cols = 6, n = all.size();
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT: allIdx = Math.max(0, allIdx - 1); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: allIdx = Math.min(n - 1, allIdx + 1); break;
            case KeyEvent.KEYCODE_DPAD_UP: if (allIdx >= cols) allIdx -= cols; break;
            case KeyEvent.KEYCODE_DPAD_DOWN: allIdx = Math.min(n - 1, allIdx + cols); break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                if (n > 0) start(all.get(allIdx).intent);
                break;
            default:
                return false;
        }
        invalidate();
        return true;
    }

    /** The Home button: leave any sub-screen and land on the first app of the dock. */
    public void goHome() {
        showAll = false;
        zone = 0;
        dockIdx = 0;
        refreshShown();
    }

    public void back() {
        if (showAll) {
            showAll = false;
            invalidate();
        }
    }

    /** While Acasa itself starts something, HomeService must not pull it back. */
    static volatile long quietUntil;

    /** When Acasa last came to the front; HomeService checks it to know that a Home press worked. */
    static volatile long resumedAt;

    private void start(Intent i) {
        // Only Settings goes through a stub of the Amazon launcher; for any other app Home must work at once.
        if (Settings.ACTION_SETTINGS.equals(i.getAction()))
            quietUntil = android.os.SystemClock.uptimeMillis() + 4000;
        // S9 TV: settings = the S9 TV settings (they link to the Android ones); every app
        // opens full screen on the DeX (TV) display through DexAdapter.
        if (Settings.ACTION_SETTINGS.equals(i.getAction()))
            i = new Intent(ctx, SettingsActivity.class);
        DexAdapter.launch((android.app.Activity) ctx, new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // ---- drawing -------------------------------------------------------------------------

    private static final Typeface TF_LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    private static final Typeface TF_REG = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface TF_MED = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private long lastFrame;
    private boolean wasAnimating;
    private float dt = 0.016f;
    private float intro;                  // 0 -> 1 each time Home comes back
    private float rowT = 1f;              // row fade-in
    private float titleT = 1f;
    private String curKicker = "", curTitle = "", curHint = "", prevKicker = "", prevTitle = "", prevHint = "";
    private float lensX, lensY, lensA;    // the selection tile that glides along the dock
    private float allScroll, allLensX, allLensY;
    private boolean allSnap = true;
    private final Path clip = new Path();

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        background = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(background);
        c.drawColor(Color.rgb(8, 8, 16));
        glow(c, w * 0.78f, h * 0.10f, w * 0.60f, Color.rgb(170, 20, 40), 190);
        glow(c, w * 0.62f, h * 0.45f, w * 0.32f, Color.rgb(120, 10, 60), 100);
        glow(c, w * 0.08f, h * 0.95f, w * 0.45f, Color.rgb(20, 30, 150), 110);
        glow(c, w * 0.50f, h * 1.10f, w * 0.50f, Color.rgb(60, 20, 120), 80);
        Paint vignette = new Paint();       // darker corners, like a lens
        vignette.setShader(new RadialGradient(w / 2f, h / 2f, (float) Math.hypot(w, h) * 0.58f,
                0x00000000, 0x88000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, vignette);

        float s = w / 1920f;
        fadeLeft = new Paint();
        fadeLeft.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        fadeLeft.setShader(new LinearGradient(877 * s - 90 * s, 0, 877 * s - 10 * s, 0, 0xFF000000, 0x00000000,
                Shader.TileMode.CLAMP));
        fadeRight = new Paint();
        fadeRight.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        fadeRight.setShader(new LinearGradient(w - 320 * s, 0, w - 20 * s, 0, 0x00000000, 0xFF000000,
                Shader.TileMode.CLAMP));
        scrimLeft = new Paint();
        scrimLeft.setShader(new LinearGradient(0, 0, w * 0.62f, 0, Color.argb(170, 8, 8, 16), 0x00080810,
                Shader.TileMode.CLAMP));
        scrimBottom = new Paint();
        scrimBottom.setShader(new LinearGradient(0, h * 0.55f, 0, h, 0x00080810, Color.argb(190, 8, 8, 16),
                Shader.TileMode.CLAMP));
    }

    private void glow(Canvas c, float x, float y, float rad, int rgb, int alpha) {
        Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
        g.setShader(new RadialGradient(x, y, rad,
                Color.argb(alpha, Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                Color.argb(0, Color.red(rgb), Color.green(rgb), Color.blue(rgb)), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, c.getWidth(), c.getHeight(), g);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        postDelayed(tick, 20000);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            invalidate();
            postDelayed(this, 20000);
        }
    };

    private void text(Canvas c, String s, float x, float y, float size, int color, Typeface tf,
            Paint.Align align) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(tf);
        p.setTextAlign(align);
        c.drawText(s, x, y, p);
    }

    /** Frame-rate independent easing: the same glide at 30 or 60 fps. Asks for another frame until done. */
    private float ease(float cur, float target, float k, float eps) {
        float d = target - cur;
        if (Math.abs(d) < eps) return target;
        animating = true;
        return cur + d * (1f - (float) Math.exp(-k * dt));
    }

    private float ease(float cur, float target, float k) {
        return ease(cur, target, k, 0.002f);
    }

    private float ease(float cur, float target) {
        return ease(cur, target, 16f, 0.002f);
    }

    private void roundClip(Canvas c, RectF rect, float rad) {
        clip.reset();
        clip.addRoundRect(rect, rad, rad, Path.Direction.CW);
        c.clipPath(clip);
    }

    private void drawIconPlain(Canvas c, Drawable d, float cx, float cy, float size, int alpha) {
        if (d == null) return;
        r.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
        c.save();
        roundClip(c, r, size * 0.22f);
        d.setAlpha(alpha);
        d.setBounds((int) r.left, (int) r.top, (int) r.right, (int) r.bottom);
        d.draw(c);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), s = w / 1920f;
        long nowNs = System.nanoTime();
        dt = (!wasAnimating || lastFrame == 0) ? 0.016f : Math.min(0.05f, (nowNs - lastFrame) / 1e9f);
        lastFrame = nowNs;
        animating = false;
        if (background != null) c.drawBitmap(background, 0, 0, null);
        drawBlur(c, w, h);

        intro = ease(intro, 1f, 5f);
        int layer = -1;
        if (intro < 0.995f) {             // content eases up and in when Home appears
            layer = c.saveLayerAlpha(0, 0, w, h, (int) (255 * intro));
            c.translate(0, (1f - intro) * 30 * s);
        }
        Date now = new Date();
        String clk = clock.format(now);
        text(c, clk, w - 96 * s, 108 * s, 66 * s, Color.WHITE, TF_LIGHT, Paint.Align.RIGHT);
        drawSettingsButton(c, w - 96 * s - p.measureText(clk) - 62 * s, 84 * s, s);
        text(c, dateFmt.format(now), w - 96 * s, 152 * s, 26 * s, Color.argb(150, 255, 255, 255), TF_REG,
                Paint.Align.RIGHT);
        if (showAll) {
            drawAll(c, w, h, s);
        } else {
            drawDock(c, w, h, s);
            if (!posters.isEmpty()) drawPosters(c, w, h, s);
            drawTitle(c, s);
        }
        if (layer >= 0) c.restoreToCount(layer);
        drawVoice(c, w, s);
        wasAnimating = animating;
        if (animating) postInvalidateOnAnimation();
    }

    private float gearT;

    /** A small glass button with a gear, left of the clock; the gear turns a little when selected. */
    private void drawSettingsButton(Canvas c, float cx, float cy, float s) {
        gearT = ease(gearT, zone == 2 ? 1f : 0f, 14f);
        float size = 76 * s * (1f + 0.14f * gearT);
        r.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (34 + 205 * gearT), 255, 255, 255));
        if (gearT > 0.01f) shadowLayer(p, 26 * s * gearT, 0, 8 * s * gearT, Color.argb((int) (110 * gearT), 0, 0, 0));
        c.drawOval(r, p);
        p.clearShadowLayer();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * s);
        p.setColor(Color.argb((int) (60 + 70 * (1f - gearT)), 255, 255, 255));
        c.drawOval(r, p);

        float rad = size * 0.27f, tooth = rad * 0.5f;
        Path gear = new Path();
        gear.setFillType(Path.FillType.EVEN_ODD);
        gear.addCircle(0, 0, rad * 0.82f, Path.Direction.CW);
        gear.addCircle(0, 0, rad * 0.36f, Path.Direction.CW);      // the hole
        android.graphics.Matrix m = new android.graphics.Matrix();
        for (int i = 0; i < 8; i++) {
            Path t = new Path();
            t.addRoundRect(-tooth / 2, -rad * 1.3f, tooth / 2, -rad * 0.82f, tooth * 0.25f, tooth * 0.25f,
                    Path.Direction.CW);
            m.setRotate(i * 45f);
            t.transform(m);
            gear.addPath(t);
        }
        c.save();
        c.translate(cx, cy);
        c.rotate(gearT * 60f);
        p.setStyle(Paint.Style.FILL);
        p.setColor(gearT > 0.5f ? Color.rgb(24, 24, 40) : Color.WHITE);
        c.drawPath(gear, p);
        c.restore();
    }

    private void drawTitle(Canvas c, float s) {
        String kicker, title, hint;
        if (zone == 2) {
            kicker = "SYSTEM";
            title = "Settings";
            hint = "Press OK to open the Fire TV settings";
        } else if (zone == 1 && !posters.isEmpty()) {
            Poster po = posters.get(posterIdx);
            kicker = po.action == 3 ? "YOUTUBE" : po.action != 0 ? "STREMIO"
                    : rows.get(rowIdx).name.toUpperCase(Locale.ENGLISH);
            title = po.title;
            hint = po.action == 1 ? "Press OK to connect your account"
                    : po.action == 2 ? "Press OK to search movies and series"
                    : po.action == 3 ? "Press OK to search YouTube, or hold the voice button"
                    : (rowIdx == 0 ? "Press OK to resume" : "Press OK to play");
        } else {
            Item it = dock.get(dockIdx);
            kicker = it.intent == null ? "MENU" : "APP";
            title = it.label;
            hint = it.intent == null ? "Press OK to browse everything installed" : "Press OK to open";
        }
        if (!title.equals(curTitle) || !kicker.equals(curKicker)) {   // cross-fade to the new text
            prevKicker = curKicker;
            prevTitle = curTitle;
            prevHint = curHint;
            curKicker = kicker;
            curTitle = title;
            titleT = 0f;
        }
        curHint = hint;
        titleT = ease(titleT, 1f, 11f);
        if (titleT < 0.999f && !prevTitle.isEmpty())
            titleBlock(c, s, prevKicker, prevTitle, prevHint, 1f - titleT, -18 * s * titleT);
        titleBlock(c, s, curKicker, curTitle, curHint, titleT, (1f - titleT) * 22 * s);
    }

    private void titleBlock(Canvas c, float s, String kicker, String title, String hint, float a, float dy) {
        int A = (int) (255 * Math.max(0f, Math.min(1f, a)));
        p.setLetterSpacing(0.22f);
        text(c, kicker, 120 * s, 400 * s + dy, 24 * s, Color.argb(A, 255, 176, 32), TF_MED, Paint.Align.LEFT);
        p.setLetterSpacing(0f);
        float size = 100 * s;
        p.setTypeface(TF_MED);
        p.setTextSize(size);
        while (p.measureText(title) > 650 * s && size > 40 * s) {
            size -= 4 * s;
            p.setTextSize(size);
        }
        shadowLayer(p, 26 * s, 0, 0, Color.argb(A / 3, 255, 255, 255));
        text(c, title, 120 * s, 502 * s + dy, size, Color.argb(A, 255, 255, 255), TF_MED, Paint.Align.LEFT);
        p.clearShadowLayer();
        text(c, hint, 120 * s, 562 * s + dy, 30 * s, Color.argb(A * 7 / 10, 255, 255, 255), TF_LIGHT,
                Paint.Align.LEFT);
    }

    private void drawDock(Canvas c, float w, float h, float s) {
        int n = dock.size();
        float icon = 120 * s, gap = 30 * s, pad = 40 * s;
        float total = n * icon + (n - 1) * gap + 2 * pad;
        float left = (w - total) / 2, top = h - 275 * s, bottom = top + icon + 2 * pad * 0.8f;
        r.set(left, top, left + total, bottom);
        float rad = 52 * s;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(70, 10, 10, 24));
        shadowLayer(p, 54 * s, 0, 20 * s, Color.argb(130, 0, 0, 0));
        c.drawRoundRect(r, rad, rad, p);
        p.clearShadowLayer();
        p.setShader(new LinearGradient(0, top, 0, bottom, Color.argb(84, 255, 255, 255),
                Color.argb(28, 255, 255, 255), Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2 * s);
        p.setShader(new LinearGradient(0, top, 0, bottom, Color.argb(140, 255, 255, 255),
                Color.argb(14, 255, 255, 255), Shader.TileMode.CLAMP));
        c.drawRoundRect(r, rad, rad, p);
        p.setShader(null);

        float cy = (top + bottom) / 2;
        float targetX = left + pad + icon / 2 + dockIdx * (icon + gap);
        if (lensX == 0) lensX = targetX;
        lensX = ease(lensX, targetX, 15f, 0.4f);
        lensA = ease(lensA, zone == 0 ? 1f : 0.35f, 9f);
        float lens = icon * 1.32f;
        r.set(lensX - lens / 2, cy - lens / 2, lensX + lens / 2, cy + lens / 2);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (236 * lensA), 250, 250, 255));
        shadowLayer(p, 34 * s, 0, 12 * s, Color.argb((int) (120 * lensA), 0, 0, 0));
        c.drawRoundRect(r, lens * 0.26f, lens * 0.26f, p);
        p.clearShadowLayer();

        for (int i = 0; i < n && i < dockT.length; i++) {
            float cx = left + pad + icon / 2 + i * (icon + gap);
            dockT[i] = ease(dockT[i], i == dockIdx ? (zone == 0 ? 1f : 0.6f) : 0f, 14f);
            float t = dockT[i];
            Item it = dock.get(i);
            float size = icon * (1f + 0.1f * t);
            if (it.intent == null) drawGridButton(c, cx, cy, size * 0.86f, t);
            else drawIconPlain(c, it.icon, cx, cy, size, (int) (205 + 50 * t));
        }
        p.setLetterSpacing(0.03f);
        text(c, dock.get(dockIdx).label, w / 2, bottom + 54 * s, 27 * s, Color.argb(225, 255, 255, 255), TF_MED,
                Paint.Align.CENTER);
        p.setLetterSpacing(0f);
    }

    private void drawGridButton(Canvas c, float cx, float cy, float size, float t) {
        r.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb((int) (60 + 110 * t), 255, 255, 255));
        c.drawRoundRect(r, size * 0.3f, size * 0.3f, p);
        p.setColor(t > 0.5f ? Color.rgb(24, 24, 40) : Color.WHITE);
        float d = size / 9f, step = size / 4.2f;
        for (int a = -1; a <= 1; a++)
            for (int b = -1; b <= 1; b++) c.drawCircle(cx + a * step, cy + b * step, d, p);
    }

    private void drawPosters(Canvas c, float w, float h, float s) {
        boolean wide = rows.get(rowIdx).wide;
        float pw = (wide ? 340 : 230) * s, ph = (wide ? 191 : 342) * s, gap = 28 * s, x0 = 877 * s;
        float y0 = 335 * s + (342 * s - ph) / 2;
        float tx = x0;                       // row names act as tabs: Up/Down switches between them
        for (int i = 0; i < rows.size(); i++) {
            boolean on = i == rowIdx;
            String name = rows.get(i).name;
            p.setLetterSpacing(0.02f);
            text(c, name, tx, 300 * s, 26 * s, on ? Color.WHITE : Color.argb(105, 255, 255, 255), TF_MED,
                    Paint.Align.LEFT);
            p.setLetterSpacing(0f);
            tx += p.measureText(name) + 38 * s;
        }
        int visible = (int) ((w - x0 - 40 * s) / (pw + gap)) + 1;
        float target = Math.max(0, Math.min(posterIdx - 1, posters.size() - visible));
        if (scrollSnap) {
            scrollPos = target;
            scrollSnap = false;
        } else {
            scrollPos = ease(scrollPos, target, 11f, 0.003f);     // glide instead of jumping
        }
        rowT = ease(rowT, 1f, 9f);
        // Cards live in their own layer so the ends can fade out and a new row can fade in.
        c.saveLayerAlpha(x0 - 100 * s, 335 * s - 60 * s, w, 335 * s + 342 * s + 70 * s, (int) (255 * rowT));
        c.translate(0, (1f - rowT) * 22 * s);
        for (int i = 0; i < posters.size(); i++) {
            float x = x0 + (i - scrollPos) * (pw + gap);
            if (x + pw < x0 - 100 * s || x > w) continue;
            boolean f = zone == 1 && i == posterIdx;
            if (i < posterT.length) posterT[i] = ease(posterT[i], f ? 1f : 0f, 14f);
            float t = i < posterT.length ? posterT[i] : 0f;
            float grow = t * 12 * s;
            r.set(x - grow, y0 - grow, x + pw + grow, y0 + ph + grow);
            Poster po = posters.get(i);
            float rad = 22 * s;
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(255, 26, 26, 38));
            if (t > 0.01f) shadowLayer(p, 44 * s * t, 0, 18 * s * t, Color.argb((int) (170 * t), 0, 0, 0));
            c.drawRoundRect(r, rad, rad, p);
            p.clearShadowLayer();
            c.save();
            roundClip(c, r, rad);
            if (po.bitmap != null) {
                int bw = po.bitmap.getWidth(), bh = po.bitmap.getHeight();
                float da = r.width() / r.height(), sa = bw / (float) bh;
                Rect src;
                if (sa > da) {                      // center-crop to the card shape
                    int nw = (int) (bh * da);
                    src = new Rect((bw - nw) / 2, 0, (bw + nw) / 2, bh);
                } else {
                    int nh = (int) (bw / da);
                    src = new Rect(0, (bh - nh) / 2, bw, (bh + nh) / 2);
                }
                p.setAlpha(255);
                c.drawBitmap(po.bitmap, src, r, p);
                p.setColor(Color.argb((int) (110 * (1f - t)), 6, 6, 14));        // dim what is not selected
                c.drawRect(r, p);
                if (wide) {                                                      // title over a soft gradient
                    p.setShader(new LinearGradient(0, r.bottom - ph * 0.5f, 0, r.bottom, 0x00000000,
                            Color.argb(210, 0, 0, 0), Shader.TileMode.CLAMP));
                    c.drawRect(r.left, r.bottom - ph * 0.5f, r.right, r.bottom, p);
                    p.setShader(null);
                    String tt = po.title;
                    p.setTypeface(TF_MED);
                    p.setTextSize(21 * s);
                    while (tt.length() > 3 && p.measureText(tt) > pw - 36 * s) tt = tt.substring(0, tt.length() - 2);
                    text(c, tt, r.left + 18 * s, r.bottom - 26 * s, 21 * s, Color.WHITE, TF_MED, Paint.Align.LEFT);
                }
            } else if (po.action == 2 || po.action == 3) {   // Search card: a magnifier and a label
                p.setShader(new LinearGradient(0, r.top, 0, r.bottom, Color.argb(255, 44, 44, 70),
                        Color.argb(255, 22, 22, 36), Shader.TileMode.CLAMP));
                c.drawRect(r, p);
                p.setShader(null);
                int col = Color.argb((int) (170 + 85 * t), 255, 255, 255);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(9 * s);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setColor(col);
                c.drawCircle(r.centerX() - 8 * s, r.centerY() - 40 * s, 40 * s, p);
                c.drawLine(r.centerX() + 22 * s, r.centerY() - 10 * s, r.centerX() + 52 * s, r.centerY() + 20 * s, p);
                p.setStrokeCap(Paint.Cap.BUTT);
                text(c, "Search", r.centerX(), r.centerY() + 90 * s, 36 * s, col, TF_MED, Paint.Align.CENTER);
            } else {
                String[] words = po.title.split(" ");
                float y = r.centerY() - (words.length - 1) * 21 * s;
                for (String wd : words) {
                    text(c, wd, r.centerX(), y + 10 * s, 34 * s, Color.argb((int) (190 + 65 * t), 255, 255, 255),
                            TF_MED, Paint.Align.CENTER);
                    y += 42 * s;
                }
            }
            if (po.progress > 0) {                   // slim rounded progress bar
                float bx = r.left + 16 * s, bw2 = r.width() - 32 * s, by = r.bottom - 18 * s;
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb(90, 255, 255, 255));
                c.drawRoundRect(bx, by, bx + bw2, by + 6 * s, 3 * s, 3 * s, p);
                p.setColor(Color.rgb(255, 176, 32));
                c.drawRoundRect(bx, by, bx + Math.max(8 * s, bw2 * po.progress), by + 6 * s, 3 * s, 3 * s, p);
            }
            c.restore();
            if (t > 0.01f) {
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * s);
                p.setColor(Color.argb((int) (235 * t), 255, 255, 255));
                c.drawRoundRect(r, rad, rad, p);
            }
        }
        if (fadeLeft != null) {
            c.drawRect(x0 - 100 * s, 0, x0, h, fadeLeft);
            c.drawRect(w - 320 * s, 0, w, h, fadeRight);
        }
        c.restore();
    }

    private void drawAll(Canvas c, float w, float h, float s) {
        text(c, "All apps", 120 * s, 120 * s, 54 * s, Color.WHITE, TF_MED, Paint.Align.LEFT);
        int cols = 6, n = all.size();
        float cw = 250 * s, ch = 210 * s, x0 = (w - cols * cw) / 2, y0 = 220 * s;
        int row = allIdx / cols;
        float targetScroll = Math.max(0, row - 1);
        if (allSnap) {
            allScroll = targetScroll;
            allSnap = false;
        } else {
            allScroll = ease(allScroll, targetScroll, 12f, 0.003f);
        }
        float fx = x0 + (allIdx % cols) * cw + cw / 2, fy = y0 + (row - allScroll) * ch + 70 * s;
        if (allLensX == 0) {
            allLensX = fx;
            allLensY = fy;
        }
        allLensX = ease(allLensX, fx, 15f, 0.4f);
        allLensY = ease(allLensY, fy, 15f, 0.4f);
        c.save();
        c.clipRect(0, 180 * s, w, h - 30 * s);
        r.set(allLensX - 84 * s, allLensY - 84 * s, allLensX + 84 * s, allLensY + 84 * s);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(52, 255, 255, 255));
        c.drawRoundRect(r, 34 * s, 34 * s, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * s);
        p.setColor(Color.argb(210, 255, 255, 255));
        c.drawRoundRect(r, 34 * s, 34 * s, p);
        int first = Math.max(0, ((int) Math.floor(allScroll) - 1)) * cols;
        for (int i = first; i < n && i < first + 6 * cols; i++) {
            float cx = x0 + (i % cols) * cw + cw / 2;
            float cy = y0 + ((i / cols) - allScroll) * ch + 70 * s;
            if (cy < 120 * s || cy > h) continue;
            boolean f = i == allIdx;
            Item it = all.get(i);
            drawIconPlain(c, it.icon, cx, cy, (f ? 118 : 104) * s, f ? 255 : 210);
            String label = it.label;
            p.setTypeface(TF_REG);
            p.setTextSize(24 * s);
            while (label.length() > 3 && p.measureText(label) > cw - 24 * s)
                label = label.substring(0, label.length() - 2);
            text(c, label, cx, cy + 108 * s, 24 * s, Color.argb(f ? 255 : 170, 255, 255, 255), TF_REG,
                    Paint.Align.CENTER);
        }
        c.restore();
    }
}
