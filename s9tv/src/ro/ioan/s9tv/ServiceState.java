package ro.ioan.s9tv;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;

/** Is our accessibility service (remote buttons + dictation) switched on? */
final class ServiceState {
    private ServiceState() {}

    static boolean on(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        String me = new ComponentName(c, VoiceKeyService.class).flattenToString();
        String meShort = new ComponentName(c, VoiceKeyService.class).flattenToShortString();
        TextUtils.SimpleStringSplitter sp = new TextUtils.SimpleStringSplitter(':');
        sp.setString(on);
        while (sp.hasNext()) {
            String s = sp.next();
            if (s.equalsIgnoreCase(me) || s.equalsIgnoreCase(meShort)) return true;
        }
        return false;
    }
}
