package io.github.huxc573.otpclip;

import android.app.KeyguardManager;
import android.content.ClipData;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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
 *
 * 另在读取入口 {@code getPrimaryClip} 与写入入口 {@code setPrimaryClip} 各挂一个只读探针，
 * 记录调用方 uid、是否输入法、真实锁屏状态与结果。放行日志只在「走到 isDeviceLocked」时才写，
 * 而 {@code clipboardAccessAllowed(...) || isDeviceLocked(...)} 会短路——换了输入法或没有焦点时
 * 根本到不了 isDeviceLocked，只看放行日志分不清「没人读」和「读被挡」。探针挂在入口，两种情况都看得见。
 */
final class SystemHook {

    private static final String TAG = OtpModule.TAG;
    private static final String CLS = "com.android.server.clipboard.ClipboardService";
    private static final String KEY_IME = "enabled_input_methods";
    private static final long TTL = 10_000L;

    private static volatile String[] imePkgs;
    private static volatile long imeAt;

    /** 同一 uid 的同类日志 1 秒内只记一次。不做全量去重：去重会让「第二次读取」不留痕，误判成没读。 */
    private static final ConcurrentHashMap<String, Long> LAST =
            new ConcurrentHashMap<>();

    private SystemHook() {}

    /** onPackageReady 在 system_server 里会回调多次，重复 hook 会叠加，只装一次。 */
    private static volatile boolean installed;

    static void install(XposedModule m, ClassLoader cl) {
        if (installed) return;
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
        int locks = 0;
        int reads = 0;
        int writes = 0;
        List<Class<?>> list = targets(cs);
        StringBuilder seen = new StringBuilder();
        for (Class<?> c : list) {
            seen.append(c.getSimpleName()).append('(').append(c.getDeclaredMethods().length).append(") ");
        }
        m.log(Log.INFO, TAG, "targets: " + seen);
        for (Class<?> c : list) {
            for (Method md : c.getDeclaredMethods()) {
                String name = md.getName();
                try {
                    if ("isDeviceLocked".equals(name)) {
                        // A13 是 isDeviceLocked(int userId)，A14+ 才多一个 deviceId，两个都认
                        m.hook(md)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    int uid = Binder.getCallingUid();
                                    if (uid != Process.myUid() && isIme(uid)) {
                                        if (mark("allow|" + uid, 1000L)) {
                                            Diag.i(TAG, "clipboard read allowed while locked, uid=" + uid
                                                    + " " + nameOf(uid));
                                        }
                                        return false;
                                    }
                                    return chain.proceed();
                                });
                        locks++;
                    } else if ("getPrimaryClip".equals(name)) {
                        m.hook(md)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    int uid = Binder.getCallingUid();
                                    Object r = chain.proceed();
                                    probe("read", uid, r == null ? "null" : "clip");
                                    return r;
                                });
                        reads++;
                    } else if ("setPrimaryClip".equals(name)) {
                        m.hook(md)
                                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                                .intercept(chain -> {
                                    int uid = Binder.getCallingUid();
                                    int len = textLen(chain.getArgs().isEmpty() ? null : chain.getArgs().get(0));
                                    Object r = chain.proceed();
                                    probe("write", uid, len < 0 ? "?" : len + "d");
                                    return r;
                                });
                        writes++;
                    }
                } catch (Throwable t) {
                    m.log(Log.WARN, TAG, "hook " + c.getSimpleName() + "#" + name + " failed: " + t);
                }
            }
        }
        m.log(Log.INFO, TAG, "system hooks: " + locks + " lock, " + reads + " read, " + writes + " write");
        installed = true;
    }

    /** Binder 实现可能在嵌套类里（AOSP 12+ 是 ClipboardImpl），连同外层一起收集。 */
    private static List<Class<?>> targets(Class<?> root) {
        List<Class<?>> out = new ArrayList<>();
        ArrayDeque<Class<?>> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty() && out.size() < 16) {
            Class<?> c = queue.poll();
            out.add(c);
            try {
                for (Class<?> inner : c.getDeclaredClasses()) queue.add(inner);
            } catch (Throwable ignored) {
            }
        }
        for (String n : new String[]{"$ClipboardImpl", "$ClipboardBinder", "$Impl"}) {
            try {
                Class<?> k = Class.forName(root.getName() + n, false, root.getClassLoader());
                if (!out.contains(k)) out.add(k);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** 只读探针：记录一次剪贴板读写的调用方与结果，不改任何行为。 */
    private static void probe(String op, int uid, String result) {
        try {
            if (!mark(op + '|' + uid, 1000L)) return;
            Diag.i(TAG, "probe " + op + " uid=" + uid + " " + nameOf(uid)
                    + " ime=" + isIme(uid) + " locked=" + locked() + " -> " + result);
        } catch (Throwable t) {
            Diag.w(TAG, "probe failed: " + t);
        }
    }

    /** 节流：同一 key 在 windowMs 内只放行一次。 */
    private static boolean mark(String key, long windowMs) {
        long now = SystemClock.elapsedRealtime();
        Long last = LAST.put(key, now);
        return last == null || now - last >= windowMs;
    }

    /** 真实锁屏状态。走 KeyguardManager，绕开本类对 ClipboardService.isDeviceLocked 的替换。 */
    private static boolean locked() {
        Context ctx = systemContext();
        if (ctx == null) return false;
        try {
            KeyguardManager km = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
            if (km == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) return km.isDeviceLocked();
            return km.isKeyguardLocked();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 写入内容长度，只记长度不记码值。 */
    private static int textLen(Object clip) {
        try {
            if (!(clip instanceof ClipData)) return -1;
            ClipData d = (ClipData) clip;
            if (d.getItemCount() == 0) return 0;
            CharSequence t = d.getItemAt(0).getText();
            return t == null ? 0 : t.length();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String nameOf(int uid) {
        try {
            String[] p = packages(uid);
            if (p != null && p.length > 0) return p[0];
        } catch (Throwable ignored) {
        }
        return "?";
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
