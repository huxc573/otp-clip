package io.github.huxc573.otpclip;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.regex.Pattern;

import io.github.libxposed.service.XposedService;

/**
 * 设置页：三项开关 + 规则摘要（规则在对话框里改）+ 框架/作用域状态。
 * 全部用系统控件手搓，不引 androidx，保证无 Gradle 的构建链能直接编。
 */
public class SettingsActivity extends Activity {

    private LinearLayout boxFeatures;
    private TextView tvStatus;
    private TextView tvScope;
    private TextView tvSummary;
    private TextView tvFallback;
    private Button btnGrant;
    private TextView tvKeep;
    private android.widget.Switch swKeep;
    private TextView tvBatt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        boxFeatures = findViewById(R.id.box_features);
        tvStatus = findViewById(R.id.tv_status);
        tvScope = findViewById(R.id.tv_scope);
        tvSummary = findViewById(R.id.tv_rule_summary);

        // 首次运行：桌面图标显示（无 root 用户要能找到入口）
        SharedPreferences local = getSharedPreferences("ui_local", MODE_PRIVATE);
        if (!local.contains(Prefs.KEY_HIDE_ICON)) {
            Prefs.write(this, Prefs.KEY_HIDE_ICON, false);
        }
        IconHider.apply(this, Prefs.read(this, Prefs.KEY_HIDE_ICON));

        addRow(R.string.item_sms, R.string.item_sms_desc, Prefs.KEY_SMS);
        addRow(R.string.item_notify, R.string.item_notify_desc, Prefs.KEY_NOTIFY);
        addRow(R.string.item_paste, R.string.item_paste_desc, Prefs.KEY_AUTO_PASTE);
        addRow(R.string.item_hide, R.string.item_hide_desc, Prefs.KEY_HIDE_ICON);

        android.widget.Switch swFallback = findViewById(R.id.sw_fallback);
        swFallback.setChecked(Prefs.read(this, Prefs.KEY_FALLBACK));
        swFallback.setOnCheckedChangeListener((b, checked) -> {
            Prefs.write(this, Prefs.KEY_FALLBACK, checked);
            if (checked && !ListenService.granted(this)) {
                // 没授权就等于没开，直接带去授权页
                ListenService.openSettings(this);
            }
            if (!checked) Keeper.apply(this, false);
            tvKeep.postDelayed(this::refreshFallback, 300);
        });

