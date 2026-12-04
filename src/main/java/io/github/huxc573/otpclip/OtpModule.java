package io.github.huxc573.otpclip;

import android.util.Log;

import androidx.annotation.NonNull;

import io.github.libxposed.api.XposedModule;

/**
 * 验证码直贴 —— 现代 Xposed API（libxposed API 102）入口。
 *
 * 不按包名分派：com.android.phone 进程里会为多个包各回调一次
 * （com.android.phone / com.android.providers.telephony 等），按包名判断会漏。
 * 三个 hook 各自先找类，找不到直接返回，成本可以忽略。
 */
public class OtpModule extends XposedModule {

    static final String TAG = "OtpClip";
    static final String PKG_PHONE = "com.android.phone";
    static final String PKG_SYSUI = "com.android.systemui";
    static final String PROC_SYSTEM = "android";

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        Diag.bind(this);
        log(Log.INFO, TAG, "loaded b1216: process=" + param.getProcessName()
                + ", framework=" + getFrameworkName() + " " + getFrameworkVersion()
                + ", api=" + getApiVersion());
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        ClassLoader cl = param.getClassLoader();
        try {
            SmsHook.install(this, cl);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "sms install failed: " + t);
        }
        try {
            NotifyHook.install(this, cl);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "notify install failed: " + t);
        }
        try {
            SystemHook.install(this, cl);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "system install failed: " + t);
        }
    }
}
