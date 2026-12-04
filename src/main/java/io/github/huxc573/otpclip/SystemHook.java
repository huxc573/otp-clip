package io.github.huxc573.otpclip;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 锁屏期间只对输入法放开剪贴板读取。
 *
 * AOSP {@code ClipboardService.getPrimaryClip} 里 {@code || isDeviceLocked(...)} 一律返回 null，
 * 写入不受限、读取全挡。后果是锁屏时输入法读不到刚写入的验证码，跨设备剪贴板同步要等解锁。
 * 这里 hook 的就是那一处判定：调用方是已启用的输入法时返回 false（视为未锁屏），其余照旧。
 *
 * 判断依据取系统自己的 {@code Settings.Secure.ENABLED_INPUT_METHODS}，不写死任何包名，
 * 换输入法自动生效；停用某输入法即失去该放行。
 */
final class SystemHook {

    private static final String TAG = OtpModule.TAG;
    private static final String CLS = "com.android.server.clipboard.ClipboardService";
    private static final String KEY_IME = "enabled_input_methods";
    private static final long TTL = 10_000L;

    private static volatile String[] imePkgs;
    private static volatile long imeAt;
    private static final Set<Integer> ALLOWED = new HashSet<>();

    private SystemHook() {}

    static void install(XposedModule m, ClassLoader cl) {
        Class<?> cs = null;
        Throwable err = null;
        Context sys = systemContext();
        for (ClassLoader l : new ClassLoader[]{cl,
                sys == null ? null : sys.getClassLoader(),
                OtpModule.class.getClassLoader(),
                ClassLoader.getSystemClassLoader()}) {
            if (l == null) continue;
            try {
                cs = Class.forName(CLS, false, l);
                break;
            } catch (Throwable t) {
                err = t;
            }
        }
        if (cs == null) {
            m.log(Log.WARN, TAG, "ClipboardService not found: " + err);
            return;
        }
        int n = 0;
        for (Method md : cs.getDeclaredMethods()) {
            if (!"isDeviceLocked".equals(md.getName()) || md.getParameterCount() != 2) continue;
            try {
                m.hook(md)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            int uid = Binder.getCallingUid();
                            if (uid != Process.myUid() && isIme(uid)) {
                                if (ALLOWED.add(uid)) {
                                    Diag.i(TAG, "clipboard read allowed while locked, uid=" + uid);
                                }
                                return false;
                            }
                            return chain.proceed();
                        });
                n++;
            } catch (Throwable t) {
                m.log(Log.WARN, TAG, "hook isDeviceLocked failed: " + t);
            }
        }
        m.log(Log.INFO, TAG, "system hooks installed: " + n);
    }

    private static boolean isIme(int uid) {
        try {
            String[] pkgs = packages(uid);
            if (pkgs == null || pkgs.length == 0) return false;
            String[] ime = imes(SystemClock.elapsedRealtime());
            for (String p : pkgs) {
                for (String i : ime) {
                    if (i.equals(p)) return true;
                }
            }
        } catch (Throwable t) {
            Diag.w(TAG, "ime check failed: " + t);
        }
        return false;
    }

    private static String[] packages(int uid) {
        Context ctx = systemContext();
        if (ctx == null) return null;
        PackageManager pm = ctx.getPackageManager();
        return pm == null ? null : pm.getPackagesForUid(uid);
    }

    private static String[] imes(long now) {
        String[] c = imePkgs;
        if (c != null && now - imeAt < TTL) return c;
        Set<String> out = new HashSet<>();
        try {
            Context ctx = systemContext();
            if (ctx != null) {
                String v = Settings.Secure.getString(ctx.getContentResolver(), KEY_IME);
                if (v != null) {
                    for (String id : v.split(":")) {
                        int p = id.indexOf('/');
                        String pkg = p > 0 ? id.substring(0, p) : id.trim();
                        if (!pkg.isEmpty()) out.add(pkg);
                    }
                }
            }
        } catch (Throwable t) {
            Diag.w(TAG, "read enabled ime failed: " + t);
        }
        c = out.toArray(new String[0]);
        imePkgs = c;
        imeAt = now;
        return c;
    }

    /** system_server 里的 system context；拿不到就返回 null，调用方按“不是输入法”处理。 */
    private static Context systemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object th = at.getMethod("currentActivityThread").invoke(null);
            if (th == null) return null;
            return (Context) at.getMethod("getSystemContext").invoke(th);
        } catch (Throwable t) {
            return null;
        }
    }
}
