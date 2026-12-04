package io.github.huxc573.otpclip;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.util.HashMap;
import java.util.Map;

/**
 * 注入进程现查设置（{@link SettingsProvider}），300ms 内复用一次结果。
 *
 * 比 RemotePreferences 可靠：后者是进程启动时的快照，应用里改完开关不重启进程不生效。
 */
final class LivePrefs {

    private static final Uri URI = Uri.parse("content://" + SettingsProvider.AUTHORITY + "/all");
    private static final long TTL_MS = 300;

    private static Map<String, String> cache;
    private static long at;

    private LivePrefs() {}

    static String get(String key) {
        Context c = Clip.context();
        if (c == null) return null;
        long now = System.currentTimeMillis();
        if (cache == null || now - at > TTL_MS) {
            at = now;
            cache = query(c);
        }
        return cache == null ? null : cache.get(key);
    }

    private static Map<String, String> query(Context c) {
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(URI, null, null, null, null);
            if (cur == null) return null;
            Map<String, String> m = new HashMap<>();
            while (cur.moveToNext()) {
                m.put(cur.getString(0), cur.getString(1));
            }
            return m;
        } catch (Throwable t) {
            return null;
        } finally {
            if (cur != null) {
                try {
                    cur.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
