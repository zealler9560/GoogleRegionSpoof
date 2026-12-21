package io.github.zealler9560.googleregion;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;

/**
 * 配置存取（模块自身进程内用）：读写 region_config，
 * 并负责 v1.0 → v1.1 的一次性迁移、以及把配置文件放开读权限
 * 供目标进程的 XSharedPreferences 读取。
 */
public final class Prefs {

    private Prefs() {
    }

    public static SharedPreferences get(Context ctx) {
        return ctx.getSharedPreferences(RegionConfig.PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** 首次运行落盘默认配置；有 v1.0 的 preset_id 时迁移成新键。 */
    public static void ensureDefaults(Context ctx) {
        SharedPreferences sp = get(ctx);
        if (sp.contains(RegionConfig.KEY_COUNTRY)) {
            return;
        }
        String countryId = "us";
        String legacy = sp.getString(RegionConfig.KEY_LEGACY_PRESET_ID, null);
        if (legacy != null) {
            countryId = RegionData.byId(legacy).id;
        }
        RegionData.Country c = RegionData.byId(countryId);
        RegionData.Carrier carrier = c.carriers[0];
        RegionData.City city = c.cities[0];
        sp.edit()
                .putString(RegionConfig.KEY_COUNTRY, c.id)
                .putString(RegionConfig.KEY_CARRIER_NUMERIC, carrier.numeric)
                .putString(RegionConfig.KEY_CARRIER_NAME, carrier.name)
                .putBoolean(RegionConfig.KEY_GPS_ENABLED, false)
                .putBoolean(RegionConfig.KEY_WIFI_ENABLED, true)
                .putBoolean(RegionConfig.KEY_LOCALE_ENABLED, true)
                .putBoolean(RegionConfig.KEY_TIMEZONE_ENABLED, true)
                .putBoolean(RegionConfig.KEY_ENV_PURIFY_ENABLED, false)
                .putString(RegionConfig.KEY_GPS_CITY, city.name)
                .putString(RegionConfig.KEY_GPS_LAT, String.valueOf(city.lat))
                .putString(RegionConfig.KEY_GPS_LNG, String.valueOf(city.lng))
                .commit();
    }

    /** 读当前配置并解析（界面显示用）。 */
    public static RegionConfig.Resolved current(Context ctx) {
        SharedPreferences sp = get(ctx);
        return RegionConfig.resolve(
                sp.getString(RegionConfig.KEY_COUNTRY, "us"),
                sp.getString(RegionConfig.KEY_CARRIER_NUMERIC, null),
                sp.getString(RegionConfig.KEY_GPS_CITY, null),
                sp.getBoolean(RegionConfig.KEY_GPS_ENABLED, false),
                sp.getBoolean(RegionConfig.KEY_WIFI_ENABLED, true),
                sp.getBoolean(RegionConfig.KEY_LOCALE_ENABLED, true),
                sp.getBoolean(RegionConfig.KEY_TIMEZONE_ENABLED, true),
                sp.getBoolean(RegionConfig.KEY_ENV_PURIFY_ENABLED, false),
                sp.getString(RegionConfig.KEY_GPS_LAT, null),
                sp.getString(RegionConfig.KEY_GPS_LNG, null),
                sp.getString(RegionConfig.KEY_LOCALE_TAG, ""),
                sp.getString(RegionConfig.KEY_CARRIER_NAME, null),
                sp.getString(RegionConfig.KEY_TIMEZONE_ID, ""),
                sp.getString(RegionConfig.KEY_WIFI_BRAND, ""),
                sp.getString(RegionConfig.KEY_WIFI_SSID, ""));
    }

    /** 切国家：运营商重置为该国第一家、GPS 城市重置为首都。 */
    public static void saveCountry(Context ctx, RegionData.Country c) {
        RegionData.Carrier carrier = c.carriers[0];
        RegionData.City city = c.cities[0];
        get(ctx).edit()
                .putString(RegionConfig.KEY_COUNTRY, c.id)
                .putString(RegionConfig.KEY_CARRIER_NUMERIC, carrier.numeric)
                .putString(RegionConfig.KEY_CARRIER_NAME, carrier.name)
                .putString(RegionConfig.KEY_GPS_CITY, city.name)
                .putString(RegionConfig.KEY_GPS_LAT, String.valueOf(city.lat))
                .putString(RegionConfig.KEY_GPS_LNG, String.valueOf(city.lng))
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveCarrier(Context ctx, RegionData.Carrier carrier) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_CARRIER_NUMERIC, carrier.numeric)
                .putString(RegionConfig.KEY_CARRIER_NAME, carrier.name)
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveCity(Context ctx, RegionData.City city) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_GPS_CITY, city.name)
                .putString(RegionConfig.KEY_GPS_LAT, String.valueOf(city.lat))
                .putString(RegionConfig.KEY_GPS_LNG, String.valueOf(city.lng))
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveWifiEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_WIFI_ENABLED, enabled)
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveLocaleEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_LOCALE_ENABLED, enabled)
                .commit();
        makeWorldReadable(ctx);
    }

    /** 保存伪装语言（空串=跟随地区）。 */
    public static void saveLocaleTag(Context ctx, String tag) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_LOCALE_TAG, tag == null ? "" : tag)
                .commit();
        makeWorldReadable(ctx);
    }

    /** 保存时区覆写（空串=跟随城市）。 */
    public static void saveTimezoneId(Context ctx, String zoneId) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_TIMEZONE_ID, zoneId == null ? "" : zoneId)
                .commit();
        makeWorldReadable(ctx);
    }

    /** 按应用独立地区表（pkg → countryId）。 */
    public static java.util.Map<String, String> appProfiles(Context ctx) {
        return RegionConfig.parseAppProfiles(
                get(ctx).getString(RegionConfig.KEY_APP_PROFILES, ""));
    }

    /** 给某应用设独立地区；countryId 为 null 表示清除、跟随全局。 */
    public static void saveAppProfile(Context ctx, String pkg, String countryId) {
        java.util.Map<String, String> map = appProfiles(ctx);
        if (countryId == null) {
            map.remove(pkg);
        } else {
            map.put(pkg, countryId);
        }
        get(ctx).edit()
                .putString(RegionConfig.KEY_APP_PROFILES,
                        RegionConfig.encodeAppProfiles(map))
                .commit();
        makeWorldReadable(ctx);
    }

    /** 保存 WiFi 品牌与自定义 SSID（空串=自动/按品牌生成）。 */
    public static void saveWifiBrand(Context ctx, String brandId, String customSsid) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_WIFI_BRAND, brandId == null ? "" : brandId)
                .putString(RegionConfig.KEY_WIFI_SSID, customSsid == null ? "" : customSsid)
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveTimezoneEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_TIMEZONE_ENABLED, enabled)
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveEnvPurifyEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_ENV_PURIFY_ENABLED, enabled)
                .commit();
        makeWorldReadable(ctx);
    }

    public static void saveGpsEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_GPS_ENABLED, enabled)
                .commit();
        makeWorldReadable(ctx);
    }

    // ---------------- 应用内更新偏好（仅模块自己用） ----------------

    public static boolean isAutoUpdateEnabled(Context ctx) {
        return get(ctx).getBoolean(RegionConfig.KEY_UI_AUTO_UPDATE, true);
    }

    public static void saveAutoUpdateEnabled(Context ctx, boolean enabled) {
        get(ctx).edit()
                .putBoolean(RegionConfig.KEY_UI_AUTO_UPDATE, enabled)
                .commit();
    }

    public static long getLastUpdateCheck(Context ctx) {
        return get(ctx).getLong(RegionConfig.KEY_UI_UPDATE_LAST_CHECK, 0L);
    }

    public static void saveLastUpdateCheck(Context ctx, long timestampMs) {
        get(ctx).edit()
                .putLong(RegionConfig.KEY_UI_UPDATE_LAST_CHECK, timestampMs)
                .commit();
    }

    public static String getIgnoredUpdateTag(Context ctx) {
        return get(ctx).getString(RegionConfig.KEY_UI_UPDATE_IGNORED, "");
    }

    public static void saveIgnoredUpdateTag(Context ctx, String normalizedVersion) {
        get(ctx).edit()
                .putString(RegionConfig.KEY_UI_UPDATE_IGNORED,
                        normalizedVersion == null ? "" : normalizedVersion)
                .commit();
    }

    /** 让目标进程的 XSharedPreferences 能读到配置文件。失败不影响保存本身。 */
    public static void makeWorldReadable(Context ctx) {
        try {
            File dataDir = new File(ctx.getApplicationInfo().dataDir);
            File prefsDir = new File(dataDir, "shared_prefs");
            File prefsFile = new File(prefsDir, RegionConfig.PREFS_NAME + ".xml");
            dataDir.setExecutable(true, false);
            prefsDir.setExecutable(true, false);
            prefsDir.setReadable(true, false);
            if (prefsFile.exists()) {
                prefsFile.setReadable(true, false);
            }
        } catch (Throwable ignored) {
        }
    }
}
