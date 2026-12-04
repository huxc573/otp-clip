package io.github.huxc573.otpclip;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

/**
 * 无 root 兜底：用「通知使用权」在本应用进程内读通知取码，不依赖 LSPosed。
 *
 * 与注入的 hook 同时在场时两边都会命中同一条通知，由 {@link Clip} 的跨进程去重保证只写一次。
 */
public class ListenService extends NotificationListenerService {

    private static final String TAG = OtpModule.TAG;
    private static final String KEY_CONNECTED = "nl_connected";

    /** 设置页判断是否已授权（与系统里「通知使用权」列表一致）。 */
    static boolean granted(Context c) {
        // 部分 ROM（ColorOS）授权后不写回 Settings.Secure，改看服务自身的连接回调
        if (Prefs.localOf(c).getBoolean(KEY_CONNECTED, false)) return true;
        try {
            String flat = Settings.Secure.getString(
                    c.getContentResolver(), "enabled_notification_listeners");
            if (flat == null || flat.isEmpty()) return false;
            String self = new ComponentName(c, ListenService.class).flattenToString();
            for (String p : flat.split(":")) {
                if (p.equalsIgnoreCase(self) || p.startsWith(self + "@")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static void openSettings(Context c) {
        try {
            c.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        } catch (Throwable ignored) {
        }
        try {
            c.startActivity(new Intent(Settings.ACTION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null) return;
            if (!Prefs.read(this, Prefs.KEY_FALLBACK)) return;
            if (!Prefs.read(this, Prefs.KEY_NOTIFY)) return;
            Notification n = sbn.getNotification();
            if (n == null) return;
            if (NotifyHook.stale(n, sbn.getPackageName())) return;

            String text = Otp.join(
                    n.tickerText,
                    str(n.extras.getCharSequence(Notification.EXTRA_TITLE)),
                    str(n.extras.getCharSequence(Notification.EXTRA_TEXT)),
                    str(n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)),
                    str(n.extras.getCharSequence(Notification.EXTRA_SUB_TEXT)),
                    str(n.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
            );
            String code = Otp.extract(text,
                    Prefs.readStr(this, Prefs.KEY_KW, Otp.DEF_KEYWORD),
                    Prefs.readStr(this, Prefs.KEY_CODE, Otp.DEF_CODE));
            if (code == null) return;

            Clip.offer(this);
            if (Clip.copy(code, sbn.getPackageName(),
                    Prefs.readInt(this, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP))) {
                Log.i(TAG, "listener hit " + sbn.getPackageName() + " code=" + code.length() + "d");
            }
        } catch (Throwable t) {
            Log.d(TAG, "listener: " + t);
        }
    }

    /** 授权/取消授权时系统会回调，此处只用于刷新设置页状态。 */
    @Override
    public void onListenerConnected() {
        ComponentName cn = new ComponentName(this, ListenService.class);
        Prefs.localOf(this).edit().putBoolean(KEY_CONNECTED, true).apply();
        Log.i(TAG, "listener connected: " + cn.flattenToShortString());
    }

    @Override
    public void onListenerDisconnected() {
        Prefs.localOf(this).edit().putBoolean(KEY_CONNECTED, false).apply();
        Log.i(TAG, "listener disconnected");
    }

    private static String str(CharSequence cs) {
        return cs == null ? null : cs.toString();
    }
}
