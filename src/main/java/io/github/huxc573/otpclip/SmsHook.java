package io.github.huxc573.otpclip;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 短信：hook {@code com.android.internal.telephony.InboundSmsHandler}。
 *
 * 选这里而不是短信 App：所有短信都必须经过电话进程的 InboundSmsHandler，
 * 与各家 ROM 的短信包名无关（AOSP / MIUI / ColorOS / Flyme 同一入口）。
 * 只在 SMS_DELIVER 这一步取内容，SMS_RECEIVED 等后续广播不重复处理。
 */
final class SmsHook {

    private static final String TAG = OtpModule.TAG;
    private static final String CLS = "com.android.internal.telephony.InboundSmsHandler";

    private SmsHook() {}

    static void install(XposedModule m, ClassLoader cl) {
        Class<?> handler;
        try {
            handler = Class.forName(CLS, false, cl);
        } catch (Throwable t) {
            m.log(Log.WARN, TAG, "InboundSmsHandler not found");
            return;
        }
        grabContext(m, handler);
        int n = 0;
        for (Method md : handler.getDeclaredMethods()) {
            if (!"dispatchIntent".equals(md.getName())) continue;
            try {
                m.hook(md)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            onIntent(m, chain.getArgs().get(0));
                            return chain.proceed();
                        });
                n++;
            } catch (Throwable t) {
                m.log(Log.WARN, TAG, "hook dispatchIntent failed: " + t);
            }
        }
        m.log(Log.INFO, TAG, "sms hooks installed: " + n);
    }

    /** InboundSmsHandler 的构造参数里有 Context，比反射 ActivityThread 稳。 */
    private static void grabContext(XposedModule m, Class<?> handler) {
        int ok = 0;
        for (Constructor<?> c : handler.getDeclaredConstructors()) {
            try {
                m.hook(c)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object r = chain.proceed();
                            for (Object a : chain.getArgs()) {
                                if (a instanceof Context) {
                                    Clip.offer((Context) a);
                                    m.log(Log.INFO, TAG, "context taken from ctor");
                                    break;
                                }
                            }
                            return r;
                        });
                ok++;
            } catch (Throwable t) {
                m.log(Log.WARN, TAG, "ctor hook failed: " + t);
            }
        }
        m.log(Log.INFO, TAG, "ctor hooks: " + ok);
    }

    private static void onIntent(XposedModule m, Object arg) {
        if (!(arg instanceof Intent)) return;
        Intent intent = (Intent) arg;
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        if (!Prefs.get(m, Prefs.KEY_SMS)) return;

        try {
            Bundle extras = intent.getExtras();
            if (extras == null) return;
            Object[] pdus = (Object[]) extras.get("pdus");
            if (pdus == null || pdus.length == 0) return;
            String format = extras.getString("format");
            StringBuilder sb = new StringBuilder();
            for (Object pdu : pdus) {
                if (!(pdu instanceof byte[])) continue;
                SmsMessage sm = SmsMessage.createFromPdu((byte[]) pdu, format);
                if (sm != null) sb.append(sm.getMessageBody());
            }
            String code = Otp.extract(sb.toString(),
                    Prefs.str(m, Prefs.KEY_KW, Otp.DEF_KEYWORD),
                    Prefs.str(m, Prefs.KEY_CODE, Otp.DEF_CODE));
            m.log(Log.DEBUG, TAG, "sms dispatch" + (code == null ? " no-code" : " hit"));
            if (code != null && Clip.copy(code, "sms",
                    Prefs.intValue(m, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP))) {
                AutoPaste.input(m, code);
            }
        } catch (Throwable t) {
            m.log(Log.WARN, TAG, "sms parse failed: " + t);
        }
    }
}
