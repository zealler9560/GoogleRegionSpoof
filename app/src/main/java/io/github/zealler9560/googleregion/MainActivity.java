package io.github.zealler9560.googleregion;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 主页：状态卡 / 当前地区（可搜索选择）/ 运营商卡片（与地区二级联动）/
 * GPS 城市与开关 / 当前伪装值面板 / 说明 / 设置入口。
 * 全部代码构建 + ScrollView，顶部内容不会再被裁掉；
 * 配色由 UiTheme 按外观设置（浅/深/跟随系统 + 主题色）即时生成。
 */
public class MainActivity extends Activity {

    private UiTheme theme;
    private String themeSignature;
    private LinearLayout root;      // ScrollView 里的纵向容器
    private boolean valuesExpanded = false;
    private UpdateChecker.ReleaseInfo availableUpdate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.ensureDefaults(this);
        theme = UiTheme.load(this);
        themeSignature = signature();
        buildUi();
        maybeAutoCheckUpdate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Prefs.makeWorldReadable(this);
        UpdateChecker.resumePendingInstallIfAllowed(this);
        // 在设置页改了外观/主题色，回来立即生效
        if (!signature().equals(themeSignature)) {
            recreate();
            return;
        }
        refresh();
    }

    private void maybeAutoCheckUpdate() {
        if (!UpdateChecker.shouldAutoCheck(this)) {
            return;
        }
        UpdateChecker.checkLatest(this, false, new UpdateChecker.CheckCallback() {
            @Override
            public void onUpdateAvailable(UpdateChecker.ReleaseInfo info) {
                String ignored = Prefs.getIgnoredUpdateTag(MainActivity.this);
                if (info.version.equals(ignored)) {
                    return;
                }
                availableUpdate = info;
                refresh();
            }

            @Override
            public void onUpToDate(String latestTag) {
            }

            @Override
            public void onError(String message) {
                // 启动自动检查失败静默忽略，避免无代理直连 GitHub 弹出打扰提示
            }
        });
    }

    private String signature() {
        return Prefs.get(this).getInt(RegionConfig.KEY_UI_THEME, 0) + "/"
                + Prefs.get(this).getString(RegionConfig.KEY_UI_ACCENT, "orange") + "/"
                + (UiTheme.load(this).dark ? "d" : "l");
    }

    // ---------------- 界面搭建 ----------------

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(theme.bg);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));
        scroll.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);
        // edge-to-edge 下避让状态栏/导航栏/挖孔，内容不再顶进状态栏
        SystemBarInsets.applyTo(root);
        refresh();
    }

    /** 按当前配置重画全部卡片（切换国家/运营商/城市/开关后调用）。 */
    private void refresh() {
        if (root == null) {
            return;
        }
        root.removeAllViews();
        RegionConfig.Resolved cfg = Prefs.current(this);

        root.addView(statusCard(cfg));
        if (availableUpdate != null
                && !availableUpdate.version.equals(Prefs.getIgnoredUpdateTag(this))) {
            root.addView(updateBannerCard(availableUpdate));
        }
        root.addView(regionCard(cfg));
        root.addView(carrierSection(cfg));
        root.addView(localeCard(cfg));
        root.addView(wifiCard(cfg));
        root.addView(purifyCard(cfg));
        root.addView(gpsCard(cfg));
        root.addView(appProfilesCard(cfg));
        root.addView(valuesPanel(cfg));
        root.addView(noteView());
        root.addView(settingsEntry());
    }

    private View statusCard(RegionConfig.Resolved cfg) {
        LinearLayout card = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFF34C759);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.rightMargin = dp(8);
        row.addView(dot, dotLp);

        TextView title = text("谷歌区域伪装", 17, theme.text, true);
        row.addView(title);
        card.addView(row);

        TextView sub = text("伪装配置已保存 · 在 LSPosed 中启用并勾选作用域后，强停目标应用生效",
                13, theme.subText, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        card.addView(sub, subLp);

        TextView kill = text("一键强停谷歌应用（改完配置点这里生效）", 14, theme.accent, true);
        kill.setPadding(dp(4), dp(10), dp(4), dp(2));
        kill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                forceStopGoogleApps();
            }
        });
        card.addView(kill);
        return withTopMargin(card, 0);
    }

    private View updateBannerCard(final UpdateChecker.ReleaseInfo info) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.setBackground(roundRect(theme.accentSoft, theme.accent, 1, 14));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text("✨ 发现新版本 " + info.tagName, 15, theme.text, true));
        TextView sub = text("点击查看更新说明并直接下载安装（失败自动跳转浏览器）", 12, theme.subText, false);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(3);
        texts.addView(sub, subLp);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView action = text("更新", 15, theme.accent, true);
        action.setPadding(dp(10), dp(4), dp(0), dp(4));
        row.addView(action);
        card.addView(row);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateChecker.showUpdateDialog(MainActivity.this, info, new Runnable() {
                    @Override
                    public void run() {
                        availableUpdate = null;
                        refresh();
                    }
                });
            }
        });
        return withTopMargin(card, 12);
    }

    private View regionCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();
        card.addView(text("当前地区", 13, theme.subText, false));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);
        TextView name = text(cfg.country.flag + "  " + cfg.country.zhName
                + "  " + cfg.country.iso.toUpperCase(Locale.US), 18, theme.text, true);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView change = text("更改", 15, theme.accent, true);
        change.setPadding(dp(8), dp(4), dp(0), dp(4));
        row.addView(change);
        card.addView(row, rowLp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCountryPicker();
            }
        });
        return withTopMargin(card, 12);
    }

    private View carrierSection(final RegionConfig.Resolved cfg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView label = text("运营商（随地区联动）", 13, theme.subText, false);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.leftMargin = dp(4);
        box.addView(label, labelLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(8);
        RegionData.Carrier[] carriers = cfg.country.carriers;
        for (int i = 0; i < carriers.length; i++) {
            final RegionData.Carrier carrier = carriers[i];
            boolean selected = carrier.numeric.equals(cfg.carrier.numeric);
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(6), dp(12), dp(6), dp(12));
            c.setBackground(roundRect(selected ? theme.accentSoft : theme.card,
                    selected ? theme.accent : theme.cardBorder, selected ? 2 : 1, 12));
            TextView n = text(carrier.name, 14, theme.text, true);
            n.setGravity(Gravity.CENTER);
            c.addView(n);
            TextView num = text(carrier.numeric, 12, theme.subText, false);
            num.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            numLp.topMargin = dp(3);
            c.addView(num, numLp);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.saveCarrier(MainActivity.this, carrier);
                    refresh();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) {
                lp.leftMargin = dp(8);
            }
            row.addView(c, lp);
        }
        box.addView(row, rowLp);

        boolean custom = true;
        for (RegionData.Carrier c : carriers) {
            if (c.numeric.equals(cfg.carrier.numeric)) {
                custom = false;
            }
        }
        TextView customBtn = text(custom
                        ? "自定义运营商：" + cfg.carrier.name + "（" + cfg.carrier.numeric + "）· 更改"
                        : "自定义运营商（手动填名称与 MCC+MNC）",
                13, theme.accent, false);
        customBtn.setPadding(dp(4), dp(10), dp(4), dp(2));
        customBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCustomCarrierDialog(cfg);
            }
        });
        box.addView(customBtn);
        return withTopMargin(box, 14);
    }

    private View localeCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("🌐 语言与时区", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView lang = text(cfg.localeEnabled
                        ? cfg.effectiveLocaleTag() : "跟随系统",
                15, theme.accent, true);
        lang.setPadding(dp(8), dp(4), dp(0), dp(4));
        row.addView(lang);
        card.addView(row);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(12);
        LinearLayout swTexts = new LinearLayout(this);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        swTexts.addView(text("语言伪装", 15, theme.text, false));
        swTexts.addView(text("开启后，目标应用读到的语言为下方所选（默认跟随地区，也可手动选其他语言，"
                + "如新加坡选中文、美国选西班牙语）；关掉则界面语言保持系统原样，只伪装 SIM/运营商/时区。"
                + "Gemini 已内置豁免，不受此开关影响、不会黑屏闪烁",
                12, theme.subText, false));
        swRow.addView(swTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.localeEnabled);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                Prefs.saveLocaleEnabled(MainActivity.this, checked);
                Toast.makeText(MainActivity.this, checked
                        ? "语言伪装已开启：请强停目标应用后生效"
                        : "语言伪装已关闭：界面语言保持系统原样，强停目标应用后生效",
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        swRow.addView(sw);
        card.addView(swRow, swLp);

        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        langLp.topMargin = dp(12);
        LinearLayout langTexts = new LinearLayout(this);
        langTexts.setOrientation(LinearLayout.VERTICAL);
        langTexts.addView(text("伪装语言", 15, theme.text, false));
        langTexts.addView(text(cfg.localeTag.length() == 0
                        ? "当前：跟随地区（" + cfg.effectiveLocaleTag() + "）"
                        : "当前：" + localeLabel(cfg.localeTag) + "（" + cfg.localeTag + "），与地区独立",
                12, theme.subText, false));
        langRow.addView(langTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView langChange = text("更改", 15, theme.accent, true);
        langChange.setPadding(dp(12), dp(8), dp(4), dp(8));
        langChange.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLocalePicker(cfg);
            }
        });
        langRow.addView(langChange);
        card.addView(langRow, langLp);

        LinearLayout tzRow = new LinearLayout(this);
        tzRow.setOrientation(LinearLayout.HORIZONTAL);
        tzRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tzLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tzLp.topMargin = dp(12);
        LinearLayout tzTexts = new LinearLayout(this);
        tzTexts.setOrientation(LinearLayout.VERTICAL);
        tzTexts.addView(text("时区伪装", 15, theme.text, false));
        tzTexts.addView(text("开启后，目标应用读到的时区为下方所选（默认跟随城市，也可手动选任意时区）；"
                + "关掉则跟随系统时区", 12, theme.subText, false));
        tzRow.addView(tzTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch tzSw = new Switch(this);
        tzSw.setChecked(cfg.timezoneEnabled);
        tzSw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                Prefs.saveTimezoneEnabled(MainActivity.this, checked);
                Toast.makeText(MainActivity.this, checked
                        ? "时区伪装已开启：请强停目标应用后生效"
                        : "时区伪装已关闭：跟随系统时区，强停目标应用后生效",
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        tzRow.addView(tzSw);
        card.addView(tzRow, tzLp);

        LinearLayout zoneRow = new LinearLayout(this);
        zoneRow.setOrientation(LinearLayout.HORIZONTAL);
        zoneRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams zoneLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        zoneLp.topMargin = dp(12);
        LinearLayout zoneTexts = new LinearLayout(this);
        zoneTexts.setOrientation(LinearLayout.VERTICAL);
        zoneTexts.addView(text("伪装时区", 15, theme.text, false));
        zoneTexts.addView(text(cfg.timezoneOverride.length() == 0
                        ? "当前：跟随城市（" + cfg.timeZoneId + "）"
                        : "当前：" + cfg.timezoneOverride + "（手动，与 GPS 城市独立）",
                12, theme.subText, false));
        zoneRow.addView(zoneTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView zoneChange = text("更改", 15, theme.accent, true);
        zoneChange.setPadding(dp(12), dp(8), dp(4), dp(8));
        zoneChange.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTimezonePicker(cfg);
            }
        });
        zoneRow.addView(zoneChange);
        card.addView(zoneRow, zoneLp);

        // v2.2：谷歌账号语言集成。账号语言是服务器端设置，本地 hook
        // 改不了，Gemini 等应用的界面文案会按账号语言下发；这里给出
        // 直达入口，点开后把账号语言改成与所选地区一致（如 en-US）。
        LinearLayout acctRow = new LinearLayout(this);
        acctRow.setOrientation(LinearLayout.HORIZONTAL);
        acctRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams acctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        acctLp.topMargin = dp(12);
        LinearLayout acctTexts = new LinearLayout(this);
        acctTexts.setOrientation(LinearLayout.VERTICAL);
        acctTexts.addView(text("谷歌账号语言", 15, theme.text, false));
        acctTexts.addView(text("账号语言存在谷歌服务器上，模块改不了；Gemini 界面文案按账号语言下发。"
                + "点右侧直达设置页，改成与所选地区一致（当前建议 "
                + cfg.effectiveLocaleTag() + "），改完强停 Gemini 生效",
                12, theme.subText, false));
        acctRow.addView(acctTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView acctGo = text("去设置", 15, theme.accent, true);
        acctGo.setPadding(dp(12), dp(8), dp(4), dp(8));
        acctGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://myaccount.google.com/language")));
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this,
                            "打不开浏览器，请手动访问 myaccount.google.com/language",
                            Toast.LENGTH_LONG).show();
                }
            }
        });
        acctRow.addView(acctGo);
        card.addView(acctRow, acctLp);

        // v2.5：Gemini 语言单独设置。Gemini 界面/语音语言不吃本地
        // locale，也不吃账号语言，是它自己设置里的「主要语言」
        // （Gemini 设置 → Voice → Languages），服务器端保存。
        LinearLayout gemRow = new LinearLayout(this);
        gemRow.setOrientation(LinearLayout.HORIZONTAL);
        gemRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams gemLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gemLp.topMargin = dp(12);
        LinearLayout gemTexts = new LinearLayout(this);
        gemTexts.setOrientation(LinearLayout.VERTICAL);
        gemTexts.addView(text("Gemini 语言", 15, theme.text, false));
        gemTexts.addView(text("Gemini 界面语言单独设置，不跟本地伪装和账号语言："
                + "点右侧打开 Gemini 设置，进 Voice → Languages，"
                + "把主要语言改成与所选地区一致（当前建议 "
                + cfg.effectiveLocaleTag() + "）",
                12, theme.subText, false));
        gemRow.addView(gemTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView gemGo = text("去设置", 15, theme.accent, true);
        gemGo.setPadding(dp(12), dp(8), dp(4), dp(8));
        gemGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent();
                    i.setClassName("com.google.android.googlequicksearchbox",
                            "com.google.android.apps.search.assistant.surfaces.voice.robin.ui.settings.ace.AceSettingsGatewayActivity");
                    startActivity(i);
                } catch (Throwable t) {
                    try {
                        Intent launch = getPackageManager()
                                .getLaunchIntentForPackage(
                                        "com.google.android.apps.bard");
                        if (launch != null) {
                            startActivity(launch);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
        gemRow.addView(gemGo);
        card.addView(gemRow, gemLp);
        return withTopMargin(card, 12);
    }

    private View purifyCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("🧹 环境净化（GMS）", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(12);
        LinearLayout swTexts = new LinearLayout(this);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        swTexts.addView(text("抹除 GMS 环境信号", 15, theme.text, false));
        swTexts.addView(text("默认关。开启后，Google Play 服务读到的 WiFi 扫描/BSSID/基站信息"
                + "全部清空（替代 WiFi 伪造，二选一）；真实环境不泄露，但 GMS 定位类功能可能降级",
                12, theme.subText, false));
        swRow.addView(swTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.envPurifyEnabled);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                Prefs.saveEnvPurifyEnabled(MainActivity.this, checked);
                Toast.makeText(MainActivity.this, checked
                        ? "环境净化已开启：请强停 Google Play 服务后生效"
                        : "环境净化已关闭",
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        swRow.addView(sw);
        card.addView(swRow, swLp);
        return withTopMargin(card, 12);
    }

    private View gpsCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("📍 GPS 城市", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView city = text(cfg.city.name, 15, theme.accent, true);
        city.setPadding(dp(8), dp(4), dp(0), dp(4));
        row.addView(city);
        card.addView(row);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCityPicker(cfg);
            }
        });

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(12);
        LinearLayout swTexts = new LinearLayout(this);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        swTexts.addView(text("GPS 伪装", 15, theme.text, false));
        swTexts.addView(text("开启后，目标应用读到的位置为所选城市（经纬度/海拔/精度成套伪装）", 12, theme.subText, false));
        swRow.addView(swTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.gpsEnabled);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                Prefs.saveGpsEnabled(MainActivity.this, checked);
                Toast.makeText(MainActivity.this, checked
                        ? "GPS 伪装已开启：请强停目标应用后生效（风险见底部说明）"
                        : "GPS 伪装已关闭", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        swRow.addView(sw);
        card.addView(swRow, swLp);
        return withTopMargin(card, 12);
    }

    private View wifiCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("📶 WiFi", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView ssid = text(cfg.wifi.ssid, 15, theme.accent, true);
        ssid.setPadding(dp(8), dp(4), dp(0), dp(4));
        row.addView(ssid);
        card.addView(row);

        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.topMargin = dp(12);
        LinearLayout swTexts = new LinearLayout(this);
        swTexts.setOrientation(LinearLayout.VERTICAL);
        swTexts.addView(text("WiFi 伪装", 15, theme.text, false));
        swTexts.addView(text("开启后，目标应用读到的 WiFi 连接与扫描结果为所选地区的家用路由器；"
                + "且 WifiInfo 永远不为 null，可避免个别模块将其弄空时谷歌应用闪退",
                12, theme.subText, false));
        swRow.addView(swTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(cfg.wifiEnabled);
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                Prefs.saveWifiEnabled(MainActivity.this, checked);
                Toast.makeText(MainActivity.this, checked
                        ? "WiFi 伪装已开启：请强停目标应用后生效"
                        : "WiFi 伪装已关闭", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        swRow.addView(sw);
        card.addView(swRow, swLp);

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brandLp.topMargin = dp(12);
        LinearLayout brandTexts = new LinearLayout(this);
        brandTexts.setOrientation(LinearLayout.VERTICAL);
        brandTexts.addView(text("路由器品牌", 15, theme.text, false));
        RegionData.WifiBrand picked = RegionData.wifiBrandById(cfg.wifiBrandId);
        brandTexts.addView(text(cfg.wifiCustomSsid.length() > 0
                        ? "当前：自定义 SSID「" + cfg.wifiCustomSsid + "」"
                                + (picked != null ? "（" + picked.label + " 参数）" : "（自动品牌参数）")
                        : picked != null
                                ? "当前：" + picked.label + "（SSID/OUI/网段成套）"
                                : "当前：自动（按地区选品牌，SSID/OUI/网段成套）",
                12, theme.subText, false));
        brandRow.addView(brandTexts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView brandChange = text("更改", 15, theme.accent, true);
        brandChange.setPadding(dp(12), dp(8), dp(4), dp(8));
        brandChange.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showWifiBrandPicker(cfg);
            }
        });
        brandRow.addView(brandChange);
        card.addView(brandRow, brandLp);
        return withTopMargin(card, 12);
    }

    private View valuesPanel(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("当前伪装值", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(text(valuesExpanded ? "收起" : "展开", 14, theme.accent, true));
        card.addView(header);

        if (valuesExpanded) {
            StringBuilder sb = new StringBuilder();
            sb.append("SIM 国家码        ").append(cfg.country.iso.toUpperCase(Locale.US)).append('\n');
            sb.append("网络国家码      ").append(cfg.country.iso.toUpperCase(Locale.US)).append('\n');
            sb.append("SIM 运营商       ").append(cfg.carrier.numeric)
                    .append("（").append(cfg.carrier.name).append("）\n");
            sb.append("语言 / 地区      ").append(cfg.localeEnabled
                    ? cfg.effectiveLocaleTag()
                            + (cfg.localeTag.length() == 0 ? "（跟随地区）" : "（手动）")
                    : "跟随系统（未伪装）").append('\n');
            sb.append("时区                 ").append(cfg.timezoneEnabled
                    ? cfg.timeZoneId : "跟随系统（未伪装）").append('\n');
            sb.append("WiFi SSID        ").append(cfg.wifiEnabled ? cfg.wifi.ssid : "未开启").append('\n');
            if (cfg.wifiEnabled) {
                sb.append("WiFi BSSID      ").append(cfg.wifi.bssid).append('\n');
                sb.append("WiFi 速率        ").append(cfg.wifi.linkSpeed)
                        .append(" Mbps（5 GHz · ").append(cfg.wifi.frequency).append(" MHz）\n");
            }
            sb.append("GPS 位置          ").append(cfg.gpsEnabled
                    ? cfg.city.name + "（" + cfg.gpsLat + ", " + cfg.gpsLng + "）"
                    : "未开启");
            TextView body = text(sb.toString(), 13, theme.subText, false);
            body.setLineSpacing(dp(3), 1f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            card.addView(body, lp);
        }
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                valuesExpanded = !valuesExpanded;
                refresh();
            }
        });
        return withTopMargin(card, 12);
    }

    private View noteView() {
        TextView note = text("说明：本模块只伪装应用读到的区域信号（SIM/网络国家、运营商、语言、时区、WiFi），"
                + "不改变 IP 出口，IP 请配合代理使用。切换国家/运营商后：强停对应的谷歌应用；"
                + "Play 商店还需清一次缓存才生效。\n"
                + "WiFi 伪装默认开启：目标应用读到的连接信息与附近热点列表都会换成所选地区的"
                + "家用路由器参数，且保证 WifiInfo 不为 null——其他模块（如位置模拟）把 WiFi "
                + "信息弄空导致谷歌应用闪退时，此功能可一并解决。\n"
                + "⚠ GPS 伪装风险：在 GMS 等系统级应用里伪装 GPS，可能让依赖定位的谷歌服务"
                + "（如时间线、查找设备、基于位置的提醒）行为异常；不需要时请保持关闭。",
                12, theme.subText, false);
        note.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        note.setLayoutParams(lp);
        return note;
    }

    private View settingsEntry() {
        LinearLayout card = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text("⚙  设置", 15, theme.text, true),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(text("›", 18, theme.subText, false));
        card.addView(row);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
        return withTopMargin(card, 12);
    }

    // ---------------- 选择弹窗 ----------------

    /** 可选伪装语言：标签 + 标签值（lang_COUNTRY）。含多语言国家的主要语言。 */
    private static final String[][] LOCALES = {
            {"简体中文（中国）", "zh_CN"}, {"繁体中文（台湾）", "zh_TW"},
            {"繁体中文（香港）", "zh_HK"}, {"中文（新加坡）", "zh_SG"},
            {"中文（美国）", "zh_US"}, {"English (US)", "en_US"},
            {"English (UK)", "en_GB"}, {"English (Singapore)", "en_SG"},
            {"English (India)", "en_IN"}, {"English (Australia)", "en_AU"},
            {"English (Canada)", "en_CA"}, {"Español (US)", "es_US"},
            {"Español (España)", "es_ES"}, {"Español (México)", "es_MX"},
            {"日本語", "ja_JP"}, {"한국어", "ko_KR"},
            {"हिन्दी (India)", "hi_IN"}, {"தமிழ் (India)", "ta_IN"},
            {"తెలుగు (India)", "te_IN"}, {"বাংলা (India)", "bn_IN"},
            {"मराठी (India)", "mr_IN"}, {"ਪੰਜਾਬੀ (India)", "pa_IN"},
            {"Bahasa Melayu (Singapore)", "ms_SG"}, {"தமிழ் (Singapore)", "ta_SG"},
            {"Deutsch", "de_DE"}, {"Français", "fr_FR"},
            {"Français (Canada)", "fr_CA"}, {"Português (Brasil)", "pt_BR"},
            {"Русский", "ru_RU"}, {"العربية (مصر)", "ar_EG"},
            {"العربية (السعودية)", "ar_SA"}, {"Türkçe", "tr_TR"},
            {"ไทย", "th_TH"}, {"Tiếng Việt", "vi_VN"},
            {"Bahasa Indonesia", "id_ID"}, {"Italiano", "it_IT"},
            {"Nederlands", "nl_NL"}, {"Polski", "pl_PL"},
            {"Українська", "uk_UA"}, {"اردو", "ur_PK"},
    };

    private String localeLabel(String tag) {
        for (String[] e : LOCALES) {
            if (e[1].equals(tag)) {
                return e[0];
            }
        }
        return tag;
    }

    private void showLocalePicker(final RegionConfig.Resolved cfg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText search = new EditText(this);
        search.setHint("搜索语言，如 中文 / en / 西班牙");
        search.setSingleLine(true);
        box.addView(search);
        final ListView list = new ListView(this);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>());
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));
        final List<String> tags = new ArrayList<>();
        final Runnable refill = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                tags.clear();
                adapter.clear();
                String follow = "跟随地区（当前 " + cfg.country.language + "_"
                        + cfg.country.localeCountry + "）";
                if (q.isEmpty() || follow.contains(q)) {
                    tags.add("");
                    adapter.add(follow + (cfg.localeTag.length() == 0 ? "  ✓" : ""));
                }
                for (String[] e : LOCALES) {
                    if (q.isEmpty() || e[0].toLowerCase(Locale.US).contains(q)
                            || e[1].toLowerCase(Locale.US).contains(q)) {
                        tags.add(e[1]);
                        adapter.add(e[0] + "  " + e[1]
                                + (e[1].equals(cfg.localeTag) ? "  ✓" : ""));
                    }
                }
                adapter.notifyDataSetChanged();
            }
        };
        refill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择伪装语言")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Prefs.saveLocaleTag(MainActivity.this, tags.get(position));
                dialog.dismiss();
                Toast.makeText(MainActivity.this, "伪装语言已保存：请强停目标应用后生效",
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        dialog.show();
    }


    // ---------------- v1.8 新增 ----------------

    private void forceStopGoogleApps() {
        final String[] pkgs = {
                "com.android.vending", "com.google.android.googlequicksearchbox",
                "com.google.android.apps.bard", "com.google.android.youtube",
                "com.google.android.gm", "com.google.android.apps.maps",
                "com.android.chrome", "com.google.android.gms",
                "com.google.android.apps.docs", "com.google.android.apps.photos"};
        Toast.makeText(this, "正在强停…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    StringBuilder cmd = new StringBuilder();
                    for (String p : pkgs) {
                        cmd.append("am force-stop ").append(p).append("; ");
                    }
                    Process proc = Runtime.getRuntime().exec(
                            new String[]{"su", "-c", cmd.toString()});
                    ok = proc.waitFor() == 0;
                } catch (Throwable ignored) {
                }
                final boolean done = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(MainActivity.this, done
                                        ? "已强停谷歌应用，重新打开即按新配置生效"
                                        : "强停失败：需要 root 授权（KernelSU 里给本应用授权）",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void showCustomCarrierDialog(final RegionConfig.Resolved cfg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText name = new EditText(this);
        name.setHint("运营商名称，如 Rakuten Mobile");
        name.setSingleLine(true);
        final EditText numeric = new EditText(this);
        numeric.setHint("MCC+MNC（5-6 位数字），如 44011");
        numeric.setSingleLine(true);
        numeric.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(name);
        box.addView(numeric);
        new AlertDialog.Builder(this)
                .setTitle("自定义运营商")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String n = name.getText().toString().trim();
                        String num = numeric.getText().toString().trim();
                        if (n.length() == 0 || num.length() < 5 || num.length() > 6) {
                            Toast.makeText(MainActivity.this,
                                    "名称不能为空，编号需 5-6 位数字", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Prefs.saveCarrier(MainActivity.this,
                                new RegionData.Carrier(n, num));
                        Toast.makeText(MainActivity.this,
                                "自定义运营商已保存：请强停目标应用后生效",
                                Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showTimezonePicker(final RegionConfig.Resolved cfg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText search = new EditText(this);
        search.setHint("搜索时区，如 Tokyo / America / Shanghai");
        search.setSingleLine(true);
        box.addView(search);
        final ListView list = new ListView(this);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>());
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));
        final List<String> zones = new ArrayList<>();
        final String[] all = java.util.TimeZone.getAvailableIDs();
        java.util.Arrays.sort(all);
        final Runnable refill = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                zones.clear();
                adapter.clear();
                if (q.isEmpty() || "跟随城市".contains(q)) {
                    zones.add("");
                    adapter.add("跟随城市（当前 "
                            + (cfg.city.timeZoneId != null ? cfg.city.timeZoneId
                                    : cfg.country.timeZoneId) + "）"
                            + (cfg.timezoneOverride.length() == 0 ? "  ✓" : ""));
                }
                for (String z : all) {
                    if (q.isEmpty() || z.toLowerCase(Locale.US).contains(q)) {
                        zones.add(z);
                        adapter.add(z + (z.equals(cfg.timezoneOverride) ? "  ✓" : ""));
                    }
                }
                adapter.notifyDataSetChanged();
            }
        };
        refill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择伪装时区")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Prefs.saveTimezoneId(MainActivity.this, zones.get(position));
                dialog.dismiss();
                Toast.makeText(MainActivity.this, "伪装时区已保存：请强停目标应用后生效",
                        Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        dialog.show();
    }

    private static final String[][] PROFILE_APPS = {
            {"Play 商店", "com.android.vending"},
            {"Google", "com.google.android.googlequicksearchbox"},
            {"Gemini", "com.google.android.apps.bard"},
            {"YouTube", "com.google.android.youtube"},
            {"Gmail", "com.google.android.gm"},
            {"Google 地图", "com.google.android.apps.maps"},
            {"Chrome", "com.android.chrome"},
            {"Google Play 服务", "com.google.android.gms"},
    };

    private View appProfilesCard(final RegionConfig.Resolved cfg) {
        LinearLayout card = card();
        card.addView(text("📱 按应用独立地区", 15, theme.text, true));
        TextView desc = text("给单个应用单独指定地区（如 Play 用美国、Gemini 用日本）；"
                + "未设置的跟随全局。独立地区的运营商取该国第一家、城市取首都、时区跟随，"
                + "开关与伪装语言仍用全局。改完强停该应用生效。",
                12, theme.subText, false);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(6);
        card.addView(desc, descLp);

        java.util.Map<String, String> profiles = Prefs.appProfiles(this);
        for (final String[] app : PROFILE_APPS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(10);
            row.addView(text(app[0], 14, theme.text, false),
                    new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            String cid = profiles.get(app[1]);
            String label = "跟随全局";
            if (cid != null) {
                RegionData.Country c = RegionData.byId(cid);
                label = c.flag + " " + c.zhName;
            }
            TextView change = text(label + "  更改", 14, theme.accent, false);
            change.setPadding(dp(8), dp(6), dp(4), dp(6));
            change.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showAppProfilePicker(app[0], app[1]);
                }
            });
            row.addView(change);
            card.addView(row, rowLp);
        }
        return withTopMargin(card, 12);
    }

    private void showAppProfilePicker(final String appName, final String pkg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        final EditText search = new EditText(this);
        search.setHint("搜索国家 / 地区");
        search.setSingleLine(true);
        box.addView(search);
        final ListView list = new ListView(this);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>());
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));
        final List<String> ids = new ArrayList<>();
        final String current = Prefs.appProfiles(this).get(pkg);
        final Runnable refill = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                ids.clear();
                adapter.clear();
                if (q.isEmpty() || "跟随全局".contains(q)) {
                    ids.add(null);
                    adapter.add("跟随全局" + (current == null ? "  ✓" : ""));
                }
                for (RegionData.Country c : RegionData.ALL) {
                    if (q.isEmpty() || c.zhName.contains(q) || c.id.contains(q)) {
                        ids.add(c.id);
                        adapter.add(c.flag + "   " + c.zhName + "   "
                                + c.iso.toUpperCase(Locale.US)
                                + (c.id.equals(current) ? "  ✓" : ""));
                    }
                }
                adapter.notifyDataSetChanged();
            }
        };
        refill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(appName + " 的独立地区")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Prefs.saveAppProfile(MainActivity.this, pkg, ids.get(position));
                dialog.dismiss();
                Toast.makeText(MainActivity.this,
                        "已保存：请强停 " + appName + " 后生效", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });
        dialog.show();
    }


    private void showWifiBrandPicker(final RegionConfig.Resolved cfg) {
        final String[] labels = new String[RegionData.WIFI_BRANDS.length + 2];
        final String[] ids = new String[RegionData.WIFI_BRANDS.length + 2];
        labels[0] = "自动（按地区选品牌）";
        ids[0] = "";
        int checked = cfg.wifiCustomSsid.length() > 0 ? labels.length - 1 : 0;
        for (int i = 0; i < RegionData.WIFI_BRANDS.length; i++) {
            RegionData.WifiBrand b = RegionData.WIFI_BRANDS[i];
            labels[i + 1] = b.label;
            ids[i + 1] = b.id;
            if (cfg.wifiCustomSsid.length() == 0 && b.id.equals(cfg.wifiBrandId)) {
                checked = i + 1;
            }
        }
        labels[labels.length - 1] = "自定义 SSID…";
        ids[ids.length - 1] = null;
        new AlertDialog.Builder(this)
                .setTitle("选择路由器品牌")
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        if (ids[which] == null) {
                            showCustomSsidDialog(cfg);
                        } else {
                            Prefs.saveWifiBrand(MainActivity.this, ids[which], "");
                            Toast.makeText(MainActivity.this,
                                    "WiFi 品牌已保存：请强停目标应用后生效",
                                    Toast.LENGTH_SHORT).show();
                            refresh();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomSsidDialog(final RegionConfig.Resolved cfg) {
        final EditText input = new EditText(this);
        input.setHint("SSID 名称，如 MyHome_5G");
        input.setSingleLine(true);
        if (cfg.wifiCustomSsid.length() > 0) {
            input.setText(cfg.wifiCustomSsid);
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(input);
        box.addView(text("OUI 与网段仍按所选/自动品牌成套生成", 12, theme.subText, false));
        new AlertDialog.Builder(this)
                .setTitle("自定义 SSID")
                .setView(box)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String ssid = input.getText().toString().trim();
                        if (ssid.length() == 0 || ssid.length() > 32) {
                            Toast.makeText(MainActivity.this,
                                    "SSID 需 1-32 个字符", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Prefs.saveWifiBrand(MainActivity.this, cfg.wifiBrandId, ssid);
                        Toast.makeText(MainActivity.this,
                                "自定义 SSID 已保存：请强停目标应用后生效",
                                Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCountryPicker() {
        final List<RegionData.Country> filtered = new ArrayList<>();
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>());

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(4));
        final EditText search = new EditText(this);
        search.setHint("搜索国家或代码");
        search.setSingleLine(true);
        box.addView(search);
        ListView list = new ListView(this);
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(380)));

        final Runnable refill = new Runnable() {
            @Override
            public void run() {
                String q = search.getText().toString().trim().toLowerCase(Locale.US);
                filtered.clear();
                adapter.clear();
                for (RegionData.Country c : RegionData.ALL) {
                    if (q.isEmpty() || c.zhName.contains(q) || c.id.contains(q)
                            || c.iso.contains(q)) {
                        filtered.add(c);
                        adapter.add(c.flag + "   " + c.zhName + "   "
                                + c.iso.toUpperCase(Locale.US));
                    }
                }
                adapter.notifyDataSetChanged();
            }
        };
        refill.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                refill.run();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择国家 / 地区")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                RegionData.Country picked = filtered.get(position);
                Prefs.saveCountry(MainActivity.this, picked);
                Toast.makeText(MainActivity.this, "已切换到 " + picked.zhName
                        + "（运营商已重置为 " + picked.carriers[0].name + "）",
                        Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                refresh();
            }
        });
        dialog.show();
    }

    private void showCityPicker(final RegionConfig.Resolved cfg) {
        final RegionData.City[] cities = cfg.country.cities;
        String[] names = new String[cities.length];
        int checked = 0;
        for (int i = 0; i < cities.length; i++) {
            names[i] = cities[i].name + "（" + cities[i].lat + ", " + cities[i].lng + "）";
            if (cities[i].name.equals(cfg.city.name)) {
                checked = i;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle("选择 GPS 城市（" + cfg.country.zhName + "）")
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Prefs.saveCity(MainActivity.this, cities[which]);
                        dialog.dismiss();
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- 小工具 ----------------

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(roundRect(theme.card, theme.cardBorder, 1, 14));
        return card;
    }

    private View withTopMargin(View v, int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(marginDp);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    private GradientDrawable roundRect(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            d.setStroke(dp(strokeDp), stroke);
        }
        return d;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
