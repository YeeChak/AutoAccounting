# AutoAccounting 架构与开发指南

[项目首页](../README.md) · [使用与排障](usage.md) · [验证结果与计划](roadmap.md)

## 系统边界

应用端负责权限、截图、编辑确认和同步。本地 `:server` 模块在 Android 设备上运行 Ktor、Room、规则引擎和 AI 客户端。ezBookkeeping 是独立的远端账本。三者的可用性需要分别判断，例如手机能访问局域网时，远端账本仍可能停机。

```mermaid
flowchart TD
    A[磁贴、背部双击、记住的页面] --> B[截图与预处理]
    B --> C{视觉识别已获允许}
    C -->|是| D[本机分析服务请求视觉模型]
    C -->|否| E[本地 OCR 与关键词检查]
    D -->|明确失败且未入账| E
    D -->|有效账单| H[资产映射与分类]
    D -->|无有效账单| X[结束并提示]
    E --> F[本地规则]
    G[通知、短信、Hook 数据] --> F
    F -->|匹配成功| H
    F -->|允许文本 AI 且未命中| I[文本模型]
    I -->|有效账单| H
    H --> J[本地保存与去重分组]
    J --> K[编辑确认或自动处理]
    K --> L[按同步策略调用记账适配器]
    L --> M[ezBookkeeping]
    M -->|暂时失败且允许自动同步| N[本地补传队列]
    N -->|到期并重新核对账单| L
```

图中省略了部分结束分支。禁用规则命中时可直接丢弃。视觉回退只走本机规则，不能再从文本、资产、分类路径调用 AI。其他记账软件使用独立适配器。

## 源码导航

| 要改什么 | 阅读顺序 |
| --- | --- |
| 入口、冷启动、页面匹配 | [OcrTileService](../app/src/main/java/net/ankio/auto/service/OcrTileService.kt) → [OcrService](../app/src/main/java/net/ankio/auto/service/OcrService.kt) → [SelectToSpeakService](../app/src/main/java/com/google/android/accessibility/selecttospeak/SelectToSpeakService.kt) |
| 图像质量和识别分流 | [service/ocr](../app/src/main/java/net/ankio/auto/service/ocr/) 下的 OcrTools、OcrFrame、OcrRecognition → [OcrProcessor](../ocr/src/main/java/net/ankio/ocr/OcrProcessor.kt) |
| 分析与分类 | [JsAPI](../app/src/main/java/net/ankio/auto/http/api/JsAPI.kt) → [JsRoutes](../server/src/main/java/org/ezbook/server/server/JsRoutes.kt) → [BillService](../server/src/main/java/org/ezbook/server/tools/BillService.kt) |
| 模型输出和提示词 | 服务端 [ai/tools](../server/src/main/java/org/ezbook/server/ai/tools/) 中的 BillTool、CategoryTool、AssetTool 和 [providers](../server/src/main/java/org/ezbook/server/ai/providers/) |
| 保存后何时同步 | 应用端 [utils/BillTool.kt](../app/src/main/java/net/ankio/auto/utils/BillTool.kt) → [BillAPI](../app/src/main/java/net/ankio/auto/http/api/BillAPI.kt) → [适配器](../app/src/main/java/net/ankio/auto/adapter/) |
| 服务端查询和版本升级 | [BillRoutes](../server/src/main/java/org/ezbook/server/server/BillRoutes.kt) → [BillInfoDao](../server/src/main/java/org/ezbook/server/db/dao/BillInfoDao.kt) → [AppDatabase](../server/src/main/java/org/ezbook/server/db/AppDatabase.kt) 与 [Db](../server/src/main/java/org/ezbook/server/db/Db.kt) |
| 设置、备份与恢复 | [PrefManager](../app/src/main/java/net/ankio/auto/utils/PrefManager.kt)、[BackupFileManager](../app/src/main/java/net/ankio/auto/storage/backup/BackupFileManager.kt)、[SettingUtils](../server/src/main/java/org/ezbook/server/tools/SettingUtils.kt) |

