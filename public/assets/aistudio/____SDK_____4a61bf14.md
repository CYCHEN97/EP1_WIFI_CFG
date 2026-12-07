# 官方安卓 Provisioning SDK 改造清单（适配当前 Sec2 联调固件）

| 项目 | 内容 |
| ---- | ---- |
| 目标 | 用乐鑫官方 Android APP SDK 跑通当前电子纸设备的配网流程 |
| 当前固件 | `SoftAP + Security 2 + DEV_MODE`，固定凭据 `wifiprov` / `abcd1234` |
| 官方 SDK | `com.github.espressif:esp-idf-provisioning-android:lib-2.4.4`（GitHub master） |
| 核实日期 | 2026-12-07（逐项核对官方源码与固件协议实现） |
| 文档版本 | **v2.0 / 2026-12-07（设备端已实现 UID/vendor 强校验，SDK proto 需同步扩展）** |
| 结论 | **SRP6a/加密层不用改，但 protobuf 定义必须扩展 3 个字段；其余改 Demo App 层** |

---

> ⚠️ **v2.0 重要更新（推翻本文初版"协议层一行都不用碰"的结论）**：设备端已在 `CmdSetWifiConfig` proto 中新增 `uid`(5)/`vendor`(6)/`ts`(7) 三个字段，并在 handler 里做强校验——APP 不带或值不符，设备**拒绝配网**。因此官方 SDK 的 **`network_config.proto` 及其预生成的 Java protobuf 类必须同步扩展**；否则 SDK 发出的 set-config 报文不含这三个字段，配网会在配置阶段失败。SRP6a 握手、AES-GCM 加密、会话管理代码仍然不用动。详见 §2.6。

---

## 0. 一句话结论

> **官方 SDK 原生支持 Security 2，SRP6a 参数、报文、加密、二维码字段与当前固件逐项吻合——这部分一行都不用改。但本项目定制了设备身份校验：`CmdSetWifiConfig` 增加 3 个 protobuf 字段（uid/vendor/ts），SDK 的 protobuf 定义必须同步扩展。其余改动都在 Demo App 层：凭据来源、二维码解析容错、UI 引导、开放热点连接、身份字段回填。**

---

## 1. 兼容性核实（关键：为什么协议层不用改）

我把官方 SDK 源码和固件组件逐项对齐，结果如下。**这一节是本文档的核心依据**，APP 端可据此拒绝"重写 SRP6a / 重写加解密"这类返工。

| 核对项 | 当前固件（esp-idf） | 官方 Android SDK（lib-2.4.4） | 是否匹配 |
| ------ | ------------------ | ---------------------------- | -------- |
| 安全版本 | `sec_ver = 2` | `SecurityType.SECURITY_2`，QR 无 `security` 字段时**默认按 Sec2** | ✅ |
| SRP6a 群 | NG_3072（3072 位，g=5） | `SRP6CryptoParams.getInstance(3072, "SHA-512")` | ✅ |
| SRP6a 哈希 | SHA-512 | `"SHA-512"` | ✅ |
| M1 公式 | 乐鑫变体 `H(H(N)⊕H(g)\|H(I)\|s\|A\|B\|K)` | SDK 的 `SRP6ClientSession.step2_for_client_evidence()` 已实现同款 | ✅ |
| 会话密钥 | `K = H(S)`，取前 32 字节 | `key = Arrays.copyOfRange(sharedKey, 0, 32)` | ✅ |
| 数据加密 | AES-256-GCM | `Cipher.getInstance("AES/GCM/NoPadding")` | ✅ |
| nonce / IV | 12 字节 device_nonce；`sec_patch_ver=1` 时末 4 字节大端递增 | `deviceNonce`，`secPatchVersion==1` 时 `counter++` 并拼大端 | ✅ |
| 二维码字段 | `ver/name/username/pop/transport` | `processQrCode()` 读 `name/pop/transport/security/username/password` | ✅（见 §2.1） |
| `/proto-ver` | JSON `{prov:{ver,sec_ver,sec_patch_ver,cap}}` | SDK 解析 `prov.ver` 和 `prov.cap`；patch 版本另行传给 Sec2 | ✅ |
| 热点认证 | 开放（无密码） | SDK 支持空密码连开放网络（有坑，见 §2.2） | ⚠️ 见下 |
| 端点 | `/prov-session` `/prov-scan` `/prov-config` `/prov-ctrl` `/custom-data` | SDK 全部覆盖，`custom-data` 用 `sendDataToCustomEndPoint()` | ✅ |
| **`CmdSetWifiConfig` 身份字段** | **v2.1 新增 `uid`(5)/`vendor`(6)/`ts`(7)，缺则拒绝配网** | 官方 SDK proto **不含**这 3 个字段，需手工扩展并重新生成 Java 类 | ❌ **必须改 proto**（见 §2.6） |

