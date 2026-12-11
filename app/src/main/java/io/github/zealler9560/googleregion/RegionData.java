package io.github.zealler9560.googleregion;

import java.util.Locale;

/**
 * 区域数据：国家 → 运营商（二级联动）→ 城市（GPS 用）。
 * 纯 Java、无 Android 依赖，设置界面与 hook 侧共用同一份数据。
 * 运营商 MCC+MNC 均为各国主流运营商的真实公开编号。
 */
public final class RegionData {

    public static final class Carrier {
        public final String name;
        public final String numeric; // MCC+MNC

        public Carrier(String name, String numeric) {
            this.name = name;
            this.numeric = numeric;
        }
    }

    public static final class City {
        public final String name;
        public final double lat;
        public final double lng;
        /** 城市级时区（v1.6）；null 表示与国家时区相同。 */
        public String timeZoneId;

        public City(String name, double lat, double lng) {
            this.name = name;
            this.lat = lat;
            this.lng = lng;
        }
    }

    public static final class Country {
        public final String id;          // 配置标识（小写国家码）
        public final String zhName;      // 中文名
        public final String flag;        // 国旗 emoji
        public final String iso;         // ISO 国家码（小写，两位）
        public final String language;    // Locale 语言
        public final String localeCountry; // Locale 国家（大写）
        public final String timeZoneId;  // 时区 ID
        public final Carrier[] carriers;
        public final City[] cities;      // 第一个为首都（默认 GPS 城市）

        public Country(String id, String zhName, String flag, String iso,
                       String language, String localeCountry, String timeZoneId,
                       Carrier[] carriers, City[] cities) {
            this.id = id;
            this.zhName = zhName;
            this.flag = flag;
            this.iso = iso;
            this.language = language;
            this.localeCountry = localeCountry;
            this.timeZoneId = timeZoneId;
            this.carriers = carriers;
            this.cities = cities;
        }

        public Locale toLocale() {
            return new Locale(language, localeCountry);
        }

        public Carrier carrierByNumeric(String numeric) {
            if (numeric != null) {
                for (Carrier c : carriers) {
                    if (c.numeric.equals(numeric)) {
                        return c;
                    }
                }
            }
            return carriers[0]; // 不认识的运营商回退该国第一家
        }

        public City cityByName(String name) {
            if (name != null) {
                for (City c : cities) {
                    if (c.name.equals(name)) {
                        return c;
                    }
                }
            }
            return cities[0]; // 回退首都
        }
    }

    private static Carrier[] carriers(String... nameNumericPairs) {
        Carrier[] out = new Carrier[nameNumericPairs.length / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = new Carrier(nameNumericPairs[i * 2], nameNumericPairs[i * 2 + 1]);
        }
        return out;
    }

    private static City[] cities(Object... nameLatLng) {
        City[] out = new City[nameLatLng.length / 3];
        for (int i = 0; i < out.length; i++) {
            out[i] = new City((String) nameLatLng[i * 3],
                    (Double) nameLatLng[i * 3 + 1], (Double) nameLatLng[i * 3 + 2]);
        }
        return out;
    }

