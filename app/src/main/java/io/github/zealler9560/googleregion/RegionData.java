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
                            "旧金山", 37.7749, -122.4194,
                            "西雅图", 47.6062, -122.3321,
                            "休斯顿", 29.7604, -95.3698,
                            "丹佛", 39.7392, -104.9903,
                            "凤凰城", 33.4484, -112.0740,
                            "迈阿密", 25.7617, -80.1918,
                            "檀香山", 21.3099, -157.8581)),
            new Country("jp", "日本", "🇯🇵", "jp", "ja", "JP", "Asia/Tokyo",
                    carriers("NTT docomo", "44010", "SoftBank", "44020", "au (KDDI)", "44007"),
                    cities("东京", 35.6762, 139.6503,
                            "大阪", 34.6937, 135.5023,
                            "名古屋", 35.1815, 136.9066,
                            "福冈", 33.5902, 130.4017,
                            "札幌", 43.0618, 141.3545)),
            new Country("sg", "新加坡", "🇸🇬", "sg", "en", "SG", "Asia/Singapore",
                    carriers("Singtel", "52501", "StarHub", "52505", "M1", "52503"),
                    cities("新加坡", 1.3521, 103.8198,
                            "裕廊", 1.3329, 103.7436,
                            "樟宜", 1.3644, 103.9915)),
            new Country("hk", "香港", "🇭🇰", "hk", "zh", "HK", "Asia/Hong_Kong",
                    carriers("CMHK 中国移动香港", "45400", "CSL", "45419", "SmarTone", "45406"),
                    cities("香港", 22.3193, 114.1694,
                            "九龙", 22.3167, 114.1833,
                            "沙田", 22.3833, 114.2000)),
            new Country("tw", "台湾", "🇹🇼", "tw", "zh", "TW", "Asia/Taipei",
                    carriers("中华电信", "46692", "台湾大哥大", "46697", "远传电信", "46601"),
                    cities("台北", 25.0330, 121.5654,
                            "高雄", 22.6163, 120.3133,
                            "台中", 24.1477, 120.6736)),
            new Country("gb", "英国", "🇬🇧", "gb", "en", "GB", "Europe/London",
                    carriers("EE", "23430", "O2", "23410", "Vodafone", "23415"),
                    cities("伦敦", 51.5074, -0.1278,
                            "曼彻斯特", 53.4808, -2.2426,
                            "伯明翰", 52.4862, -1.8904,
                            "爱丁堡", 55.9533, -3.1883)),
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
                            "墨尔本", -37.8136, 144.9631,
                            "布里斯班", -27.4698, 153.0251,
                            "珀斯", -31.9505, 115.8605)),
            new Country("my", "马来西亚", "🇲🇾", "my", "ms", "MY", "Asia/Kuala_Lumpur",
                    carriers("Maxis", "50212", "Celcom", "50219", "Digi", "50216"),
                    cities("吉隆坡", 3.1390, 101.6869,
                            "槟城", 5.4141, 100.3288,
                            "新山", 1.4927, 103.7414)),
            new Country("ph", "菲律宾", "🇵🇭", "ph", "en", "PH", "Asia/Manila",
                    carriers("Globe", "51502", "Smart", "51503"),
                    cities("马尼拉", 14.5995, 120.9842,
                            "宿务", 10.3157, 123.8854,
                            "达沃", 7.1907, 125.4553)),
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
            new Country("in", "印度", "🇮🇳", "in", "hi", "IN", "Asia/Kolkata",
                    carriers("Jio", "405857", "Airtel", "40410", "Vi (Vodafone Idea)", "40411"),
                    cities("新德里", 28.6139, 77.2090,
                            "孟买", 19.0760, 72.8777,
                            "班加罗尔", 12.9716, 77.5946,
                            "金奈", 13.0827, 80.2707)),
            new Country("ca", "加拿大", "🇨🇦", "ca", "en", "CA", "America/Toronto",
                    carriers("Rogers", "302720", "Bell", "302610", "Telus", "302220"),
                    cities("多伦多", 43.6532, -79.3832,
                            "温哥华", 49.2827, -123.1207,
                            "蒙特利尔", 45.5019, -73.5674,
                            "卡尔加里", 51.0447, -114.0719)),
            new Country("fr", "法国", "🇫🇷", "fr", "fr", "FR", "Europe/Paris",
                    carriers("Orange", "20801", "SFR", "20810", "Bouygues", "20820"),
                    cities("巴黎", 48.8566, 2.3522,
                            "马赛", 43.2965, 5.3698,
                            "里昂", 45.7640, 4.8357)),
            new Country("es", "西班牙", "🇪🇸", "es", "es", "ES", "Europe/Madrid",
                    carriers("Movistar", "21407", "Vodafone", "21401", "Orange", "21403"),
                    cities("马德里", 40.4168, -3.7038,
                            "巴塞罗那", 41.3874, 2.1686,
                            "瓦伦西亚", 39.4699, -0.3763)),
            new Country("it", "意大利", "🇮🇹", "it", "it", "IT", "Europe/Rome",
                    carriers("TIM", "22201", "Vodafone", "22210", "WindTre", "22288"),
                    cities("罗马", 41.9028, 12.4964,
                            "米兰", 45.4642, 9.1900,
                            "那不勒斯", 40.8518, 14.2681)),
            new Country("nl", "荷兰", "🇳🇱", "nl", "nl", "NL", "Europe/Amsterdam",
                    carriers("KPN", "20408", "Vodafone", "20404", "Odido", "20416"),
                    cities("阿姆斯特丹", 52.3676, 4.9041,
                            "鹿特丹", 51.9244, 4.4777)),
            new Country("id", "印度尼西亚", "🇮🇩", "id", "id", "ID", "Asia/Jakarta",
                    carriers("Telkomsel", "51010", "Indosat", "51001", "XL", "51011"),
                    cities("雅加达", -6.2088, 106.8456,
                            "泗水", -7.2575, 112.7521,
                            "万隆", -6.9175, 107.6191)),
            new Country("mx", "墨西哥", "🇲🇽", "mx", "es", "MX", "America/Mexico_City",
                    carriers("Telcel", "334020", "AT&T", "334050", "Movistar", "334030"),
                    cities("墨西哥城", 19.4326, -99.1332,
                            "瓜达拉哈拉", 20.6597, -103.3496,
                            "蒙特雷", 25.6866, -100.3161)),
            new Country("ru", "俄罗斯", "🇷🇺", "ru", "ru", "RU", "Europe/Moscow",
                    carriers("MTS", "25001", "MegaFon", "25002", "Beeline", "25099"),
                    cities("莫斯科", 55.7558, 37.6173,
                            "圣彼得堡", 59.9343, 30.3351,
                            "新西伯利亚", 55.0084, 82.9357)),
            new Country("nz", "新西兰", "🇳🇿", "nz", "en", "NZ", "Pacific/Auckland",
                    carriers("Spark", "53005", "One NZ", "53001", "2degrees", "53024"),
                    cities("奥克兰", -36.8485, 174.7633,
                            "惠灵顿", -41.2865, 174.7762)),
            new Country("ie", "爱尔兰", "🇮🇪", "ie", "en", "IE", "Europe/Dublin",
                    carriers("Vodafone", "27201", "eir", "27203", "Three", "27205"),
                    cities("都柏林", 53.3498, -6.2603,
                            "科克", 51.8985, -8.4756)),
            new Country("ch", "瑞士", "🇨🇭", "ch", "de", "CH", "Europe/Zurich",
                    carriers("Swisscom", "22801", "Sunrise", "22802", "Salt", "22803"),
                    cities("苏黎世", 47.3769, 8.5417,
                            "日内瓦", 46.2044, 6.1432)),
            new Country("se", "瑞典", "🇸🇪", "se", "sv", "SE", "Europe/Stockholm",
                    carriers("Telia", "24001", "Tele2", "24007", "Telenor", "24008"),
                    cities("斯德哥尔摩", 59.3293, 18.0686,
                            "哥德堡", 57.7089, 11.9746)),
            new Country("pl", "波兰", "🇵🇱", "pl", "pl", "PL", "Europe/Warsaw",
                    carriers("Orange", "26003", "T-Mobile", "26002", "Play", "26006"),
                    cities("华沙", 52.2297, 21.0122,
                            "克拉科夫", 50.0647, 19.9450)),
            new Country("ua", "乌克兰", "🇺🇦", "ua", "uk", "UA", "Europe/Kyiv",
                    carriers("Kyivstar", "25503", "Vodafone UA", "25501", "lifecell", "25506"),
                    cities("基辅", 50.4501, 30.5234,
                            "利沃夫", 49.8397, 24.0297)),
            new Country("pk", "巴基斯坦", "🇵🇰", "pk", "ur", "PK", "Asia/Karachi",
                    carriers("Jazz", "41001", "Zong", "41004", "Telenor", "41006"),
                    cities("卡拉奇", 24.8608, 67.0011,
                            "拉合尔", 31.5497, 74.3436,
                            "伊斯兰堡", 33.7294, 73.0931)),
            new Country("bd", "孟加拉国", "🇧🇩", "bd", "bn", "BD", "Asia/Dhaka",
                    carriers("Grameenphone", "47001", "Robi", "47002", "Banglalink", "47003"),
                    cities("达卡", 23.8103, 90.4125,
                            "吉大港", 22.3569, 91.7832)),
            new Country("ae", "阿联酋", "🇦🇪", "ae", "ar", "AE", "Asia/Dubai",
                    carriers("e& (Etisalat)", "42402", "du", "42403"),
                    cities("迪拜", 25.2048, 55.2708,
                            "阿布扎比", 24.4539, 54.3773)),
            new Country("sa", "沙特阿拉伯", "🇸🇦", "sa", "ar", "SA", "Asia/Riyadh",
                    carriers("STC", "42001", "Mobily", "42003", "Zain", "42004"),
                    cities("利雅得", 24.7136, 46.6753,
                            "吉达", 21.4858, 39.1925)),
            new Country("za", "南非", "🇿🇦", "za", "en", "ZA", "Africa/Johannesburg",
                    carriers("Vodacom", "65501", "MTN", "65510", "Cell C", "65507"),
                    cities("约翰内斯堡", -26.2041, 28.0473,
                            "开普敦", -33.9249, 18.4241)),
            new Country("ng", "尼日利亚", "🇳🇬", "ng", "en", "NG", "Africa/Lagos",
                    carriers("MTN", "62130", "Airtel", "62120", "Glo", "62150"),
                    cities("拉各斯", 6.5244, 3.3792,
                            "阿布贾", 9.0765, 7.3986)),
    };

    static {
        // 跨时区国家的城市级时区覆写（其余城市与国家时区一致，timeZoneId 保持 null）
        setCityTz("us", "洛杉矶", "America/Los_Angeles");
        setCityTz("us", "旧金山", "America/Los_Angeles");
        setCityTz("us", "芝加哥", "America/Chicago");
        setCityTz("au", "墨尔本", "Australia/Melbourne");
        setCityTz("us", "西雅图", "America/Los_Angeles");
        setCityTz("us", "休斯顿", "America/Chicago");
        setCityTz("us", "丹佛", "America/Denver");
        setCityTz("us", "凤凰城", "America/Phoenix");
        setCityTz("us", "檀香山", "Pacific/Honolulu");
        setCityTz("au", "布里斯班", "Australia/Brisbane");
        setCityTz("au", "珀斯", "Australia/Perth");
        setCityTz("ca", "温哥华", "America/Vancouver");
        setCityTz("ca", "卡尔加里", "America/Edmonton");
        setCityTz("ru", "新西伯利亚", "Asia/Novosibirsk");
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

    /** 路由器品牌预设：SSID 命名风格 + 该厂商真实 OUI + 默认网段，成套自洽。 */
    public static final class WifiBrand {
        public final String id;
        public final String label;
        final String[] ouis;
        final int subnet; // 192.168.<subnet>.x

        WifiBrand(String id, String label, int subnet, String... ouis) {
            this.id = id;
            this.label = label;
            this.subnet = subnet;
            this.ouis = ouis;
        }

        String ssidFor(int h) {
            switch (id) {
                case "asus": return "ASUS_" + hex4(h >> 5);
                case "netgear": return "NETGEAR" + (10 + Math.abs(h >> 3) % 89);
                case "tplink": return "TP-LINK_" + hex4(h >> 2);
                case "linksys": return "Linksys" + (1000 + Math.abs(h >> 4) % 9000);
                case "dlink": return "D-Link-" + hex4(h >> 7);
                case "xiaomi": return "Xiaomi_" + hex4(h >> 3);
                case "huawei": return "HUAWEI-" + hex4(h >> 4);
                case "google": return "HomeWiFi-" + hex2(h >> 6);
                case "fritz": return "FRITZ!Box 7590 " + hex2(h >> 5);
                case "buffalo": return "Buffalo-G-" + hex4(h >> 3);
                case "unifi": return "UniFi-" + hex4(h >> 6);
                case "mikrotik": return "MikroTik-" + hex4(h >> 2) + hex2(h >> 9);
                default: return "HOME-" + hex4(h >> 6);
            }
        }
    }

    public static final WifiBrand[] WIFI_BRANDS = {
            new WifiBrand("asus", "ASUS 华硕", 50, "04:D4:C4", "1C:87:2C", "AC:22:0B"),
            new WifiBrand("netgear", "NETGEAR 网件", 1, "08:36:C9", "A0:63:91", "9C:3D:CF"),
            new WifiBrand("tplink", "TP-Link", 0, "50:C7:BF", "98:DA:C4", "EC:08:6B"),
            new WifiBrand("linksys", "Linksys", 1, "00:14:BF", "C0:56:27"),
            new WifiBrand("dlink", "D-Link", 0, "1C:7E:E5", "90:94:E4"),
            new WifiBrand("xiaomi", "Xiaomi 小米", 31, "64:09:80", "28:6C:07", "50:D2:F5"),
            new WifiBrand("huawei", "Huawei 华为", 3, "00:18:82", "48:DB:50"),
            new WifiBrand("google", "Google Nest Wifi", 86, "F4:F5:D8", "54:60:09"),
            new WifiBrand("fritz", "FRITZ!Box (AVM)", 178, "00:04:0E", "3C:A6:2F"),
            new WifiBrand("buffalo", "Buffalo 巴比禄", 11, "84:AF:EC", "00:16:01"),
            new WifiBrand("unifi", "Ubiquiti UniFi", 1, "24:5A:4C", "F0:9F:C2"),
            new WifiBrand("mikrotik", "MikroTik", 88, "4C:5E:0C", "48:8F:5A"),
    };

    public static WifiBrand wifiBrandById(String id) {
        if (id != null) {
            for (WifiBrand b : WIFI_BRANDS) {
                if (b.id.equals(id)) {
                    return b;
                }
            }
        }
        return null; // null = 自动（按地区哈希选品牌）
    }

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

    private static String bssidFor(int h, WifiBrand brand, int lastByteDelta) {
        String oui = brand.ouis[Math.abs(h) % brand.ouis.length];
        return oui + ":" + hex2(h >> 8) + ":" + hex2(h >> 16)
                + ":" + hex2((h >> 24) + lastByteDelta);
    }

    /**
     * 由所选国家+城市确定性生成 WiFi 参数。brandId 空=自动选品牌；
     * customSsid 非空时 SSID 用自定义名（OUI/网段仍按所选或自动品牌成套）。
     */
    public static WifiProfile wifiFor(Country country, City city,
                                      String brandId, String customSsid) {
        int h = (country.id + "|" + city.name).hashCode();
        int a = Math.abs(h);
        WifiBrand brand = wifiBrandById(brandId);
        if (brand == null) {
            brand = WIFI_BRANDS[a % WIFI_BRANDS.length];
        }
        String ssid = customSsid != null && customSsid.trim().length() > 0
                ? customSsid.trim() : brand.ssidFor(h);
        String bssid = bssidFor(h, brand, 0);
        // 本机随机 MAC：首字节带本地管理位（02/06/0A/0E 开头）
        String mac = hex2(0x02 + ((h >> 5) & 0x0C)) + ":" + hex2(h >> 3) + ":"
                + hex2(h >> 11) + ":" + hex2(h >> 19) + ":" + hex2(h >> 6)
                + ":" + hex2(h >> 14);
        int ipD = 20 + a % 180;
        WifiBrand neighborBrand = WIFI_BRANDS[(a + 5) % WIFI_BRANDS.length];
        Neighbor[] neighbors = {
                // 同一台路由器的 2.4GHz 射频：同 SSID、BSSID 末位 +1、信号略弱
                new Neighbor(ssid, bssidFor(h, brand, 1), -62, 2437),
                // 隔壁一台不相干的家用路由器（另一品牌，成套参数）
                new Neighbor(neighborBrand.ssidFor(h ^ 0x5A5A),
                        bssidFor(h ^ 0x5A5A, neighborBrand, 0), -78, 5745),
        };
        return new WifiProfile(ssid, bssid, mac, 866, 5180, -48, 2,
                192, 168, brand.subnet, ipD, neighbors);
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
