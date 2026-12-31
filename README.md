<div align="center">

<img src="docs/images/hero-banner.jpg" alt="富创通 IST 配网助手 — NFC 与 SoftAP 双模配网" width="100%" />

# 富创通 IST 配网助手

**面向 IST 商显设备 / EP1_31I01（ESP32S31）的 Android 本地双模配网与 NFC 调试工具**

[![Platform](https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024--36)-3DDC84?logo=android&logoColor=white)](#技术栈与环境要求)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&logoColor=white)](#技术栈与环境要求)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%2B%20M3-4285F4?logo=jetpackcompose&logoColor=white)](#应用界面与导航)
[![Protocol](https://img.shields.io/badge/Protocol-EP1__31I01%20V1.1%20(tz)-0EA5E9)](#配网协议规范v11)
[![Security](https://img.shields.io/badge/ESP--IDF-Security%202-10B981)](#2-softap--ble-无线配网协议)
[![Version](https://img.shields.io/badge/Version-2.0%20(code%202)-1D4ED8)](#技术栈与环境要求)

</div>

---

## 目录

- [项目简介](#项目简介)
- [整体架构](#整体架构)
- [核心功能与界面](#核心功能与界面)
- [配网协议规范（V1.1）](#配网协议规范v11)
  - [1. NFC 配网协议（含差分页写入图解）](#1-nfc-配网协议含差分页写入图解)
  - [2. SoftAP / BLE 无线配网协议（含重试与延迟绑定图解）](#2-softap--ble-无线配网协议含重试与延迟绑定图解)
  - [3. IANA 时区字段（`tz`）校验流程](#3-iana-时区字段tz校验流程)
  - [4. 二维码解析支持](#4-二维码解析支持)
- [安全与权限说明](#安全与权限说明)
- [技术栈与环境要求](#技术栈与环境要求)
- [项目结构](#项目结构)
- [构建与测试](#构建与测试)
- [本地持久化说明](#本地持久化说明)
- [常见问题排查](#常见问题排查)

---

## 项目简介

**富创通 IST 配网助手**（`com.ist.nfcprovisioner`）采用 **Kotlin + Jetpack Compose + Material Design 3** 构建，专为现场工程调试与批量交付设计，同时支持：

- **NFC（FM11NT083C / Type 2 Tag）一碰配网**：单次贴卡完成 UID 读取、重复校验、设备建档与 Wi-Fi/时区参数写入；
- **ESP32S31 SoftAP / BLE 无线配网**：基于 ESP-IDF Provisioning SDK，采用 **Security 2**（SRP6a + AES-GCM）加密通道，自动从 `/proto-ver` 提取设备 UID 与厂商，支持失败自动重置重试与外网恢复后延迟绑定；
- **EP1_31I01 V1.1 时区标准**：NFC 与 SoftAP 双通道均支持并严格校验 IANA 时区 ID（如 `Asia/Shanghai`）。

---

## 整体架构

```mermaid
flowchart LR
    subgraph UI["Jetpack Compose UI 层 (6 个 Tab)"]
        D["设备列表"]
        Q["一键配网"]
        W["WiFi配网"]
        R["读卡调试"]
        L["读写日志"]
        G["调试说明"]
    end

    subgraph VM["状态编排层"]
        PVM["ProvisionerViewModel<br/>StateFlow + 校验编排"]
    end

    subgraph CORE["核心能力层"]
        NFC["NfcHelper<br/>Type 2 差分页写入 / 擦除 / 震动"]
        ESP["EspProvisionHelper<br/>SoftAP / BLE + Sec2 + Protobuf"]
        WIFI["WifiScannerHelper<br/>热点扫描 / EP1_ 置顶排序"]
        QR["ProvisionQrParser<br/>CameraX + ML Kit 扫码"]
        TZ["TimeZoneHelper<br/>IANA 严格大小写校验"]
        REPO["ProvisioningRepository<br/>SharedPreferences JSON"]
    end

    subgraph HW["硬件与外部协议"]
        TAG["FM11NT083C<br/>NFC EEPROM 888B"]
        S31["ESP32S31 (EP1_XXXXXX)<br/>192.168.4.1 / BLE"]
    end

    UI --> PVM
    PVM --> NFC
    PVM --> ESP
    PVM --> WIFI
    PVM --> QR
    PVM --> TZ
    PVM --> REPO
    NFC <--> TAG
    ESP <--> S31
```

---

## 核心功能与界面

应用底部导航栏包含 6 个核心页面：

| 导航页 | 图标含义 | 核心能力 |
| --- | --- | --- |
| **设备列表** | 台账管理 | 展示已绑定设备，支持「全部 / 待配网 / 已配网」筛选、重命名、删除、弹窗写入或清空 NFC |
| **一键配网** | 批量交付 | 填写设备名、目标 Wi-Fi 与时区后单次贴卡，自动完成「读 UID + 查重 + 建档 + 写 Wi-Fi」，支持连续批量配网 |
| **WiFi配网** | 无线直连 | SoftAP / BLE 配网向导、扫码导入、连接状态机、失败自动 `CmdCtrlWifiReset` 重试、外网恢复后自动弹出绑定确认 |
| **读卡调试** | 底层检测 | 读取芯片 UID、CC 头、用户区容量与可写状态、NDEF 记录与页数据转储，支持进入擦除模式清空数据 |
| **读写日志** | 全量审计 | 持久记录 `READ_UID`、`READ_TAG`、`WRITE_WIFI`、`CLEAR_TAG`、`ERROR` 操作及 HEX / ASCII 详情 |
| **调试说明** | 内置手册 | App 内置协议字段说明与现场调试参考 |

---

## 配网协议规范（V1.1）

### 1. NFC 配网协议（含差分页写入图解）

![NFC 一碰配网流程图](docs/images/nfc-flow.jpg)

- **目标标签**：FM11NT083C（ISO 14443-A / NFC Forum Type 2 Tag），用户区 EEPROM 共 **888 Bytes**（`FM11NT083C_USER_EEPROM_BYTES = 888`）。
- **协议上限**：含 Type 2 NDEF TLV 封装（`0x03 <len> ... 0xFE`）**≤ 512 Bytes**（`NFC_PROVISION_MAX_TLV_BYTES = 512`），写入前自动校验并拦截超限报文。
- **支持报文格式 (`NdefPayloadFormat`)**：

| 格式 | 示例报文 |
| --- | --- |
| **`JSON`（默认，6 字段紧凑）** | `{"ssid":"IST_Office","password":"********","uid":"1D557AD1030010","vendor":"IST","ts":"20261230120000","tz":"Asia/Shanghai"}` |
| **`KEY_VALUE`** | `SSID=IST_Office;PWD=********;VENDOR=IST;TS=20261230120000;TZ=Asia/Shanghai` |
| **`WIFI_URI`** | `WIFI:T:WPA;S:IST_Office;P:********;V:IST;;`（开放网络为 `T:nopass`） |

> 说明：JSON 中的 `uid` 会移除冒号并转为大写十六进制；`ts` 为 14 位 `yyyyMMddHHmmss` 时间戳；`vendor` 默认为 `IST`。

**NFC 差分页写入与稳定性优化时序：**

```mermaid
sequenceDiagram
    actor User as 现场人员
    participant App as App (NfcHelper)
    participant Tag as FM11NT083C 标签

    User->>App: 点击写入 / 一键配网，校验 Wi-Fi 与 tz
    App->>App: 构建 NDEF TLV 并校验 ≤ 512 Bytes
    User->>Tag: 手机贴近设备 NFC 感应区（触发第 1 次震动）
    Note over App,Tag: EXTRA_READER_PRESENCE_CHECK_DELAY = 500ms<br/>重试时交替切换 FLAG_READER_SKIP_NDEF_CHECK
    App->>Tag: 读取 Header / CC 头与现有用户区页数据
    App->>App: selectChangedType2Pages() 仅筛选变化页
    loop 除 Page 0x04 外的变化页 (超时 350ms / 页间隔 8ms / 最多重试 2 次)
        App->>Tag: 写入数据页 (0xA2)
    end
    App->>Tag: 最后写入 Page 0x04 提交 TLV 长度头（原子生效）
    App->>User: 触发第 2 次震动并记录耗时与诊断日志
```

> 关键参数：读超时 `450ms`、写超时 `350ms`、页写间隔 `8ms`、单次总预算 `2800ms`，遇到 `TagLostException` 快速终止，避免部分机型卡顿报错。

---

### 2. SoftAP / BLE 无线配网协议（含重试与延迟绑定图解）

![SoftAP 无线配网流程图](docs/images/softap-flow.jpg)

- **设备命名规范**：前缀已统一为 **`EP1_`**，标准格式 `^EP1_[0-9A-F]{6}$`。
- **传输模式**：支持 **SoftAP**（默认，目标网关 `192.168.4.1`）与 **BLE**。
- **安全会话**：默认 **Security 2**（`EspSecurityMode.SEC_2`），联调默认凭据：
  - `username`：`wifiprov`
  - `pop`：`abcd1234`
  - 同时兼容显式声明的 `SEC_1`（仅 PoP）。
- **自动获取设备信息**：连接成功后自动解析 `/proto-ver` 中的 `ist.cap` 数组，获取 `UID` 与 `vendor`，**无需用户手动填写校验 UID**。
- **扩展 Protobuf（`EspNetworkConfigCodec`）**：纯 Kotlin 实现 `network_config.proto` 编解码，在 `/prov-config` 通道的 `CmdSetWifiConfig` 中下发以下字段：

| Field # | 字段名 | 必填 | 说明 |
| :---: | --- | :---: | --- |
| `1` | `ssid` | 是 | 目标路由器 Wi-Fi SSID |
| `2` | `passphrase` | 否 | 目标路由器密码（开放网络可为空） |
| `5` | `uid` | 是 | 大写无冒号设备 UID（来自 `/proto-ver`） |
| `6` | `vendor` | 是 | 厂商标识（如 `IST`） |
| `7` | `ts` | 是 | 14 位 `yyyyMMddHHmmss` 时间戳 |
| `8` | `tz` | **是 (V1.1)** | IANA 时区 ID（如 `Asia/Shanghai`） |

**SoftAP 配网、失败重置重试与延迟绑定完整时序：**

```mermaid
sequenceDiagram
    actor User as 现场人员
    participant App as App (EspProvisionHelper)
    participant ESP as ESP32S31 (EP1_XXXXXX)
    participant Router as 目标路由器 / 外网

    User->>App: 扫描并选择 EP1_XXXXXX 热点（或扫码导入）
    App->>ESP: 建立 SoftAP 连接并请求 GET /proto-ver
    ESP-->>App: 返回 prov(sec_ver=2) 与 ist.cap=[UID, vendor]
    App->>ESP: Security 2 (SRP6a) 会话握手
    User->>App: 输入目标 Wi-Fi、密码、校验 tz，点击下发
    App->>ESP: CmdSetWifiConfig (ssid=1, pwd=2, uid=5, vendor=6, ts=7, tz=8)
    ESP-->>App: RespSetWifiConfig / RespApplyWifiConfig

    alt 首次配网失败（密码错误 / InternalError）
        ESP-->>App: ConnectionFailed (AuthError / NetworkNotFound)
        App-->>User: 保留当前会话，提示失败原因
        User->>App: 修改参数后直接点击重试（无需断开重连）
        Note over App,ESP: EspProvisionRetryCoordinator 触发状态重置
        App->>ESP: CmdCtrlWifiReset 重置配网状态机
        App->>ESP: 重新下发 CmdSetWifiConfig (含 tz=8)
    end

    ESP->>Router: 连接目标路由器 Wi-Fi
    ESP-->>App: RespGetWifiStatus = Connected
    Note over App: SoftAP 离线阶段不弹出绑定框
    App->>App: 监听外网恢复（Wi-Fi / 移动数据可用）
    Router-->>App: 外网连通已恢复
    App-->>User: 自动弹出「绑定设备」确认框完成建档
```

> 状态解析支持：`RespSetWifiConfig` 映射 `Success(0)`、`InternalError(5)`、`InvalidSession(7)` 等；`RespGetWifiStatus` 区分 `Connected`、`Connecting`、`Disconnected`、`ConnectionFailed`（含 `AuthError`、`WifiNetworkNotFound`）。

---

### 3. IANA 时区字段（`tz`）校验流程

三个配网入口（一键配网、设备弹窗配网、Wi-Fi/SoftAP 配网）均默认读取手机系统时区 `TimeZone.getDefault().id`（异常时回退 `Asia/Shanghai`），并提供可搜索的 IANA 时区选择器。

```mermaid
flowchart TD
    A["输入 / 选择 tz 字符串"] --> B{"为空或含 NUL (\\u0000) ?"}
    B -- 是 --> E["拦截下发并提示错误"]
    B -- 否 --> C{"UTF-8 长度在 1~63 字节 ?"}
    C -- 否 --> E
    C -- 是 --> D{"为偏移量格式?<br/>如 480 / +08:00 / GMT+8"}
    D -- 是 --> E
    D -- 否 --> F{"精确大小写匹配<br/>有效 IANA ID 集合 ?"}
    F -- 否 --> E
    F -- 是 --> G["校验通过，允许写入 NFC / 下发 SoftAP"]
```

| 校验结果 | 示例值 |
| --- | --- |
| **通过** | `Asia/Shanghai`、`Asia/Chongqing`、`America/New_York`、`UTC` |
| **拦截** | `""`、`"   "`、`"480"`、`"+08:00"`、`"GMT+08:00"`、`"asia/shanghai"`、`"Unknown/City"`、含 `\u0000`、超 63 字节 |

> 注：因仓库未内置 `iana-tz-2026f.json`，当前有效集合基于 Android/JVM 平台 `TimeZone.getAvailableIDs()` 生成，已过滤纯数字/字面量偏移与 `SystemV/*` 旧条目。

---

### 4. 二维码解析支持

基于 **CameraX + ML Kit Barcode Scanning**，`ProvisionQrParser` / `EspQrPayloadParser` 支持：

| 类型 | 示例格式 | 说明 |
| --- | --- | --- |
| **ESP 配网码** | `{"ver":"v1","name":"EP1_A1B2C3","username":"wifiprov","pop":"abcd1234","transport":"softap"}` | 省略 `security` 时默认 `SEC_2`，支持 `password` 与 `targetSsid` 预填 |
| **标准 Wi-Fi 码** | `WIFI:T:WPA;S:IST_Office;P:12345678;;` | 支持 `\;`、`\\`、`\:` 转义及 `nopass` 开放网络 |
| **IST JSON 码** | `{"ssid":"...","password":"...","vendor":"IST","deviceName":"..."}` | 自动填充目标 Wi-Fi 与设备名称 |
| **键值对码** | `SSID=...;PWD=...` | 兼容调试阶段文本二维码 |

---

## 安全与权限说明

| 权限 | 用途 | 备注 |
| --- | --- | --- |
| `NFC` | 读写 FM11NT083C / Type 2 Tag | `android:required="false"` |
| `VIBRATE` | NFC 读写完成双震动提示 | 安装时权限 |
| `INTERNET` / `ACCESS_NETWORK_STATE` / `CHANGE_NETWORK_STATE` | SoftAP 通讯及外网恢复检测 | 安装时权限 |
| `ACCESS_WIFI_STATE` / `CHANGE_WIFI_STATE` | 扫描与连接 `EP1_` 热点 | 安装时权限 |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Android 系统 Wi-Fi / 低版本 BLE 扫描要求 | 运行时授权 |
| `BLUETOOTH` / `BLUETOOTH_ADMIN` | Android 11 及以下 BLE 配网 | `maxSdkVersion="30"` |
| `BLUETOOTH_SCAN` / `BLUETOOTH_CONNECT` | Android 12+ BLE 扫描与连接 | `neverForLocation` |
| `CAMERA` | 扫码导入二维码 | 运行时授权 |

- **网络安全配置（`network_security_config.xml`）**：仅对 `192.168.4.1`（ESP32 SoftAP 本地网关）放行明文 HTTP，其余域名默认禁止明文传输。
- **日志脱敏规则**：配网日志中**严禁记录** Security 2 `username`、`pop` 等敏感凭据（已由 Robolectric 单元测试回归保护）。

---

## 技术栈与环境要求

| 项目 | 版本 / 规格 |
| --- | --- |
| `applicationId` / `namespace` | `com.ist.nfcprovisioner` / `com.example` |
| 应用版本 | `versionCode = 2` / `versionName = "2.0"` |
| Android SDK | `minSdk = 24`、`targetSdk = 36`、`compileSdk = 36.1` |
| 构建工具 | AGP `9.1.1`、Kotlin `2.4.21`、Java `11` |
| UI 框架 | Jetpack Compose BOM `2024.09.00` + Material Design 3 |
| 状态与异步 | `ViewModel` + `StateFlow` + `kotlinx-coroutines` `1.10.2` |
| 乐鑫配网 SDK | `com.github.espressif:esp-idf-provisioning-android:lib-2.4.4`（JitPack） |
| 扫码引擎 | CameraX `1.5.0` + ML Kit Barcode Scanning `17.3.0` |
| 事件总线 | `org.greenrobot:eventbus:3.3.1` |
| 测试框架 | JUnit `4.13.2` + Robolectric `4.16.1` + `kotlinx-coroutines-test` |

---

## 项目结构

```text
.
├── docs/
│   └── images/
│       ├── hero-banner.jpg                                # README 顶部横幅
│       ├── nfc-flow.jpg                                   # NFC 配网流程插图
│       └── softap-flow.jpg                                # SoftAP 配网流程插图
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── res/
│       │   │   ├── values/strings.xml
│       │   │   └── xml/network_security_config.xml
│       │   └── java/com/example/
│       │       ├── MainActivity.kt                        # 应用入口、Tab 调度、NFC ReaderMode
│       │       ├── data/
│       │       │   └── ProvisioningRepository.kt          # SharedPreferences JSON 持久化
│       │       ├── model/
│       │       │   └── ProvisioningModels.kt              # 数据模型、PayloadBuilder、TimeZoneHelper、QR 解析器
│       │       ├── nfc/
│       │       │   └── NfcHelper.kt                       # Type 2 差分页写入、擦除、HEX/ASCII 转储、震动
│       │       ├── wifi/
│       │       │   ├── EspProvisionHelper.kt              # SoftAP/BLE 配网、Protobuf 编解码、重试协调器
│       │       │   └── WifiScannerHelper.kt               # Wi-Fi 扫描与 EP1_ 置顶排序
│       │       ├── viewmodel/
│       │       │   └── ProvisionerViewModel.kt            # 全局状态管理与业务编排
│       │       └── ui/
│       │           ├── components/                        # 绑定弹窗、写卡弹窗、扫码弹窗、时区选择器、热点组件
│       │           ├── screens/                           # 设备列表、一键配网、WiFi配网、读卡调试、日志、说明
│       │           └── theme/                             # Material 3 主题、配色、字体
│       └── test/java/com/example/
│           ├── ProvisioningUnitTest.kt                    # 报文、时区、容量、TLV/页写入单元测试
│           └── ExampleRobolectricTest.kt                  # 端到端状态机、Protobuf、重试、持久化测试
├── gradle/libs.versions.toml
├── settings.gradle.kts                                    # 已配置 JitPack 仓库
└── README.md
```

---

## 构建与测试

### 1. 环境准备

- Android Studio（支持 AGP 9.1 / JDK 11+）
- 网络需可访问 `google()`、`mavenCentral()` 与 `https://jitpack.io`
- 无需配置 API Key，本应用为纯本地配网调试工具，不依赖云端 AI / Firebase 服务

### 2. 常用命令

```bash
# 编译 Debug APK
./gradlew :app:assembleDebug

# 运行全部单元测试与 Robolectric 测试
./gradlew :app:testDebugUnitTest
```

### 3. 签名配置

`app/build.gradle.kts` 已预置：
- `debug` 使用项目根目录下的 `debug.keystore`；
- `release` 通过环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD` 注入签名密钥（默认 alias 为 `upload`）。

---

## 本地持久化说明

`ProvisioningRepository` 使用私有 `SharedPreferences` 以 JSON 格式本地存储：
- **已绑定设备列表**：UID、设备名称、绑定时间、状态、Wi-Fi SSID / 密码、配网时间；
- **操作与调试日志**：时间、类型、UID、设备名、摘要、报文、字节数、HEX / ASCII 转储；
- **偏好设置**：默认 NFC 报文格式（默认为 `JSON`）。

---

## 常见问题排查

| 现象 | 可能原因与处理建议 |
| --- | --- |
| **NFC 提示「连接断开 / 写入中断」** | 贴卡后保持 1~2 秒直至第 2 次震动结束；若仍失败，前往「读卡调试」页确认 CC 头是否已初始化且未锁写 |
| **SoftAP 扫不到 `EP1_` 热点** | 确认设备已进入配网模式、手机定位开关已开启并授予位置/附近设备权限；也可在系统设置手动连入热点后返回 App |
| **SoftAP 重试报 `InternalError`** | App 已通过 `EspProvisionRetryCoordinator` 自动发 `CmdCtrlWifiReset`；若固件状态仍异常，请断开重连或重启设备配网模式 |
| **SoftAP 成功后未弹出绑定框** | 手机连在 `EP1_XXXXXX` 热点下无法访问外网；断开设备热点并恢复 Wi-Fi / 移动数据后会自动弹窗（或点「重新检测网络」） |
| **时区校验提示无效** | 仅接受完整且大小写一致的 IANA ID（如 `Asia/Shanghai`、`UTC`），请勿使用 `+08:00`、`GMT+8` 或 `480` |