模块清单见 [settings.gradle.kts](../settings.gradle.kts)。`:shell` 提供 Root/Shizuku 支持，`:tap` 处理背部触发，`:dex` 和 `:hook` 提供注入相关能力。修改 Xposed 入口前查阅 [Xposed 模块说明](../app/src/main/java/net/ankio/auto/xposed/README.md)。

## AI 接口与设置

[AiEndpoint](../server/src/main/java/org/ezbook/server/ai/AiEndpoint.kt) 区分协议、预设与旧版名称。新增兼容平台通常只需增加预设。实际请求经 [AiManager](../server/src/main/java/org/ezbook/server/ai/AiManager.kt) 读取一次配置快照，[ProtocolProvider](../server/src/main/java/org/ezbook/server/ai/providers/ProtocolProvider.kt) 负责 HTTP 和事件流，[AiWire](../server/src/main/java/org/ezbook/server/ai/providers/AiWire.kt) 处理各协议的图文格式与最终输出。

[AiFeature](../server/src/main/java/org/ezbook/server/ai/AiFeature.kt) 按请求用途选择配置。文本记账沿用原有四个字段。分析任务、图片识别、分类、资产匹配和规则生成各用一个独立设置项。缺失或空字符串表示跟随记账，非空但损坏的配置会让该请求失败，避免把输入转发到其他服务。账单的来源名称和请求使用同一份连接信息。

模型列表和测试请求使用临时参数。未传密钥时，不能用自定义地址重定向已有密钥。保存时 `PrefManager.saveAi` 在同一同步锁内写入服务侧配置和 MMKV。跨进程模式使用 `POST /setting/ai` 保存整组记账字段或独立配置。普通设置接口不读写独立配置。启动同步仍以 MMKV 为准，包含设置的备份需按密钥保管。

协议测试位于 `app/src/test/java/net/ankio/auto/service/` 下的 `AiProfilesTest`、`AiEndpointTest`、`AiProtocolTest` 和 `AiTransportTest`，使用回环 HTTP 和合成输入。线上密钥与支付截图不得加入样本。

## 识别请求的生命周期

1. **触发与就绪**。磁贴通过 `FloatingWindowTriggerActivity` 拉起 `CoreService`。检查忙碌、锁屏、横屏免打扰和无障碍实例。等待通知栏收起及窗口可用，在同一页面采集包名与签名。服务开启状态不能替代实例就绪检查。
2. **图像所有权**。`OcrTools` 在后台把硬件截图复制为软件位图，关闭硬件缓冲区。`OcrFrame` 计算裁剪尺寸和缩放比例。处理时不放大原图，短边最多 720 px。原图与输出可能是同一对象，回收时必须判断引用。取消、空结果、异常和服务销毁均需释放资源。
3. **分流**。`useVisionFirst` 检查 AI 总开关、视觉开关以及触发权限。仅图片路径执行 JPEG 质量 60 与 Base64 编码。普通本地路径按需加载 PP-OCRv5 Mobile，当前使用 ncnn CPU。仅在模型确需使用时初始化，避免视觉成功时仍支付本地模型成本。
4. **分析**。`POST /js/analysis` 的正文是 OCR 文本或带 `data:image/jpeg;base64,` 前缀的图片。查询参数传递 `type`、`app`、`fromAppData`、`manual` 和 `localOnly`。文本路径按用户规则、系统规则的顺序匹配。启用禁用规则匹配时，禁用命中会阻止后续 AI 分析。
5. **写入边界**。视觉分析失败时，`BillService` 在原始数据和账单写入之前返回业务码 `460`。只有 `ResultModel.code == VISION_LOCAL_FALLBACK` 且 `data == null` 时才允许同帧重试。模型正常返回空对象、普通 HTTP 错误或客户端因超时收不到响应都不能作为重提依据。
6. **保存与去重**。同一应用的相同图片或相同 OCR 文本在成功插入后 10 秒内抑制重复提交。空结果和写入前视觉失败不会占用这个窗口。启用自动分组时，跨入口合并还会比较商户、商品、账户、币种等信息。匹配到已同步主单时只关联子单，不再改写主单或弹窗。

视觉请求共用连接池，连接上限 5 秒，总时限 30 秒。文本请求连接上限 15 秒，读写超时各 5 分钟。本地 OCR 模型使用后空闲 2 分钟释放，下次使用时再加载。磁贴在截图前后读取实时窗口，切屏或锁屏会放弃该帧。