**结论**：SRP6a / 加密 / 会话 / 端点这些协议算法层面的东西，官方 SDK 已经和固件对上了，**不要自己实现 SRP6a 或 AES-GCM**。唯一必须动的 library 层改动是 **`network_config.proto` 扩展 3 个字段**；除此之外都改 Demo App 层。

---

## 2. 需要改的地方（全部在 App 层）

### 2.1 二维码解析：字段兼容，但要处理"缺字段"

官方 `processQrCode()` 的解析逻辑（源码事实）：

```java
String deviceName = jsonObject.optString("name");
String pop        = jsonObject.optString("pop");
String transport  = jsonObject.optString("transport");
int security      = jsonObject.optInt("security", ESPConstants.SecurityType.SECURITY_2.ordinal());
String userName   = jsonObject.optString("username");   // ← 官方 SDK 读 username
String password   = jsonObject.optString("password");   // ← SoftAP 热点密码，我们固件没有这个字段
...
espDevice.setProofOfPossession(pop);
espDevice.setUserName(userName);
```

我们的二维码：`{"ver":"v1","name":"PROV_A1B2C3","username":"wifiprov","pop":"abcd1234","transport":"softap"}`

- ✅ `name` / `username` / `pop` / `transport` 都能读到；
- ✅ 没有 `security` 字段 → SDK 默认按 Sec2（正好符合）；
- ⚠️ 没有 `password` 字段 → `optString` 返回空串，SDK 会拿空串去连我们的开放热点。

**要改的点**：
1. 如果 App 用官方 `scanQRCode()`，**基本开箱即用**，不用动解析代码；
2. 建议 App 侧仍对解析结果做一次"字段齐全性校验"：
   - `transport` 必须是 `softap`；
   - `username` / `pop` 非空（联调期为固定值，也可从二维码读）；
   - `name` 符合 `^PROV_[0-9A-F]{6}$`。
3. 生产模式一机一码后，二维码里 `username`/`pop` 是每台不同的值——**解析逻辑仍然不用改**，只需保证标签二维码按同一 JSON schema 打印。

### 2.2 SoftAP 开放热点连接：Android 10+ 的空密码坑

官方 `connectWiFiDevice(ssid, password)` 在 **Android Q/API 29+** 走 `WifiNetworkSpecifier`：

```java
WifiNetworkSpecifier.Builder builder = new WifiNetworkSpecifier.Builder();
builder.setSsid(ssid);
builder.setWpa2Passphrase(password);   // ← 我们这里 password = ""（开放网络）
```

**问题**：我们的设备热点是**开放网络**，二维码里没有 `password` 字段，空串传给 `setWpa2Passphrase()` 在部分机型上会导致 `onUnavailable()`（连不上）。

**改法（二选一）**：

- **方案 A（改 Demo App，推荐）**：不走 `scanQRCode()` 的自动连接路径，改为手动构造设备：
  ```java
  ESPDevice device = ESPProvisionManager.getInstance(context)
          .createESPDevice(TransportType.TRANSPORT_SOFTAP, SecurityType.SECURITY_2);
  device.setDeviceName("PROV_A1B2C3");              // 或从扫码得到
  device.setUserName("wifiprov");                   // Sec2 用户名
  device.setProofOfPossession("abcd1234");          // Sec2 密码(PoP)
  // 自己用 WifiNetworkSpecifier 连开放热点（不设 passphrase），
  // 连上后 bindProcessToNetwork()，再调 device.connectWiFiDevice()
  ```
  关键：连开放热点时**不要调用** `setWpa2Passphrase()`，只 `setSsid()`。

- **方案 B（改 library 源码）**：在 `ESPDevice.connectWiFiDevice()` 的 Q+ 分支加判断：
  ```java
  if (!TextUtils.isEmpty(password)) {
      builder.setWpa2Passphrase(password);
  }
  ```
  改完需把 `provisioning` module 从 jitpack 依赖改为本地源码依赖（见 §4）。

### 2.3 凭据来源：联调写死，但要封装成一个入口

当前 DEV_MODE 全设备共用 `wifiprov` / `abcd1234`。**联调期可以在 App 里写死**，但请封装成单一入口：

```java
// 现在：联调固定值
String username = "wifiprov";
String pop      = "abcd1234";

// 生产模式：只换这里的实现，下面所有代码不动
// String username = qrPayload.optString("username");   // 从机身标签二维码读
// String pop      = qrPayload.optString("password");   // 或按标签 schema 取 pop
```

> 这样切换生产模式时，改动集中在 `getUsername()` / `getPop()` 一处，不用翻遍整个配网流程。

