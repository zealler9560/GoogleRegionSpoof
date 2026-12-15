package io.github.zealler9560.googleregion;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.location.Location;
import android.os.LocaleList;
import android.os.SystemClock;
import android.telephony.TelephonyManager;

import java.util.Locale;
import java.util.TimeZone;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 区域伪装 hook 入口（assets/xposed_init 指向本类）。
 *
 * 只改应用读到的客户端区域信号：TelephonyManager 的 SIM/网络国家与运营商、
 * Locale、TimeZone、Resources 的 Configuration、gsm.* 系统属性；
 * v1.1 起另有可选的 GPS 坐标伪装（默认关，设置里开启后才 hook Location）；
 * v1.5 起 GPS 升级为字段级伪装（借鉴 Shadow/GlobalTraveling）：假值直接写进
 * Location 对象本身（构造/set/监听回调三处下手），海拔/精度/速度成套自洽，
 * getter 再叠 ±1 米微抖动，isFromMockProvider/isMock 恒 false；
 * v1.4 起有 WiFi 伪装（默认开）：WifiManager.getConnectionInfo 返回所选地区的
 * 一台家用路由器参数，且永远不为 null（其他模块把 WifiInfo 弄成 null 时，
 * 谷歌应用读 BSSID/速率会空指针闪退，本 hook 以最高优先级兜底修复），
 * getScanResults 一并换成同一台路由器及其邻居。
 * v1.6 起：语言伪装可独立开关；Gemini 两个包（bard / googlequicksearchbox）
 * 豁免语言类 hook——其界面对 Locale 变化会无限重建（黑屏/闪烁），
 * SIM/运营商/时区/WiFi 伪装照常；另补 SubscriptionInfo 多卡接口，
 * 双卡设备不再从多卡 API 泄露真实运营商；语言改 LocaleList 注入
 * [目标语言, 系统原语言...] 保留回退；时区随所选城市（跨时区国家）且可关；
 * 可选 GMS 环境净化（默认关）：抹掉 GMS 读到的 WiFi 扫描/BSSID/基站信息。
 * 后三项思路来自 PR #4（CoreQL）。
 * 不碰 IP、不碰网络流量。每个 hook 独立 try/catch，失败静默放行原结果，
 * 绝不因本模块让目标应用崩溃。
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String MODULE_PACKAGE = "io.github.zealler9560.googleregion";

    private boolean configReadable = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!isTarget(lpparam.packageName)) {
            return;
        }
        final RegionConfig.Resolved cfg = loadConfig(lpparam.packageName);
        XposedBridge.log("GoogleRegionSpoof loaded pkg=" + lpparam.packageName
                + " proc=" + lpparam.processName
                + " localeEnabled=" + cfg.localeEnabled
                + " locale=" + cfg.effectiveLocaleTag()
                + " tz=" + cfg.timeZoneId);
        ClassLoader cl = lpparam.classLoader;

        hookTelephony(cl, cfg);
        hookSubscriptionInfo(cl, cfg);
        if (cfg.localeEnabled && isLocaleExempt(lpparam.packageName)) {
            // v2.1：Gemini 两个包不再豁免语言伪装、也不再钉回系统语言。
            // 钉系统语言与 Shadow 改写的伪装语言在未覆盖出口上打架，
            // 仍会 Recreate 闪烁，且界面语言与所选地区不一致。
            // 改为最高优先级把全部语言出口钉到所选地区的语言
            // （如美国 en-US，单条列表不带系统语言回退），
            // 与时区/SIM/WiFi 同属一个地区且各出口一致。
            hookPinSpoofLocale(cl, cfg);
        } else if (cfg.localeEnabled) {
            hookLocaleAndConfiguration(cl, cfg);
        } else if (configReadable) {
            // 语言伪装关时以最高优先级把语言读数钉回系统语言，
            // 防其他同作用域模块（如 Shadow）改语言造成读数不一致
            // → Recreate 死循环或界面被强制成英文。
            hookPinSystemLocale(cl);
        }
        if (cfg.timezoneEnabled) {
            hookTimeZone(cfg);
        }
        if (!configReadable) {
            // v2.3：shared_prefs 读不到时，Application.attach 后经
            // ConfigProvider 拿真实配置，再补装语言/时区 hook。
            hookDeferredConfig(lpparam, cl);
        }
        hookSystemProperties(cl, cfg);
        boolean purifyGms = cfg.envPurifyEnabled
                && "com.google.android.gms".equals(lpparam.packageName);
        if (purifyGms) {
            hookEnvPurify(cl);
        }
        if (cfg.gpsEnabled) {
            hookGps(cl, lpparam.packageName, cfg);
        }
        // 净化开启时 GMS 走抹除路线，不再叠加 WiFi 伪造，避免两套读数自相矛盾
        if (cfg.wifiEnabled && !purifyGms) {
            hookWifi(cl, cfg);
        }
    }

    /**
     * Gemini 兼容豁免：Gemini 界面跑在 Google 应用（googlequicksearchbox）里，
     * 语言伪装会让它反复判定「语言变了」而重建界面（日志 Recreate activity
     * due to old locale），表现为黑屏/黑白闪烁。这两个包跳过语言类 hook，
     * 其余信号照常伪装；Gemini 能否进入主要看 IP 与账号，中文界面不构成拦截。
     */
    private boolean isLocaleExempt(String pkg) {
        return "com.google.android.apps.bard".equals(pkg)
                || "com.google.android.googlequicksearchbox".equals(pkg);
    }

    private boolean isTarget(String pkg) {
        if (pkg == null) {
            return false;
        }
        // LSPosed 作用域是总闸：本模块只会被加载进用户勾选的应用。
        // 谷歌系包名一律放行——用户手动补勾的任何谷歌应用都真正生效，
        // 不再被写死的名单挡住（v1.2 及以前勾了也不生效的根源）。
        return pkg.startsWith("com.google.")
                || "com.android.vending".equals(pkg)
                || "com.android.chrome".equals(pkg);
    }


    /** 配置文件读不到时的兜底通道：attach 后 query 模块 ConfigProvider。 */
    private void hookDeferredConfig(final XC_LoadPackage.LoadPackageParam lpparam,
                                    final ClassLoader cl) {
        try {
            Class<?> app = XposedHelpers.findClass("android.app.Application", cl);
            Class<?> ctx = XposedHelpers.findClass("android.content.Context", cl);
            XposedHelpers.findAndHookMethod(app, "attach", ctx, new XC_MethodHook() {
                private boolean done = false;

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (done) {
                        return;
                    }
                    done = true;
                    try {
                        android.content.Context context =
                                (android.content.Context) param.args[0];
                        java.util.Map<String, String> map =
                                new java.util.HashMap<String, String>();
                        android.database.Cursor cursor = context.getContentResolver()
                                .query(android.net.Uri.parse("content://"
                                        + ConfigProvider.AUTHORITY + "/config"),
                                        null, null, null, null);
                        if (cursor != null) {
                            while (cursor.moveToNext()) {
                                map.put(cursor.getString(0), cursor.getString(1));
                            }
                            cursor.close();
                        }
                        if (map.isEmpty()) {
                            return;
                        }
                        RegionConfig.Resolved real = resolveFromMap(
                                lpparam.packageName, map);
                        XposedBridge.log("GoogleRegionSpoof deferred cfg pkg="
                                + lpparam.packageName
                                + " localeEnabled=" + real.localeEnabled
                                + " locale=" + real.effectiveLocaleTag());
                        if (real.localeEnabled
                                && isLocaleExempt(lpparam.packageName)) {
                            hookPinSpoofLocale(cl, real);
                        } else if (real.localeEnabled) {
                            hookLocaleAndConfiguration(cl, real);
                        }
                        if (real.timezoneEnabled) {
                            hookTimeZone(real);
                        }
                    } catch (Throwable t) {
                        XposedBridge.log("GoogleRegionSpoof deferred cfg failed: " + t);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private RegionConfig.Resolved resolveFromMap(String pkg,
                                                 java.util.Map<String, String> m) {
        String country = m.containsKey(RegionConfig.KEY_COUNTRY)
                ? m.get(RegionConfig.KEY_COUNTRY) : "us";
        String profileCountry = RegionConfig.parseAppProfiles(
                m.containsKey(RegionConfig.KEY_APP_PROFILES)
                        ? m.get(RegionConfig.KEY_APP_PROFILES) : "").get(pkg);
        if (profileCountry != null && !profileCountry.equals(country)) {
            return RegionConfig.resolve(profileCountry, null, null,
                    bool(m, RegionConfig.KEY_GPS_ENABLED, false),
                    bool(m, RegionConfig.KEY_WIFI_ENABLED, true),
                    bool(m, RegionConfig.KEY_LOCALE_ENABLED, true),
                    bool(m, RegionConfig.KEY_TIMEZONE_ENABLED, true),
                    bool(m, RegionConfig.KEY_ENV_PURIFY_ENABLED, false),
                    null, null, str(m, RegionConfig.KEY_LOCALE_TAG), null, "",
                    str(m, RegionConfig.KEY_WIFI_BRAND),
                    str(m, RegionConfig.KEY_WIFI_SSID));
        }
        return RegionConfig.resolve(country,
                m.get(RegionConfig.KEY_CARRIER_NUMERIC),
                m.get(RegionConfig.KEY_GPS_CITY),
                bool(m, RegionConfig.KEY_GPS_ENABLED, false),
                bool(m, RegionConfig.KEY_WIFI_ENABLED, true),
                bool(m, RegionConfig.KEY_LOCALE_ENABLED, true),
                bool(m, RegionConfig.KEY_TIMEZONE_ENABLED, true),
                bool(m, RegionConfig.KEY_ENV_PURIFY_ENABLED, false),
                m.get(RegionConfig.KEY_GPS_LAT),
                m.get(RegionConfig.KEY_GPS_LNG),
                str(m, RegionConfig.KEY_LOCALE_TAG),
                m.get(RegionConfig.KEY_CARRIER_NAME),
                str(m, RegionConfig.KEY_TIMEZONE_ID),
                str(m, RegionConfig.KEY_WIFI_BRAND),
                str(m, RegionConfig.KEY_WIFI_SSID));
    }

    private static boolean bool(java.util.Map<String, String> m, String k,
                                boolean def) {
        return m.containsKey(k) ? Boolean.parseBoolean(m.get(k)) : def;
    }

    private static String str(java.util.Map<String, String> m, String k) {
        return m.containsKey(k) ? m.get(k) : "";
    }

    /** 读设置界面保存的配置（分开的键）；任何失败逐项回退默认（美国/T-Mobile）。 */
    private RegionConfig.Resolved loadConfig(String pkg) {
        try {
            XSharedPreferences prefs = new XSharedPreferences(
                    MODULE_PACKAGE, RegionConfig.PREFS_NAME);
            prefs.makeWorldReadable();
            prefs.reload();
            // v2.0：配置文件读不到时 getAll 为空（部分 ROM 上目标进程
            // 读不了模块的 shared_prefs）。此时绝不能回退到「美国+语言开」
            // 把界面强制成英文——走 fail-safe 默认（语言关）。
            if (prefs.getAll() == null || prefs.getAll().isEmpty()) {
                return RegionConfig.defaults();
            }
            configReadable = true;
            // v1.0 迁移：只有旧 preset_id 时用它当国家
            String country = prefs.getString(RegionConfig.KEY_COUNTRY, null);
            if (country == null) {
                country = prefs.getString(RegionConfig.KEY_LEGACY_PRESET_ID, "us");
            }
            // 按应用独立地区（v1.8）：该包设了独立国家时，国家/运营商/城市/时区
            // 按独立国家走（运营商取该国第一家、城市取首都、时区跟随），
            // 开关与伪装语言仍用全局。
            String profileCountry = RegionConfig.parseAppProfiles(
                    prefs.getString(RegionConfig.KEY_APP_PROFILES, "")).get(pkg);
            if (profileCountry != null && !profileCountry.equals(country)) {
                return RegionConfig.resolve(profileCountry, null, null,
                        prefs.getBoolean(RegionConfig.KEY_GPS_ENABLED, false),
                        prefs.getBoolean(RegionConfig.KEY_WIFI_ENABLED, true),
                        prefs.getBoolean(RegionConfig.KEY_LOCALE_ENABLED, true),
                        prefs.getBoolean(RegionConfig.KEY_TIMEZONE_ENABLED, true),
                        prefs.getBoolean(RegionConfig.KEY_ENV_PURIFY_ENABLED, false),
                        null, null,
                        prefs.getString(RegionConfig.KEY_LOCALE_TAG, ""), null, "",
                        prefs.getString(RegionConfig.KEY_WIFI_BRAND, ""),
                        prefs.getString(RegionConfig.KEY_WIFI_SSID, ""));
            }
            return RegionConfig.resolve(country,
                    prefs.getString(RegionConfig.KEY_CARRIER_NUMERIC, null),
                    prefs.getString(RegionConfig.KEY_GPS_CITY, null),
                    prefs.getBoolean(RegionConfig.KEY_GPS_ENABLED, false),
                    prefs.getBoolean(RegionConfig.KEY_WIFI_ENABLED, true),
                    prefs.getBoolean(RegionConfig.KEY_LOCALE_ENABLED, true),
                    prefs.getBoolean(RegionConfig.KEY_TIMEZONE_ENABLED, true),
                    prefs.getBoolean(RegionConfig.KEY_ENV_PURIFY_ENABLED, false),
                    prefs.getString(RegionConfig.KEY_GPS_LAT, null),
                    prefs.getString(RegionConfig.KEY_GPS_LNG, null),
                    prefs.getString(RegionConfig.KEY_LOCALE_TAG, ""),
                    prefs.getString(RegionConfig.KEY_CARRIER_NAME, null),
                    prefs.getString(RegionConfig.KEY_TIMEZONE_ID, ""),
                    prefs.getString(RegionConfig.KEY_WIFI_BRAND, ""),
                    prefs.getString(RegionConfig.KEY_WIFI_SSID, ""));
        } catch (Throwable t) {
            return RegionConfig.defaults();
        }
    }

    // ---------------- TelephonyManager ----------------

    private void hookTelephony(ClassLoader cl, final RegionConfig.Resolved cfg) {
        final Class<?> tm;
        try {
            tm = XposedHelpers.findClass("android.telephony.TelephonyManager", cl);
        } catch (Throwable t) {
            return;
        }
        String iso = cfg.country.iso;
        String numeric = cfg.carrier.numeric;
        String name = cfg.carrier.name;
        replace(tm, "getSimCountryIso", iso);
        replace(tm, "getNetworkCountryIso", iso);
        replace(tm, "getSimOperator", numeric);
        replace(tm, "getNetworkOperator", numeric);
        replace(tm, "getSimOperatorName", name);
        replace(tm, "getNetworkOperatorName", name);
        // 带 subId/phoneId 参数的隐藏重载（部分谷歌代码走这里），存在才 hook
        replaceWithInt(tm, "getSimCountryIso", iso);
        replaceWithInt(tm, "getNetworkCountryIso", iso);
        replaceWithInt(tm, "getSimOperator", numeric);
        replaceWithInt(tm, "getNetworkOperator", numeric);
        replaceWithInt(tm, "getSimOperatorName", name);
        replaceWithInt(tm, "getNetworkOperatorName", name);
    }

    // ---------------- SubscriptionInfo（多卡接口，v1.6） ----------------

    /**
     * 双卡设备的多卡 API 补漏：只 hook TelephonyManager 时，
     * SubscriptionManager.getActiveSubscriptionInfoList 返回的 SubscriptionInfo
     * 仍带真实国家码与运营商，谷歌代码读到就露馅。这里把它的读数一并改写。
     */
    private void hookSubscriptionInfo(ClassLoader cl, final RegionConfig.Resolved cfg) {
        final Class<?> si;
        try {
            si = XposedHelpers.findClass("android.telephony.SubscriptionInfo", cl);
        } catch (Throwable t) {
            return;
        }
        String numeric = cfg.carrier.numeric;
        String mcc = numeric.length() >= 3 ? numeric.substring(0, 3) : numeric;
        String mnc = numeric.length() > 3 ? numeric.substring(3) : "";
        replace(si, "getCountryIso", cfg.country.iso);
        replace(si, "getMccString", mcc);
        replace(si, "getMncString", mnc);
        replace(si, "getCarrierName", cfg.carrier.name);
        replace(si, "getDisplayName", cfg.carrier.name);
        try {
            final int mccInt = Integer.parseInt(mcc);
            final int mncInt = mnc.isEmpty() ? 0 : Integer.parseInt(mnc);
            replace(si, "getMcc", mccInt);
            replace(si, "getMnc", mncInt);
        } catch (Throwable ignored) {
        }
    }

    private void replace(Class<?> clazz, String method, final Object value) {
        replace(clazz, method, value, XC_MethodHook.PRIORITY_DEFAULT);
    }

    private void replace(Class<?> clazz, String method, final Object value, int priority) {
        try {
            XposedHelpers.findAndHookMethod(clazz, method, new XC_MethodHook(priority) {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!param.hasThrowable()) {
                            param.setResult(value);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
            // 方法不存在/签名不同：跳过，不影响其他 hook
        }
    }

    private void replaceWithInt(Class<?> clazz, String method, final Object value) {
        try {
            XposedHelpers.findAndHookMethod(clazz, method, int.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (!param.hasThrowable()) {
                            param.setResult(value);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ---------------- Locale / LocaleList / Configuration ----------------

    /**
     * 在装入任何语言 hook 之前读真实系统语言列表，构造 [目标语言, 原系统语言...]：
     * 区域检测看第一位，界面文案缺失时还能回退中文，比整个替换温和（PR #4 思路）。
     */
    private LocaleList buildLocaleList(Locale primary) {
        java.util.List<Locale> list = new java.util.ArrayList<>();
        list.add(primary);
        try {
            LocaleList orig = LocaleList.getDefault();
            if (orig != null) {
                for (int i = 0; i < orig.size(); i++) {
                    Locale loc = orig.get(i);
                    if (loc != null && !list.contains(loc)) {
                        list.add(loc);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        if (list.size() == 1) {
            try {
                Locale sys = Locale.getDefault();
                if (sys != null && !list.contains(sys)) {
                    list.add(sys);
                }
            } catch (Throwable ignored) {
            }
        }
        return new LocaleList(list.toArray(new Locale[0]));
    }

    /**
     * 读真实系统语言：优先 persist.sys.locale 系统属性（绕开 Locale 类
     * 可能已被其他模块 hook 的读数），失败再退回 LocaleList.getDefault。
     */
    private LocaleList readSystemLocaleList() {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("get", String.class, String.class)
                    .invoke(null, "persist.sys.locale", "");
            if (v instanceof String && ((String) v).length() > 0) {
                String tag = ((String) v).replace('_', '-');
                Locale loc = Locale.forLanguageTag(tag);
                if (loc != null && loc.getLanguage().length() > 0) {
                    return new LocaleList(loc);
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            LocaleList def = LocaleList.getDefault();
            if (def != null && !def.isEmpty()) {
                return def;
            }
        } catch (Throwable ignored) {
        }
        return new LocaleList(Locale.getDefault());
    }

    /**
     * v2.0：把语言各出口钉回系统语言（最高优先级，after 钩子最后发言）。
     * 用于语言伪装关闭与 Gemini 豁免两种情形，防其他模块改语言造成
     * 读数不一致（Recreate 死循环）或强制英文。
     */
    private void hookPinSystemLocale(ClassLoader cl) {
        LocaleList sysList = readSystemLocaleList();
        Locale primary = sysList.get(0);
        installLocaleHooks(cl, primary, sysList, XC_MethodHook.PRIORITY_HIGHEST);
    }

    /**
     * v2.1：Gemini 两个包专用——最高优先级把全部语言出口钉到
     * 所选地区的语言，单条 LocaleList（不带系统语言回退），
     * 避免任一出口读到系统/其他模块改写的语言而判定「语言变了」
     * 反复 Recreate。语言伪装关闭时不走这里（钉回系统语言）。
     */
    private void hookPinSpoofLocale(ClassLoader cl,
                                    final RegionConfig.Resolved cfg) {
        Locale primary = cfg.toLocale();
        installLocaleHooks(cl, primary, new LocaleList(primary),
                XC_MethodHook.PRIORITY_HIGHEST);
    }

    private void hookLocaleAndConfiguration(ClassLoader cl,
                                            final RegionConfig.Resolved cfg) {
        final Locale primary = cfg.toLocale();
        final LocaleList fakeList = buildLocaleList(primary);
        installLocaleHooks(cl, primary, fakeList, XC_MethodHook.PRIORITY_DEFAULT);
    }

    private void installLocaleHooks(ClassLoader cl, final Locale primary,
                                    final LocaleList fakeList, int priority) {
        try {
            XposedHelpers.findAndHookMethod(Locale.class, "getDefault",
                    new XC_MethodHook(priority) {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(primary);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(Locale.class, "getDefault",
                    Locale.Category.class, new XC_MethodHook(priority) {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                param.setResult(primary);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
        try {
            Class<?> llClass = XposedHelpers.findClass("android.os.LocaleList", cl);
            replace(llClass, "getDefault", fakeList, priority);
            replace(llClass, "getAdjustedDefault", fakeList, priority);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> cfgClass = XposedHelpers.findClass(
                    "android.content.res.Configuration", cl);
            XposedHelpers.findAndHookMethod(cfgClass, "getLocales", new XC_MethodHook(priority) {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object result = param.getResult();
                        // 只替换非空语言列表，空 override/diff Configuration 原样保留
                        if (result instanceof LocaleList
                                && !((LocaleList) result).isEmpty()) {
                            param.setResult(fakeList);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            // v2.1：Configuration 拷贝构造时直接改字段本身，
            // 防绕过 getLocales 直读字段的出口（如 AppCompat 语言判定）
            // 读到系统/其他模块的语言，与其他出口不一致而 Recreate。
            Class<?> cfgClass = XposedHelpers.findClass(
                    "android.content.res.Configuration", cl);
            XposedHelpers.findAndHookConstructor(cfgClass, cfgClass,
                    new XC_MethodHook(priority) {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Configuration c = (Configuration) param.thisObject;
                        LocaleList cur = c.getLocales();
                        if (cur != null && !cur.isEmpty()
                                && !fakeList.equals(cur)) {
                            c.setLocales(fakeList);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            Class<?> resClass = XposedHelpers.findClass("android.content.res.Resources", cl);
            XposedHelpers.findAndHookMethod(resClass, "getConfiguration", new XC_MethodHook(priority) {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object result = param.getResult();
                        if (result instanceof Configuration) {
                            // 返回改过语言列表的副本，不动应用手里的原对象
                            Configuration copy = new Configuration((Configuration) result);
                            copy.setLocales(fakeList);
                            param.setResult(copy);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            // v2.4：LocaleManager 出口。Gemini 用它读 per-app 语言判定
            // 是否 Recreate，只改 Locale/Configuration 出口漏了这一路。
            Class<?> lm = XposedHelpers.findClass("android.app.LocaleManager", cl);
            replace(lm, "getApplicationLocales", fakeList, priority);
            replace(lm, "getSystemLocales", fakeList, priority);
        } catch (Throwable ignored) {
        }
        try {
            // v2.4：AppCompat per-app 语言出口（若应用打包了 AppCompat）
            Class<?> acd = XposedHelpers.findClass(
                    "androidx.appcompat.app.AppCompatDelegate", cl);
            Class<?> lll = XposedHelpers.findClass(
                    "androidx.core.os.LocaleListCompat", cl);
            Object fakeCompat = lll.getMethod("create", Locale[].class)
                    .invoke(null, (Object) new Locale[]{primary});
            replace(acd, "getApplicationLocales", fakeCompat, priority);
        } catch (Throwable ignored) {
        }
        try {
            // v2.3：资源加载出口。Gemini/Google 界面文案按 ResourcesImpl
            // 里的 Configuration 选语言，只改 getLocales 出口不够，
            // 资源表仍按系统 zh 加载。更新配置时直接换成伪装语言。
            Class<?> impl = XposedHelpers.findClass(
                    "android.content.res.ResourcesImpl", cl);
            XposedHelpers.findAndHookMethod(impl, "updateConfiguration",
                    Configuration.class, android.util.DisplayMetrics.class,
                    new XC_MethodHook(priority) {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length > 0
                                && param.args[0] instanceof Configuration) {
                            Configuration c = new Configuration(
                                    (Configuration) param.args[0]);
                            c.setLocales(fakeList);
                            param.args[0] = c;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            // v2.3：attachBaseContext 包装，Activity/Application 拿到的
            // Context 从源头就是伪装语言配置。
            Class<?> wrapper = XposedHelpers.findClass(
                    "android.content.ContextWrapper", cl);
            Class<?> ctx = XposedHelpers.findClass("android.content.Context", cl);
            XposedHelpers.findAndHookMethod(wrapper, "attachBaseContext", ctx,
                    new XC_MethodHook(priority) {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        android.content.Context base =
                                (android.content.Context) param.args[0];
                        Configuration c = new Configuration(
                                base.getResources().getConfiguration());
                        if (!fakeList.equals(c.getLocales())) {
                            c.setLocales(fakeList);
                            param.args[0] = base.createConfigurationContext(c);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            // v2.2：ICU ULocale 出口。谷歌应用大量走 ICU 读默认语言，
            // 只改 java.util.Locale 会漏掉这一路，与其他出口不一致。
            Class<?> ul = XposedHelpers.findClass("android.icu.util.ULocale", cl);
            final Object fakeULocale = ul.getMethod("forLocale", Locale.class)
                    .invoke(null, primary);
            replace(ul, "getDefault", fakeULocale, priority);
            try {
                Class<?> cat = XposedHelpers.findClass(
                        "android.icu.util.ULocale$Category", cl);
                XposedHelpers.findAndHookMethod(ul, "getDefault", cat,
                        new XC_MethodHook(priority) {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        param.setResult(fakeULocale);
                    }
                });
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------- TimeZone（城市级，v1.6） ----------------

    private void hookTimeZone(final RegionConfig.Resolved cfg) {
        final TimeZone targetTz = TimeZone.getTimeZone(cfg.timeZoneId);
        try {
            XposedHelpers.findAndHookMethod(TimeZone.class, "getDefault", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(targetTz.clone());
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(TimeZone.class, "getDefaultRef",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                param.setResult(targetTz);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
        try {
            // v2.2：ICU TimeZone 出口，与 java.util.TimeZone 同步伪装
            Class<?> itz = Class.forName("android.icu.util.TimeZone");
            final Object fakeItz = itz.getMethod("getTimeZone", String.class)
                    .invoke(null, cfg.timeZoneId);
            XposedHelpers.findAndHookMethod(itz, "getDefault", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeItz.getClass()
                                .getMethod("clone").invoke(fakeItz));
                    } catch (Throwable ignored) {
                        param.setResult(fakeItz);
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ---------------- SystemProperties（gsm.* 只读键） ----------------

    private void hookSystemProperties(ClassLoader cl, final RegionConfig.Resolved cfg) {
        try {
            Class<?> sp = XposedHelpers.findClass("android.os.SystemProperties", cl);
            XC_MethodHook hook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null || param.args.length < 1
                                || !(param.args[0] instanceof String)) {
                            return;
                        }
                        String key = (String) param.args[0];
                        String value = null;
                        if ("gsm.sim.operator.iso-country".equals(key)
                                || "gsm.operator.iso-country".equals(key)) {
                            value = cfg.country.iso;
                        } else if ("gsm.sim.operator.numeric".equals(key)
                                || "gsm.operator.numeric".equals(key)) {
                            value = cfg.carrier.numeric;
                        } else if ("gsm.sim.operator.alpha".equals(key)
                                || "gsm.operator.alpha".equals(key)) {
                            value = cfg.carrier.name;
                        } else if (cfg.timezoneEnabled
                                && "persist.sys.timezone".equals(key)) {
                            value = cfg.timeZoneId;
                        }
                        if (value != null) {
                            param.setResult(value);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            };
            try {
                XposedHelpers.findAndHookMethod(sp, "get", String.class, hook);
            } catch (Throwable ignored) {
            }
            try {
                XposedHelpers.findAndHookMethod(sp, "get", String.class, String.class, hook);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------- GMS 环境净化（v1.6，默认关，思路来自 PR #4） ----------------

    /**
     * 抹除路线（与 WiFi 伪造二选一）：只对 GMS 生效，把它读到的 WiFi 扫描、
     * BSSID、基站信息清空，让真实环境信号无从泄露。代价是 GMS 定位类功能
     * 可能降级，故默认关；开启时 GMS 不再叠加 WiFi 伪造（见 handleLoadPackage）。
     */
    private void hookEnvPurify(ClassLoader cl) {
        try {
            Class<?> wifiMgr = XposedHelpers.findClass("android.net.wifi.WifiManager", cl);
            replace(wifiMgr, "getScanResults", java.util.Collections.emptyList());
        } catch (Throwable ignored) {
        }
        try {
            Class<?> wifiInfo = XposedHelpers.findClass("android.net.wifi.WifiInfo", cl);
            replace(wifiInfo, "getBSSID", "02:00:00:00:00:00");
        } catch (Throwable ignored) {
        }
        try {
            Class<?> tm = XposedHelpers.findClass("android.telephony.TelephonyManager", cl);
            replace(tm, "getAllCellInfo", java.util.Collections.emptyList());
            replace(tm, "getCellLocation", null);
            try {
                Class<?> cbClass = XposedHelpers.findClass(
                        "android.telephony.TelephonyManager$CellInfoCallback", cl);
                XposedHelpers.findAndHookMethod(tm, "requestCellInfoUpdate",
                        java.util.concurrent.Executor.class, cbClass, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) {
                                try {
                                    if (param.args == null || param.args.length < 2
                                            || !(param.args[0]
                                                    instanceof java.util.concurrent.Executor)
                                            || param.args[1] == null) {
                                        return;
                                    }
                                    java.util.concurrent.Executor executor =
                                            (java.util.concurrent.Executor) param.args[0];
                                    final Object callback = param.args[1];
                                    executor.execute(new Runnable() {
                                        @Override
                                        public void run() {
                                            try {
                                                XposedHelpers.callMethod(callback,
                                                        "onCellInfo",
                                                        java.util.Collections.emptyList());
                                            } catch (Throwable ignored) {
                                            }
                                        }
                                    });
                                    param.setResult(null);
                                } catch (Throwable ignored) {
                                }
                            }
                        });
            } catch (Throwable ignored) {
                // Android 10 以下无 CellInfoCallback，跳过
            }
        } catch (Throwable ignored) {
        }
    }

    // ---------------- GPS（仅开关开启时） ----------------

    /** 已注入过监听回调改写的类名，避免同一类被重复 hook。 */
    private static final java.util.Set<String> GPS_LISTENER_HOOKED =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    /**
     * GPS 伪装 v1.5（借鉴 Shadow/GlobalTraveling 的字段级写法）：
     * 不再只改 getter 读数，而是把假值写进 Location 对象本身——构造、set 复制、
     * 监听回调到达前三处下手。这样 distanceTo 的计算、跨进程传递、GMS 融合定位
     * 读到的都是同一套假坐标；getter 再叠 ±1 米微抖动模拟真实 GPS 噪声。
     * 海拔/精度/速度成套自洽：精度约 4 米、速度 0（在家静止，与 WiFi 伪装的
     * 居家场景一致）、海拔按城市哈希取低地值。基准坐标仍为所选城市 + 按
     * 「包名+城市」哈希的稳定小偏移（约 ±130 米，同应用每次一致）。
     * 不借鉴 Shadow 的清空基站/SIM 一套：那与本模块的运营商伪装正面冲突。
     */
    private void hookGps(ClassLoader cl, String packageName, RegionConfig.Resolved cfg) {
        int h = (packageName + "|" + cfg.city.name).hashCode();
        final double fakeLat = cfg.gpsLat + (((h & 0xFF) - 128) / 128.0) * 0.0012;
        final double fakeLng = cfg.gpsLng + ((((h >> 8) & 0xFF) - 128) / 128.0) * 0.0012;
        final double fakeAlt = RegionData.altitudeFor(cfg.country, cfg.city);

        final Class<?> locClass;
        try {
            locClass = XposedHelpers.findClass("android.location.Location", cl);
        } catch (Throwable t) {
            return;
        }

        // 1) 对象级改写：Location 一出生 / 被 set 复制时就把假值写进字段
        XC_MethodHook fixThis = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.thisObject instanceof Location) {
                        applyGpsFix((Location) param.thisObject, fakeLat, fakeLng, fakeAlt);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XposedHelpers.findAndHookConstructor(locClass, String.class, fixThis);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookConstructor(locClass, locClass, fixThis);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(locClass, "set", locClass, fixThis);
        } catch (Throwable ignored) {
        }

        // 2) getter 层：坐标叠微抖动；精度/速度/海拔成套返回
        try {
            XposedHelpers.findAndHookMethod(locClass, "getLatitude", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeLat + gpsJitter());
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(locClass, "getLongitude", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeLng + gpsJitter());
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(locClass, "getAccuracy", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(3.0f + (float) (Math.random() * 1.5));
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(locClass, "getSpeed", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(0.0f);
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(locClass, "getAltitude", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeAlt);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }

        // 3) 模拟定位标记恒 false（老接口 + Android 12 的 isMock）
        XC_MethodHook notMock = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    param.setResult(false);
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(locClass, "isFromMockProvider", notMock);
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(locClass, "isMock", notMock);
        } catch (Throwable ignored) {
        }

        final Class<?> lmClass;
        try {
            lmClass = XposedHelpers.findClass("android.location.LocationManager", cl);
        } catch (Throwable t) {
            return;
        }

        // 4) getLastKnownLocation：有结果就地改写，没有就造一个（不再让应用卡在"定位中"）
        try {
            XposedHelpers.findAndHookMethod(lmClass, "getLastKnownLocation",
                    String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object result = param.getResult();
                                if (result instanceof Location) {
                                    applyGpsFix((Location) result, fakeLat, fakeLng, fakeAlt);
                                } else if (result == null) {
                                    String provider = param.args != null && param.args.length > 0
                                            && param.args[0] instanceof String
                                            ? (String) param.args[0] : "gps";
                                    Location fake = new Location(provider);
                                    applyGpsFix(fake, fakeLat, fakeLng, fakeAlt);
                                    param.setResult(fake);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }

        // 5) 动态监听：回调到达前改写参数；注册瞬间先注入一个假定位防跳回真实坐标
        try {
            XposedBridge.hookAllMethods(lmClass, "requestLocationUpdates", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args == null) {
                            return;
                        }
                        for (Object arg : param.args) {
                            if (arg instanceof android.location.LocationListener) {
                                android.location.LocationListener listener =
                                        (android.location.LocationListener) arg;
                                hookGpsListenerClass(listener.getClass(),
                                        fakeLat, fakeLng, fakeAlt);
                                try {
                                    Location fast = new Location("gps");
                                    applyGpsFix(fast, fakeLat, fakeLng, fakeAlt);
                                    listener.onLocationChanged(fast);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 给监听者的具体类挂 onLocationChanged 前置改写；同一类只挂一次。 */
    private void hookGpsListenerClass(Class<?> clazz, final double lat,
                                      final double lng, final double alt) {
        if (clazz == null || !GPS_LISTENER_HOOKED.add(clazz.getName())) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(clazz, "onLocationChanged",
                    Location.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (param.args != null && param.args.length > 0
                                        && param.args[0] instanceof Location) {
                                    applyGpsFix((Location) param.args[0], lat, lng, alt);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    /** 把一整套自洽的假定位写进 Location 对象本身（Shadow 的 applyLocationFix 写法）。 */
    private void applyGpsFix(Location loc, double lat, double lng, double alt) {
        if (loc == null) {
            return;
        }
        try {
            loc.setLatitude(lat);
        } catch (Throwable ignored) {
        }
        try {
            loc.setLongitude(lng);
        } catch (Throwable ignored) {
        }
        try {
            loc.setAccuracy(4.0f);
        } catch (Throwable ignored) {
        }
        try {
            loc.setSpeed(0.0f);
        } catch (Throwable ignored) {
        }
        try {
            loc.setAltitude(alt);
        } catch (Throwable ignored) {
        }
        try {
            loc.setProvider("gps");
        } catch (Throwable ignored) {
        }
        try {
            loc.setTime(System.currentTimeMillis());
        } catch (Throwable ignored) {
        }
        try {
            loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.setBooleanField(loc, "mIsFromMockProvider", false);
        } catch (Throwable ignored) {
        }
    }

    /** ±0.9 米左右的微抖动，模拟真实 GPS 读数噪声。 */
    private double gpsJitter() {
        return (Math.random() - 0.5) * 0.000016;
    }

    // ---------------- WiFi（v1.4，默认开） ----------------

    /**
     * WiFi 伪装：以最高优先级接管 WifiManager 的两个读数出口。
     * after 钩子按优先级倒序执行，PRIORITY_HIGHEST 保证本模块最后发言：
     * 其他模块（如位置模拟类）把 getConnectionInfo 的结果改成 null 时，
     * 在这里换成构造的假 WifiInfo；结果非 null 时就地改写标识字段，
     * 保留其余真实读数。getScanResults 整表换成假路由器 + 两个邻居，
     * 与连接信息自洽。
     */
    private void hookWifi(ClassLoader cl, final RegionConfig.Resolved cfg) {
        final RegionData.WifiProfile ap = cfg.wifi;
        final Class<?> wm;
        try {
            wm = XposedHelpers.findClass("android.net.wifi.WifiManager", cl);
        } catch (Throwable t) {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(wm, "getConnectionInfo",
                    new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object result = param.getResult();
                                if (result == null) {
                                    Object fake = buildFakeWifiInfo(ap);
                                    if (fake != null) {
                                        param.setResult(fake);
                                    }
                                } else {
                                    mutateWifiInfo(result, ap);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(wm, "getScanResults",
                    new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                java.util.List<Object> fake = buildFakeScanResults(ap);
                                if (fake != null) {
                                    param.setResult(fake);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
        hookWifiInfoExtras(ap);
    }

    /**
     * v2.6：兜住 WiFi 广播 Intent extra 这条路。GMS 的
     * WifiConnectionHelper$NetworkStateChangedReceiver 从 STATE_CHANGE
     * 广播里取 WifiInfo（EXTRA_WIFI_INFO="wifiInfo"）直接读 getBSSID()，
     * 其他同作用域模块（如 Shadow/GlobalTraveling）把 extra 弄成 null 时
     * GMS 主进程空指针崩溃重启，账号管理页误报「您没有联网」。
     * getConnectionInfo 的兜底覆盖不到广播 extra，这里以最高优先级
     * 接管 Intent/Bundle 取 Parcelable 的出口：key 为 wifiInfo 时
     * null 换假 WifiInfo、非 null 就地改写，与连接信息读数自洽。
     */
    private void hookWifiInfoExtras(final RegionData.WifiProfile ap) {
        XC_MethodHook hook = new XC_MethodHook(XC_MethodHook.PRIORITY_HIGHEST) {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    if (param.args == null || param.args.length == 0
                            || !"wifiInfo".equals(param.args[0])) {
                        return;
                    }
                    Object result = param.getResult();
                    if (result == null) {
                        Object fake = buildFakeWifiInfo(ap);
                        if (fake != null) {
                            param.setResult(fake);
                        }
                    } else if ("android.net.wifi.WifiInfo"
                            .equals(result.getClass().getName())) {
                        mutateWifiInfo(result, ap);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        String[][] targets = {
                {"android.content.Intent", "getParcelableExtra"},
                {"android.os.Bundle", "getParcelable"},
        };
        for (String[] t : targets) {
            try {
                Class<?> c = Class.forName(t[0]);
                XposedHelpers.findAndHookMethod(c, t[1], String.class, hook);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> c = Class.forName(t[0]);
                XposedHelpers.findAndHookMethod(c, t[1],
                        String.class, Class.class, hook);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 构造一个字段完整的假 WifiInfo；构造失败返回 null（调用方放行原结果）。 */
    private Object buildFakeWifiInfo(RegionData.WifiProfile ap) {
        try {
            Class<?> infoClass = Class.forName("android.net.wifi.WifiInfo");
            Object info;
            try {
                java.lang.reflect.Constructor<?> ctor =
                        infoClass.getDeclaredConstructor();
                ctor.setAccessible(true);
                info = ctor.newInstance();
            } catch (Throwable t) {
                // 反射构造被拦时用公开 Builder 兜底（字段不全，后续 mutate 再补）
                Class<?> builderClass =
                        Class.forName("android.net.wifi.WifiInfo$Builder");
                Object b = builderClass.getDeclaredConstructor().newInstance();
                b.getClass().getMethod("setSsid", byte[].class)
                        .invoke(b, (Object) ap.ssid.getBytes("UTF-8"));
                b.getClass().getMethod("setBssid", String.class).invoke(b, ap.bssid);
                b.getClass().getMethod("setRssi", int.class).invoke(b, ap.rssi);
                b.getClass().getMethod("setNetworkId", int.class)
                        .invoke(b, ap.networkId);
                info = b.getClass().getMethod("build").invoke(b);
            }
            mutateWifiInfo(info, ap);
            return info;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把 WifiInfo 的标识与关键读数改写成假路由器参数；每个字段独立 try/catch。 */
    private void mutateWifiInfo(Object info, RegionData.WifiProfile ap) {
        setObjQuiet(info, "mBSSID", ap.bssid);
        setObjQuiet(info, "mMacAddress", ap.macAddress);
        setIntQuiet(info, "mLinkSpeed", ap.linkSpeed);
        setIntQuiet(info, "mTxLinkSpeed", ap.linkSpeed);
        setIntQuiet(info, "mRxLinkSpeed", ap.linkSpeed);
        setIntQuiet(info, "mFrequency", ap.frequency);
        setIntQuiet(info, "mRssi", ap.rssi);
        setIntQuiet(info, "mNetworkId", ap.networkId);
        setIntQuiet(info, "mWifiStandard", 6); // WiFi 6，与 866Mbps 自洽
        // SSID：Android 13+ 字段是 WifiSsid 对象，老版本是带引号的 String，两种都试
        try {
            Class<?> ssidClass = Class.forName("android.net.wifi.WifiSsid");
            Object ssid = XposedHelpers.callStaticMethod(ssidClass, "fromBytes",
                    ap.ssid.getBytes("UTF-8"));
            XposedHelpers.setObjectField(info, "mSSID", ssid);
        } catch (Throwable t) {
            setObjQuiet(info, "mSSID", "\"" + ap.ssid + "\"");
        }
        try {
            XposedHelpers.setObjectField(info, "mIpAddress",
                    java.net.InetAddress.getByAddress(ap.ipBytes()));
        } catch (Throwable ignored) {
        }
        try {
            Class<?> ss = Class.forName("android.net.wifi.SupplicantState");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object completed = Enum.valueOf((Class) ss, "COMPLETED");
            XposedHelpers.setObjectField(info, "mSupplicantState", completed);
        } catch (Throwable ignored) {
        }
        try {
            Class<?> ds = Class.forName("android.net.NetworkInfo$DetailedState");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object connected = Enum.valueOf((Class) ds, "CONNECTED");
            XposedHelpers.setObjectField(info, "mDetailedState", connected);
        } catch (Throwable ignored) {
        }
    }

    private java.util.List<Object> buildFakeScanResults(RegionData.WifiProfile ap) {
        try {
            Class<?> srClass = Class.forName("android.net.wifi.ScanResult");
            java.util.List<Object> out = new java.util.ArrayList<>();
            out.add(makeScanResult(srClass, ap.ssid, ap.bssid, ap.rssi, ap.frequency));
            for (RegionData.Neighbor n : ap.neighbors) {
                out.add(makeScanResult(srClass, n.ssid, n.bssid, n.level, n.frequency));
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private Object makeScanResult(Class<?> srClass, String ssid, String bssid,
                                  int level, int frequency) throws Exception {
        Object sr = srClass.getDeclaredConstructor().newInstance();
        XposedHelpers.setObjectField(sr, "SSID", ssid);
        XposedHelpers.setObjectField(sr, "BSSID", bssid);
        XposedHelpers.setObjectField(sr, "capabilities",
                "[WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]");
        XposedHelpers.setIntField(sr, "level", level);
        XposedHelpers.setIntField(sr, "frequency", frequency);
        try {
            XposedHelpers.setLongField(sr, "timestamp",
                    SystemClock.elapsedRealtime() * 1000L);
        } catch (Throwable ignored) {
        }
        return sr;
    }

    private void setObjQuiet(Object target, String field, Object value) {
        try {
            XposedHelpers.setObjectField(target, field, value);
        } catch (Throwable ignored) {
        }
    }

    private void setIntQuiet(Object target, String field, int value) {
        try {
            XposedHelpers.setIntField(target, field, value);
        } catch (Throwable ignored) {
        }
    }
}
