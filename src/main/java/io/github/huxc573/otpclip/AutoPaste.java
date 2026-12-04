package io.github.huxc573.otpclip;

import android.app.ActivityManager;
import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.PowerManager;
import android.util.Log;

import java.util.List;

import io.github.libxposed.api.XposedModule;

/**
 * 自动粘贴：把验证码按数字键注入到当前焦点输入框。
 *
 * 不走输入法进程。LSPosed 里常见做法（如 XposedSmsCode）：hook 跑在 com.android.phone / com.android.systemui
 * 里（uid 1000+，持有 INJECT_EVENTS），用 InputManager.injectInputEvent 逐字符发按键，
 * 任何 App 的输入框都能收到，不需要把输入法加进作用域。
 *
 * 只在亮屏、未锁屏、前台不是桌面/本应用时注入，3 秒内只注入一次。
 */
final class AutoPaste {

    private static final String TAG = OtpModule.TAG;
    private static final long COOLDOWN_MS = 3000L;
    private static final String SELF = "io.github.huxc573.otpclip";

    private static long lastAt;

    private AutoPaste() {}

    static void input(XposedModule m, String code) {
        if (code == null || code.isEmpty()) return;
        boolean on = Prefs.get(m, Prefs.KEY_AUTO_PASTE);
        m.log(Log.DEBUG, TAG, "paste gate auto_paste=" + on);
        if (!on) return;

        Context c = Clip.context();
        if (c == null) return;

        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) return;

            KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) return;

            // 桌面/本应用不注入，避免数字键落到搜索框或设置页
            String top = topPackage(c);
            if (top != null && (top.equals(SELF) || top.equals(c.getPackageName())
                    || top.equals(homePackage(c)))) {
                return;
            }

            long now = System.currentTimeMillis();
            synchronized (AutoPaste.class) {
                if (now - lastAt < COOLDOWN_MS) return;
                lastAt = now;
            }

            final String text = code;
            final String where = top;
            new Thread(() -> {
                try {
                    // sendStringSync 走 InputManager.injectInputEvent，需要 INJECT_EVENTS；
                    // 本进程 uid 1000+/1001 自带该权限。必须在非主线程调用。
                    new Instrumentation().sendStringSync(text);
                    m.log(Log.INFO, TAG, "auto-pasted " + text.length() + " digits into " + where);
                } catch (Throwable t) {
                    m.log(Log.WARN, TAG, "inject failed: " + t);
                }
            }, "otp-paste").start();
        } catch (Throwable t) {
            m.log(Log.DEBUG, TAG, "auto-paste skipped: " + t);
        }
    }

    @SuppressWarnings("deprecation")
    private static String topPackage(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty()) return null;
            ComponentName cn = tasks.get(0).topActivity;
            return cn == null ? null : cn.getPackageName();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String homePackage(Context c) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = c.getPackageManager().resolveActivity(home, 0);
            return ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
        } catch (Throwable t) {
            return null;
        }
    }
}
