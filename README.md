# 谷歌区域伪装（GoogleRegionSpoof）

一个 LSPosed 模块，把**谷歌应用读到的客户端区域信号**伪装成选定的目标地区：
SIM/网络国家码、运营商（MCC+MNC 与名称）、语言（Locale）、时区、Resources 配置的 locale、
`gsm.*` 系统属性、WiFi 连接信息，以及可选的 GPS 坐标。

> **边界先说清**：本模块只改应用在本地读到的区域信号，**不改变 IP 出口**。
> 很多谷歌服务是「IP + 客户端信号」一起看的，请配合代理（IP 出口与所选区域一致）使用，
> 否则信号互相矛盾，效果会打折。

## 包名（v1.2 起变更，升级必看）

- 当前包名：`io.github.zealler9560.googleregion`
- 本模块将上架 **LSPosed 官方仓库**，官方仓库中的仓库名即新包名。v1.2 为满足官方仓库
  对包名的要求（使用 `io.github.<GitHub 用户名>` 前缀，或自有域名的倒置域名）更换了包名。
- **从旧版升级**：旧版包名为 `io.zealler.googleregion`。包名变化后新版是一个全新应用，
  **无法覆盖安装旧版**。请先**卸载旧版**，再安装新版，然后在 LSPosed 中**重新启用模块、
  重新勾选作用域**；旧版里选好的国家/运营商等配置**不会迁移**，请在新版里重新选择一次。

## 应用内更新与官方仓库同步

- **应用内检查更新与下载安装**：
  - 启动时每 12 小时静默检查一次 `GitHub Releases`（可在「设置 → 关于」关闭自动检查或手动点击「检查更新」）；
  - 发现新版时主页顶部显示提示条，点击可查看更新日志、忽略该版本，或直接**应用内下载 APK 并调起系统安装器**；
  - 若下载或调起安装器失败，自动降级跳转浏览器下载；
  - 仅使用原生 `HttpURLConnection` / `JSONObject` 与极简只读 `UpdateApkProvider`，保持零第三方依赖。
- **自动同步至 LSPosed 官方模块仓库**：
  - 新增 `.github/workflows/sync-xposed-repo.yml`，在发布 Release 时自动提取 APK 内的 `versionCode`/`versionName` 并按 `<versionCode>-<versionName>` 格式同步至 `Xposed-Modules-Repo/io.github.zealler9560.googleregion`（需在仓库 Secrets 配置 `XPOSED_REPO_TOKEN`；未配置时自动跳过不影响构建）。

## v2.6 更新

- **WiFi 广播 extra 兜底**：GMS 从 STATE_CHANGE 广播取 WifiInfo
  （EXTRA_WIFI_INFO）直接读 BSSID，其他同作用域模块把 extra 弄成
  null 时 GMS 空指针崩溃重启，账号管理页误报「您没有联网」。
  新增 Intent/Bundle 取 Parcelable 出口的最高优先级兜底：
  wifiInfo 为 null 时换构造的假 WifiInfo，非 null 就地改写，
  与 getConnectionInfo 读数自洽。

## v2.5 更新

- **Gemini 语言入口**：语言与时区卡新增「Gemini 语言」行。Gemini
  界面/语音语言是它自己设置里的「主要语言」（Gemini 设置 →
  Voice → Languages），不跟本地伪装、也不跟账号语言；
  点「去设置」直达 Gemini 设置页改成与所选地区一致。

## v2.4 更新

- **LocaleManager 出口**：新增 `LocaleManager.getApplicationLocales /
  getSystemLocales` 与 AppCompat `getApplicationLocales` 伪装。
  Gemini 主屏冷启动仍黑白闪（Recreate old locale 循环），
  判定语言时漏了这一路出口；补齐后副屏实测只重建 1 次。

## v2.3 更新

- **配置通道修复（语言开关不生效根源）**：部分 ROM 上目标进程读不了
  模块 shared_prefs（SELinux 拦截），XSharedPreferences 拿到空表后
  走 fail-safe 默认（语言关），界面永远中文。新增 ConfigProvider，
  目标进程 Application.attach 后经 Binder 拿真实配置再补装
  语言/时区 hook。实测 Google 设置界面已变英文。
- **资源层语言出口**：新增 ResourcesImpl.updateConfiguration 与
  ContextWrapper.attachBaseContext 包装，资源表按伪装语言加载。

