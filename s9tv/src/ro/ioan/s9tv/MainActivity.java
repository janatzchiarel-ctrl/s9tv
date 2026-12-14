package ro.ioan.s9tv;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/**
 * The S9 TV icon on the phone, with no UI of its own: the phone stays a normal phone.
 * With DeX running it shows the TV home (TvActivity) on the TV; otherwise the S9 TV settings.
 */
public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!DexAdapter.startTv(this)) Ui.start(this, new Intent(this, SettingsActivity.class));
        finish();
    }
}
