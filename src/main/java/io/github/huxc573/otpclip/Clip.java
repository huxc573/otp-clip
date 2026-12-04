package io.github.huxc573.otpclip;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;

import java.lang.reflect.Field;

/**
 * 写剪贴板。同一验证码在静默窗口内只写一次。
 *
 * 去重必须跨进程：短信 hook 在 com.android.phone、通知 hook 在 SystemUI/本应用进程、
 * 无 root 兜底在本应用进程，各进程的静态字段互不可见。所以「这个码最近写过没有」
 * 交给单进程的 {@link SettingsProvider} 判定；能读剪贴板时先看当前剪贴板内容兜一层。
 */
final class Clip {

    private static final String TAG = OtpModule.TAG;

    private static volatile Context ctx;

    private Clip() {}

    /** 由 hook 点把拿得到的 Context 交进来（短信：InboundSmsHandler 构造参数；SystemUI：Service）。 */
    static void offer(Context c) {
        if (c != null && ctx == null) {
            Context app = null;
            try {
                app = c.getApplicationContext();
            } catch (Throwable ignored) {
            }
            ctx = app != null ? app : c;
        }
    }

    /** 从 Service 实例取 Application Context（NotificationListenerService 是 Service）。 */
    static void offerFromService(Object service) {
        if (service == null) return;
        try {
            Context c = (Context) service.getClass().getMethod("getApplicationContext").invoke(service);
            offer(c);
        } catch (Throwable ignored) {
        }
    }

    static Context context() {
        Context c = ctx;
        if (c != null) return c;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                ctx = (Context) app;
                c = ctx;
            }
        } catch (Throwable t) {
            Diag.w(TAG, "ActivityThread fallback failed: " + t);
        }
        if (c == null) Diag.w(TAG, "context still null");
        return c;
    }

    /**
     * 写剪贴板。返回 false 表示这个码在静默窗口内已经写过，调用方应连自动粘贴一起跳过。
     */
    static boolean copy(String code, String from, int dedupSeconds) {
        if (code == null || code.isEmpty()) return false;
        Context c = context();
        if (c == null) {
            Diag.w(TAG, "no context, cannot copy");
            return false;
        }

        long win = Math.max(0, dedupSeconds) * 1000L;
        Diag.d(TAG, "copy enter " + sig(code) + " from " + from);
        if (win > 0) {
            if (inClipboard(c, code, win)) {
                Diag.i(TAG, "skip " + code.length() + "d from " + from + ": already in clipboard");
                return false;
            }
            if (!claim(c, code, win)) {
                Diag.i(TAG, "skip " + code.length() + "d from " + from + ": seen within " + dedupSeconds + "s");
                return false;
            }
        }
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) throw new IllegalStateException("no clipboard service");
            long t0 = System.currentTimeMillis();
            cm.setPrimaryClip(ClipData.newPlainText("验证码", code));
            Diag.i(TAG, "copied " + code.length() + "d from " + from
                    + " in " + (System.currentTimeMillis() - t0) + "ms");
            return true;
        } catch (Throwable t) {
            if (win > 0) release(c, code);
            Diag.w(TAG, "clipboard write failed: " + t);
            return false;
        }
    }

    /** 剪贴板里就是这串码且时间在窗口内，就不必再写。后台进程常被拒读，拒了交给 provider 判。 */
    private static boolean inClipboard(Context c, String code, long win) {
        // getTimestamp 是 API 26 才有的；旧系统拿不到时间就交给 provider 判，不能当成"已在剪贴板"
        if (android.os.Build.VERSION.SDK_INT < 26) return false;
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return false;
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return false;
            CharSequence t = d.getItemAt(0).coerceToText(c);
            if (t == null || !code.contentEquals(t.toString().trim())) return false;
            long ts = d.getDescription() == null ? 0 : d.getDescription().getTimestamp();
            return ts <= 0 || System.currentTimeMillis() - ts < win;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 到应用进程认领这个码；provider 不可用时放行，宁可多复制一次也不要漏。 */
    private static boolean claim(Context c, String code, long win) {
        try {
            Bundle in = new Bundle();
            in.putLong(SettingsProvider.EXTRA_WIN, win);
            Bundle out = c.getContentResolver()
                    .call(SettingsProvider.URI, SettingsProvider.M_CLAIM, code, in);
            if (out == null) {
                Diag.w(TAG, "claim returned null, allow");
                return true;
            }
            boolean fresh = out.getBoolean(SettingsProvider.EXTRA_FRESH, true);
            Diag.d(TAG, "claim " + sig(code) + " fresh=" + fresh);
            return fresh;
        } catch (Throwable t) {
            Diag.w(TAG, "claim failed: " + t);
            return true;
        }
    }

    /** 码值不进日志，只留 8 位指纹，用来判断短信与通知取到的是不是同一个码。 */
    private static String sig(String code) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(code.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void release(Context c, String code) {
        try {
            c.getContentResolver().call(SettingsProvider.URI, SettingsProvider.M_RELEASE, code, null);
        } catch (Throwable ignored) {
        }
    }

    /** 从 NotificationListenerWrapper 里找它的外部 NotificationListenerService 实例。 */
    static Object serviceOf(Object wrapper) {
        if (wrapper == null) return null;
        for (Class<?> c = wrapper.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!NotificationListenerService.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    return f.get(wrapper);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