### 无障碍断连与可选授权

分别验证移除最近任务、进程被停止和手动关闭开关。第二种情形可用 `adb shell cmd activity stop-app net.ankio.auto` 模拟。比较 `dumpsys accessibility` 中本应用的 Enabled、Bound、Crashed 状态。不要把覆盖安装后自动恢复绑定当成磁贴重连成功，也不要在普通版本中用真实付款页测试入账。

`WRITE_SECURE_SETTINGS` 可写系统安全设置，范围很广。普通识别无需授权。仅在设备所有者明确同意且确定应用签名可信时，才可通过 ADB 执行 `adb shell pm grant net.ankio.auto android.permission.WRITE_SECURE_SETTINGS`。撤销用 `adb shell pm revoke net.ankio.auto android.permission.WRITE_SECURE_SETTINGS`。

此权限的唯一写入路径是 [OcrTools](../app/src/main/java/net/ankio/auto/service/ocr/OcrTools.kt) 调用 [AccessibilityRecovery](../app/src/main/java/net/ankio/auto/service/ocr/AccessibilityRecovery.kt)。系统磁贴在未连接时签发有效期 10 秒的一次性凭据。服务已开启且 800 ms 内仍未连接时，在亮屏、未锁定的前提下，只移除并恢复本应用的服务项。两次写入间重新读取服务列表以保留其他组件的更改。外部 Activity 参数、自动触发和引导页都不能单独触发这条路径。未授权时保留系统绑定等待及原有 Root / Shizuku 路径。

**数据留存**。正常截图预处理不经过临时 PNG，但视觉输入仍可随 `AppDataModel.image` 保存在本地原始数据中，调试模式还可能生成带框图片。排障和导出时将图片、OCR 文本、日志及备份按敏感数据处理。关闭外部账本同步也不会关闭已启用的 AI 服务。

## 同进程调用与兼容路径

OCR 和 LSPatch 模式下，本地服务启动成功后，通知与截图可直接调用 HTTP 路由共用的 `BillService`。两条路径使用相同的参数转换、视觉回退条件和去重锁。服务尚未就绪时保留原连接检查。只在提交前选择路径，一旦开始分析，即使抛出异常也不换路径重发。Xposed 继续通过 HTTP 与服务通信。

同进程读写账单、查找图标和同步设置时通过 `Db` 访问 Room，与导入、清理互斥。保存使用事务更新已有行，未命中再插入，成功后才发出导出信号。月账单按月初含、次月月初不含查询，状态和分组在 SQL 中筛选，时间相同按 ID 升序。金额、备注等搜索仍使用原字段和匹配方式。

启动同步只比较 `SyncablePref` 中的键，同进程一次读取并批量写入差异。跨进程先取已有设置，再逐项写入差异。凭据仍按原边界存放。ezBookkeeping 元数据索引随快照切换，重名账户或分类不会被任意选中。

## 后台耗电与触发条件

| 场景 | 减少的工作 | 保留的行为 |
| --- | --- | --- |
| 背部双击 | 熄屏停止加速度计和陀螺仪，保留分类器，丢弃旧手势。Columbus 复用输入和输出数组 | 开启功能且亮屏解锁后恢复原采样率和阈值 |
| 无障碍 | 关闭自动触发或没有有效页面时取消内容事件订阅。等待服务绑定改用连接通知 | 仍接收窗口切换，磁贴和手动截图继续使用实时窗口 |
| 记住的页面 | 先按包名、Activity 筛选，再按需读取结构。内容指纹取归一化后的前 300 字符，足够后停止读取后续节点 | 旧版无结构签名继续匹配，实际截图前仍复核页面 |
| 浮窗 | 顶部纯文字倒计时每秒刷新 | 侧边圆环保留 100 ms 进度更新，超时时长不变 |
| 可选的账单导出 | 同一天、同一目标、同一令牌下，即时任务跳过本进程已成功发送且内容相同的记录。只保留最多 2048 条摘要，淘汰后重新发送 | 手动、每小时和指定时刻的导出仍全量执行。ezBookkeeping 入账、手续费和失败补传独立处理 |

