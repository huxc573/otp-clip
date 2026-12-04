package io.github.huxc573.otpclip;

import android.app.Notification;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 通知：hook framework 的 {@code NotificationListenerService$NotificationListenerWrapper}。
 *
 * 这个内部类是框架侧所有通知监听服务的共同入口，在 SystemUI 进程里执行，
 * 不依赖 ROM 的 SystemUI 类名（MIUI/HyperOS/Flyme 改了 SystemUI 也照样命中）。
 * 再按两个常见 SystemUI 类名挂一遍作兜底，重复命中由 Clip 的跨进程去重挡掉。
 */
final class NotifyHook {

    private static final String TAG = OtpModule.TAG;
    private static final String WRAPPER =
            "android.service.notification.NotificationListenerService$NotificationListenerWrapper";
    private static final String[] FALLBACK = {
            "com.android.systemui.statusbar.NotificationListener",
            "com.android.systemui.statusbar.NotificationListenerWithPlugins"
    };

    private NotifyHook() {}

    static void install(XposedModule m, ClassLoader cl) {
        int n = 0;
        try {
            Class<?> w = Class.forName(WRAPPER, false, cl);
            for (Method md : w.getDeclaredMethods()) {
                if (!"onNotificationPosted".equals(md.getName())) continue;
                if (hook(m, md)) n++;
            }
        } catch (Throwable t) {
            m.log(Log.WARN, TAG, "wrapper not found: " + t);
        }
        for (String name : FALLBACK) {
            try {
                Class<?> c = Class.forName(name, false, cl);
                for (Method md : c.getDeclaredMethods()) {
                    if (!"onNotificationPosted".equals(md.getName())) continue;
                    if (hook(m, md)) n++;
                }
            } catch (Throwable ignored) {
            }
        }
        m.log(Log.INFO, TAG, "notify hooks installed: " + n);
    }

    private static boolean hook(XposedModule m, Method md) {
        try {
            m.hook(md)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object r = chain.proceed();
                        try {
                            onPosted(m, chain.getThisObject(), chain.getArgs());
                        } catch (Throwable ignored) {
                        }
                        return r;
                    });
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void onPosted(XposedModule m, Object thisObject, java.util.List<Object> args) {
        if (!Prefs.get(m, Prefs.KEY_NOTIFY)) return;
        StatusBarNotification sbn = unwrap(args);
        if (sbn == null) return;

        Clip.offerFromService(Clip.serviceOf(thisObject));

        Notification n = sbn.getNotification();
        if (n == null) return;
        if (stale(n, sbn.getPackageName())) return;
        String text = Otp.join(
                n.tickerText,
                str(n.extras.getCharSequence(Notification.EXTRA_TITLE)),
                str(n.extras.getCharSequence(Notification.EXTRA_TEXT)),
                str(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)),
                str(n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)),
                str(n.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        );
        String code = Otp.extract(text,
                Prefs.str(m, Prefs.KEY_KW, Otp.DEF_KEYWORD),
                Prefs.str(m, Prefs.KEY_CODE, Otp.DEF_CODE));
        m.log(Log.DEBUG, TAG, "post " + sbn.getPackageName() + (code == null ? " no-code" : " hit"));
        if (code != null && Clip.copy(code, sbn.getPackageName(),
                Prefs.intValue(m, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP))) {
            AutoPaste.input(m, code);
        }
    }

    /**
     * 只处理刚发布的通知。
     *
     * 短信/聊天类应用会在来新消息时把整段会话（含上一条）重新 post 一遍，
     * 汇总通知里也常带着旧码；照单全收会把已经复制好的新码又用旧码盖掉。
     * 规则两条：分组汇总通知不处理；{@code when} 早于当前 2 分钟以上的按旧通知处理。
     */
    static boolean stale(Notification n, String pkg) {
        // 会话汇总通知带着历史消息，旧码会把刚复制的新码盖掉
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
            Diag.d(TAG, "skip summary " + pkg);
            return true;
        }
        long when = n.when;
        if (when > 0 && System.currentTimeMillis() - when > 120_000L) {
            Diag.d(TAG, "skip stale " + pkg + " age="
                    + ((System.currentTimeMillis() - when) / 1000) + "s");
            return true;
        }
        return false;
    }

    private static StatusBarNotification unwrap(java.util.List<Object> args) {
        for (Object a : args) {
            if (a instanceof StatusBarNotification) return (StatusBarNotification) a;
            if (a == null) continue;
            if (a.getClass().getName().endsWith("IStatusBarNotificationHolder")) {
                try {
                    Object v = a.getClass().getMethod("get").invoke(a);
                    if (v instanceof StatusBarNotification) return (StatusBarNotification) v;
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static String str(CharSequence cs) {
        return cs == null ? null : cs.toString();
    }
}
