# MyTool（原生 Kotlin + Jetpack Compose + Mochi Compose）

`cn.coppea.mytool` — 自用 Android 工具集原生重构版，基于 [Mochi Compose](https://github.com/feice11/mochi-compose) `0.7.0`。

## 架构原则

- **首页零网络请求**：首页仅渲染本地注册表 `FeatureRegistry` 中的工具卡片（支持 `MochiEditableGrid` 长按拖拽排序），底部展示同源构建版本号。
- **按功能纵向切片**：每个工具独立位于 `feature/<name>/` 包，自报功能页、独立设置页与「使用边界」说明。
- **凭据强隔离、绝不降级明文**：基于原生 Android Keystore (`AES/GCM/NoPadding`) 按 `featureId` 隔离命名空间；Keystore 不可用时抛 `SecureStorageUnavailable`，密文损坏抛 `StoreCorrupt`，多字段写入走 `writeAtomic` 回滚。
- **仓库零硬编码密钥/域名**：`LeakGuardTest` 在每次 CI 单测中扫描 `src/main`，禁止内置私有域名或 Token 前缀。
- **禁用系统备份**：`allowBackup="false"` 与空备份提取规则，防止密文随云备份/迁移外泄。

## 签名 Secrets 配置（生成 Release APK 前必需）

仓库 CI 采用「先验单测与 Debug 编译，再校验签名 Secrets 出 Release 包」策略。

请在 GitHub 仓库 `Settings → Secrets and variables → Actions` 配置以下 4 个 Secrets：

| Secret 名称 | 说明 |
|---|---|
| `KEYSTORE_BASE64` | 签名 `.jks` 文件的 Base64 编码字符串 |
| `KEYSTORE_PASSWORD` | Keystore 密码 |
| `KEY_ALIAS` | Key 别名 |
| `KEY_PASSWORD` | Key 密码 |

配置完成后重新运行 `Build Android APK` workflow（或推送新 commit），即可自动签发签名 Release APK、生成 `update.json` 并发布到 Releases。

## 迁移路线图

- [x] **阶段 0**：Gradle 9 / AGP 9 / Kotlin 2.3 + Mochi Compose `0.7.0` 底座、新液态玻璃桌面图标、可排序/调宽首页 Bento 宫格、纯 iOS 外观（`MochiIosTheme`）+ 液态玻璃、Keystore 加密存储、JVM 单测与签名 CI
- [x] **阶段 1**：短链（`EO-ShortURL` API、左滑删除、搜索、粘贴即生成、Keystore 配置隔离）+ 订阅转换（纯离线 `vless` / `ss` → mihomo 单行 JSON YAML、`MochiLogView` 输出与参数漂移诊断）
- [x] **阶段 2**：订阅管理（`EO-Subscriptions` schema 6、`rev` 乐观锁、深色净额概览卡、分类筛选、`MochiDateField` 日历选择、`MochiColorWell` 配色、`MochiStepper` 周期步进、只读详情 `MochiSheet`、系统日历写入）
- [ ] **阶段 3**：图传（PhotoPicker、WebP 压缩、灯箱）+ 邮件追踪
- [ ] **阶段 4**：B 站总结（`ACTION_SEND` + SSE + Markdown）+ Gist（Sora Editor）+ 应用内更新（`DownloadManager`）
