package ro.ioan.s9tv;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;

/**
 * The TV home on the DeX (TV) display: the Acasa home screen (HomeView, the same UI as on
 * the Fire Stick), started by DexAdapter.startTv(). The phone keeps its Samsung launcher.
 */
public class TvActivity extends Activity {
    private HomeView view;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        view = new HomeView(this);
        setContentView(view);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // DeX gone (HDMI unplugged): Android moves our task to the phone screen. The TV
        // home never belongs there, the phone keeps its own launcher.
        if (getWindowManager().getDefaultDisplay().getDisplayId() == android.view.Display.DEFAULT_DISPLAY) {
            finishAndRemoveTask();
            return;
        }
        Prefs prefs = new Prefs(this);
        if (prefs.keepScreenOn()) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Ui.immersive(getWindow(), true);
        HomeView.resumedAt = android.os.SystemClock.uptimeMillis();
        view.reload();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) Ui.immersive(getWindow(), true);
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        view.goHome();                       // Home pressed: back to the dock, first app
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return view.key(keyCode) || super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        view.back();   // the home screen never closes
    }
}
