# Android 真机性能基准

在已授权 USB 调试的手机上，以独立 shell 进程加载本地 Release APK。只使用合成图、临时 SQLite 和绑定到 `127.0.0.1` 随机端口的测试服务。无需覆盖安装、登录账本、读取屏幕或开启无障碍服务。仅使用自行构建且可信的 APK，测试程序会以 shell 身份加载它的代码。

## 复跑

在仓库根目录操作。准备好完整 JDK 21、Android SDK 36 和 Build Tools 36.0.0，设置 `JAVA_HOME`、`ANDROID_HOME`，确保 `adb` 和 `uv` 在 PATH 中。先按[开发指南](../../docs/development.md)构建 Release，脚本需要对应 Kotlin 类文件和 Room 生成的建表语句。

```bat
adb devices
uv run --offline --no-project python tools/perf/run.py --serial <serial> --output app/build/current.json
```

默认每项预热 3 次，测 30 次。输入与 APK 摘要、设备、系统、网络条件、原始毫秒值以及统计结果写入指定 JSON。每次使用独立临时目录，退出时清理。未通过断言、中断或缺少样本时本轮失败，不将部分样本计入成功结果。测试没有常驻进程或应用运行时依赖。

## 磁贴等待策略

```bat
uv run --offline --no-project python tools/perf/run.py --serial <serial> --tile-wait --output app/build/tile-wait.json
```

使用本机构建 Release 的 Gradle 依赖缓存。每轮同时运行五组协程，用实际系统时钟和 APK 内的等待逻辑，分别模拟进入等待前已耗时 0、150、350、850 毫秒，以及已耗时 350 毫秒但两次窗口信号不同的场景。统计值仅含进入等待后的耗时。此模式不拉下通知栏、不截图、不访问账本，也不测量 RSS。窗口信号为模拟值，不能据此判断具体系统上提前路径的命中率。

## 比较两版

保留旧版 APK 在 `app/build/bench-original.apk`，再构建新版。两版需要兼容的类签名和相同的 Room 表结构。保持设备电量、温度和负载接近，交替测试，避免把预热差异当成优化。

```bat
uv run --offline --no-project python tools/perf/run.py --serial <serial> --apk app/build/bench-original.apk --output app/build/old1.json
uv run --offline --no-project python tools/perf/run.py --serial <serial> --output app/build/new1.json
uv run --offline --no-project python -B tools/perf/compare.py --before app/build/old1.json --after app/build/new1.json
```

两组参数均可接多个 JSON 文件。比较工具校验设备、输入、代码和同组 APK 摘要，合并原始样本后计算中位数和最邻近秩 P95。峰值 RSS 来自独立进程整个运行周期的 `VmHWM`，包括图形缓冲、数据库和类加载。

## 测量边界

- `local_prepare` 和 `vision_prepare` 从合成硬件位图复制开始，调用 APK 内的 `ocrFrame`，按应用相同矩阵裁剪缩放。视觉路径另计 JPEG 质量 60 和 Base64。先校验与分步裁剪缩放的像素和 JPEG 一致。不含系统截图、模型、磁贴和界面。
- `count`、`duplicate`、`page` 对同一份 5000 条合成数据应用 21→22 的三条索引，逐次校验计数或 ID 序列。写入另建两库，记录初始文件大小，每次在一个事务内增加 100 条。未模拟 Room 调度、真实数据库分布或 WAL 配置。
- `restore` 包括首次解析与查找。`append` 从 100 或 2000 条开始，逐次新增并生成完整 JSON。`restore_append` 每次重新解析后新增。额外校验满额淘汰、重载和身份隔离。
- `save_ok` 和 `save_503_retry` 从插入临时 SQLite 开始，调用 APK 内的 HTTP 客户端，校验返回 ID，更新满容量关联表、生成 JSON 并更新本地状态。503 在测试中立即重试。此项不含点击、WorkManager 等待、MMKV 落盘、TLS、真实网络或远端数据库。不能据此推算线上总耗时或耗电。
