package io.github.huxc573.otpclip;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/**
 * 桌面图标开关。桌面图标是 manifest 里的 {@code .Launcher}（activity-alias），
 * 禁用它不影响 SettingsActivity —— 后者带 CATEGORY_INFO，LSPosed 管理器与
 * 系统「应用信息」页仍能打开设置。
 */
final class IconHider {

    private static final String ALIAS = "io.github.huxc573.otpclip.Launcher";

    private IconHider() {}

    static void apply(Context c, boolean hide) {
        try {
            ComponentName cn = new ComponentName(c.getPackageName(), ALIAS);
            c.getPackageManager().setComponentEnabledSetting(
                    cn,
                    hide ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) {
        }
    }
}