复测时区分前台服务驻留时长、CPU 时间、后台唤醒和实际耗电。比较耗电应使用相同设备、设置、网络和触发次数，分别测试熄屏待机、亮屏使用无关应用和实际记账，断开充电后分段记录。单元测试中的请求数和节点读取数只能反映工作量。

## 远端入账与恢复

实现集中在 [adapter/ezbookkeeping](../app/src/main/java/net/ankio/auto/adapter/)。修改时按下表选择入口。

| 阶段 | 代码 | 必须保持的行为 |
| --- | --- | --- |
| 配置 | `EzBookkeepingConfig`、`EzBookkeepingPreferences` | 地址剔除歧义，令牌独立存放，避免写入日志 |
| 元数据 | `EzBookkeepingMetadataStore`、`EzBookkeepingSyncManager` | 按配置身份隔离账户、分类和标签，避免跨用户复用 |
| 映射 | `EzBookkeepingMapper` | 校验可见叶子账户和交易子分类。同币种转账两端本金相等，手续费另建支出 |
| 请求 | `EzBookkeepingClient` | 校验 HTTP 响应、业务成功及交易 ID。主单和手续费使用不同的会话 ID |
| 分步确认 | `EzTransferSync`、`EzBookkeepingBillLinkStore` | 每一步成功就保存远端 ID。全部完成再将本地状态改为 `Synced`。联动删除先删手续费，再删主单 |
| 失败补传 | `EzRetryQueue`、`EzRetryWorker` | 仅重试符合条件的暂时性故障。后台执行前重新读取账单和当前配置 |

### 三种常被混淆的状态

- **待同步**。本地 `state = Edited` 且 `groupId = -1` 的账单可进入待同步列表。手动同步、阈值尚未达到、配置错误都可能使记录停留在这里。
- **已排队**。发生可重试错误后，队列保存 `id`、`time`、`scope`。它只是一组待核对的引用，上传时读取当前记录。队列长度与待同步数量可以不同。
- **已确认部分远端交易**。主单已返回 ID 但手续费失败时保留主单 ID，下一次只补没有确认的步骤。上传计划发生冲突时应先核对，不能用另一笔新单覆盖。

- **结果待核对**。每段创建请求发送前，`EzUploadJournal` 在独立的 noBackup MMKV 中写入身份、账单编号与时间、交易计划、已确认关联和本次尝试标识。收到确认先更新进度，再写关联历史，最后更新本地状态并清理进度。待核对记录不会因历史关联表满额被逐出。清除本地数据、删除账单或卸载会丢失相关进度。

建立连接失败、HTTP 408、429、503 和明确拒绝的 5xx 可进入退避。创建请求体开始写出后断连、没有明确拒绝的 502/504、成功回包缺少交易 ID 会暂停重发。重试任务要求联网，首次计划延迟 1 分钟，后续从 2 分钟开始指数退避。每轮遇到首个暂时故障就停止。账单详情使用本机状态与本机计数接口，不向远端轮询。

**幂等边界**。本地关联表最多保留 2000 条记录。MMKV 保存全量快照和最多 32 次增量更新。重启时按顺序重放增量，删除、备份及到达容量后继续写入前合并快照。旧版客户端只读快照，降级前请先完成一次备份。若服务端已写入但客户端没有收到交易 ID，单靠固定 `clientSessionId` 无法保证跨服务重启或去重窗口后仍然只写一次。

## 数据与本机诊断

应用侧 MMKV 维护用户偏好，服务侧 Room 的 `SettingModel` 供规则和 AI 读取。启动时 `syncAllToBackend()` 推送可同步项。只改服务侧设置可能在重启后被覆盖。ezBookkeeping 令牌位于独立的 `noBackupFilesDir` 存储，不进入普通偏好同步。

备份 v204 在 `auto.index` 中保存文件清单及 SHA-256，恢复时先校验，仍兼容没有清单的 v203。清单用于发现损坏，不能证明备份来源。数据库经过 SQLite 检查和临时库 Room 迁移后才替换本地库，收到成功响应后再恢复设置。数据库和偏好分两步写入，不能保证跨存储原子恢复。

