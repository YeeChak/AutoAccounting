<p align="center">
  <img src="logo/android-chrome-192x192.png" width="84" height="84" alt="" />
</p>

<h1 align="center">自动记账 AutoAccounting</h1>

<p align="center">付完款，在支付详情页点一下「OCR识别」。核对金额、分类和账户，就能记下这笔账。</p>

<p align="center">
  <a href="https://github.com/YeeChak/AutoAccounting/releases/download/4.0.2-Stable.20261220_2319/AutoAccounting-4.0.2-20261220-arm64-v8a.apk"><strong>下载 APK 4.0.2</strong></a> ·
  <a href="https://github.com/YeeChak/AutoAccounting/releases/latest">发布页</a> ·
  <a href="docs/usage.md">使用手册</a>
</p>

<p align="center"><sub>Android 10+ · ARM64 · 无障碍截图需 11+</sub></p>

<p align="center">
  <a href="docs/screenshots/home.png"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/home-dark.png" /><img width="31%" src="docs/screenshots/home.png" alt="首页显示本月结余、收入、支出和 ezBookkeeping 账本入口" /></picture></a>
  <a href="docs/screenshots/bills.png"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/bills-dark.png" /><img width="31%" src="docs/screenshots/bills.png" alt="账单列表按日期展示午餐、公共交通、零钱提现和工资" /></picture></a>
  <a href="docs/screenshots/analysis.png"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/analysis-dark.png" /><img width="31%" src="docs/screenshots/analysis.png" alt="分析 AI 选择独立配置，使用千问 AI 平台的 OpenAI Responses 接口" /></picture></a>
</p>

<p align="center"><sub>首页 · 账单 · 分析 AI（示例数据）</sub></p>

