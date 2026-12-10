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
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 区域伪装 hook 入口（assets/xposed_init 指向本类）。
 *
 * 只改应用读到的客户端区域信号：TelephonyManager 的 SIM/网络国家与运营商、
 * Locale、TimeZone、Resources 的 Configuration、gsm.* 系统属性；
 * v1.1 起另有可选的 GPS 坐标伪装（默认关，设置里开启后才 hook Location）；
 * v1.4 起有 WiFi 伪装（默认开）：WifiManager.getConnectionInfo 返回所选地区的
 * 一台家用路由器参数，且永远不为 null（其他模块把 WifiInfo 弄成 null 时，
 * 谷歌应用读 BSSID/速率会空指针闪退，本 hook 以最高优先级兜底修复），
 * getScanResults 一并换成同一台路由器及其邻居。
 * 不碰 IP、不碰网络流量。每个 hook 独立 try/catch，失败静默放行原结果，
 * 绝不因本模块让目标应用崩溃。
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String MODULE_PACKAGE = "io.github.zealler9560.googleregion";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!isTarget(lpparam.packageName)) {
            return;
        }
        RegionConfig.Resolved cfg = loadConfig();
        ClassLoader cl = lpparam.classLoader;

        hookTelephony(cl, cfg);
        hookLocale(cfg);
        hookTimeZone(cfg);
        hookConfiguration(cl, cfg);
        hookSystemProperties(cl, cfg);
        if (cfg.gpsEnabled) {
            hookGps(cl, lpparam.packageName, cfg);
        }
        if (cfg.wifiEnabled) {
            hookWifi(cl, cfg);
        }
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

    /** 读设置界面保存的配置（分开的键）；任何失败逐项回退默认（美国/T-Mobile）。 */
    private RegionConfig.Resolved loadConfig() {
        try {
            XSharedPreferences prefs = new XSharedPreferences(
                    MODULE_PACKAGE, RegionConfig.PREFS_NAME);
            prefs.makeWorldReadable();
            prefs.reload();
            // v1.0 迁移：只有旧 preset_id 时用它当国家
            String country = prefs.getString(RegionConfig.KEY_COUNTRY, null);
            if (country == null) {
                country = prefs.getString(RegionConfig.KEY_LEGACY_PRESET_ID, "us");
            }
            return RegionConfig.resolve(country,
                    prefs.getString(RegionConfig.KEY_CARRIER_NUMERIC, null),
                    prefs.getString(RegionConfig.KEY_GPS_CITY, null),
                    prefs.getBoolean(RegionConfig.KEY_GPS_ENABLED, false),
                    prefs.getBoolean(RegionConfig.KEY_WIFI_ENABLED, true),
                    prefs.getString(RegionConfig.KEY_GPS_LAT, null),
                    prefs.getString(RegionConfig.KEY_GPS_LNG, null));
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

    private void replace(Class<?> clazz, String method, final Object value) {
        try {
            XposedHelpers.findAndHookMethod(clazz, method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(value);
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
                        param.setResult(value);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ---------------- Locale ----------------

    private void hookLocale(final RegionConfig.Resolved cfg) {
        final Locale fake = cfg.country.toLocale();
        try {
            XposedHelpers.findAndHookMethod(Locale.class, "getDefault", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fake);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
        try {
            XposedHelpers.findAndHookMethod(Locale.class, "getDefault",
                    Locale.Category.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                param.setResult(fake);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    // ---------------- TimeZone ----------------

    private void hookTimeZone(final RegionConfig.Resolved cfg) {
        try {
            XposedHelpers.findAndHookMethod(TimeZone.class, "getDefault", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(TimeZone.getTimeZone(cfg.country.timeZoneId));
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }
    }

    // ---------------- Resources / Configuration ----------------

    private void hookConfiguration(ClassLoader cl, final RegionConfig.Resolved cfg) {
        try {
            Class<?> resClass = XposedHelpers.findClass("android.content.res.Resources", cl);
            XposedHelpers.findAndHookMethod(resClass, "getConfiguration", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object result = param.getResult();
                        if (result instanceof Configuration) {
                            // 返回改过 locale 的副本，不动应用手里的原对象
                            Configuration copy = new Configuration((Configuration) result);
                            Locale fake = cfg.country.toLocale();
                            copy.setLocale(fake);
                            copy.setLocales(new LocaleList(fake));
                            param.setResult(copy);
                        }
                    } catch (Throwable ignored) {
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

    // ---------------- GPS（仅开关开启时） ----------------

    /**
     * GPS 伪装：给所选城市坐标加一个按「包名+城市」哈希出的稳定小偏移
     * （同设备同应用每次一致，约 ±130 米内），避免坐标精确落在市中心点上。
     * hook 面：Location.getLatitude/getLongitude（所有 Location 对象读数改写）、
     * LocationManager.getLastKnownLocation（返回构造的假 Location）。
     */
    private void hookGps(ClassLoader cl, String packageName, RegionConfig.Resolved cfg) {
        int h = (packageName + "|" + cfg.city.name).hashCode();
        final double fakeLat = cfg.gpsLat + (((h & 0xFF) - 128) / 128.0) * 0.0012;
        final double fakeLng = cfg.gpsLng + ((((h >> 8) & 0xFF) - 128) / 128.0) * 0.0012;

        try {
            Class<?> locClass = XposedHelpers.findClass("android.location.Location", cl);
            XposedHelpers.findAndHookMethod(locClass, "getLatitude", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeLat);
                    } catch (Throwable ignored) {
                    }
                }
            });
            XposedHelpers.findAndHookMethod(locClass, "getLongitude", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(fakeLng);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }

        try {
            Class<?> lmClass = XposedHelpers.findClass("android.location.LocationManager", cl);
            XposedHelpers.findAndHookMethod(lmClass, "getLastKnownLocation",
                    String.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                String provider = param.args != null && param.args.length > 0
                                        && param.args[0] instanceof String
                                        ? (String) param.args[0] : "gps";
                                Location fake = new Location(provider);
                                fake.setLatitude(fakeLat);
                                fake.setLongitude(fakeLng);
                                fake.setAccuracy(12f);
                                fake.setTime(System.currentTimeMillis());
                                try {
                                    fake.setElapsedRealtimeNanos(
                                            SystemClock.elapsedRealtimeNanos());
                                } catch (Throwable ignored) {
                                }
                                param.setResult(fake);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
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
