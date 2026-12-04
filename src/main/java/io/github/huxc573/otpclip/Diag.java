package io.github.huxc573.otpclip;

import android.util.Log;

import io.github.libxposed.api.XposedModule;

/**
 * 诊断输出：注入进程里一律走模块日志（{@code XposedModule.log}）。
 *
 * 直接 {@code android.util.Log} 只进 logcat，LSPosed 的持久日志文件里收不到，
 * 事后取证的只有模块日志这一份。设置页等非注入进程没有模块实例，退回 Log。
 */
final class Diag {

    private static volatile XposedModule module;

    private Diag() {}

    static void bind(XposedModule m) {
        module = m;
    }

    static void d(String tag, String msg) {
        write(Log.DEBUG, tag, msg);
    }

    static void i(String tag, String msg) {
        write(Log.INFO, tag, msg);
    }

    static void w(String tag, String msg) {
        write(Log.WARN, tag, msg);
    }

    private static void write(int level, String tag, String msg) {
        XposedModule m = module;
        if (m != null) {
            try {
                m.log(level, tag, msg);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            Log.println(level, tag, msg);
        } catch (Throwable ignored) {
        }
    }
}
