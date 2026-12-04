package io.github.huxc573.otpclip;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.service.XposedService;

/**
 * 开关读写（libxposed API 102 的 RemotePreferences）。
 *
 * 注入进程：{@link #get} 经 {@code XposedInterface.getRemotePreferences} 读 LSPosed 数据库；
 * 设置页：经 {@code XposedService.getRemotePreferences} 读同一份。
 * 没连上框架时设置页退回本地 SP，只影响界面显示，不影响 hook。
 */
public final class Prefs {

    public static final String FILE = "settings";

    public static final String KEY_SMS = "sms_enabled";
    public static final String KEY_NOTIFY = "notify_enabled";
    public static final String KEY_HIDE_ICON = "hide_icon";
    public static final String KEY_AUTO_PASTE = "auto_paste";
    public static final String KEY_KW = "keyword_regex";
    public static final String KEY_CODE = "code_regex";
    /** 同一验证码的静默间隔（秒），0 表示不去重。 */
    public static final String KEY_DEDUP = "dedup_seconds";
    /** 免 root 兜底（含前台服务保活），默认关。 */
    public static final String KEY_FALLBACK = "fallback_enabled";
    public static final int DEF_DEDUP = 60;

    private static final String LOCAL = "ui_local";

    /** 本地副本（设置页用；hook 侧读不到这个文件）。 */
    static SharedPreferences localOf(Context c) {
        return c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE);
    }


    private static volatile SharedPreferences remote;
    private static volatile XposedService service;

    private Prefs() {}

    public static boolean defaultOf(String key) {
        // 自动粘贴、隐藏图标默认关，其余开
        return !KEY_AUTO_PASTE.equals(key) && !KEY_HIDE_ICON.equals(key)
                && !KEY_FALLBACK.equals(key);
    }

    // ---------------- 注入进程 ----------------

    public static boolean get(XposedInterface xp, String key) {
        boolean def = defaultOf(key);
        try {
            // 先问应用当前值：改完立刻生效，不受注入进程启动时的快照影响
            String v = LivePrefs.get(key);
            if (v != null) return "1".equals(v);
        } catch (Throwable ignored) {
        }
        try {
            // 每次都向框架要一份，不缓存：缓存过会把上一次的值一直用到进程重启
            return xp.getRemotePreferences(FILE).getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static String str(XposedInterface xp, String key, String def) {
        try {
            String f = LivePrefs.get(key);
            if (f != null && !f.isEmpty()) return f;
        } catch (Throwable ignored) {
        }
        try {
            String v = xp.getRemotePreferences(FILE).getString(key, def);
            return v == null || v.isEmpty() ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    public static int intValue(XposedInterface xp, String key, int def) {
        try {
            String f = LivePrefs.get(key);
            if (f != null && f.length() > 0) return Integer.parseInt(f);
        } catch (Throwable ignored) {
        }
        try {
            return xp.getRemotePreferences(FILE).getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    // ---------------- 设置页 ----------------

    public static void onServiceBind(XposedService s) {
        service = s;
        try {
            remote = s.getRemotePreferences(FILE);
        } catch (Throwable ignored) {
        }
    }

    public static void onServiceDied() {
        remote = null;
        service = null;
    }

    public static boolean isConnected() {
        return remote != null;
    }

    public static XposedService service() {
        return service;
    }

    public static boolean read(Context c, String key) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                return p.getBoolean(key, defaultOf(key));
            } catch (Throwable ignored) {
            }
        }
        return c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)
                .getBoolean(key, defaultOf(key));
    }

    public static void write(Context c, String key, boolean value) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                p.edit().putBoolean(key, value).commit();
            } catch (Throwable ignored) {
            }
        }
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)
                .edit().putBoolean(key, value).commit();
    }

    public static String readStr(Context c, String key, String def) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                String v = p.getString(key, def);
                if (v != null && !v.isEmpty()) return v;
            } catch (Throwable ignored) {
            }
        }
        return c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE).getString(key, def);
    }

    public static void writeStr(Context c, String key, String value) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                p.edit().putString(key, value).commit();
            } catch (Throwable ignored) {
            }
        }
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)
                .edit().putString(key, value).commit();
    }

    public static int readInt(Context c, String key, int def) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                return p.getInt(key, def);
            } catch (Throwable ignored) {
            }
        }
        return c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE).getInt(key, def);
    }

    public static void writeInt(Context c, String key, int value) {
        SharedPreferences p = remote;
        if (p != null) {
            try {
                p.edit().putInt(key, value).commit();
            } catch (Throwable ignored) {
            }
        }
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)
                .edit().putInt(key, value).commit();
    }
}