        // 系统在应用更新后可能不主动重绑监听服务，进来时催一次
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            try {
                android.service.notification.NotificationListenerService.requestRebind(
                        new android.content.ComponentName(this, ListenService.class));
            } catch (Throwable ignored) {
            }
        }

        tvFallback = findViewById(R.id.tv_fallback);
        btnGrant = findViewById(R.id.btn_grant);
        btnGrant.setOnClickListener(v -> ListenService.openSettings(this));

        tvKeep = findViewById(R.id.tv_keep);
        swKeep = findViewById(R.id.sw_keep);
        swKeep.setOnCheckedChangeListener((b, checked) -> {
            Keeper.apply(this, checked);
            if (checked && android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            }
            tvKeep.postDelayed(this::refreshFallback, 400);
        });
        tvBatt = findViewById(R.id.tv_batt);
        findViewById(R.id.btn_batt).setOnClickListener(v -> Keeper.askBattery(this));

        findViewById(R.id.btn_rules).setOnClickListener(v -> showRulesDialog());
        findViewById(R.id.btn_test).setOnClickListener(v -> showTestDialog());

        showVersion();
        refreshSummary();
        refresh();
        // service 异步绑定，绑定后补一次状态
        tvStatus.postDelayed(this::refresh, 600);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFallback();
    }

    /** 版本号取安装包自身的，不另写常量，免得和 VERSION 对不上。 */
    private void showVersion() {
        TextView tv = findViewById(R.id.tv_version);
        try {
            android.content.pm.PackageInfo pi =
                    getPackageManager().getPackageInfo(getPackageName(), 0);
            long code = android.os.Build.VERSION.SDK_INT >= 28
                    ? pi.getLongVersionCode() : pi.versionCode;
            tv.setText(getString(R.string.version_fmt, pi.versionName, code));
        } catch (Throwable t) {
            tv.setText("");
        }
    }

    /** 无 root 兜底的状态：通知使用权是否已授予。 */
    private void refreshFallback() {
        boolean granted = ListenService.granted(this);
        tvFallback.setText(granted ? R.string.fallback_on : R.string.fallback_off);
        btnGrant.setText(granted ? R.string.btn_granted : R.string.btn_grant);

        boolean keep = Keeper.isRunning();
        tvKeep.setText(R.string.keep_row);
        swKeep.setOnCheckedChangeListener(null);
        swKeep.setChecked(keep);
        swKeep.setOnCheckedChangeListener((b, checked) -> {
            Keeper.apply(this, checked);
            if (checked && android.os.Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            }
            tvKeep.postDelayed(this::refreshFallback, 400);
        });

        boolean batt;
        try {
            android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
            batt = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable t) {
            batt = false;
        }
        tvBatt.setText(R.string.batt_row);
        Button bb = findViewById(R.id.btn_batt);
        bb.setText(batt ? R.string.batt_on : R.string.btn_batt);
        bb.setEnabled(true);
    }

    // ---------------- 开关行 ----------------

    private void addRow(int title, int desc, String key) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(14);
        row.setPadding(dp(16), pad, dp(16), pad);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(16);
        t.setTextColor(getColor(R.color.text_primary));

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(getColor(R.color.text_secondary));

        texts.addView(t);
        texts.addView(d);

        Switch sw = new Switch(this);
        sw.setChecked(Prefs.read(this, key));

        row.addView(texts);
        row.addView(sw);
        boxFeatures.addView(row);

        sw.setOnCheckedChangeListener((CompoundButton b, boolean checked) -> onToggle(key, checked));
    }

    private void onToggle(String key, boolean checked) {
        Prefs.write(this, key, checked);
        if (Prefs.KEY_HIDE_ICON.equals(key)) {
            IconHider.apply(this, checked);
            toast(checked ? R.string.toast_hidden : R.string.toast_shown);
        }
        if (Prefs.KEY_FALLBACK.equals(key) && !checked) {
            // 总开关关掉时一并停保活，避免留下常驻通知
            Keeper.apply(this, false);
        }
        refresh();
    }

    // ---------------- 规则 ----------------

    private void refreshSummary() {
        int dedup = Prefs.readInt(this, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP);
        boolean custom = !Otp.DEF_KEYWORD.equals(Prefs.readStr(this, Prefs.KEY_KW, Otp.DEF_KEYWORD))
                || !Otp.DEF_CODE.equals(Prefs.readStr(this, Prefs.KEY_CODE, Otp.DEF_CODE));
        tvSummary.setText(getString(
                custom ? R.string.rule_summary_custom : R.string.rule_summary_default, dedup));
    }

    private void showRulesDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_rules, null);
        EditText etKw = v.findViewById(R.id.et_kw);
        EditText etCode = v.findViewById(R.id.et_code);
        EditText etDedup = v.findViewById(R.id.et_dedup);

        etKw.setText(Prefs.readStr(this, Prefs.KEY_KW, Otp.DEF_KEYWORD));
        etCode.setText(Prefs.readStr(this, Prefs.KEY_CODE, Otp.DEF_CODE));
        etDedup.setText(String.valueOf(Prefs.readInt(this, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP)));

        new AlertDialog.Builder(this, R.style.AppDialog)
                .setTitle(R.string.dialog_title)
                .setView(v)
                .setPositiveButton(R.string.btn_save, (d, w) -> {
                    String kw = etKw.getText().toString().trim();
                    String cd = etCode.getText().toString().trim();
                    if (!valid(kw) || !valid(cd)) {
                        toast(R.string.toast_bad_regex);
                        return;
                    }
                    Prefs.writeStr(this, Prefs.KEY_KW, kw.isEmpty() ? Otp.DEF_KEYWORD : kw);
                    Prefs.writeStr(this, Prefs.KEY_CODE, cd.isEmpty() ? Otp.DEF_CODE : cd);
                    Prefs.writeInt(this, Prefs.KEY_DEDUP, dedupValue(etDedup));
                    toast(R.string.toast_saved);
                    refreshSummary();
                })
                .setNeutralButton(R.string.btn_reset, (d, w) -> {
                    Prefs.writeStr(this, Prefs.KEY_KW, Otp.DEF_KEYWORD);
                    Prefs.writeStr(this, Prefs.KEY_CODE, Otp.DEF_CODE);
                    Prefs.writeInt(this, Prefs.KEY_DEDUP, Prefs.DEF_DEDUP);
                    toast(R.string.toast_saved);
                    refreshSummary();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    /** 测试提取：输入任意文本，按当前规则实时显示结果。 */
    private void showTestDialog() {
        View v = LayoutInflater.from(this).inflate(R.layout.dialog_test, null);
        EditText et = v.findViewById(R.id.et_test);
        TextView result = v.findViewById(R.id.tv_test_result);
        final String kw = Prefs.readStr(this, Prefs.KEY_KW, Otp.DEF_KEYWORD);
        final String cd = Prefs.readStr(this, Prefs.KEY_CODE, Otp.DEF_CODE);

        final String sample = getString(R.string.test_hint);
        String seed = Otp.extract(sample, kw, cd);
        if (seed != null) result.setText(getString(R.string.test_result, seed));

        et.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                // 空着时输入框显示的是占位示例，就按这段示例取码，示例与结果保持一致
                String text = s.toString().trim().isEmpty() ? sample : s.toString();
                String code = Otp.extract(text, kw, cd);
                result.setText(code == null
                        ? getString(R.string.test_empty)
                        : getString(R.string.test_result, code));
            }
        });

        new AlertDialog.Builder(this, R.style.AppDialog)
                .setTitle(R.string.test_title)
                .setView(v)
                .setPositiveButton(R.string.btn_close, null)
                .show();
    }

    private boolean valid(String regex) {        if (regex.isEmpty()) return true;
        try {
            Pattern.compile(regex);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 0~3600 秒，非法输入回默认值。 */
    private int dedupValue(EditText et) {
        try {
            int v = Integer.parseInt(et.getText().toString().trim());
            return Math.max(0, Math.min(3600, v));
        } catch (Throwable t) {
            return Prefs.DEF_DEDUP;
        }
    }

    // ---------------- 状态 ----------------

    private void refresh() {
        XposedService svc = Prefs.service();
        if (svc == null) {
            tvStatus.setText(R.string.status_disconnected);
            tvScope.setText("");
            return;
        }
        String name = "";
        String ver = "";
        try {
            name = svc.getFrameworkName();
            ver = svc.getFrameworkVersion();
        } catch (Throwable ignored) {
        }
        tvStatus.setText(getString(R.string.status_connected, name, ver));

        try {
            List<String> scope = svc.getScope();
            boolean phone = scope != null && scope.contains(OtpModule.PKG_PHONE);
            boolean sysui = scope != null && scope.contains(OtpModule.PKG_SYSUI);
            boolean sys = scope != null && scope.contains(OtpModule.PROC_SYSTEM);
            if (phone && sysui && sys) {
                tvScope.setText(R.string.scope_ok);
            } else {
                StringBuilder miss = new StringBuilder();
                if (!phone) miss.append("电话");
                if (!sysui) miss.append(miss.length() > 0 ? "、系统界面" : "系统界面");
                if (!sys) miss.append(miss.length() > 0 ? "、Android 系统" : "Android 系统");
                tvScope.setText(getString(R.string.scope_missing, miss.toString()));
            }
        } catch (Throwable t) {
            tvScope.setText("");
        }
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
    }
}