## v2.2 更新

- **谷歌账号语言集成**：语言与时区卡新增「谷歌账号语言」行。账号语言是
  服务器端设置，本地 hook 改不了，Gemini 界面文案按账号语言下发；
  点「去设置」直达 myaccount.google.com/language，改成与所选地区一致
  （如 en-US），改完强停 Gemini 生效。
- **ICU 出口补齐**：新增 `android.icu.util.ULocale.getDefault` 与
  `android.icu.util.TimeZone.getDefault` 伪装，谷歌应用走 ICU 读语言/时区
  时不再漏出系统值。

## v2.1 更新

- **Gemini 语言与地区一致**：Gemini 两个包（bard / googlequicksearchbox）
  不再豁免语言伪装、也不再钉回系统语言。语言伪装开启时，以最高优先级把
  全部语言出口钉到所选地区的语言（如美国 en-US，单条列表不带系统语言
  回退），与时区、SIM、WiFi 同属一个地区；新增 Configuration 拷贝构造
  出口覆盖，防绕过 getLocales 直读字段的语言判定与其他出口打架而
  Recreate 闪烁。语言伪装关闭时仍钉回系统语言。
- 注意：Gemini 界面文案还受谷歌账号语言设置影响，账号语言是中文时
  界面仍可能显示中文，这与本地 Locale 信号是两回事。

## v2.0 更新

- **修复 Gemini 黑屏/闪烁复发**：语言伪装关闭或 Gemini 豁免时，不再只是
  不装语言 hook，而是以最高优先级把语言各出口钉回系统语言。其他同作用域
  模块改语言造成的读数不一致（Recreate activity 死循环）被压住。
- **修复语言被强制英文（issue #6）**：目标进程读不到模块配置时，
  不再回退到「美国 + 语言伪装开」强制 en_US，改为 fail-safe 不改语言。

## v1.9 更新

- **WiFi 路由器品牌可选**（WiFi 卡新增「路由器品牌」行）：自动（按地区选）/ ASUS /
  NETGEAR / TP-Link / Linksys / D-Link / Xiaomi / Huawei / Google Nest Wifi /
  FRITZ!Box / Buffalo / UniFi / MikroTik 共 12 个品牌预设，或自定义 SSID。
  每个品牌 SSID 命名风格、厂商 OUI（BSSID 前缀）、默认网段成套自洽
  （如 ASUS 是 192.168.50.x、小米 192.168.31.x、FRITZ!Box 192.168.178.x）；
  修复旧版 SSID 品牌与 BSSID 厂商各自哈希、可能对不上的问题。

## v1.8 更新

- **国家扩到 37 个**：新增印度、加拿大、法国、西班牙、意大利、荷兰、印度尼西亚、
  墨西哥、俄罗斯、新西兰、爱尔兰、瑞士、瑞典、波兰、乌克兰、巴基斯坦、孟加拉国、
  阿联酋、沙特、南非、尼日利亚（运营商均为真实 MCC+MNC）；原有国家补了更多 GPS 城市
  （美国 10 城含西雅图/丹佛/凤凰城/檀香山等，城市级时区同步补齐）。
- **按应用独立地区**（主页新增卡）：Play/Google/Gemini/YouTube/Gmail/地图/Chrome/GMS
  可单独指定地区（如 Play 用美国、Gemini 用日本），未设置的跟随全局；独立地区的运营商
  取该国第一家、城市取首都、时区跟随，开关与伪装语言仍用全局。
- **伪装时区可独立选择**：默认跟随城市，也可手动选任意时区（可搜索），与 GPS 城市解耦。
- **自定义运营商**：手动填名称与 MCC+MNC（如 Rakuten Mobile 44011）。
- **一键强停谷歌应用**（主页状态卡，需 root 授权）：改完配置点一下生效。
- 语言选择器加搜索；「当前伪装值」面板语言行修正为实际生效语言；
  设置-关于加 GitHub 仓库与 Releases 链接，版本号改为动态读取（旧版写死）。

## v1.7 更新

- **伪装语言可独立选择**（主页「🌐 语言与时区」卡新增「伪装语言」行）：默认**跟随地区**
  （选日本就是 ja_JP），也可手动选其他语言、与地区完全解耦——多语言国家按真实情况选：
  新加坡可选中文（zh_SG）/英文/马来语/泰米尔语，印度可选印地语/泰米尔语/泰卢固语/
  孟加拉语/马拉地语/旁遮普语，美国可选西班牙语（es_US）/中文（zh_US），共 40 种。
  语言伪装开关关掉时仍保持系统原样；Gemini 豁免不变。改完强停目标应用生效。

