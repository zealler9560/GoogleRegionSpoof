package io.github.zealler9560.googleregion;

/**
 * 配置键与解析逻辑：设置界面与 hook 侧共用。
 * v1.1 起配置分开存：国家、运营商、GPS 城市与开关分开，
 * 不再是一个 preset_id 打包（兼容 v1.0 的 preset_id 做一次性迁移）。
 */
public final class RegionConfig {

    public static final String PREFS_NAME = "region_config";

    // 伪装配置（hook 侧读）
    public static final String KEY_COUNTRY = "country";               // 国家 id，如 "us"
    public static final String KEY_CARRIER_NUMERIC = "carrier_numeric"; // MCC+MNC
    public static final String KEY_CARRIER_NAME = "carrier_name";        // 运营商名
    public static final String KEY_GPS_ENABLED = "gps_enabled";          // GPS 伪装开关
    public static final String KEY_WIFI_ENABLED = "wifi_enabled";        // WiFi 伪装开关（v1.4，默认开）
    public static final String KEY_LOCALE_ENABLED = "locale_enabled";    // 语言伪装开关（v1.6，默认开；关掉则界面语言保持系统原样）
    public static final String KEY_LOCALE_TAG = "locale_tag";            // 伪装语言（v1.7）：空=跟随所选地区；否则形如 "zh_SG"/"en_US"，与地区解耦
    public static final String KEY_TIMEZONE_ENABLED = "timezone_enabled"; // 时区伪装开关（v1.6，默认开；时区随所选城市）
    public static final String KEY_ENV_PURIFY_ENABLED = "env_purify_enabled"; // GMS 环境净化开关（v1.6，默认关）
    public static final String KEY_GPS_CITY = "gps_city";                // GPS 城市名
    public static final String KEY_GPS_LAT = "gps_lat";                  // GPS 纬度（字符串存，避免 float 精度）
    public static final String KEY_GPS_LNG = "gps_lng";                  // GPS 经度
    public static final String KEY_TIMEZONE_ID = "timezone_id";          // 时区覆写（v1.8）：空=跟随所选城市；否则任意 ZoneId，与 GPS 解耦
    public static final String KEY_WIFI_BRAND = "wifi_brand";            // 路由器品牌（v1.9）：空=自动按地区选；否则品牌 id
    public static final String KEY_WIFI_SSID = "wifi_ssid";              // 自定义 SSID（v1.9）：空=按品牌风格生成
    public static final String KEY_APP_PROFILES = "app_profiles";        // 按应用独立地区（v1.8）：pkg=countryId;pkg=countryId，未列出的跟随全局

    // 界面配置（仅模块自己用）
    public static final String KEY_UI_THEME = "ui_theme";   // 0 跟随系统 / 1 浅色 / 2 深色
    public static final String KEY_UI_ACCENT = "ui_accent"; // orange/blue/green/purple/red
    public static final String KEY_UI_AUTO_UPDATE = "ui_auto_update";             // 启动时自动检查更新（默认开）
    public static final String KEY_UI_UPDATE_LAST_CHECK = "ui_update_last_check"; // 上次检查时间戳（ms）
    public static final String KEY_UI_UPDATE_IGNORED = "ui_update_ignored";       // 已忽略自动提醒的版本号

    // v1.0 旧键，仅迁移用
    public static final String KEY_LEGACY_PRESET_ID = "preset_id";

    /** 一次解析完成的生效配置。 */
    public static final class Resolved {
        public final RegionData.Country country;
        public final RegionData.Carrier carrier;
        public final RegionData.City city;
        public final boolean gpsEnabled;
        public final boolean wifiEnabled;
        public final boolean localeEnabled;
        public final String localeTag; // 空串=跟随地区
        public final boolean timezoneEnabled;
        public final boolean envPurifyEnabled;
        public final String timeZoneId; // 生效时区（覆写优先，其次城市级）
        public final String timezoneOverride; // 空串=跟随城市
        public final RegionData.WifiProfile wifi;
        public final String wifiBrandId; // 空串=自动
        public final String wifiCustomSsid; // 空串=按品牌生成
        public final double gpsLat;
        public final double gpsLng;