    /** 全部国家。第一个即默认值（美国）。 */
    public static final Country[] ALL = {
            new Country("us", "美国", "🇺🇸", "us", "en", "US", "America/New_York",
                    carriers("T-Mobile", "310260", "AT&T", "310410", "Verizon", "311480"),
                    cities("纽约", 40.7128, -74.0060,
                            "洛杉矶", 34.0522, -118.2437,
                            "芝加哥", 41.8781, -87.6298,
                            "旧金山", 37.7749, -122.4194)),
            new Country("jp", "日本", "🇯🇵", "jp", "ja", "JP", "Asia/Tokyo",
                    carriers("NTT docomo", "44010", "SoftBank", "44020", "au (KDDI)", "44007"),
                    cities("东京", 35.6762, 139.6503,
                            "大阪", 34.6937, 135.5023)),
            new Country("sg", "新加坡", "🇸🇬", "sg", "en", "SG", "Asia/Singapore",
                    carriers("Singtel", "52501", "StarHub", "52505", "M1", "52503"),
                    cities("新加坡", 1.3521, 103.8198)),
            new Country("hk", "香港", "🇭🇰", "hk", "zh", "HK", "Asia/Hong_Kong",
                    carriers("CMHK 中国移动香港", "45400", "CSL", "45419", "SmarTone", "45406"),
                    cities("香港", 22.3193, 114.1694)),
            new Country("tw", "台湾", "🇹🇼", "tw", "zh", "TW", "Asia/Taipei",
                    carriers("中华电信", "46692", "台湾大哥大", "46697", "远传电信", "46601"),
                    cities("台北", 25.0330, 121.5654,
                            "高雄", 22.6163, 120.3133,
                            "台中", 24.1477, 120.6736)),
            new Country("gb", "英国", "🇬🇧", "gb", "en", "GB", "Europe/London",
                    carriers("EE", "23430", "O2", "23410", "Vodafone", "23415"),
                    cities("伦敦", 51.5074, -0.1278,
                            "曼彻斯特", 53.4808, -2.2426)),
            new Country("de", "德国", "🇩🇪", "de", "de", "DE", "Europe/Berlin",
                    carriers("Telekom.de", "26201", "O2", "26207", "Vodafone", "26202"),
                    cities("柏林", 52.5200, 13.4050,
                            "法兰克福", 50.1109, 8.6821,
                            "慕尼黑", 48.1351, 11.5820)),
            new Country("kr", "韩国", "🇰🇷", "kr", "ko", "KR", "Asia/Seoul",
                    carriers("SK Telecom", "45005", "KT", "45008", "LG U+", "45006"),
                    cities("首尔", 37.5665, 126.9780,
                            "釜山", 35.1796, 129.0756)),
            new Country("th", "泰国", "🇹🇭", "th", "th", "TH", "Asia/Bangkok",
                    carriers("AIS", "52001", "TrueMove H", "52004", "dtac", "52005"),
                    cities("曼谷", 13.7563, 100.5018,
                            "清迈", 18.7883, 98.9853)),
            new Country("au", "澳大利亚", "🇦🇺", "au", "en", "AU", "Australia/Sydney",
                    carriers("Telstra", "50501", "Optus", "50502", "Vodafone", "50503"),
                    cities("悉尼", -33.8688, 151.2093,
                            "墨尔本", -37.8136, 144.9631)),
            new Country("my", "马来西亚", "🇲🇾", "my", "ms", "MY", "Asia/Kuala_Lumpur",
                    carriers("Maxis", "50212", "Celcom", "50219", "Digi", "50216"),
                    cities("吉隆坡", 3.1390, 101.6869)),
            new Country("ph", "菲律宾", "🇵🇭", "ph", "en", "PH", "Asia/Manila",
                    carriers("Globe", "51502", "Smart", "51503"),
                    cities("马尼拉", 14.5995, 120.9842)),
            new Country("vn", "越南", "🇻🇳", "vn", "vi", "VN", "Asia/Ho_Chi_Minh",
                    carriers("Viettel", "45204", "Vinaphone", "45202", "Mobifone", "45201"),
                    cities("胡志明市", 10.8231, 106.6297,
                            "河内", 21.0278, 105.8342)),
            new Country("br", "巴西", "🇧🇷", "br", "pt", "BR", "America/Sao_Paulo",
                    carriers("Vivo", "72410", "Claro", "72405", "TIM", "72402"),
                    cities("圣保罗", -23.5505, -46.6333,
                            "里约热内卢", -22.9068, -43.1729)),
            new Country("eg", "埃及", "🇪🇬", "eg", "ar", "EG", "Africa/Cairo",
                    carriers("Vodafone Egypt", "60202", "Orange Egypt", "60201",
                            "Etisalat Misr", "60203", "WE", "60204"),
                    cities("开罗", 30.0444, 31.2357,
                            "亚历山大", 31.2001, 29.9187,
                            "吉萨", 30.0131, 31.2089)),
            new Country("tr", "土耳其", "🇹🇷", "tr", "tr", "TR", "Europe/Istanbul",
                    carriers("Turkcell", "28601", "Vodafone TR", "28602",
                            "Türk Telekom", "28603"),
                    cities("伊斯坦布尔", 41.0082, 28.9784,
                            "安卡拉", 39.9334, 32.8597,
                            "伊兹密尔", 38.4237, 27.1428)),
    };

    static {
        // 跨时区国家的城市级时区覆写（其余城市与国家时区一致，timeZoneId 保持 null）
        setCityTz("us", "洛杉矶", "America/Los_Angeles");
        setCityTz("us", "旧金山", "America/Los_Angeles");
        setCityTz("us", "芝加哥", "America/Chicago");
        setCityTz("au", "墨尔本", "Australia/Melbourne");
    }

    private static void setCityTz(String countryId, String cityName, String tz) {
        for (Country c : ALL) {
            if (c.id.equals(countryId)) {
                for (City city : c.cities) {
                    if (city.name.equals(cityName)) {
                        city.timeZoneId = tz;
                    }
                }
            }
        }
    }

    // ---------------- WiFi 伪装参数（v1.4） ----------------

    /**
     * 一台「所选国家+城市的家用路由器」的完整参数。
     * 由国家 id + 城市名哈希确定性生成：同一地区下所有应用、每次读到的都是同一台，
     * 参数之间自洽（厂商 OUI 的 BSSID、5GHz 频点、866Mbps 速率、内网 IP）。
     */
    public static final class WifiProfile {
        public final String ssid;
        public final String bssid;
        public final String macAddress; // 本机随机 MAC（本地管理地址）
        public final int linkSpeed;     // Mbps
        public final int frequency;     // MHz
        public final int rssi;          // dBm
        public final int networkId;
        public final int ipA, ipB, ipC, ipD;
        public final Neighbor[] neighbors;