## v1.6 更新

- **Gemini 兼容（修复黑屏/黑白闪烁）**：Gemini 界面跑在 Google 应用里，语言伪装会让它
  反复判定「语言变了」而重建界面（日志 `Recreate activity due to old locale`），
  表现为打开黑屏或闪烁。v1.6 起 Gemini 两个包（`com.google.android.apps.bard`、
  `com.google.android.googlequicksearchbox`）**豁免语言类 hook**，SIM/运营商/时区/WiFi
  伪装照常；Gemini 能否进入主要看 IP 与账号，中文界面不构成拦截。已在真机验证：
  强停后重开 Gemini 正常渲染，日志零重建循环。
- **语言伪装独立开关**（主页新增「🌐 语言」卡，默认开）：关掉后界面语言保持系统原样，
  只伪装 SIM/运营商/时区——选新加坡不想界面变英文、或任何想语言与地区解耦的场景，
  关掉即可（#1、#5）。
- **新增埃及、土耳其**（#3）：埃及 Vodafone/Orange/Etisalat Misr/WE（60202/60201/60203/60204，
  ar-EG，Africa/Cairo，开罗/亚历山大/吉萨）；土耳其 Turkcell/Vodafone TR/Türk Telekom
  （28601/28602/28603，tr-TR，Europe/Istanbul，伊斯坦布尔/安卡拉/伊兹密尔）。
  国家总数 14 → 16。
- **SubscriptionInfo 多卡接口补漏**（思路来自 PR #4）：双卡设备上
  `SubscriptionInfo` 的国家码/MCC/MNC/运营商名一并改写，不再从多卡 API 泄露真实运营商。
- **LocaleList 注入**（PR #4）：语言改成 `[目标语言, 系统原语言...]` 列表注入
  （`LocaleList.getDefault/getAdjustedDefault`、`Configuration.getLocales` 一并覆盖），
  区域检测看第一位、文案缺失可回退中文，比整个替换温和。
- **城市级时区 + 时区开关**（PR #4）：时区随所选城市（洛杉矶/旧金山
  America/Los_Angeles、芝加哥 America/Chicago、墨尔本 Australia/Melbourne，
  其余城市与国家时区一致），`persist.sys.timezone` 一并改写；主页可关时区伪装。
- **GMS 环境净化（默认关）**（PR #4）：开启后 Google Play 服务读到的 WiFi 扫描、
  BSSID、基站信息全部清空，替代 WiFi 伪造（二选一）；真实环境不泄露，
  但 GMS 定位类功能可能降级，按需开启。
- 仓库新增 GitHub Actions 自动构建（无签名密钥时用一次性 debug 钥，仅作编译验证）。

## v1.5 更新

- **GPS 伪装升级为字段级**（思路借鉴 Shadow，见文末致谢）：假坐标直接写进 `Location`
  对象本身（构造器 + `set(Location)` 后置钩子），而不是只改 getter 返回值——应用无论
  读字段还是调方法，拿到的都一致。
- **监听回调注入**：`requestLocationUpdates` 注册时立即注入一次假位置，之后每次
  `onLocationChanged` 回调前先修正坐标，不再等应用主动来读。
- **配套数值自洽**：海拔按城市哈希生成（8–87 米）、精度约 4 米、速度 0，
  `isFromMockProvider()` / `isMock()` 一律返回 false，provider 固定 `gps`，
  时间戳实时刷新；getter 另加 ±1 米级抖动，避免坐标纹丝不动显得假。
- 基础坐标仍按「包名+城市」哈希加稳定小偏移（约 ±130 米）。
- **不借鉴的部分**：不清空基站/SIM 信息（与本模块的运营商伪装冲突），不造假基站。
- GPS 开关仍**默认关**。注意：若同一应用还被其他定位伪装模块（如 Shadow）作用域覆盖，
  两边同时开 GPS 会互相抢坐标，请只开一边。

## v1.4 更新

