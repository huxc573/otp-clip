package io.github.huxc573.otpclip;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 验证码提取。纯 Java，无 Android 依赖，可单测。
 *
 * 一条短信/通知只取一个：先定位第一个关键词，只在关键词之后的窗口里找；
 * 找不到再看关键词之前；都没有就放弃。不做全文兜底，避免把发件人号码、订单号、金额当验证码。
 *
 * 规则可自定义：
 *   keyword  关键词正则，命中才继续
 *   code     取码正则，第 1 个捕获组为候选；无捕获组时取整段
 */
public final class Otp {

    /**
     * 默认关键词：本项目自行整理的常见措辞（简体、繁体、英文），不含俄/越语。
     * 只看语义覆盖，不复制任何第三方词表。
     */
    public static final String DEF_KEYWORD =
            // 「动词 + 0~3 个汉字 + 码」（含 验证码 / 验证代码 / 验证密码 …）：验证码 / 验证代码 / 验证密码 / 校验码 / 激活码 / 动态密码 …
            "(验证|校验|检验|确认|激活|动态|安全|认证|识别|登入|登录|交易|短信|随机|支付|绑定)"
            + "[\u4e00-\u9fa5]{0,3}码"
            + "|(驗證|校驗|檢驗|確認|激活|動態|安全|認證|識別|登入|登錄|交易|短信|隨機|支付|綁定)"
            + "[\u4e00-\u9fa5]{0,3}碼"
            + "|口令"
            + "|verification code|security code|passcode|one-time password|otp|code";

    /** 默认取码：4~8 位独立数字串。 */
    public static final String DEF_CODE = "(?<!\\d)(\\d{4,8})(?!\\d)";

    /** 候选数字前后出现这些词就丢掉：号码、金额、时间类。 */
    private static final Pattern P_EXCLUDE = Pattern.compile(
            "热线|客服|电话|拨打|致电|号码|尾号|单号|订单|编号|流水|金额|余额|积分|流量"
            + "|元|年|月|日");

    private static final int WIN_AFTER = 40;
    private static final int WIN_BEFORE = 30;
    private static final int EXCLUDE_SPAN = 8;

    private Otp() {}

    public static String extract(String text) {
        return extract(text, DEF_KEYWORD, DEF_CODE);
    }

    public static String extract(String text, String keyword, String code) {
        if (text == null) return null;
        String s = text.trim();
        if (s.length() < 3 || s.length() > 3000) return null;

        Pattern kp;
        try {
            kp = Pattern.compile(
                    keyword == null || keyword.isEmpty() ? DEF_KEYWORD : keyword,
                    Pattern.CASE_INSENSITIVE);
        } catch (Throwable t) {
            return null;
        }

        Pattern cp;
        try {
            cp = Pattern.compile(code == null || code.isEmpty() ? DEF_CODE : code);
        } catch (Throwable t) {
            cp = Pattern.compile(DEF_CODE);
        }

        // 逐个关键词往后看：一条短信里常有"验证密码""验证码"两处，第一处没数字就接着看下一处
        Matcher km = kp.matcher(s);
        int lastKwStart = -1;
        boolean any = false;
        while (km.find()) {
            any = true;
            lastKwStart = km.start();
            int from = km.end();
            int to = Math.min(s.length(), from + WIN_AFTER);
            // 窗口末端正好切在数字中间时，`(?!\\d)` 看不到被切掉的那一位，
            // 半个号码会被当成候选；把末端收回到数字起点
            while (to > from && to < s.length()
                    && Character.isDigit(s.charAt(to)) && Character.isDigit(s.charAt(to - 1))) {
                to--;
            }
            String after = s.substring(from, to);
            Matcher cm = cp.matcher(after);
            while (cm.find()) {
                String c = group(cm);
                if (ok(c) && !excluded(after, cm.start(), cm.end())) return c;
            }
        }
        if (!any) return null;

        // 数字写在关键词前面的写法（"G-772318 is your Google code"）：只看最后一个关键词之前
        int bs = Math.max(0, lastKwStart - WIN_BEFORE);
        // 截断点落在数字中间时同理：往前挪到这段数字的起点，
        // 否则 848861 会被切成 48861 当成候选
        while (bs > 0 && Character.isDigit(s.charAt(bs)) && Character.isDigit(s.charAt(bs - 1))) {
            bs--;
        }
        String before = s.substring(bs, lastKwStart);
        Matcher bm = cp.matcher(before);
        String last = null;
        while (bm.find()) {
            String c = group(bm);
            if (ok(c) && !excluded(before, bm.start(), bm.end())) last = c;
        }
        if (last != null) return last;

        // 码在前面、关键词在后面的写法（"【示例应用】848861（…安全验证…请勿将验证码透露…）"）：
        // 全文只剩一组候选时才取，多组不猜
        Matcher fm = cp.matcher(s);
        String only = null;
        int count = 0;
        while (fm.find()) {
            String c = group(fm);
            if (!ok(c) || excluded(s, fm.start(), fm.end())) continue;
            if (only == null) {
                only = c;
                count = 1;
            } else if (!only.equals(c)) {
                count = 2;
                break;
            }
        }
        return count == 1 ? only : null;
    }

    private static String group(Matcher m) {
        return m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : m.group();
    }

    /** 候选附近有号码/金额/时间类词就排除（客服热线、尾号、金额）。 */
    private static boolean excluded(String seg, int start, int end) {
        int a = Math.max(0, start - EXCLUDE_SPAN);
        int b = Math.min(seg.length(), end + EXCLUDE_SPAN);
        return P_EXCLUDE.matcher(seg.substring(a, b)).find();
    }

    private static boolean ok(String c) {
        int n = c.length();
        if (n < 4 || n > 8) return false;
        boolean allZero = true;
        for (int i = 0; i < n; i++) {
            if (c.charAt(i) != '0') {
                allZero = false;
                break;
            }
        }
        return !allZero;
    }

    /** 拼接多段文本（通知的标题/正文/bigText 常被拆开） */
    public static String join(CharSequence... parts) {
        StringBuilder sb = new StringBuilder();
        for (CharSequence p : parts) {
            if (p == null || p.length() == 0) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p);
        }
        return sb.toString();
    }
}
