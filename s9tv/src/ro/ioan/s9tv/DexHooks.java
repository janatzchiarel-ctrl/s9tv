package ro.ioan.s9tv;

import android.graphics.Rect;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed module (S9 TV): makes the DeX screen behave like a TV box.
 *
 *  - system_server ("android"): every app started on the DeX display opens in the
 *    fullscreen windowing mode instead of a freeform window (also when the app itself
 *    starts a new task, e.g. SmartTube's main screen).
 *  - apps: Samsung's DeX title bar (back / minimise / maximise / close) is not shown
 *    on fullscreen windows. Freeform windows and the phone screen are left alone.
 *
 * Only DeX is touched: on the phone display (id 0) nothing changes.
 */
public class DexHooks implements IXposedHookLoadPackage {
    private static final String TAG = "S9TV-hooks: ";
    private static final int WINDOWING_MODE_FULLSCREEN = 1;
    private static final int WINDOWING_MODE_FREEFORM = 5;
    private static final int DEFAULT_DISPLAY = 0;
    private static final int INVALID_DISPLAY = -1;

    /** DeX's own windows keep their normal behaviour. */
    private static final String[] DEX_SYSTEM = {
        "com.sec.android.app.desktoplauncher", "com.samsung.desktopsystemui",
        "com.sec.android.desktopmode.uiservice" };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) throws Throwable {
        if ("android".equals(lp.packageName) && "android".equals(lp.processName)) {
            hookLaunchParams(lp.classLoader);
            hookWifiPasswords(lp.classLoader);
            hookHome(lp.classLoader);
            hookSystemBars(lp.classLoader);
        }
        // MultiWindowDecorSupport lives in the framework, loaded in every app process.
        hookCaption();
    }

    // ------------------------------------------------------------ system_server

    /**
     * Home on the DeX (TV) display: the S9 TV home instead of the DeX desktop. Samsung handles
     * the Home key before accessibility services see it, so this is done where home starts:
     * RootActivityContainer.startHomeOnDisplay(userId, reason, displayId, allowInstrumenting,
     * fromHomeKey). Only the Home key is redirected; DeX still starts its desktop itself.
     */
    private static void hookHome(ClassLoader cl) {
        try {
            Class<?> rac = Class.forName("com.android.server.wm.RootActivityContainer", false, cl);
            XposedBridge.hookAllMethods(rac, "startHomeOnDisplay", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args.length < 5 || !(p.args[4] instanceof Boolean)) return;
                        int display = (Integer) p.args[2];
                        if (display == DEFAULT_DISPLAY || display == INVALID_DISPLAY) return;
                        if (!(Boolean) p.args[4]) return;  // not the Home key
                        Object atms = field(p.thisObject, "mService");
                        final android.content.Context ctx = (android.content.Context) field(atms, "mContext");
                        final int d = display;
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                            @Override public void run() { startTv(ctx, d); }
                        });
                        p.setResult(Boolean.TRUE);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "home: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "home hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "RootActivityContainer: " + t);
        }
    }

    private static final int HIDE_NAVIGATION = 0x2;   // View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
    private static int barsLogged;

    /**
     * DeX taskbar while the keyboard is open: on the DeX display the taskbar is the navigation
     * bar, and DisplayPolicy.updateSystemBarsLw drops HIDE_NAVIGATION while the IME is shown.
     * On the TV a window that asked for a hidden navigation bar keeps it hidden.
     */
    private static void hookSystemBars(ClassLoader cl) {
        try {
            Class<?> dp = Class.forName("com.android.server.wm.DisplayPolicy", false, cl);
            XposedBridge.hookAllMethods(dp, "updateSystemBarsLw", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (p.args.length < 3 || !(p.args[2] instanceof Integer)) return;
                        Object r = p.getResult();
                        if (!(r instanceof android.util.Pair)) return;
                        android.util.Pair<?, ?> pair = (android.util.Pair<?, ?>) r;
                        if (!(pair.first instanceof Integer)) return;
                        Object dc = field(p.thisObject, "mDisplayContent");
                        int display = (Integer) dc.getClass().getMethod("getDisplayId").invoke(dc);
                        if (display == DEFAULT_DISPLAY) return;
                        int req = (Integer) p.args[2], res = (Integer) pair.first;
                        if ((res & HIDE_NAVIGATION) != 0) return;
                        if (barsLogged < 5) {
                            barsLogged++;
                            XposedBridge.log(TAG + "bars display " + display + " req 0x"
                                    + Integer.toHexString(req) + " res 0x" + Integer.toHexString(res));
                        }
                        if ((req & HIDE_NAVIGATION) == 0) return;
                        p.setResult(new android.util.Pair<Object, Object>(res | HIDE_NAVIGATION, pair.second));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "bars: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "system bars hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "DisplayPolicy: " + t);
        }
    }

    private static void startTv(android.content.Context ctx, int display) {
        try {
            android.content.Intent i = new android.content.Intent()
                    .setClassName("ro.ioan.s9tv", "ro.ioan.s9tv.TvActivity")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                            | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            android.app.ActivityOptions o = android.app.ActivityOptions.makeBasic();
            o.setLaunchDisplayId(display);
            try {
                Method m = android.app.ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class);
                m.invoke(o, WINDOWING_MODE_FULLSCREEN);
            } catch (Throwable ignored) {
            }
            Method asUser = android.content.Context.class.getMethod("startActivityAsUser",
                    android.content.Intent.class, android.os.Bundle.class, android.os.UserHandle.class);
            Object current = android.os.UserHandle.class.getField("CURRENT").get(null);
            asUser.invoke(ctx, i, o.toBundle(), current);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "start TV: " + t);
        }
    }

    private static void hookLaunchParams(ClassLoader cl) {
        try {
            Class<?> ctrl = Class.forName("com.android.server.wm.LaunchParamsController", false, cl);
            XposedBridge.hookAllMethods(ctrl, "calculate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        forceFullscreen(p.args);
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "calculate: " + t);
                    }
                }
            });
            XposedBridge.log(TAG + "launch params hooked");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "LaunchParamsController: " + t);
        }
    }

    /** calculate(task, layout, activity, source, options, phase, result[, ...]) */
    private static void forceFullscreen(Object[] args) throws Exception {
        if (args.length < 7 || args[6] == null) return;
        Object result = args[6];
        Object activity = args[2];
        if (activity != null && isDexSystem((String) field(activity, "packageName"))) return;

        int display = (Integer) field(result, "mPreferredDisplayId");
        if (display == DEFAULT_DISPLAY || display == INVALID_DISPLAY) return;

        int mode = (Integer) field(result, "mWindowingMode");
        int dexMode = (Integer) field(result, "mDexWindowingMode");
        if (mode != WINDOWING_MODE_FREEFORM && dexMode != WINDOWING_MODE_FREEFORM) return;

        setField(result, "mWindowingMode", WINDOWING_MODE_FULLSCREEN);
        if (dexMode == WINDOWING_MODE_FREEFORM) setField(result, "mDexWindowingMode", WINDOWING_MODE_FULLSCREEN);
        Object bounds = field(result, "mBounds");
        if (bounds instanceof Rect) ((Rect) bounds).setEmpty();
    }

    /**
     * Samsung encrypts saved Wi-Fi passwords with a key kept in Secure Storage, which refuses
     * a system_server with LSPosed in it (SECURE_STORAGE_ERROR_AUTHENTICATION): the encrypted
     * text then reaches the router as the password and Wi-Fi never connects. Store passwords
     * the AOSP way (plain, in the system-only WifiConfigStore); decrypt() already passes
     * plain (quoted) passwords through. The network's password must be entered once again.
     */
    private static void hookWifiPasswords(ClassLoader cl) {
        try {
            Class<?> wpm = Class.forName("com.samsung.android.server.wifi.WifiPasswordManager", false, cl);
            XposedBridge.hookAllMethods(wpm, "encrypt", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (p.args.length == 1) p.setResult(p.args[0]);
                }
            });
            XposedBridge.log(TAG + "wifi passwords: AOSP storage");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "WifiPasswordManager: " + t);
        }
    }

    private static boolean isDexSystem(String pkg) {
        if (pkg == null) return false;
        for (String s : DEX_SYSTEM) if (s.equals(pkg)) return true;
        return false;
    }

    // ------------------------------------------------------------------- apps

    private static boolean captionHooked;

    /**
     * Samsung hides its DeX title bar only for a fullscreen window that is also immersive
     * (MultiWindowDecorSupport.isFullscreenInImmersiveMode). On the TV every fullscreen DeX
     * window counts as immersive, so the bar is gone like for a video player.
     */
    private static synchronized void hookCaption() {
        if (captionHooked) return;
        captionHooked = true;
        try {
            final Class<?> mwds = Class.forName("com.android.internal.policy.MultiWindowDecorSupport");
            final Method isDex = mwds.getDeclaredMethod("isDexEnabled");
            final Method isFull = mwds.getDeclaredMethod("isFullScreen");
            isDex.setAccessible(true);
            isFull.setAccessible(true);
            XC_MethodHook immersive = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    try {
                        if (Boolean.TRUE.equals(p.getResult())) return;
                        if ((Boolean) isDex.invoke(p.thisObject) && (Boolean) isFull.invoke(p.thisObject)) {
                            p.setResult(Boolean.TRUE);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            };
            // isImmersiveMode(vis) hides the bar when the system-UI flags change;
            // isFullscreenInImmersiveMode() is asked on touch / hover and layout.
            XposedBridge.hookAllMethods(mwds, "isImmersiveMode", immersive);
            XposedBridge.hookAllMethods(mwds, "isFullscreenInImmersiveMode", immersive);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "MultiWindowDecorSupport: " + t);
        }
    }

    // ------------------------------------------------------------- reflection

    private static Object field(Object o, String name) throws Exception {
        Field f = findField(o.getClass(), name);
        return f.get(o);
    }

    private static void setField(Object o, String name, Object v) throws Exception {
        findField(o.getClass(), name).set(o, v);
    }

    private static Field findField(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }
}