- **新增 WiFi 伪装（默认开，可在主页关）**：hook `WifiManager.getConnectionInfo()` 与
  `getScanResults()`，把连接信息改写成与所选国家/城市一致的假家庭路由
  （SSID 模板、厂商 OUI 的 BSSID、本地管理 MAC、866 Mbps、5180 MHz、信号 -48 dBm、
  192.168.1.x 地址，另带两个邻居 AP 的扫描结果）。
- **顺带修复一类崩溃**：部分国行 ROM 的 WiFi 栈在某些状态下会让
  `getConnectionInfo()` 返回 null，GMS / YouTube 直接对 null 调 `getBSSID()` /
  `getLinkSpeed()` 抛空指针反复崩溃（实测开机 40 秒崩 18 次）。本模块在返回 null 时
  构造一份完整假 `WifiInfo` 顶上，崩溃消失；非 null 时只改写身份字段。

## v1.3 更新

- **推荐作用域补全**：从 5 个扩到 26 个谷歌应用（见下方「推荐作用域」）。
- **修复手动补勾不生效**：v1.2 及以前，模块内部（`HookEntry.isTarget`）写死了与推荐名单
  相同的 5 个包名，用户在 LSPosed 里手动补勾的其他谷歌应用会被直接放行返回、并不伪装。
  v1.3 改为谷歌系包名一律放行，以 LSPosed 作用域勾选为总闸，补勾哪个生效哪个。
- v1.2 的包名不变，覆盖安装即可，配置不丢。

## v1.1 新界面（仿 GlobalKit 的卡片式交互）

- **主页**（整页可滚动，卡片式）：
  - 顶部状态卡：模块名 + 当前状态；
  - **当前地区卡**：国旗 + 国家名，点「更改」打开**可搜索**的国家选择列表（14 个国家）；
  - **运营商卡片（二级联动）**：横向卡片列出所选国家的 2–3 家运营商（名称 + MCCMNC），
    点选即生效；**切换国家时运营商自动重置为该国第一家**；
  - **GPS 城市行 + GPS 伪装开关**（默认关）：城市默认首都，可换同国其他主要城市；
  - **当前伪装值**可展开面板：SIM/网络国家码、运营商、语言/地区、时区、GPS 位置一览；
  - 底部说明文字与「设置」入口。
- **设置页**：外观三档（跟随系统 / 浅色 / 深色）+ 主题颜色（橙/蓝/绿/紫/红，默认橙），
  选完立即作用于模块自己的界面，重启保持。

## 国家与运营商（16 国，每国 2–4 家真实运营商）

| 国家 | 运营商（MCC+MNC） | 语言 | 时区 |
|---|---|---|---|
| 美国 us | T-Mobile 310260 / AT&T 310410 / Verizon 311480 | en-US | America/New_York |
| 日本 jp | NTT docomo 44010 / SoftBank 44020 / au 44007 | ja-JP | Asia/Tokyo |
| 新加坡 sg | Singtel 52501 / StarHub 52505 / M1 52503 | en-SG | Asia/Singapore |
| 香港 hk | CMHK 45400 / CSL 45419 / SmarTone 45406 | zh-HK | Asia/Hong_Kong |
| 台湾 tw | 中华电信 46692 / 台湾大哥大 46697 / 远传电信 46601 | zh-TW | Asia/Taipei |
| 英国 gb | EE 23430 / O2 23410 / Vodafone 23415 | en-GB | Europe/London |
| 德国 de | Telekom.de 26201 / O2 26207 / Vodafone 26202 | de-DE | Europe/Berlin |
| 韩国 kr | SK Telecom 45005 / KT 45008 / LG U+ 45006 | ko-KR | Asia/Seoul |
| 泰国 th | AIS 52001 / TrueMove H 52004 / dtac 52005 | th-TH | Asia/Bangkok |
| 澳大利亚 au | Telstra 50501 / Optus 50502 / Vodafone 50503 | en-AU | Australia/Sydney |
| 马来西亚 my | Maxis 50212 / Celcom 50219 / Digi 50216 | ms-MY | Asia/Kuala_Lumpur |
| 菲律宾 ph | Globe 51502 / Smart 51503 | en-PH | Asia/Manila |
| 越南 vn | Viettel 45204 / Vinaphone 45202 / Mobifone 45201 | vi-VN | Asia/Ho_Chi_Minh |
| 巴西 br | Vivo 72410 / Claro 72405 / TIM 72402 | pt-BR | America/Sao_Paulo |
| 埃及 eg | Vodafone Egypt 60202 / Orange Egypt 60201 / Etisalat Misr 60203 / WE 60204 | ar-EG | Africa/Cairo |
| 土耳其 tr | Turkcell 28601 / Vodafone TR 28602 / Türk Telekom 28603 | tr-TR | Europe/Istanbul |

