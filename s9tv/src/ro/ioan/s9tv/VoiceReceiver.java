package ro.ioan.s9tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * What the voice button heard, sent by Dictare while Acasa is in front. "state" is listening,
 * partial (text so far), error, or final (the default): only a final text becomes a command.
 */
public class VoiceReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String state = intent.getStringExtra("state");
        String text = intent.getStringExtra("text");
        if (state == null || state.equals("final")) {
            if (text != null && text.trim().length() > 0) HomeView.deliver(text.trim());
        } else {
            HomeView.voiceState(state, text);
        }
    }
}