### 2.4 无屏幕反馈：UI 流程改造

设备墨水屏不显示二维码、不显示配网状态，官方 Demo App 的默认交互要改：

| 官方 Demo 默认 | 我们要改成 |
| ------------- | ---------- |
| 引导"扫描设备屏幕二维码" | 引导"扫描串口输出的二维码 / 输入配对信息"（联调）或"扫描机身标签"（量产） |
| 依赖设备屏幕确认结果 | **全部结果由 App 呈现**：开始 / 连接热点 / 下发凭据 / 成功 / 失败 |
| 设备无屏时用户易误判死机 | 首屏明确提示"设备屏幕不会变化，请看 App 进度" |
| iOS 依赖扫描热点 | iOS 无法扫周边热点 → 用标签 `suffix` 拼 `PROV_` + suffix 经 `NEHotspotConfiguration` 加入 |

### 2.5 多设备热点区分

附近若有多个 `PROV_` 热点，官方 SDK 的 BLE 搜索有 `searchBleEspDevices(prefix)`，但 **SoftAP 没有等价的"扫描并列出"封装**。需要 App 自己：

- Android：用 `WifiManager.startScan()` 扫 `^PROV_[0-9A-F]{6}$`，用标签 `suffix` 匹配目标热点；
- iOS：用标签 `suffix` 拼出 SSID 直接加入，不依赖扫描。

### 2.6 设备身份字段 uid / vendor / ts（v2.0 必做，SDK proto 需扩展）

**这是本版本唯一的 library 层改动，也是配网能否成功的关键。**

设备端已在 `wifi_set_config_handler()` 落地凭据前做身份强校验：`CmdSetWifiConfig` 里的 `uid`/`vendor` 必须与设备固定值（`1D557AD1030010` / `IST`）一致，否则返回 `InternalError`，**不写 NVS、不连路由器**。官方 SDK 预生成的 protobuf 类没有这 3 个字段，直接用会导致配网在 set-config 阶段失败。

**需要做两件事：**

**① 扩展 SDK 的 protobuf 定义并重新生成 Java 类**

在 SDK 的 `provisioning/src/main/proto/network_config.proto`（路径可能略有差异，以实际为准）的 `CmdSetWifiConfig` 里加字段：

```proto
message CmdSetWifiConfig {
    bytes ssid = 1;
    bytes passphrase = 2;
    bytes bssid = 3;
    int32 channel = 4;
    bytes uid = 5;      // 新增：设备 UID
    bytes vendor = 6;   // 新增：厂商标识
    bytes ts = 7;       // 新增：时间戳
}
```

然后用 protoc 重新生成 `NetworkConfigPayload` 等 Java 类（覆盖 SDK 里的对应生成文件）。**只需改 proto 和生成代码，SRP6a / Security2 / 会话类都不动。**

**② 在 set-config 请求里回填这 3 个字段**

- `uid` / `vendor`：先调 `/proto-ver`（SDK 的 `getDeviceCapabilities()` 已封装），从 JSON 的 `ist.cap[0]` / `ist.cap[1]` 取值；若 APP 已通过扫码/NFC 读到 UID，则用自己读到的值（并与 `ist.cap[0]` 核对）；
- `ts`：APP 当前时间戳字符串，格式自定，设备只记录不校时；
- 把三个值塞进 set-config 的 `CmdSetWifiConfig` 消息，走 SDK 原有的 `provision()` 流程发出。

> 之前版本走 `/custom-data` 发 JSON 的轻量方案已废弃——校验现在在 SetConfig 报文里做强绑定，客户端无法绕过。`/custom-data` 端点仍保留可用，但与身份校验无关。

---

## 3. 联调调用序列（照这个顺序接 SDK API）

```java
// ① 获取凭据：扫码（推荐）或手输固定值
//    扫描结果里取 name / username / pop，见 §2.1

// ② 构造设备（Sec2 + SoftAP）
ESPDevice device = ESPProvisionManager.getInstance(ctx)
        .createESPDevice(TransportType.TRANSPORT_SOFTAP, SecurityType.SECURITY_2);
device.setDeviceName(ssid);              // PROV_XXXXXX
device.setUserName("wifiprov");          // Sec2 用户名
device.setProofOfPossession("abcd1234"); // Sec2 密码

// ③ 连设备热点（开放网络，注意 §2.2 空密码坑）
//    自己连 PROV_XXXXXX → bindProcessToNetwork() → device.connectWiFiDevice()
//    等待 EVENT_DEVICE_CONNECTED 事件

// ④ 建立 Sec2 会话（SDK 内部自动完成 SRP6a 握手 + AES-GCM）
//    provision() 内部会先 initSession()，无需手动调
//    （若要单独验证，可先 device.connectWiFiDevice() 后由 SDK 处理）

// ⑤ 可选：扫 AP 列表
device.scanNetworks(wifiScanListener);

// ⑥ 下发凭据（SDK 内部：SetConfig → ApplyConfig → GetStatus 轮询，三步齐全）
device.provision(targetSsid, targetPassphrase, provisionListener);

// ⑦ 回调处理
//    wifiConfigSent() / wifiConfigApplied() / deviceProvisioningSuccess()
//    provisioningFailedFromDevice(AUTH_FAILED / NETWORK_NOT_FOUND) → 差异化提示

// ⑧ 成功后：断开热点、恢复网络绑定、提示"设备稍后自动更新屏幕"
```

