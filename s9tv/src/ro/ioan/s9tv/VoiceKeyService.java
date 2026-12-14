package ro.ioan.s9tv;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * Catches the remote's microphone button before the system does (so Bixby /
 * Google Assistant don't open), listens, and types the result into whatever
 * text field is focused, in any app.
 */
public class VoiceKeyService extends AccessibilityService implements RecognitionListener {

    static final String ACTION_KEY = "ro.ioan.s9tv.KEY_SEEN";

    private Prefs prefs;
    private WindowManager wm;
    private SpeechRecognizer recognizer;
    private LinearLayout bubble;
    private WindowManager bubbleWm;
    private TextView bubbleText;
    private boolean listening;
    private int swallowUp = -1;
    private final Handler h = new Handler(Looper.getMainLooper());
    private VolumeOverlay volume;

    // ------------------------------------------------- auto-start on the TV

    /** When the DeX display appears (HDMI plugged in), show the TV home on it. */
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { scheduleTvStart(); }
        @Override public void onDisplayRemoved(int id) {
            if (!DexAdapter.dexRunning(VoiceKeyService.this)) DexAdapter.tvImmersive(VoiceKeyService.this, false);
            if (volume != null) volume.hideNow();
        }
        @Override public void onDisplayChanged(int id) {}
    };

    private final Runnable tvStart = new Runnable() {
        @Override public void run() {
            DexAdapter.tvImmersive(VoiceKeyService.this, true);
            DexAdapter.startTv(VoiceKeyService.this);
        }
    };

    /** Samsung puts its own keyboard back when DeX starts: on the TV keep LeanKey. */
    private final android.database.ContentObserver imeObserver = new android.database.ContentObserver(h) {
        @Override public void onChange(boolean selfChange) {
            h.removeCallbacks(tvKeyboard);
            h.postDelayed(tvKeyboard, 700);
        }
    };

    private final Runnable tvKeyboard = new Runnable() {
        @Override public void run() {
            if (DexAdapter.dexRunning(VoiceKeyService.this)) DexAdapter.tvKeyboard(VoiceKeyService.this, true);
        }
    };

    private void scheduleTvStart() {
        h.removeCallbacks(tvStart);
        // DeX draws its own desktop first; start after it so we end up on top.
        h.postDelayed(tvStart, 2500);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = new Prefs(this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        volume = new VolumeOverlay(this);
        DisplayManager dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        if (dm != null) dm.registerDisplayListener(displayListener, h);
        getContentResolver().registerContentObserver(
                android.provider.Settings.Secure.getUriFor("default_input_method"), false, imeObserver);
        if (DexAdapter.dexRunning(this)) scheduleTvStart();
        else DexAdapter.tvImmersive(this, false);   // phone only: normal system bars
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() { cancel(); }

    @Override
    public void onDestroy() {
        h.removeCallbacks(tvStart);
        DisplayManager dm = (DisplayManager) getSystemService(DISPLAY_SERVICE);
        if (dm != null) dm.unregisterDisplayListener(displayListener);
        getContentResolver().unregisterContentObserver(imeObserver);
        h.removeCallbacks(tvKeyboard);
        if (volume != null) volume.hideNow();
        cancel();
        if (recognizer != null) { recognizer.destroy(); recognizer = null; }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ keys

    static boolean isNavKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER: case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_VOLUME_UP: case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_POWER:
                return true;
            default:
                return false;
        }
    }

    private boolean isMicKey(int code) {
        if (prefs.micKey() != 0 && code == prefs.micKey()) return true;
        return code == KeyEvent.KEYCODE_SEARCH
                || code == KeyEvent.KEYCODE_VOICE_ASSIST
                || code == KeyEvent.KEYCODE_ASSIST;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (prefs == null) prefs = new Prefs(this);
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        if (swallowUp == code && !down) { swallowUp = -1; return true; }

        if (down && e.getRepeatCount() == 0) {
            prefs.setLastKey(code);
            Intent seen = new Intent(ACTION_KEY).setPackage(getPackageName()).putExtra("code", code);
            sendBroadcast(seen);

            if (prefs.learnAny() && !isNavKey(code)) {
                prefs.setLearnAny(false);
                swallowUp = code;
                sendBroadcast(new Intent(RemoteActivity.ACTION_LEARNED).setPackage(getPackageName()).putExtra("code", code));
                return true;
            }

            if (prefs.learnMic() && !isNavKey(code)) {
                prefs.setMicKey(code);
                prefs.setLearnMic(false);
                swallowUp = code;
                toast("Buton de microfon salvat: " + KeyEvent.keyCodeToString(code));
                return true;
            }
        }

        // Without DeX the phone is a normal phone: leave every key to the system.
        if (!DexAdapter.dexRunning(this)) {
            if (listening && !down) cancel();
            return false;
        }

        if (listening && code == KeyEvent.KEYCODE_BACK) {
            if (!down) cancel();
            return true;
        }

        // User mapping wins over every default.
        String mapped = prefs.actionFor(code);
        if (mapped != null) {
            if (!down && e.getAction() == KeyEvent.ACTION_UP) {
                if (KeyActions.VOICE.equals(mapped)) {
                    if (listening) stopAndFinish(); else startListening();
                } else {
                    if (listening) cancel();
                    KeyActions.perform(this, mapped);
                }
            }
            return true;
        }

        // Volume on the TV: always the media volume, with the S9 TV indicator instead of
        // Samsung's DeX panel.
        if (VolumeOverlay.isVolumeKey(code) && volume != null) return volume.onKey(e);

        // Remote's Home on the TV goes to the S9 TV home, never to the DeX desktop.
        if (code == KeyEvent.KEYCODE_HOME) {
            if (!down) {
                if (listening) cancel();
                if (!DexAdapter.startTv(this)) performGlobalAction(GLOBAL_ACTION_HOME);
            }
            return true;
        }

        if (isMicKey(code)) {
            if (!down && e.getAction() == KeyEvent.ACTION_UP) {
                if (listening) stopAndFinish(); else startListening();
            }
            return true; // consume both down and up -> no Bixby / Assistant
        }
        return false;
    }

    // ------------------------------------------------------------- recognize

    private void startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Dă permisiunea de microfon din Setări TV");
            Intent i = new Intent(this, SettingsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Nu există serviciu de recunoaștere vocală (instalează/actualizează aplicația Google)");
            return;
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this);
            recognizer.setRecognitionListener(this);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, prefs.voiceLang());
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, prefs.voiceLang());
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        toHome = homeInFront();
        listening = true;
        if (toHome) sendHome("listening", null);
        showBubble("🎤  Ascult…");
        try {
            recognizer.startListening(i);
        } catch (Exception ex) {
            listening = false;
            flashBubble("Microfonul nu a putut porni");
        }
    }

    private void stopAndFinish() {
        if (recognizer != null) recognizer.stopListening();
        showBubble("⏳  Procesez…");
    }

    private void cancel() {
        listening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); } catch (Exception ignored) {}
        }
        hideBubble();
    }

    @Override public void onReadyForSpeech(Bundle params) { showBubble("🎤  Vorbește acum…"); }
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() { showBubble("⏳  Procesez…"); }
    @Override public void onEvent(int eventType, Bundle params) {}

    @Override
    public void onPartialResults(Bundle partial) {
        String t = first(partial);
        if (toHome) { sendHome("partial", t); return; }
        if (t != null && !t.isEmpty()) showBubble("🎤  " + t);
    }

    @Override
    public void onResults(Bundle results) {
        listening = false;
        String t = first(results);
        if (t == null || t.trim().isEmpty()) { flashBubble("Nu am înțeles"); return; }
        t = t.trim();
        if (toHome) { sendHome("final", t); return; }
        boolean ok = insert(t);
        flashBubble((ok ? "✅  " : "📋  ") + t);
    }

    @Override
    public void onError(int error) {
        listening = false;
        String msg;
        switch (error) {
            case SpeechRecognizer.ERROR_NO_MATCH:
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: msg = "Nu am auzit nimic"; break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: msg = "Fără internet pentru recunoaștere"; break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: msg = "Lipsește permisiunea de microfon"; break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: msg = "Recunoașterea e ocupată, mai încearcă"; break;
            default: msg = "Eroare recunoaștere (" + error + ")";
        }
        if (toHome) { sendHome("error", msg); return; }
        flashBubble(msg);
    }

    private static String first(Bundle b) {
        if (b == null) return null;
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return (list == null || list.isEmpty()) ? null : list.get(0);
    }

    // ---------------------------------------------------------- TV home voice

    /** True while dictation goes to the TV home (Acasa voice commands) instead of a text field. */
    private boolean toHome;

    /** The S9 TV home is in front and no text field has focus. */
    private boolean homeInFront() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null
                || !getPackageName().contentEquals(root.getPackageName())) return false;
        AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        return f == null || !f.isEditable();
    }

    /** Same messages Dictare sends to Acasa: listening, partial, error, final. */
    private void sendHome(String state, String text) {
        sendBroadcast(new Intent("ro.ioan.s9tv.VOICE").setClass(this, VoiceReceiver.class)
                .putExtra("state", state).putExtra("text", text));
    }

    // ---------------------------------------------------------------- typing

    /** Types into the focused field. Returns false if it only went to the clipboard. */
    private boolean insert(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo node = root == null ? null : root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);

        if (node != null && node.isEditable()) {
            CharSequence cur = node.getText();
            boolean hint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText();
            String base = (cur == null || hint) ? "" : cur.toString();
            String nt = base.isEmpty() ? text : base + (base.endsWith(" ") ? "" : " ") + text;

            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, nt);
            boolean ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            if (!ok) {
                copy(text);
                ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
            } else {
                Bundle sel = new Bundle();
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, nt.length());
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, nt.length());
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
            }
            if (ok && prefs.autoEnter() && Build.VERSION.SDK_INT >= 30) {
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
            }
            return ok;
        }
        copy(text);
        toast("Niciun câmp de text selectat – textul e copiat (lipește-l)");
        return false;
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("dictare", text));
    }

    // ---------------------------------------------------------------- bubble

    private void showBubble(String text) {
        if (toHome) return;
        h.removeCallbacks(hideRunnable);
        if (bubble == null) {
            // Show the bubble on the TV (DeX display) when DeX runs, else on the phone.
            android.view.Display tv = DexAdapter.dexDisplay(this);
            android.content.Context ctx = this;
            bubbleWm = wm;
            if (tv != null) {
                try {
                    ctx = createDisplayContext(tv);
                    bubbleWm = (WindowManager) ctx.getSystemService(WINDOW_SERVICE);
                } catch (Exception e) { ctx = this; bubbleWm = wm; }
            }
            bubble = new LinearLayout(ctx);
            bubble.setOrientation(LinearLayout.HORIZONTAL);
            bubble.setGravity(Gravity.CENTER);
            int p = Ui.dp(this, 18);
            bubble.setPadding(Ui.dp(this, 28), p, Ui.dp(this, 28), p);
            bubble.setBackground(Ui.rounded(this, 0xEE1C1F3A, 40));
            bubbleText = Ui.text(ctx, "", 22, Ui.TEXT, true);
            bubbleText.setMaxWidth(getResources().getDisplayMetrics().widthPixels * 8 / 10);
            bubble.addView(bubbleText);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.y = Ui.dp(this, 60);
            try { bubbleWm.addView(bubble, lp); } catch (Exception e) {
                // Android 10 may refuse accessibility overlays off the phone screen.
                if (bubbleWm != wm) {
                    try { bubbleWm = wm; wm.addView(bubble, lp); } catch (Exception e2) { bubble = null; toast(text); return; }
                } else { bubble = null; toast(text); return; }
            }
        }
        bubbleText.setText(text);
    }

    private final Runnable hideRunnable = new Runnable() {
        @Override public void run() { hideBubble(); }
    };

    private void flashBubble(String text) {
        if (toHome) return;
        showBubble(text);
        h.removeCallbacks(hideRunnable);
        h.postDelayed(hideRunnable, 1800);
    }

    private void hideBubble() {
        h.removeCallbacks(hideRunnable);
        if (bubble != null) {
            try { (bubbleWm != null ? bubbleWm : wm).removeView(bubble); } catch (Exception ignored) {}
            bubble = null;
            bubbleText = null;
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
