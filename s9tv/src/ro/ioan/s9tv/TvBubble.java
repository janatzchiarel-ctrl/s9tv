package ro.ioan.s9tv;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Dictation messages on the TV, like the voice bar of the home screen: a dark glass pill at
 * the bottom with an orange dot that pulses while the microphone listens. Application overlay
 * on the DeX display (accessibility overlays cannot go there on Android 10).
 */
final class TvBubble {

    private static final int ORANGE = Color.rgb(255, 176, 32);

    private final Context service;
    private WindowManager wm;
    private LinearLayout pill;
    private Dot dot;
    private TextView text;
    private int displayId = -1;

    TvBubble(Context service) { this.service = service; }

    /** Shows (or updates) the pill; live = the microphone is listening. */
    void show(String msg, boolean live) {
        Display tv = DexAdapter.dexDisplay(service);
        if (tv == null) return;
        if (pill == null || displayId != tv.getDisplayId()) {
            hide();
            try {
                Context ctx = service.createDisplayContext(tv);
                wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                float s = Math.max(0.5f, ctx.getResources().getDisplayMetrics().widthPixels / 1920f);
                pill = new LinearLayout(ctx) {
                    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                    private final RectF r = new RectF();
                    { setWillNotDraw(false); }
                    @Override protected void onDraw(Canvas c) {
                        float h = getHeight();
                        r.set(0, 0, getWidth(), h);
                        p.setStyle(Paint.Style.FILL);
                        p.setColor(Color.argb(225, 14, 14, 30));
                        c.drawRoundRect(r, h / 2, h / 2, p);
                        p.setStyle(Paint.Style.STROKE);
                        p.setStrokeWidth(2);
                        p.setColor(Color.argb(40, 255, 255, 255));
                        c.drawRoundRect(r, h / 2, h / 2, p);
                    }
                };
                pill.setOrientation(LinearLayout.HORIZONTAL);
                pill.setGravity(Gravity.CENTER_VERTICAL);
                pill.setPadding(Math.round(36 * s), Math.round(26 * s), Math.round(48 * s), Math.round(26 * s));
                dot = new Dot(ctx);
                int d = Math.round(40 * s);
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(d, d);
                dl.rightMargin = Math.round(22 * s);
                pill.addView(dot, dl);
                text = new TextView(ctx);
                text.setTextColor(Color.WHITE);
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 32 * s);
                text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                text.setSingleLine(true);
                text.setEllipsize(TextUtils.TruncateAt.START);
                text.setMaxWidth(Math.round(1300 * s));
                pill.addView(text);

                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.y = Math.round(80 * s);
                wm.addView(pill, lp);
                displayId = tv.getDisplayId();
            } catch (Exception e) {
                android.util.Log.w("S9TV", "voice bubble: " + e);
                pill = null;
                return;
            }
        }
        text.setText(msg);
        dot.setLive(live);
    }

    void hide() {
        if (dot != null) dot.setLive(false);
        if (pill != null && wm != null) {
            try { wm.removeViewImmediate(pill); } catch (Exception ignored) {}
        }
        pill = null;
        dot = null;
        text = null;
        displayId = -1;
    }

    boolean showing() { return pill != null; }

    /** Orange dot with a soft ring that breathes while listening; white when idle. */
    private static final class Dot extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator pulse;
        private float t;
        private boolean live;

        Dot(Context c) { super(c); }

        void setLive(boolean on) {
            if (on == live) return;
            live = on;
            if (on) {
                pulse = ValueAnimator.ofFloat(0f, 1f);
                pulse.setDuration(900);
                pulse.setRepeatMode(ValueAnimator.REVERSE);
                pulse.setRepeatCount(ValueAnimator.INFINITE);
                pulse.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        t = (Float) a.getAnimatedValue();
                        invalidate();
                    }
                });
                pulse.start();
            } else if (pulse != null) {
                pulse.cancel();
                pulse = null;
                t = 0;
            }
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = getWidth() / 2f;
            if (live) {
                p.setColor(Color.argb((int) (60 + 70 * t), 255, 176, 32));
                c.drawCircle(cx, cy, r * (0.70f + 0.30f * t), p);
                p.setColor(ORANGE);
            } else {
                p.setColor(Color.argb(200, 255, 255, 255));
            }
            c.drawCircle(cx, cy, r * 0.42f, p);
        }
    }
}