**SDK 内部已正确实现的环节**（不用管）：`initSession()` 建 Sec2 会话、`getCapabilitiesFromDevice()` 读 `/proto-ver`、`sendWiFiConfig` → `applyWiFiConfig` → `pollForWifiConnectionStatus` 的完整三步、`bindProcessToNetwork()` 网络绑定。

---

## 4. 工程接入方式

### 4.1 依赖引入（不改 SDK 源码时）

```gradle
// root build.gradle
allprojects {
    repositories {
        maven { url 'https://jitpack.io' }
    }
}
// app/build.gradle
implementation 'com.github.espressif:esp-idf-provisioning-android:lib-2.4.4'
```

适用：采用 §2.2 方案 A（不改 library）。**这是推荐方式**，SDK 以二进制依赖引入，升级方便。

### 4.2 本地源码依赖（需要改 library 时）

若采用 §2.2 方案 B（改 `connectWiFiDevice` 的空密码判断），需把官方仓库 clone 进来，把 `provisioning` module 作为本地依赖，并在 `settings.gradle` 中 include。代价是要自己维护一份 SDK fork。

---

## 5. 改造工作量评估

| 改造项 | 是否必须 | 工作量 | 备注 |
| ------ | ------- | ----- | ----- |
| 依赖接入 + Sec2/SoftAP 参数配置 | 必须 | 小 | 照 §4.1 |
| 二维码解析字段校验 | 必须 | 小 | §2.1 |
| 开放热点空密码处理 | **必须** | 小~中 | §2.2，取决于机型；方案 A 更小 |
| 凭据封装成单一入口 | 建议 | 小 | §2.3，为量产留路 |
| UI 流程改造（无屏反馈） | 必须 | 中 | §2.4 |
| 多热点区分 | 建议 | 小 | §2.5 |
| UID/vendor custom-data | 暂不需要 | — | §2.6，当前端点只回 SUCCESS |
| SRP6a / 加解密 / 协议层 | **不用改** | 0 | 官方 SDK 已匹配固件 |

**结论**：整体是"Demo App 层适配"级别的工作，不涉及密码学或协议实现。最先要验证的是 §2.2 的开放热点连接——这是唯一可能卡住联调的技术点。

---

## 6. 联调前 Checklist

- [ ] SDK 依赖为 `lib-2.4.4`（或更高，含 Sec2 支持）
- [ ] 用 `SecurityType.SECURITY_2` + `TransportType.TRANSPORT_SOFTAP` 创建设备
- [ ] `setUserName("wifiprov")` + `setProofOfPossession("abcd1234")` 已设置
- [ ] 开放热点连接已处理空密码（§2.2），Android 10+ 真机验证
- [ ] `bindProcessToNetwork()` 已调用，请求绑定到设备热点网络
- [ ] 连接后 `/proto-ver` 探活成功，读到 `sec_ver=2`
- [ ] `provision()` 走完 Set → Apply → 轮询，回调到 `deviceProvisioningSuccess()`
- [ ] 失败时按 `AUTH_FAILED` / `NETWORK_NOT_FOUND` 给差异化提示
- [ ] 成功后断开热点、切回原 Wi-Fi
- [ ] 日志不打印 username / PoP / 会话密钥

---

## 7. 与配套文档的关系

- 协议细节、报文格式、错误码、时序、SRP6a 公式 → 见 `docs/APP端配网对接文档.md`（v2.0 Sec2 联调版）。
- 本文档只回答"用官方 Android SDK 时怎么做适配"，不重复协议规范。
- 两文档的共同前提：当前为 **DEV_MODE 固定凭据联调**；生产模式一机一密时，凭据来源改变，协议与 SDK 代码均不变。

---

> 本报告基于 2026-12-07 核实的官方 SDK master 分支源码（`ESPDevice.java` / `ESPProvisionManager.java` / `Security2.java` / `SRP6CryptoParams.java`）与当前固件源码。如 SDK 版本升级，请以对应版本的源码为准重新核对 §1 兼容性表。