> [!NOTE]
> 下载后可用 [SHA-256 校验文件](https://github.com/YeeChak/AutoAccounting/releases/download/4.0.2-Stable.20261220_2319/SHA256SUMS.txt) 核对安装包。本分支包名为 `net.ankio.auto`，使用本地 Android Debug 证书签名。同签名版本可覆盖升级。**遇到签名冲突，请先备份并确认数据能恢复，避免直接卸载。**

## 记下第一笔账

用本地 OCR 和规则就能记账，无需 Root、AI 密钥或自建服务器。

1. **设置识别方式。** 初次启动时选择「OCR 模式」，记账应用选「仅自动记账」。按引导开启「自动记账OCR」无障碍服务，允许应用显示悬浮窗。
2. **添加磁贴。** 下拉系统快捷设置，点编辑，把「OCR识别」拖到常用区域。
3. **识别并保存。** 打开单笔支付详情，尽量让金额和实际扣款账户同时显示。点「OCR识别」磁贴，核对信息后点「保存账单」。
4. **查看记录。** 在底部「账单」查看刚保存的记录。点首页的「统计」，可以按时间查看收支、分类和消费规律。

如果要连续记账，可以在「设置 → 交互设置 → OCR」里打开「常驻后台识别」。关闭时，每次截图识别结束，应用都会停用无障碍服务。

## 同步到 ezBookkeeping

在「设置 → 记账设置」里把「记账应用」改为 **ezBookkeeping**，再从首页进入「服务器配置」。填入服务器地址和 API 令牌，点「测试连接」核对用户，再点「同步数据」拉取账户、分类和标签。还没有服务器时，可参考[自托管部署说明](deploy/ezbookkeeping/README.md)。

如果截图只写了「微信支付」，请核对实际扣款的是零钱还是银行卡。在账户列表长按名称可以置顶，拖动右侧手柄可以排序。置顶只影响显示顺序，默认付款账户在「记账设置」里选。

需要单独记录手续费时，开启资产管理和「手续费/优惠管理」，并准备一个「手续费」支出子分类。

| 微信交易 | 远端记录 |
| --- | --- |
| 零钱提现到账 100 元，另收 0.10 元手续费 | 100 元转账和 0.10 元手续费支出 |
| 用零钱给校园卡充值 50 元，免手续费 | 一笔 50 元转账 |

看到「已保存到本机」后就可以继续记账，上传进度在「账单」里看。如果自动同步时连不上服务器，应用会保留本地记录，稍后重试，连续失败时逐步延长间隔。本金已确认入账时，只补传缺少的手续费。若显示「结果待核对」，请先[核对远端记录](docs/usage.md#如何处理回执丢失)，避免重复入账。

想自己决定何时上传，可以开启「手动同步账单」。

除了 ezBookkeeping，还可以选择钱迹、一羽记账、一木记账或小星记账。各应用支持的同步功能有所不同。

## 记账和分析用不同的 AI

在「设置 → AI 助手」里配置**记账 AI**。**分析 AI** 默认跟随记账。你可以让响应快的模型识别日常付款，把月度报告交给另一个模型，平时不用来回切换。

- **只换模型**　进入「分析 AI → 独立配置」，修改模型 ID，点「保存」。也可以从「AI 分析」任务列表顶部进入。
- **更换服务商**　选择平台和接口，填入对应的地址、模型和密钥。支持 OpenAI Chat Completions、OpenAI Responses、Anthropic Messages 和 Gemini。
- **按功能选择**　在「更多功能」里分别设置图片识别、自动分类、账户匹配和规则生成。图片识别需要支持图片输入的模型。

「保存」只更新配置。「测试并保存」会向所选服务发一次简短的文字请求，成功后保存。独立配置有自己的密钥，之后修改记账密钥不会影响分析。[查看配置与恢复跟随的方法](docs/usage.md#为记账和分析选择不同的-ai)

## 数据会发到哪里

AI 和账本同步可以分别开关。只用磁贴时，无需授予通知读取或短信权限。

| 使用方式 | 数据去向 |
| --- | --- |
| 选择「仅自动记账」并关闭 AI | OCR 和规则匹配在手机上完成，账单留在本机。 |
| AI 识别文字、分类或匹配账户 | 对应模型服务可能收到识别文本、账单信息、候选分类或账户名称。 |
| 开启 AI 和「优先用图像识别」 | 点磁贴会优先把截图发给视觉模型。裁剪和缩放后，图中仍可能有其他信息。 |
| 用 AI 生成规则 | 规则生成服务会收到你提供的测试数据。 |
| 生成 AI 分析报告 | 分析服务会收到收支汇总、上期对比和账单样本。 |
| 启用外部账本同步 | 账单按所选同步方式发送到目标应用或服务器。 |

## 使用与排障

点首页状态卡里的「规则」可以检查更新，在「设置 → 规则管理」里可以调整识别规则。记住常用的支付页面后，应用也能自动触发识别。通知、短信、LSPosed 和 LSPatch 等其他方式可按需启用。

- [使用与排障](docs/usage.md) · 识别失败、付款账户缺失、手续费和补传
- [架构与开发](docs/development.md) · OCR 处理流程、模型配置、数据库迁移和构建
- [验证记录与后续计划](docs/roadmap.md) · 已测场景、性能数据和验证范围

## 从源码构建

准备包含 `jlink` 的 JDK 21 和 Android SDK Platform 36，配置好 `JAVA_HOME` 和 `ANDROID_HOME`。

```sh
git clone https://github.com/YeeChak/AutoAccounting.git
cd AutoAccounting
./gradlew :app:testDebugUnitTest :tap:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

Windows 下可将 `./gradlew` 换成 `.\gradlew.bat`。安装包在 `app/build/outputs/apk/release/`。自行构建时使用本机的签名证书，可能无法直接覆盖下载的 APK。

## 来源与许可

本项目基于 [AutoAccountingOrg/AutoAccounting](https://github.com/AutoAccountingOrg/AutoAccounting) 继续开发，遵循 [GNU GPL v3.0](LICENSE)。银行、微信支付和支付宝图标的来源见[图标说明](app/src/main/assets/licenses/account-icons.txt)。

Copyright © 2026 [Ankio](https://www.ankio.net).
