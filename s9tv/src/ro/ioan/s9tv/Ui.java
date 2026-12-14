package ro.ioan.s9tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** Shared look & feel: colors, sizes and the focusable "card" used everywhere. */
final class Ui {
    static final int TEXT = Color.WHITE;
    static final int TEXT_DIM = 0xB3FFFFFF;
    static final int TEXT_FAINT = 0x80FFFFFF;
    static final int CARD = 0x1FFFFFFF;
    static final int CARD_FOCUS = 0xFF4E5BD9;
    static final int ACCENT = 0xFF7C8CFF;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /**
     * Visual focus behaviour shared by all cards: grow, light up, outline.
     * Works the same for D-pad remotes, keyboards and touch.
     */
    static void applyFocusStyle(final View v, final float radiusDp, final boolean grow) {
        final Context c = v.getContext();
        final GradientDrawable bg = rounded(c, CARD, radiusDp);
        v.setBackground(bg);
        v.setFocusable(true);
        v.setFocusableInTouchMode(false);
        v.setClickable(true);
        v.setOnFocusChangeListener(null);
        v.setTag(R_FOCUS_HELPER, new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View view, boolean has) {
                bg.setColor(has ? CARD_FOCUS : CARD);
                bg.setStroke(has ? dp(c, 3) : 0, Color.WHITE);
                float s = has && grow ? 1.10f : 1f;
                view.animate().scaleX(s).scaleY(s).translationZ(has ? dp(c, 8) : 0)
                        .setDuration(140).start();
                // marquee long titles only while focused
                if (view instanceof LinearLayout) {
                    LinearLayout ll = (LinearLayout) view;
                    for (int i = 0; i < ll.getChildCount(); i++) {
                        View ch = ll.getChildAt(i);
                        if (ch instanceof TextView) ch.setSelected(has);
                    }
                }
            }
        });
        v.setOnFocusChangeListener((View.OnFocusChangeListener) v.getTag(R_FOCUS_HELPER));
    }

    /** Tag key for the style listener so callers can chain their own focus logic. */
    static final int R_FOCUS_HELPER = R.id.focus_helper;

    static void chainFocus(View v, final View.OnFocusChangeListener extra) {
        final View.OnFocusChangeListener base = (View.OnFocusChangeListener) v.getTag(R_FOCUS_HELPER);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View view, boolean has) {
                if (base != null) base.onFocusChange(view, has);
                extra.onFocusChange(view, has);
            }
        });
    }

    /** App / action card: icon (drawable or emoji) above a single-line title. */
    static LinearLayout card(Context c, Drawable icon, String emoji, String title, float scale) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        int w = dp(c, 150 * scale), h = dp(c, 128 * scale);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        int m = dp(c, 9);
        lp.setMargins(m, m, m, m);
        card.setLayoutParams(lp);
        int p = dp(c, 10);
        card.setPadding(p, p, p, p);

        int iconSize = dp(c, 60 * scale);
        if (icon != null) {
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(icon);
            iv.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));
            card.addView(iv);
        } else {
            TextView e = text(c, emoji, 38 * scale, TEXT, false);
            e.setGravity(Gravity.CENTER);
            e.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, iconSize));
            card.addView(e);
        }
        TextView t = text(c, title, 14 * scale, TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MARQUEE);
        t.setMarqueeRepeatLimit(-1);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(c, 8);
        t.setLayoutParams(tl);
        card.addView(t);

        applyFocusStyle(card, 18, true);
        return card;
    }

    static boolean start(Context c, Intent i) {
        // On the TV: other apps (Android settings, Wi-Fi…) in their own task, full screen on
        // the DeX display, like the apps from the home screen; never a DeX window.
        if (c instanceof Activity && DexAdapter.onExternalScreen((Activity) c)) {
            boolean ours = i.getComponent() != null && c.getPackageName().equals(i.getComponent().getPackageName());
            if (!ours) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            DexAdapter.launch((Activity) c, i);
            return true;
        }
        try {
            if (!(c instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(c, "Nu se poate deschide pe acest dispozitiv", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    static void immersive(Window w, boolean on) {
        View d = w.getDecorView();
        if (on) {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        } else {
            d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }
}
