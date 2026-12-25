# MyTool（原生 Kotlin + Jetpack Compose + Mochi Compose）

`cn.coppea.mytool` — 自用 Android 工具集原生重构版，基于 [Mochi Compose](https://github.com/feice11/mochi-compose) `0.7.0`。

## 架构原则

- **首页极简零打扰**：首页仅渲染本地注册表 `FeatureRegistry` 中的工具卡片（支持 `MochiEditableGrid` 长按拖拽排序与调宽），底部展示同源构建版本号；开启「启动时自动检查并下载」时冷启动匿名检查公开仓库最新版本（Token 可选，仅用于提升 GitHub API 限流额度）。
- **按功能纵向切片**：每个工具独立位于 `feature/<name>/` 包，自报功能页与独立设置页；顶栏并排多操作统一采用 Mochi 0.7.0 融合玻璃 `MochiBarGroup`。
- **凭据强隔离、绝不降级明文**：基于原生 Android Keystore (`AES/GCM/NoPadding`) 按 `featureId` 隔离命名空间；Keystore 不可用时抛 `SecureStorageUnavailable`，密文损坏抛 `StoreCorrupt`，多字段写入走 `writeAtomic` 回滚。
- **仓库零硬编码密钥/域名**：`LeakGuardTest` 在每次 CI 单测中扫描 `src/main`，禁止内置 Token 前缀与私钥头（可通过环境变量 `MYTOOL_LEAK_GUARD_EXTRA` 传入逗号分隔的额外敏感词）。
- **禁用系统备份 & 零安装权限**：`allowBackup="false"` 与空备份提取规则；应用内更新仅委托系统 `DownloadManager` 下载至公共 `DIRECTORY_DOWNLOADS`，不申请 `REQUEST_INSTALL_PACKAGES` / `WRITE_EXTERNAL_STORAGE` / `FileProvider`。
- **默认开启 R8 完整混淆、优化与资源裁剪**：Release 构建默认 `-PreleaseMinify=true`（使用 `proguard-android-optimize.txt`，保留 `SourceFile`/`LineNumberTable` 并重命名源文件属性以配合 `mapping.txt` 还原堆栈），并启用 `localeFilters` 与元数据裁剪；需要调试未裁剪包时可在 Actions 手动触发并关闭 `minify`。

## 本地构建说明

本项目为自用仓库，未提交 `gradlew` / `gradlew.bat` Wrapper 脚本；如需在本地构建或运行单测，请提前安装 **JDK 21** 与 **Gradle 9.3.0**（例如执行 `gradle testReleaseUnitTest`）。

## 签名 Secrets 配置（生成 Release APK 前必需）

请在 GitHub 仓库 `Settings → Secrets and variables → Actions` 配置以下 4 个 Secrets：

| Secret 名称 | 说明 |
|---|---|
| `KEYSTORE_BASE64` | 签名 `.jks` 文件的 Base64 编码字符串 |
| `KEYSTORE_PASSWORD` | Keystore 密码 |
| `KEY_ALIAS` | Key 别名 |
| `KEY_PASSWORD` | Key 密码 |

推送至 `main` 后会自动禁用 Debug 变体，单次运行 `testReleaseUnitTest` 与 R8 完整混淆/优化/裁剪签名 Release 打包，发布 `mytool-V*.apk` 到 Releases（元数据内嵌于 Release 正文，自动保留最近 10 个版本），并将 `mapping.txt` 上传为 Actions Artifact（保留 30 天）。PR 会自动启用 Gradle Configuration Cache 并执行 `testReleaseUnitTest` 与 `lintRelease`。

## 迁移路线图

- [x] **阶段 0**：Gradle 9 / AGP 9 / Kotlin 2.3 + Mochi Compose `0.7.0` 底座、液态玻璃桌面图标、可排序/调宽首页 Bento 宫格、纯 iOS 外观（`MochiIosTheme`）+ 液态玻璃、Keystore 加密存储、JVM 单测与签名 CI
- [x] **阶段 1**：短链（`EO-ShortURL` API、左滑删除、搜索、粘贴即生成、Keystore 配置隔离）+ 订阅转换（纯离线 `vless` / `ss` → mihomo 单行 JSON YAML、`MochiLogView` 输出与参数漂移诊断）
- [x] **阶段 2**：订阅管理（`EO-Subscriptions` schema 6、`rev` 乐观锁、净额概览卡、分类筛选、`MochiDateField` 日历选择、`MochiColorWell` 配色、`MochiStepper` 周期步进、只读详情 `MochiSheet`、系统日历写入）
- [x] **阶段 3**：图传（PhotoPicker、原尺寸 WebP 压缩、仓库同步、`MochiLightbox` 灯箱）+ 邮件追踪（`EO-MailTracker` V2、追踪看板、详情抽屉与像素代码生成）
- [x] **阶段 4**：B 站总结（`ACTION_SEND` 分享直达 + SSE 流式阶段 + 原生 Markdown 阅读器）+ Gist（`api.github.com` 直连 + Mihomo 行级无损可视化/Sora Editor `0.24.6` 双模编辑）+ 应用内更新（点击版本号直查 + `DownloadManager` 零权限下载）
- [x] **收尾**：全量 Mochi 0.7.0 `MochiBarGroup` 顶栏统一、编译警告清零、移除占位死代码、默认开启 R8 混淆与资源压缩