        Resolved(RegionData.Country country, RegionData.Carrier carrier,
                 RegionData.City city, boolean gpsEnabled, boolean wifiEnabled,
                 boolean localeEnabled, boolean timezoneEnabled,
                                   boolean envPurifyEnabled, double gpsLat, double gpsLng,
                                   String localeTag, String timezoneOverride,
                                   String wifiBrandId, String wifiCustomSsid) {
            this.country = country;
            this.carrier = carrier;
            this.city = city;
            this.gpsEnabled = gpsEnabled;
            this.wifiEnabled = wifiEnabled;
            this.localeEnabled = localeEnabled;
            this.localeTag = localeTag == null ? "" : localeTag.trim();
            this.timezoneEnabled = timezoneEnabled;
            this.envPurifyEnabled = envPurifyEnabled;
            this.timezoneOverride = timezoneOverride == null ? "" : timezoneOverride.trim();
            this.timeZoneId = this.timezoneOverride.length() > 0 ? this.timezoneOverride
                    : (city.timeZoneId != null ? city.timeZoneId : country.timeZoneId);
            this.wifiBrandId = wifiBrandId == null ? "" : wifiBrandId.trim();
            this.wifiCustomSsid = wifiCustomSsid == null ? "" : wifiCustomSsid.trim();
            this.wifi = RegionData.wifiFor(country, city,
                    this.wifiBrandId, this.wifiCustomSsid);
            this.gpsLat = gpsLat;
            this.gpsLng = gpsLng;
        }

        /** 生效语言标签：手动选了就用手动的，否则跟随所选地区。 */
        public String effectiveLocaleTag() {
            if (localeTag.length() > 0) {
                return localeTag;
            }
            return country.language + "_" + country.localeCountry;
        }

        public java.util.Locale toLocale() {
            String tag = effectiveLocaleTag();
            int i = tag.indexOf('_');
            if (i > 0) {
                return new java.util.Locale(tag.substring(0, i), tag.substring(i + 1));
            }
            return new java.util.Locale(tag);
        }
    }

    /**
     * 由原始配置值解析出生效配置。任何值缺失/非法都逐项回退：
     * 国家回退美国、运营商回退该国第一家、城市回退首都。
     */
    public static Resolved resolve(String countryId, String carrierNumeric,
                                   String gpsCityName, boolean gpsEnabled,
                                   boolean wifiEnabled, boolean localeEnabled,
                                   boolean timezoneEnabled, boolean envPurifyEnabled,
                                   String gpsLatStr, String gpsLngStr, String localeTag,
                                   String carrierName, String timezoneOverride,
                                   String wifiBrandId, String wifiCustomSsid) {
        RegionData.Country country = RegionData.byId(countryId);
        RegionData.Carrier carrier = country.carrierByNumeric(carrierNumeric);
        // 自定义运营商（v1.8）：编号不在该国列表里但存了名字 → 按自定义生效
        if (carrierNumeric != null && carrierNumeric.trim().length() >= 5
                && !carrier.numeric.equals(carrierNumeric.trim())
                && carrierName != null && carrierName.trim().length() > 0) {
            carrier = new RegionData.Carrier(carrierName.trim(), carrierNumeric.trim());
        }
        RegionData.City city = country.cityByName(gpsCityName);
        double lat = city.lat;
        double lng = city.lng;
        try {
            if (gpsLatStr != null && gpsLngStr != null) {
                lat = Double.parseDouble(gpsLatStr);
                lng = Double.parseDouble(gpsLngStr);
            }
        } catch (Throwable ignored) {
            lat = city.lat;
            lng = city.lng;
        }
        return new Resolved(country, carrier, city, gpsEnabled, wifiEnabled,
                localeEnabled, timezoneEnabled, envPurifyEnabled, lat, lng, localeTag,
                timezoneOverride, wifiBrandId, wifiCustomSsid);
    }

    /**
     * 默认配置（美国 / T-Mobile / 纽约 / GPS 关 / WiFi 开 / 语言关 / 时区开 / 净化关）。
     * v2.0 起语言默认关：这是配置读不到时的 fail-safe，宁可不改语言，
     * 也不能把界面强制成 en_US（issue #6）。界面内的默认开由
     * Prefs.ensureDefaults 落盘，不受这里影响。
     */
    public static Resolved defaults() {
        return resolve("us", null, null, false, true, false, true, false, null, null, "", null, "", "", "");
    }

    /** 解析按应用独立地区配置：pkg=countryId;pkg=countryId。 */
    public static java.util.Map<String, String> parseAppProfiles(String raw) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (raw != null) {
            for (String part : raw.split(";")) {
                int i = part.indexOf('=');
                if (i > 0) {
                    String pkg = part.substring(0, i).trim();
                    String cid = part.substring(i + 1).trim();
                    if (pkg.length() > 0 && cid.length() > 0) {
                        out.put(pkg, cid);
                    }
                }
            }
        }
        return out;
    }

    public static String encodeAppProfiles(java.util.Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