Room 的 `MIGRATION_21_22` 为 `BillInfoModel` 增加三组索引。

| 索引列 | 对应查询 |
| --- | --- |
| `money, groupId, time` | 相同金额及时间窗口内的查重、转账匹配 |
| `state, groupId` | 待同步列表与计数 |
| `groupId, time` | 主账单的时间范围查询与统计 |

修改索引时同时检查实体、版本、迁移 SQL、迁移注册和新建数据库结构。对相同时间的记录使用稳定的次级排序，检查跨页重复与遗漏。测量查询收益时记录额外磁盘占用及插入、编辑、删除成本。

### 只读检查

先用 `adb devices` 选择目标设备，执行 `adb -s <serial> forward tcp:0 tcp:52045`，记下返回的端口。以下路径均相对 `http://127.0.0.1:<port>`，结束后用 `adb -s <serial> forward --remove tcp:<port>` 移除本次转发。

| 请求 | 用途 | 限制 |
| --- | --- | --- |
| `GET /` | 检查本地服务是否启动 | 不能说明远端账本可用 |
| `GET /bill/sync/count` | 检查待同步主账单数量 | 旧服务可能只支持 `/bill/sync/list`，列表含账单详情 |
| `POST /setting/get?key=ai_vision_recognition` | 检查服务侧视觉开关 | 只读布尔配置，不能据此判断令牌是否有效 |

OCR 和 LSPatch 模式下，补传任务通过 `Db.withLocalBills` 访问本机数据库。Xposed 模式通过本地 HTTP 读取账单。遇到冷启动读取失败时先确认工作模式，不要直接创建另一份数据库。不要把本地服务暴露到公网。

## 构建与验证

以下命令在仓库根目录的 Windows CMD 中执行。准备带 `jlink.exe` 的完整 JDK 21 和包含 Android 36 平台的 SDK。先将示例路径替换为本机实际位置。版本和 ABI 以 [app/build.gradle.kts](../app/build.gradle.kts) 为准。

```bat
set "JAVA_HOME=C:\path\to\jdk-21"
set "ANDROID_HOME=D:\path\to\Android\SDK"
"%JAVA_HOME%\bin\jlink.exe" --version
.\gradlew.bat --version "-Dorg.gradle.java.home=%JAVA_HOME%"
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --console=plain "-Dorg.gradle.java.home=%JAVA_HOME%"
```

首次构建需要获取缺失依赖，缓存齐全时可追加 `--offline`。日常改动可先跑相关测试，再执行完整验证。

```bat
.\gradlew.bat :app:testDebugUnitTest --tests "net.ankio.auto.service.ocr.*"
.\gradlew.bat :app:testDebugUnitTest --tests "net.ankio.auto.adapter.ezbookkeeping.*" --tests "net.ankio.auto.WithdrawalFeeTest"
```

| 验证对象 | 证据 |
| --- | --- |
| 识别分流、裁剪、磁贴、页面签名 | [OCR 测试](../app/src/test/java/net/ankio/auto/service/ocr/) |
| 提现费用、交易映射、补传和 HTTP 响应 | [WithdrawalFeeTest](../app/src/test/java/net/ankio/auto/WithdrawalFeeTest.kt)、[适配器测试](../app/src/test/java/net/ankio/auto/adapter/ezbookkeeping/) |
| 测试与静态检查结果 | `app/build/test-results/testDebugUnitTest/`、`app/build/reports/lint-results-debug.txt` |
| Release 安装包 | `app/build/outputs/apk/release/` 下的 APK |

本分支应用 ID 为 `net.ankio.auto`，最低 API 29。当前无障碍截图入口需要 API 30 或以上。Release 默认打包 `arm64-v8a`，使用本地 debug 签名。覆盖安装前核对设备、签名和备份。确认兼容后可用 `adb -s <serial> install -r "<apk>"`，再用 `adb -s <serial> shell pm path net.ankio.auto` 核对安装路径。签名不一致时不要为通过安装而直接卸载原应用。

提交前先检查 `git status -sb` 和 `git diff --check`，单独查看未跟踪文件。测试使用合成账单和回环服务，避免提交真实截图、个人数据库、凭据或 `_local_sync/` 下的内容。
