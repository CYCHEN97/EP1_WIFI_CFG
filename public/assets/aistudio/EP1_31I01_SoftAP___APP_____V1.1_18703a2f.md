# EP1_31I01 SoftAP 配网开发对接规范 V1.1

**APP → 设备热点 → ESP32-S31**，配网无需服务器参与。V1.1 在 `CmdSetWifiConfig` 追加必填 `bytes tz = 8;`，原字段 1～7、端点和发现版本不变。

## 1. 配置报文

APP 与固件同步更新 `network_config.proto`，重新生成客户端和 protobuf-c 代码。时区与凭据同包下发，无需调用 `/custom-data`。

```proto
message CmdSetWifiConfig {
  bytes ssid = 1;
  bytes passphrase = 2;
  bytes bssid = 3;
  int32 channel = 4;
  bytes uid = 5;
  bytes vendor = 6;
  bytes ts = 7;
  bytes tz = 8;
}
```

下面是加密前的测试对象。发送时先序列化 `NetworkConfigPayload`，再交 SDK 加密。

```textproto
msg: TypeCmdSetWifiConfig
cmd_set_wifi_config {
  ssid: "ISTabc"
  passphrase: "1234567890"
  uid: "1D557AD1030010"
  vendor: "IST"
  ts: "20261231143000"
  tz: "Asia/Shanghai"
}
```

| 字段 | 填写规则 |
| --- | --- |
| `ssid` | 必填，1～32 字节。 |
| `passphrase` | 目标 Wi-Fi 密码，0～63 字节。开放网络可空。 |
| `bssid`、`channel` | 可省略。若传 `bssid`，使用 6 个原始字节。当前固件不锁定 BSSID 或信道。 |
| `uid` | 必填，原样回传 `ist.cap[0]` 的 14 位大写十六进制硬件 UID。 |
| `vendor` | 必填，`ist.cap[1]`，必须为 `IST`。 |
| `ts` | 必填，1～31 字节。APP 使用 `yyyyMMddHHmmss`，仅记录，不校时。 |
| **`tz`** | 必填，完整 IANA 时区 ID，1～63 字节，例如 `Asia/Shanghai`。 |

文本按 UTF-8 编码，保留有效空格，禁止内嵌 NUL。

## 2. 连接与下发

1. **加入热点**　长按设备按键（GPIO4）5 秒，加入开放热点 `IST_EP1_XXXXXX`。后缀为 STA MAC 最后 3 字节的大写十六进制。APP 将请求绑定到该 Wi-Fi。
2. **发现设备**　向 `http://192.168.4.1/proto-ver` 发送 POST，正文为 ASCII `---`。检查版本、`wifi_prov` 能力和目标 UID、厂商。响应示例如下。

```json
{
  "ist": {"ver":"v1","cap":["1D557AD1030010","IST"]},
  "prov": {"ver":"netprov-v1.2","sec_ver":2,"sec_patch_ver":1,"cap":["wifi_prov","wifi_scan"]}
}
```

3. **建立会话**　用[乐鑫 SDK](https://github.com/espressif/esp-idf-provisioning-android/tree/lib-2.4.4) 通过 `POST /prov-session` 完成两轮 Security 2 认证。联调用户名 `wifiprov`，PoP 为 `abcd1234`。支持 `wifi_scan` 时可选用 `/prov-scan`。
4. **串行提交**　同一会话依次 `POST /prov-config`，携带 `Cookie: session=<设备返回值>`，禁止自动重放。下表为 `msg`、`oneof` 字段和编号。

| 操作 | 请求 | 响应 | `status=0` 后 |
| --- | --- | --- | --- |
| Set | `2 cmd_set_wifi_config (12)` | `3 resp_set_wifi_config (13)` | 固件暂存整包，APP 才可发送 Apply。 |
| Apply | `4 cmd_apply_wifi_config (14)` | `5 resp_apply_wifi_config (15)` | 启动联网，APP 开始轮询。 |
| GetStatus | `0 cmd_get_wifi_status (10)` | `1 resp_get_wifi_status (11)` | 检查 `wifi_sta_state`。 |

每步核对响应类型和子消息 `status`。Set 失败须丢弃待应用配置，禁止 Apply。Apply 和 GetStatus 显式设置空子消息。建议每 2 秒查询一次，最多等待 120 秒。

## 3. 时区处理

- **APP 校验**　优先使用用户选择的设备所在地时区，默认取手机系统时区。下发前按 IANA 时区表区分大小写匹配，保留原 ID。未知 ID、空值或偏移量（如 `"480"`、`"+08:00"`）均提示重选，停止下发。
- **时区表**　联调包 `iana-tz-2026f.json` 供 APP 使用。`zones` 中的 345 项和 `links` 的 253 个键均有效，包括别名。
- **ESP32-S31 接收与保存**　设备不查时区表，不转换 ID。接收时仅检查 `tz` 必填、长度 1～63 字节且不含 NUL。取得 IP 后原样写入 NVS。配网失败保留原值，重启时旧 NFC 记录不得覆盖较新的时区。

## 4. 结果与联调验收

| 场景 | 处理与通过条件 |
| --- | --- |
| 正常配网 | GetStatus 子消息 `status=0`、`wifi_sta_state=0` 且 `wifi_connected.ip4_addr` 有效，才算成功。重启后读回本次下发的时区。 |
| 时区 ID 未通过 APP 校验 | APP 提示重选，不发送 Set。 |
| 收到的 `tz` 缺失、为空、超过 63 字节或含 NUL | 设备在 Set 阶段返回 `4 InvalidArgument`，不执行 Apply。 |
| UID 或厂商不匹配 | Set 返回 `5 InternalError`，不修改已生效时区。 |
| 正在连接或失败 | `1 Connecting` 继续轮询，`2 Disconnected` 未连接。`3 ConnectionFailed` 查 `wifi_fail_reason`（0 认证失败，1 未找到网络）。设备最多尝试 5 次，失败复位后重新 Set。 |
| Apply 响应丢失 | 重建会话后先查状态，不重发 Apply。热点消失或超时且无证据时显示“结果待确认”。 |

结束时释放网络绑定。日志不得记录密码、PoP 或 Cookie。旧固件可能忽略字段 8，联调须核对固件版本并检查 NVS。

## 修改记录

| 日期 | 版本 | 变更 |
| --- | --- | --- |
| 2026-12-31 | V1.1 | 新增必填 `tz`（字段 8）。APP 校验时区 ID，设备原样保存。同步按键启动和硬件 UID 获取方式。 |
| 2026-12-07 | V1.00 | 初版，SoftAP 配网。 |
