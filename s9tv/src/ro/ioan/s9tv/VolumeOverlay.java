package ro.ioan.s9tv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Volume on the TV, in the style of the home screen: a glass pill at the top with a speaker,
 * an orange bar and the level. Replaces Samsung's DeX volume panel (four sliders, ringtone
 * by default): on the TV the remote's volume keys always change the media volume.
 * Window type: application overlay (SYSTEM_ALERT_WINDOW, given by the Magisk module); on
 * Android 10 accessibility overlays cannot go on the DeX display.
 */
final class VolumeOverlay {

    private static final int ORANGE = Color.rgb(255, 176, 32);
    private static final long SHOW_MS = 2200;

    private final Context service;
    private final AudioManager audio;
    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Pill pill;
    private int displayId = -1;

    VolumeOverlay(Context service) {
        this.service = service;
        audio = (AudioManager) service.getSystemService(Context.AUDIO_SERVICE);
    }

    static boolean isVolumeKey(int code) {
        return code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE;
    }

    /** Handles a volume key on the TV; true = consumed. Acts on key down, repeats included. */
    boolean onKey(KeyEvent e) {
        if (audio == null) return false;
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        int s = AudioManager.STREAM_MUSIC;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_VOLUME_UP:
                if (audio.isStreamMute(s)) audio.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0);
                else audio.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, 0);
                break;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                if (audio.isStreamMute(s)) audio.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0);
                audio.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, 0);
                break;
            default:
                if (e.getRepeatCount() == 0) audio.adjustStreamVolume(s, AudioManager.ADJUST_TOGGLE_MUTE, 0);
        }
        show();
        return true;
    }

    private void show() {
        Display tv = DexAdapter.dexDisplay(service);
        if (tv == null) return;
        if (pill == null || displayId != tv.getDisplayId()) {
            hideNow();
            try {
                Context ctx = service.createDisplayContext(tv);
                wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                pill = new Pill(ctx);
                float sc = Math.max(0.5f, ctx.getResources().getDisplayMetrics().widthPixels / 1920f);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        Math.round(560 * sc), Math.round(112 * sc),
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.y = Math.round(56 * sc);
                pill.setAlpha(0f);
                wm.addView(pill, lp);
                displayId = tv.getDisplayId();
            } catch (Exception e) {
                android.util.Log.w("S9TV", "volume overlay: " + e);
                pill = null;
                return;
            }
        }
        int s = AudioManager.STREAM_MUSIC;
        pill.set(audio.getStreamVolume(s), audio.getStreamMaxVolume(s), audio.isStreamMute(s));
        pill.animate().cancel();
        pill.animate().alpha(1f).setDuration(120).start();
        h.removeCallbacks(fade);
        h.postDelayed(fade, SHOW_MS);
    }

    private final Runnable fade = new Runnable() {
        @Override public void run() {
            if (pill == null) return;
            pill.animate().alpha(0f).setDuration(300).withEndAction(new Runnable() {
                @Override public void run() { hideNow(); }
            }).start();
        }
    };

    void hideNow() {
        h.removeCallbacks(fade);
        if (pill != null && wm != null) {
            try { wm.removeViewImmediate(pill); } catch (Exception ignored) {}
        }
        pill = null;
        displayId = -1;
    }

    /** The drawn pill. */
    private static final class Pill extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path speaker = new Path();
        private int vol, max = 15;
        private boolean muted;

        Pill(Context c) { super(c); }

        void set(int vol, int max, boolean muted) {
            this.vol = vol;
            this.max = Math.max(1, max);
            this.muted = muted;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), s = h / 112f;
            boolean off = muted || vol == 0;

            r.set(0, 0, w, h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(225, 14, 14, 30));
            c.drawRoundRect(r, h / 2, h / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2 * s);
            p.setColor(Color.argb(40, 255, 255, 255));
            c.drawRoundRect(r, h / 2, h / 2, p);

            // speaker
            float cx = 62 * s, cy = h / 2;
            speaker.reset();
            speaker.moveTo(cx - 20 * s, cy - 9 * s);
            speaker.lineTo(cx - 9 * s, cy - 9 * s);
            speaker.lineTo(cx + 4 * s, cy - 21 * s);
            speaker.lineTo(cx + 4 * s, cy + 21 * s);
            speaker.lineTo(cx - 9 * s, cy + 9 * s);
            speaker.lineTo(cx - 20 * s, cy + 9 * s);
            speaker.close();
            p.setStyle(Paint.Style.FILL);
            p.setColor(off ? Color.argb(150, 255, 255, 255) : Color.WHITE);
            c.drawPath(speaker, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(4 * s);
            p.setStrokeCap(Paint.Cap.ROUND);
            if (off) {
                p.setColor(ORANGE);
                c.drawLine(cx + 12 * s, cy - 10 * s, cx + 30 * s, cy + 10 * s, p);
                c.drawLine(cx + 30 * s, cy - 10 * s, cx + 12 * s, cy + 10 * s, p);
            } else {
                p.setColor(Color.WHITE);
                r.set(cx - 2 * s, cy - 14 * s, cx + 22 * s, cy + 14 * s);
                c.drawArc(r, -50, 100, false, p);
                if (vol * 2 > max) {
                    r.set(cx - 8 * s, cy - 24 * s, cx + 32 * s, cy + 24 * s);
                    c.drawArc(r, -50, 100, false, p);
                }
            }

            // bar
            float left = 124 * s, right = w - 120 * s, bh = 10 * s;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(55, 255, 255, 255));
            r.set(left, cy - bh / 2, right, cy + bh / 2);
            c.drawRoundRect(r, bh / 2, bh / 2, p);
            float frac = off ? 0f : vol / (float) max;
            if (frac > 0) {
                p.setColor(ORANGE);
                r.set(left, cy - bh / 2, left + (right - left) * frac, cy + bh / 2);
                c.drawRoundRect(r, bh / 2, bh / 2, p);
                p.setColor(Color.WHITE);
                c.drawCircle(left + (right - left) * frac, cy, 11 * s, p);
            }

            // level
            p.setColor(Color.WHITE);
            p.setTextSize(36 * s);
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setTextAlign(Paint.Align.RIGHT);
            String t = muted ? "Mut" : String.valueOf(Math.round(100f * vol / max));
            c.drawText(t, w - 44 * s, cy + 13 * s, p);
        }
    }
}
