package io.github.huxc573.otpclip;

import android.app.Application;

import androidx.annotation.NonNull;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 模块 App 的 Application：向框架注册 service 监听。
 *
 * 框架通过 {@code <包名>.XposedService} 这个 provider 把 binder 送进来，
 * 绑定后设置页就能读写 RemotePreferences（数据存在 LSPosed 数据库里，
 * 被注入的 phone / systemui 进程读的是同一份）。
 */
public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        // direct boot 下（设备锁定）只需 provider 可用即可，别去碰框架服务
        try {
            if (android.os.Build.VERSION.SDK_INT >= 24) {
                android.os.UserManager um = getSystemService(android.os.UserManager.class);
                if (um != null && !um.isUserUnlocked()) return;
            }
        } catch (Throwable ignored) {
        }
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(@NonNull XposedService service) {
                    Prefs.onServiceBind(service);
                }

                @Override
                public void onServiceDied(@NonNull XposedService service) {
                    Prefs.onServiceDied();
                }
            });
        } catch (Throwable ignored) {
            // 没装框架时设置页仍能打开，只是开关不生效
        }
    }
}
