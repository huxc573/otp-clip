package io.github.huxc573.otpclip;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

/**
 * 给注入进程读设置用的只读 provider。
 *
 * LSPosed 的 RemotePreferences 在注入进程里是进程启动时的快照：应用里改了开关，
 * 已经在跑的电话 / 系统界面读到的还是旧值。改一次就要重启进程显然不行，
 * 所以把设置从 content://<包名>.settings 暴露出来，hook 侧每次现查，改完立刻生效。
 *
 * 设置只读、只回设置项；不按 uid 限权——注入进程的 uid 因 ROM 而异（AOSP 的 SystemUI 是 1000，
 * 这台 ROM 上是 10130），按固定 uid 白名单会把它们全挡掉，表现为 claim 拿到 null、去重静默失效。
 *
 * 另有一个写入口 {@code call("claim", code)}：用于跨进程去重。短信 hook、通知 hook、
 * 无 root 兜底分处三个进程，静态字段互不可见，只能让单进程的 provider 记「最近写过的码」。
 */
public class SettingsProvider extends ContentProvider {

    static final String AUTHORITY = "io.github.huxc573.otpclip.settings";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String COL_KEY = "k";
    static final String COL_VALUE = "v";

    /** 认领一个验证码：窗口内已见过则返回 fresh=false。 */
    static final String M_CLAIM = "claim";
    /** 剪贴板没写成功时撤回认领，别把这个码误判成已处理。 */
    static final String M_RELEASE = "release";
    static final String EXTRA_WIN = "win";
    static final String EXTRA_FRESH = "fresh";

    private static String lastCode;
    private static long lastAt;

    private static final String[] KEYS = {
            Prefs.KEY_SMS, Prefs.KEY_NOTIFY, Prefs.KEY_AUTO_PASTE, Prefs.KEY_HIDE_ICON,
            Prefs.KEY_KW, Prefs.KEY_CODE, Prefs.KEY_DEDUP
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor c = new MatrixCursor(new String[]{COL_KEY, COL_VALUE});
        if (!allowed()) return c;

        Context ctx = getContext();
        // direct boot（设备锁定）时凭据存储不可读，退回默认值；去重表在内存里，不受影响
        SharedPreferences p = null;
        try {
            if (ctx != null) p = Prefs.localOf(ctx);
        } catch (Throwable ignored) {
        }

        put(c, Prefs.KEY_SMS, p == null || p.getBoolean(Prefs.KEY_SMS, true));
        put(c, Prefs.KEY_NOTIFY, p == null || p.getBoolean(Prefs.KEY_NOTIFY, true));
        put(c, Prefs.KEY_AUTO_PASTE, p != null && p.getBoolean(Prefs.KEY_AUTO_PASTE, false));
        put(c, Prefs.KEY_HIDE_ICON, p != null && p.getBoolean(Prefs.KEY_HIDE_ICON, false));
        c.addRow(new Object[]{Prefs.KEY_KW,
                p == null ? Otp.DEF_KEYWORD : p.getString(Prefs.KEY_KW, Otp.DEF_KEYWORD)});
        c.addRow(new Object[]{Prefs.KEY_CODE,
                p == null ? Otp.DEF_CODE : p.getString(Prefs.KEY_CODE, Otp.DEF_CODE)});
        c.addRow(new Object[]{Prefs.KEY_DEDUP,
                String.valueOf(p == null ? Prefs.DEF_DEDUP
                        : p.getInt(Prefs.KEY_DEDUP, Prefs.DEF_DEDUP))});
        return c;
    }

    private static void put(MatrixCursor c, String key, boolean v) {
        c.addRow(new Object[]{key, v ? "1" : "0"});
    }

    /** 跨进程去重：窗口内同一个码只放行一次。 */
    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!allowed()) return null;
        if (arg == null || arg.isEmpty()) return null;
        if (M_RELEASE.equals(method)) {
            release(arg);
            return null;
        }
        if (!M_CLAIM.equals(method)) return null;
        long win = extras == null ? 0 : extras.getLong(EXTRA_WIN, 0);
        Bundle out = new Bundle();
        out.putBoolean(EXTRA_FRESH, claim(arg, win));
        return out;
    }

    private static synchronized boolean claim(String code, long win) {
        long now = System.currentTimeMillis();
        if (win > 0 && code.equals(lastCode) && now - lastAt < win) return false;
        lastCode = code;
        lastAt = now;
        return true;
    }

    private static synchronized void release(String code) {
        if (code.equals(lastCode)) lastAt = 0;
    }

    /** 只读设置与去重计数，不含用户数据，任何进程可查；需要收紧时在这里加白名单。 */
    private static boolean allowed() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    static String[] keys() {
        return KEYS;
    }
}
