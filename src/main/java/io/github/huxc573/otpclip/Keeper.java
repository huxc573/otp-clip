package io.github.huxc573.otpclip;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;

/**
 * 免 root 模式的保活：前台服务 + 常驻通知。
 *
 * 非 root 只有 {@link ListenService} 一条路径，它由系统绑定，但应用进程被回收后
 * 去重表（在设置 provider 的内存里）会清空，同一条通知重发时会再复制一次。
 * 开关打开时挂一个最低优先级的前台服务，让进程常驻；同时引导用户把本应用
 * 加入电池优化白名单，否则深度休眠下仍会被冻结。
 *
 * 默认关闭：有 LSPosed 的用户不需要这条路径。
 */
final class Keeper {

    static final int ID = 0x0c1d;
    static volatile boolean running;
    private static final String CH = "keepalive";

    private Keeper() {}

    static boolean isRunning() {
        return running;
    }

    static void apply(Context c, boolean on) {
        try {
            Intent i = new Intent(c, Svc.class);
            if (on) {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
                else c.startService(i);
            } else {
                c.stopService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 申请忽略电池优化；系统不给直接弹就用设置页兜底。 */
    static void askBattery(Context c) {
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName())) return;
        } catch (Throwable ignored) {
            return;
        }
        try {
            c.startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + c.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            try {
                c.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable ignored) {
            }
        }
    }

    public static class Svc extends Service {

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }

        @Override
        public void onDestroy() {
            running = false;
            super.onDestroy();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            try {
                NotificationManager nm = (NotificationManager)
                        getSystemService(Context.NOTIFICATION_SERVICE);
                Notification.Builder b;
                if (Build.VERSION.SDK_INT >= 26) {
                    if (nm != null) {
                        NotificationChannel ch = new NotificationChannel(CH,
                                getString(R.string.keep_channel), NotificationManager.IMPORTANCE_MIN);
                        ch.setShowBadge(false);
                        nm.createNotificationChannel(ch);
                    }
                    b = new Notification.Builder(this, CH);
                } else {
                    b = new Notification.Builder(this);
                }
                b.setSmallIcon(R.drawable.ic_notify)
                        .setContentTitle(getString(R.string.keep_title))
                        .setContentText(getString(R.string.keep_text))
                        .setOngoing(true)
                        .setPriority(Notification.PRIORITY_MIN);
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(ID, b.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(ID, b.build());
                }
                running = true;
            } catch (Throwable ignored) {
            }
            return START_STICKY;
        }
    }
}