默认：美国 / T-Mobile。配置分开存（国家、运营商、GPS 城市、GPS 开关），
v1.0 的旧配置（preset_id）首次打开会自动迁移。

## 实际 hook 的方法

每个 hook 独立 try/catch，失败静默放行原结果，不会让目标应用崩溃：

- `TelephonyManager.getSimCountryIso / getNetworkCountryIso`（含带 int 参数的隐藏重载）
- `TelephonyManager.getSimOperator / getNetworkOperator`
- `TelephonyManager.getSimOperatorName / getNetworkOperatorName`
- `SubscriptionInfo.getCountryIso / getMccString / getMncString / getMcc / getMnc /
  getCarrierName / getDisplayName`（v1.6，多卡接口补漏）
- `Locale.getDefault()`（含 `Category` 重载；v1.6 起可关，Gemini 两包恒豁免）
- `TimeZone.getDefault()`
- `Resources.getConfiguration()`（返回改过 locale 的配置副本，不动应用原对象；同上豁免）
- `SystemProperties.get(...)`：仅拦截 `gsm.sim.operator.iso-country`、`gsm.operator.iso-country`、
  `gsm.sim.operator.numeric`、`gsm.operator.numeric`、`gsm.sim.operator.alpha`、`gsm.operator.alpha`
- **WiFi（v1.4 起，默认开）**：`WifiManager.getConnectionInfo()`（null 时构造完整假
  `WifiInfo`，非 null 时改写 SSID/BSSID/MAC/速率/频率/信号/IP 等字段）；
  `WifiManager.getScanResults()` 返回假 AP + 两个邻居 AP。
- **GPS（仅开关打开时才装钩，v1.5 字段级）**：`Location` 构造器与 `set(Location)`
  后置修正全部字段（坐标、海拔、精度、速度、provider、时间戳、mock 标志）；
  `getLatitude / getLongitude` 等 getter 在假坐标上加 ±1 米级抖动；
  `LocationManager.getLastKnownLocation` 无缓存时构造假位置、有缓存时原地修正；
  `requestLocationUpdates` 注册即注入、监听回调前修正。

配置读取失败（文件不可读等）时自动回退默认（美国 / T-Mobile），不会不伪装、更不会崩溃。

## 推荐作用域（v1.3 起补全，共 26 个）

- `com.google.android.gms`（Google Play 服务）
- `com.android.vending`（Play 商店）
- `com.google.android.googlequicksearchbox`（Google 应用）
- `com.google.android.apps.bard`（Gemini）
- `com.google.android.youtube`（YouTube）
- `com.google.android.gsf`（Google 服务框架）
- `com.google.android.gm`（Gmail）
- `com.google.android.apps.docs`（云端硬盘）
- `com.google.android.apps.translate`（翻译）
- `com.google.android.apps.magazines`（Google 新闻）
- `com.google.android.apps.walletnfcrel`（Google 钱包）
- `com.google.android.apps.subscriptions.red`（Google One）
- `com.google.android.apps.cloudconsole`（Google Cloud 控制台）
- `com.google.android.apps.adm`（查找中心）
- `com.google.android.apps.authenticator2`（身份验证器）
- `com.google.ar.lens`（智能镜头）
- `com.google.android.inputmethod.latin`（Gboard）
- `com.google.android.apps.labs.language.tailwind`（NotebookLM）
- `com.google.android.apps.privacy.wildlife`（VPN by Google）
- `com.google.android.wearable.app.cn`（Wear OS）
- `com.google.android.apps.youtube.music`（YouTube Music）
- `com.google.android.apps.maps`（地图）
- `com.google.android.apps.photos`（相册）
- `com.android.chrome`（Chrome）
- `com.google.android.play.games`（Play 游戏）
- `com.google.android.videos`（Google TV）

名单之外也行：v1.3 起模块内部不再写死包名，以 LSPosed 里的勾选为总闸——
任何谷歌系应用（`com.google.*` 包名，以及 Play 商店、Chrome）手动补勾即生效。

## 使用方法

