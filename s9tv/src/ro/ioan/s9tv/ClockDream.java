package ro.ioan.s9tv;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Random;

/** Screensaver: big dimmed clock that drifts every minute to avoid burn-in. */
public class ClockDream extends DreamService {
    private static final Locale RO = new Locale("ro", "RO");
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private LinearLayout box;
    private TextView time, date;
    private FrameLayout root;
    private int lastMinute = -1;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            update();
            h.postDelayed(this, 1000);
        }
    };

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(false);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        time = Ui.text(this, "", 96, 0xCCFFFFFF, false);
        time.setGravity(Gravity.CENTER);
        date = Ui.text(this, "", 22, 0x80FFFFFF, false);
        date.setGravity(Gravity.CENTER);
        box.addView(time);
        box.addView(date);
        root.addView(box, new FrameLayout.LayoutParams(-2, -2));
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        h.post(tick);
    }

    @Override
    public void onDreamingStopped() {
        h.removeCallbacks(tick);
        super.onDreamingStopped();
    }

    private void update() {
        boolean h24 = new Prefs(this).clock24();
        Date now = new Date();
        time.setText(new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", RO).format(now));
        String d = new SimpleDateFormat("EEEE, d MMMM", RO).format(now);
        date.setText(d.substring(0, 1).toUpperCase(RO) + d.substring(1));

        @SuppressWarnings("deprecation") int minute = now.getMinutes();
        if (minute != lastMinute && root.getWidth() > 0 && box.getWidth() > 0) {
            lastMinute = minute;
            int maxX = Math.max(1, root.getWidth() - box.getWidth());
            int maxY = Math.max(1, root.getHeight() - box.getHeight());
            box.animate().x(rnd.nextInt(maxX)).y(rnd.nextInt(maxY)).setDuration(1500).start();
        }
    }
}
