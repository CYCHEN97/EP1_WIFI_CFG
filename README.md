# 富创通 IST 配网助手 (`com.ist.nfcprovisioner`)

面向 **IST 商显设备 / EP1_31I01（ESP32S31）** 的 Android 本地配网与 NFC 调试工具，采用 **Kotlin + Jetpack Compose + Material Design 3** 构建。同时支持 **NFC（FM11NT083C / Type 2 Tag）一碰配网** 与 **ESP-IDF SoftAP / BLE 无线配网**（含 Security 2 加密会话、V1.1 时区字段 `tz` 校验与二维码快速导入）。

---

## 目录

- [核心功能](#核心功能)
- [应用界面与导航](#应用界面与导航)
- [配网协议规范（V1.1）](#配网协议规范v11)
  - [1. NFC 配网协议](#1-nfc-配网协议)
  - [2. SoftAP / BLE 无线配网协议](#2-softap--ble-无线配网协议)
  - [3. IANA 时区字段（`tz`）校验](#3-iana-时区字段tz校验)
  - [4. 二维码解析支持](#4-二维码解析支持)
- [NFC 稳定性优化](#nfc-稳定性优化)
- [SoftAP 重试与延迟绑定机制](#softap-重试与延迟绑定机制)
- [安全与权限说明](#安全与权限说明)
- [技术栈与环境要求](#技术栈与环境要求)
- [项目结构](#项目结构)
- [构建与测试](#构建与测试)
- [本地持久化说明](#本地持久化说明)
- [常见问题排查](#常见问题排查)

---

## 核心功能

- **NFC 设备绑定与 Wi-Fi 配网**：读取 FM11NT083C 等 Type 2 Tag 的 7 字节 UID 建档，向芯片写入包含 `ssid`、`password`、`uid`、`vendor`、`ts`、`tz` 的配网报文，并支持一键擦除/重置为空 NDEF。
- **一键绑定与配网**：填写设备名称、目标 Wi-Fi 与时区后单次贴卡，自动完成 UID 读取、重复校验、建档与 Wi-Fi 参数写入，支持连续批量操作（自动保留 Wi-Fi 与时区配置）。
- **ESP32S31 无线配网（SoftAP / BLE）**：
  - 优先扫描并置顶显示 `EP1_XXXXXX` 设备热点 / 蓝牙广播；
  - 默认使用 **Security 2**（SRP6a + AES-GCM）安全会话；
  - 连接后自动通过 `/proto-ver` 读取设备 UID 与厂商信息，无需手动填写校验 UID；
  - 通过扩展 `CmdSetWifiConfig` Protobuf 下发 SSID、密码、UID、厂商、时间戳与时区。
- **扫码导入**：基于 CameraX + ML Kit Barcode Scanning，支持扫描 ESP 官方配网码、标准 `WIFI:` 二维码、IST JSON 与键值对二维码。
- **读卡调试与数据校验**：查看标签基础信息、CC 头状态、用户区容量与可写性、解析后的 NDEF 文本记录，以及底层 HEX / ASCII 页数据转储。
- **读写日志与审计**：记录 `READ_UID`、`READ_TAG`、`WRITE_WIFI`、`CLEAR_TAG`、`ERROR` 全流程操作与十六进制/ASCII 详情，持久化保存便于现场排查。

---

## 应用界面与导航

应用包含 6 个主要页面（底部导航栏）：

| 页面 | 标签名 | 主要职责 |
| --- | --- | --- |
| 设备列表 | `设备列表` | 管理已绑定设备（全部 / 待配网 / 已配网筛选）、重命名、删除、弹窗写入/清空 NFC |
| 一键配网 | `一键配网` | 单次贴卡完成「绑定 + 写 Wi-Fi」，支持重复 UID 策略（拦截或覆盖）与批量连续配网 |
| WiFi 配网 | `WiFi配网` | SoftAP / BLE 配网向导、扫码导入、连接状态机、失败自动重置重试、外网恢复后延迟绑定 |
| 读卡调试 | `读卡调试` | 实时读取 NFC 芯片 UID、CC 头、NDEF 内容与页转储，支持进入擦除模式清空用户区 |
| 读写日志 | `读写日志` | 浏览与清理历史读写日志，查看每条记录的 HEX / ASCII 数据与异常诊断 |
| 调试说明 | `调试说明` | 内置调试与协议参考说明 |

---

## 配网协议规范（V1.1）

### 1. NFC 配网协议

- **目标标签**：FM11NT083C（ISO 14443-A / NFC Forum Type 2 Tag），用户区 EEPROM 共 **888 Bytes**（`FM11NT083C_USER_EEPROM_BYTES = 888`）。
- **协议上限**：含 Type 2 NDEF TLV 封装（`0x03 <len> ... 0xFE`）不得超过 **512 Bytes**（`NFC_PROVISION_MAX_TLV_BYTES = 512`），写入前自动校验并拦截超限报文。
- **支持格式**：

| 格式 (`NdefPayloadFormat`) | 示例 |
| --- | --- |
| `JSON`（默认） | `{"ssid":"IST_Office","password":"********","uid":"1D557AD1030010","vendor":"IST","ts":"20261230120000","tz":"Asia/Shanghai"}` |
| `KEY_VALUE` | `SSID=IST_Office;PWD=********;VENDOR=IST;TS=20261230120000;TZ=Asia/Shanghai` |
| `WIFI_URI` | `WIFI:T:WPA;S:IST_Office;P:********;V:IST;;`（开放网络为 `T:nopass`） |

> 说明：JSON 中的 `uid` 字段会自动移除冒号并转为大写十六进制；`ts` 为 14 位 `yyyyMMddHHmmss` 时间戳；`vendor` 默认为 `IST`。

### 2. SoftAP / BLE 无线配网协议

- **设备命名规范**：标准前缀为 `EP1_`，正则 `^EP1_[0-9A-F]{6}$`。
- **传输方式**：支持 **SoftAP**（默认，目标网关 `192.168.4.1`）与 **BLE**。
- **安全会话**：默认 **Security 2**（`EspSecurityMode.SEC_2`），联调默认凭据：
  - `username`：`wifiprov`
  - `pop`：`abcd1234`
  - 同时也兼容显式声明的 `SEC_1`（仅 PoP）。
- **自动获取设备信息**：连接成功后解析 `/proto-ver` 响应中的 `ist.cap` 数组，自动提取设备 `UID` 与 `vendor`（无需用户手工输入校验 UID）。
- **扩展 Protobuf（`EspNetworkConfigCodec`）**：纯 Kotlin 实现 `network_config.proto` 编解码，在 `/prov-config` 通道的 `CmdSetWifiConfig` 消息中携带以下字段：

| Field # | 字段名 | 说明 |
| --- | --- | --- |
| `1` | `ssid` | 目标路由器 Wi-Fi SSID |
| `2` | `passphrase` | 目标路由器密码（开放网络可为空） |
| `5` | `uid` | 大写无冒号设备 UID |
| `6` | `vendor` | 厂商标识（如 `IST`） |
| `7` | `ts` | 14 位 `yyyyMMddHHmmss` 时间戳 |
| `8` | `tz` | **V1.1 新增必填**：IANA 时区 ID（如 `Asia/Shanghai`） |

- **响应状态解析**：完整解析 `RespSetWifiConfig`（含 `Success`、`InternalError(5)`、`InvalidSession(7)` 等）与 `RespGetWifiStatus`（区分 `Connected`、`Connecting`、`Disconnected`、`ConnectionFailed`，并映射 `AuthError`、`WifiNetworkNotFound` 等失败原因）。

### 3. IANA 时区字段（`tz`）校验

三个配网入口（一键配网、设备列表弹窗配网、Wi-Fi/SoftAP 配网）均内置 `TimeZoneFieldSection` 组件：

- 默认值读取手机系统时区 `TimeZone.getDefault().id`（若不合法则回退至 `Asia/Shanghai`）；
- 支持点击「选择」打开可搜索的 **IANA 时区选择器**（含常用时区快捷标签与 UTC 偏移显示）；
- 下发前通过 `TimeZoneHelper.validate()` 执行**严格大小写敏感校验**：
  - ✅ 允许：系统 tzdata 中的有效 IANA ID 与别名（如 `Asia/Shanghai`、`Asia/Chongqing`、`America/New_York`、`UTC`）；
  - ❌ 拒绝：空值/纯空白、含 `\u0000`、UTF-8 长度超过 63 字节、纯数字偏移（如 `480`）、字面量偏移（如 `+08:00`、`GMT+08:00`）、错误大小写（如 `asia/shanghai`）、未知区域（如 `Unknown/City`）或 `SystemV/*`。

> 注：由于项目仓库未内置 `iana-tz-2026f.json`，当前有效集合基于 Android/JVM 平台 `TimeZone.getAvailableIDs()` 生成并过滤非 IANA 项。

### 4. 二维码解析支持

`ProvisionQrParser` / `EspQrPayloadParser` 支持以下格式：

1. **ESP 官方配网二维码**：`{"ver":"v1","name":"EP1_A1B2C3","username":"wifiprov","pop":"abcd1234","transport":"softap"}`（省略 `security` 时默认回退 `SEC_2`，可选支持 `password` 与 `targetSsid` 预填）；
2. **标准 Wi-Fi 二维码**：`WIFI:T:WPA;S:...;P:...;;`（支持 `\;`、`\\`、`\:` 转义及 `nopass` 开放网络）；
3. **IST JSON 二维码**：`{"ssid":"...","password":"...","vendor":"IST","deviceName":"..."}`；
4. **键值对格式二维码**。

---

## NFC 稳定性优化

针对部分手机贴卡写入报错「`NFC 通信 I/O 异常（连接断开）`」或耗时过长的问题，`NfcHelper` 已内置以下机制：

- **Reader Mode 参数调优**：默认设置 `EXTRA_READER_PRESENCE_CHECK_DELAY = 500ms`，并在重试时交替切换 `FLAG_READER_SKIP_NDEF_CHECK`；
- **Type 2 差分页写入**：先读取现有页内容，通过 `selectChangedType2Pages()` 跳过未变化页，仅写入变化页，并将 **Page `0x04` 最后提交**以保证原子性；
- **超时与预算控制**：读超时 `450ms`、写超时 `350ms`、页写间隔 `8ms`、单次总写入预算 `2800ms`、页级与 NDEF 级最多重试 2 次；遇到 `TagLostException` 快速终止，避免长时间阻塞；
- **触觉反馈与诊断日志**：读写完成时触发震动提示（需 `VIBRATE` 权限），并在日志中附带写入耗时与技术栈诊断信息。

---

## SoftAP 重试与延迟绑定机制

- **失败后直接重试（`EspProvisionRetryCoordinator`）**：跟踪当前 Sec2 会话是否已建立以及是否需要先执行 `prov-ctrl` 状态重置（`CmdCtrlWifiReset`）。首次配网失败后再次下发 Wi-Fi 配置时，无需断开重连，会自动执行状态重置后再发送 `SetConfig`，避免固件返回 `InternalError(5)`；仅在会话真正失效时才重新握手。
- **外网恢复后延迟绑定**：SoftAP 配网期间手机连在设备热点 `EP1_XXXXXX` 下，无法访问外网/业务服务器。配网成功后 App 会先等待手机切回可用外网（Wi-Fi 或移动数据），在确认网络恢复后自动弹出「绑定设备」确认框，避免离线阶段误绑定失败；同时支持超时后手动「重新检测网络」。

---

## 安全与权限说明

### Android 权限（`AndroidManifest.xml`）

| 权限 | 用途 |
| --- | --- |
| `NFC` | 读写 FM11NT083C / Type 2 Tag |
| `VIBRATE` | NFC 读写完成震动提示 |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `CHANGE_NETWORK_STATE` | SoftAP 通讯及配网后外网恢复检测 |
| `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE` | 扫描与连接 `EP1_` 热点 |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Android 系统 Wi-Fi 扫描与低版本蓝牙扫描所需 |
| `BLUETOOTH` / `BLUETOOTH_ADMIN`（≤ API 30） | 兼容 Android 11 及以下 BLE 配网 |
| `BLUETOOTH_SCAN`（`neverForLocation`）/ `BLUETOOTH_CONNECT` | Android 12+ BLE 设备扫描与连接 |
| `CAMERA` | 扫码导入配网二维码（CameraX + ML Kit） |

> 所有硬件能力（`nfc`、`bluetooth_le`、`camera`）均标记为 `android:required="false"`，保证无对应硬件的设备也可正常安装运行。

### 网络与日志安全

- **`network_security_config.xml`**：仅针对 `192.168.4.1`（ESP32 SoftAP 本地网关）放行明文 HTTP（`cleartextTrafficPermitted="true"`），其余域名默认走 HTTPS。
- **敏感信息保护**：配网日志中严禁记录 Security 2 `username`、`pop` 等会话凭据（已由自动化测试用例回归验证）。

---

## 技术栈与环境要求

- **应用包名 (`applicationId`)**：`com.ist.nfcprovisioner`
- **命名空间 (`namespace`)**：`com.example`
- **版本**：`versionCode = 2` / `versionName = "2.0"`
- **SDK 要求**：`minSdk = 24`（Android 7.0+）、`targetSdk = 36`、`compileSdk = 36.1`
- **构建工具**：AGP `9.1.1`、Kotlin `2.4.21`、Java `11`、Compose BOM `2024.09.00`
- **核心依赖**：
  - `androidx.compose.*` / `material3` / `material-icons-extended`
  - `androidx.lifecycle:*`（`ViewModel` + `StateFlow` + `collectAsStateWithLifecycle`）
  - `kotlinx-coroutines-android` / `kotlinx-coroutines-core`（`1.10.2`）
  - `com.github.espressif:esp-idf-provisioning-android:lib-2.4.4`（通过 JitPack）
  - `org.greenrobot:eventbus:3.3.1`
  - `androidx.camera:*`（`1.5.0`）+ `com.google.mlkit:barcode-scanning:17.3.0`
- **测试依赖**：JUnit `4.13.2`、Robolectric `4.16.1`、`androidx.test:*`、`kotlinx-coroutines-test`

---

## 项目结构

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/
│       │   │   ├── values/strings.xml
│       │   │   └── xml/network_security_config.xml
│       │   └── java/com/example/
│       │       ├── MainActivity.kt                        # 应用入口、Tab 切换、NFC ReaderMode 调度
│       │       ├── data/
│       │       │   └── ProvisioningRepository.kt          # SharedPreferences JSON 持久化
│       │       ├── model/
│       │       │   └── ProvisioningModels.kt              # 数据模型、PayloadBuilder、TimeZoneHelper、QR 解析器
│       │       ├── nfc/
│       │       │   └── NfcHelper.kt                       # Type 2 Tag 读写、差分写入、擦除、HEX/ASCII 转储、震动
│       │       ├── wifi/
│       │       │   ├── EspProvisionHelper.kt              # SoftAP/BLE 配网、Protobuf 编解码、重试协调器
│       │       │   └── WifiScannerHelper.kt               # Wi-Fi 扫描与 EP1_ 热点置顶排序
│       │       ├── viewmodel/
│       │       │   └── ProvisionerViewModel.kt            # 全局状态管理与业务流程编排
│       │       └── ui/
│       │           ├── components/
│       │           │   ├── BindDeviceDialog.kt            # 刷 NFC 绑定弹窗
│       │           │   ├── ProvisionDeviceDialog.kt       # 已绑定设备写/清 NFC 弹窗
│       │           │   ├── QrScannerDialog.kt             # CameraX + ML Kit 扫码弹窗
│       │           │   ├── TimeZonePickerSection.kt       # 可搜索 IANA 时区输入与选择弹窗
│       │           │   └── WifiScanComponents.kt          # 热点扫描列表与选择组件
│       │           ├── screens/
│       │           │   ├── DevicesScreen.kt               # 设备列表页
│       │           │   ├── QuickProvisionScreen.kt        # 一键配网页
│       │           │   ├── WifiProvisionScreen.kt         # SoftAP / BLE 配网页
│       │           │   ├── TagInspectorScreen.kt          # 读卡调试与擦除页
│       │           │   ├── LogsScreen.kt                  # 读写日志页
│       │           │   └── GuideScreen.kt                 # 调试说明页
│       │           └── theme/                             # Material 3 主题、配色、字体
│       └── test/java/com/example/
│           ├── ProvisioningUnitTest.kt                    # 报文构建、时区校验、容量、TLV/页写入单元测试
│           └── ExampleRobolectricTest.kt                  # 端到端业务状态机、Protobuf、重试、持久化 Robolectric 测试
├── gradle/libs.versions.toml
├── build.gradle.kts
├── settings.gradle.kts                                    # 已配置 JitPack 仓库用于拉取乐鑫 SDK
└── README.md
```

---

## 构建与测试

### 1. 环境准备

- Android Studio（支持 AGP 9.1 / JDK 11+）
- 能够访问 `google()`、`mavenCentral()` 与 `https://jitpack.io`（拉取 `esp-idf-provisioning-android`）
- 无需配置任何 API Key；本应用为本地配网工具，不依赖云端 AI / Firebase 服务

### 2. 常用命令

```bash
# 编译 Debug APK
./gradlew :app:assembleDebug

# 运行全部本地单元测试与 Robolectric 测试
./gradlew :app:testDebugUnitTest
```

### 3. 签名说明

`app/build.gradle.kts` 中已预置：
- `debug` 使用项目根目录下的 `debug.keystore`；
- `release` 通过环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD` 读取上传密钥（默认 alias 为 `upload`）。

---

## 本地持久化说明

`ProvisioningRepository` 使用 Android 私有 `SharedPreferences` 以 JSON 格式本地存储：
- 已绑定设备列表（UID、名称、绑定时间、配网状态、Wi-Fi SSID/密码、配网时间）
- 操作与调试日志（时间、类型、UID、设备名、摘要、报文、字节数、HEX/ASCII 转储）
- 用户偏好的默认 NFC 报文格式（默认 `JSON`）

---

## 常见问题排查

1. **NFC 贴卡提示「连接断开 / 写入中断」**：请将手机 NFC 感应区紧贴设备天线停留 1~2 秒直至第二次震动完成；若日志提示超时或 CC 锁定，请先在「读卡调试」页确认标签是否已初始化为可写 Type 2 Tag。
2. **SoftAP 扫描不到 `EP1_` 热点**：确认设备已进入配网模式、手机已开启定位服务并授予「附近设备 / 位置」权限；也可在系统 Wi-Fi 设置中手动连接设备热点后返回 App 继续。
3. **SoftAP 再次下发报 `InternalError`**：App 已内置 `EspProvisionRetryCoordinator` 自动执行 `CmdCtrlWifiReset` 状态重置；若设备固件本身会话异常，请尝试断开重连或重启设备配网模式。
4. **SoftAP 配网成功后没有立即弹出绑定框**：请先断开 `EP1_XXXXXX` 设备热点并切回可访问外网的 Wi-Fi 或移动数据，App 检测到外网恢复后会自动弹出绑定对话框（或点击「重新检测网络」）。
5. **时区校验不通过**：仅接受完整且大小写正确的 IANA 时区 ID（如 `Asia/Shanghai`、`UTC`），请勿填写 `+08:00`、`GMT+8` 或 `480`。