1. 安装 APK，在 LSPosed 中启用本模块，确认作用域勾选了上面的谷歌应用；
2. 打开「谷歌区域伪装」，先选国家、再选运营商（点选即保存）；
3. **强停**对应的谷歌应用后重新打开才生效；**Play 商店还需到系统设置里清一次它的缓存**，
   否则商店首页地区可能不变；
4. IP 出口请用代理切到同一地区，与客户端信号保持一致；
5. WiFi 伪装默认开、语言伪装默认开（主页均有开关；语言关掉则界面保持系统语言，Gemini 恒豁免语言伪装防黑屏）；GPS 伪装默认关。**风险提示**：在 GMS 这类系统级应用里伪装 GPS，可能让依赖定位的
   谷歌服务（时间线、查找设备、基于位置的提醒等）行为异常；不需要时请保持关闭。

## 已知限制（实事求是）

- **IP 不归本模块管**：只伪装客户端信号，IP 仍是真实出口，务必配合代理。
- **Play 商店换区不只看客户端信号**：还受谷歌账号的国家/地区设置与支付资料（付款方式所属国家）
  影响；账号地区一年只能改一次这类平台规则，模块改不了。
- 部分谷歌服务会结合账号历史、设备型号等多维信号判断地区，本模块覆盖的是最常见的
  SIM/运营商/语言/时区这一组，不能保证所有区域功能都解锁。
- 切换配置后需强停目标应用（配置在目标进程启动时读取），做不到热切换。
- GPS 伪装覆盖 `Location` 对象、getter、`getLastKnownLocation` 与监听回调；
  但走 Fused 内部通道、或在 native 层直接读定位的，不一定经过这些入口，效果因应用而异。
  与其他定位伪装模块同作用域时请只开一边的 GPS。
- 配置文件依赖 LSPosed 的跨进程读取（XSharedPreferences）；个别 ROM 上若读不到配置，
  会回退成默认美国，而不是报错。

## 构建

```sh
source ~/workspace/android-tools/env.sh   # JDK 17 + Android SDK 35（或等价环境）
./build.sh                                 # 手动工具链：aapt2 → javac → d8 → zipalign → apksigner
```

- 框架：经典 Xposed API 82（`libs/api-82.jar` 为官方 API 存根，仅编译期使用，不打包进 APK）；
- 最低 Android 8.0（API 26）；当前版本 v1.6（versionCode 8）。

## 借鉴与致谢

本项目的实现思路学习自以下两个开源项目（仅学习思路，本仓库代码为独立编写）：

- [Ackites/Nrfr](https://github.com/Ackites/Nrfr)：免 Root 的 SIM 国家码修改工具，
  用 Shizuku 调用系统 `ICarrierConfigLoader` 覆写运营商配置。本项目借鉴了它的
  「国家 → 运营商」预设组织方式。详见 [docs/学习笔记.md](docs/学习笔记.md)。
- [CoreQL](https://github.com/CoreQL) 的 PR #4：v1.6 的 LocaleList 注入、城市级时区、
  GMS 环境净化、SubscriptionInfo 补漏与 CI 构建思路来自该 PR（因基于 v1.3 代码、
  与 v1.4/v1.5 冲突，未直接合并，挑思路在当前代码上实现）。
- [Shadow（Qeccentric/GlobalTraveling）](https://github.com/Qeccentric/GlobalTraveling)：
  LSPosed 定位伪装模块。v1.5 的 GPS 字段级写法（写 `Location` 字段、监听注入、
  mock 标志处理）借鉴了它的思路；它的基站/SIM 清空与假基站本项目未采用。
- [GlobalKit（com.tiktok.unlocker）](https://github.com/Xposed-Modules-Repo/com.tiktok.unlocker)：
  面向 TikTok 的 LSPosed 区域伪装模块（基于 libxposed Modern API 102）。
  本项目仿照它的信号面（SIM/网络国家、运营商、语言、时区、GPS）与卡片式设置界面
  （国家/运营商二级联动、可搜索国家列表、外观与主题色设置），目标应用换成谷歌全家桶，
  框架层采用等价的经典 Xposed API 82 + XSharedPreferences。

## 免责声明

仅供学习、研究与个人测试使用。因使用本模块导致的应用异常、账号限制或其他损失，由使用者自行承担；
使用时请遵守所在地法律法规及相关服务条款。