        WifiProfile(String ssid, String bssid, String macAddress, int linkSpeed,
                    int frequency, int rssi, int networkId,
                    int ipA, int ipB, int ipC, int ipD, Neighbor[] neighbors) {
            this.ssid = ssid;
            this.bssid = bssid;
            this.macAddress = macAddress;
            this.linkSpeed = linkSpeed;
            this.frequency = frequency;
            this.rssi = rssi;
            this.networkId = networkId;
            this.ipA = ipA;
            this.ipB = ipB;
            this.ipC = ipC;
            this.ipD = ipD;
            this.neighbors = neighbors;
        }

        public byte[] ipBytes() {
            return new byte[]{(byte) ipA, (byte) ipB, (byte) ipC, (byte) ipD};
        }

        /** WifiInfo.getIpAddress() 的 int 形式（首字节在低位）。 */
        public int ipAddressInt() {
            return ipA | (ipB << 8) | (ipC << 16) | (ipD << 24);
        }
    }

    /** 扫描结果里的邻居热点。 */
    public static final class Neighbor {
        public final String ssid;
        public final String bssid;
        public final int level;
        public final int frequency;

        Neighbor(String ssid, String bssid, int level, int frequency) {
            this.ssid = ssid;
            this.bssid = bssid;
            this.level = level;
            this.frequency = frequency;
        }
    }

    // 真实路由器厂商的 OUI（全球分配，非本地管理地址，看起来就是真路由器）
    private static final String[] WIFI_OUIS = {
            "50:C7:BF", "98:DA:C4", "EC:08:6B",   // TP-Link
            "08:36:C9", "A0:63:91", "9C:3D:CF",   // NETGEAR
            "04:D4:C4", "1C:87:2C", "AC:22:0B",   // ASUS
            "00:14:BF", "C0:56:27",               // Linksys
            "1C:7E:E5", "90:94:E4",               // D-Link
    };

    private static String hex2(int v) {
        String s = Integer.toHexString(v & 0xFF).toUpperCase(java.util.Locale.US);
        return s.length() < 2 ? "0" + s : s;
    }

    private static String hex4(int v) {
        String s = Integer.toHexString(v & 0xFFFF).toUpperCase(java.util.Locale.US);
        while (s.length() < 4) {
            s = "0" + s;
        }
        return s;
    }

    private static String ssidFor(int h, int variant) {
        switch (Math.abs(h + variant * 7) % 6) {
            case 0:
                return "NETGEAR" + (10 + Math.abs(h >> 3) % 89);
            case 1:
                return "TP-LINK_" + hex4(h >> 2);
            case 2:
                return "ASUS_" + hex4(h >> 5);
            case 3:
                return "Linksys" + (1000 + Math.abs(h >> 4) % 9000);
            case 4:
                return "HOME-" + hex4(h >> 6);
            default:
                return "D-Link-" + hex4(h >> 7);
        }
    }

    private static String bssidFor(int h, int ouiIndex, int lastByteDelta) {
        String oui = WIFI_OUIS[Math.abs(ouiIndex) % WIFI_OUIS.length];
        return oui + ":" + hex2(h >> 8) + ":" + hex2(h >> 16)
                + ":" + hex2((h >> 24) + lastByteDelta);
    }

    /** 由所选国家+城市确定性生成 WiFi 参数（与 GPS 的哈希偏移同一思路）。 */
    public static WifiProfile wifiFor(Country country, City city) {
        int h = (country.id + "|" + city.name).hashCode();
        int a = Math.abs(h);
        String ssid = ssidFor(h, 0);
        String bssid = bssidFor(h, a % WIFI_OUIS.length, 0);
        // 本机随机 MAC：首字节带本地管理位（02/06/0A/0E 开头）
        String mac = hex2(0x02 + ((h >> 5) & 0x0C)) + ":" + hex2(h >> 3) + ":"
                + hex2(h >> 11) + ":" + hex2(h >> 19) + ":" + hex2(h >> 6)
                + ":" + hex2(h >> 14);
        int ipD = 20 + a % 180;
        Neighbor[] neighbors = {
                // 同一台路由器的 2.4GHz 射频：同 SSID、BSSID 末位 +1、信号略弱
                new Neighbor(ssid, bssidFor(h, a % WIFI_OUIS.length, 1), -62, 2437),
                // 隔壁一台不相干的家用路由器
                new Neighbor(ssidFor(h, 3), bssidFor(h ^ 0x5A5A, (a + 5) % WIFI_OUIS.length, 0),
                        -78, 5745),
        };
        return new WifiProfile(ssid, bssid, mac, 866, 5180, -48, 2,
                192, 168, 1, ipD, neighbors);
    }

    /** 所选城市的伪装海拔（米）：按国家+城市哈希取 8~87 米；城市列表均为低地城市，自洽。 */
    public static double altitudeFor(Country country, City city) {
        int h = (country.id + "|alt|" + city.name).hashCode();
        return 8.0 + (Math.abs(h) % 80);
    }

    public static Country byId(String id) {
        if (id != null) {
            for (Country c : ALL) {
                if (c.id.equals(id)) {
                    return c;
                }
            }
        }
        return ALL[0]; // 读不到 / 不认识一律回退默认（美国）
    }
}
