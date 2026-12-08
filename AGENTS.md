# AGENTS.md

面向 AI 编码代理的项目约定。根文件只保留全局通用且反默认 / 易踩坑的约束；领域细节见 `docs/agents/`（动对应领域前先读对应文件）。

**AI HubReader** -- 现代纸墨风 Android AI 资讯聚合与精读客户端（速览今日资讯 → 稍后读 → 内置沉浸精读与克制 AI）。Kotlin + Jetpack Compose + Material3，单模块（`:app`），包名 / namespace / applicationId 均为 `com.peng.ainewshub`。

## 构建与验证

```bash
./gradlew testDebugUnitTest                   # App 单测（改解析器 / 纯逻辑 / 导航序列化必跑）
./gradlew assembleDebug                       # 日常编译验证
./gradlew installDebug                        # 安装到设备
./gradlew assembleRelease                     # 需签名配置，见「安全红线」
scripts/.venv/bin/python -m pytest scripts    # 流水线单测（改 scripts/ 必跑）
```

无仪器测试、无 lint（`app/src` 下为 `main` + `test` + `debug`，`debug` 源集仅放 debug 图标资源）。App 改动后至少跑 `testDebugUnitTest` + `assembleDebug`；`scripts/` 改动后跑 pytest。

## 编码约定（反默认约束）

- **不引入 Retrofit / Gson / Moshi**：网络一律 `OkHttpClient`，JSON 用内置 `org.json`（App 端不做 HTML 抓取，抓取全部由流水线承担）。`OkHttpClient` 统一经 `data/net/HttpClients.kt` 的共享 base 派生（`base` 或 `base.newBuilder()`），不各自 `OkHttpClient.Builder().build()`。
- **不用 Navigation Compose**（见导航篇），**无 DI 框架**：Repository 在 ViewModel / Composable 内直接构造。
- 字号一律 `AppText.xxx`、透明度一律 `AppAlpha.xxx`、圆角一律 `MaterialTheme.shapes` 或 `CircleShape`、颜色只走 `colorScheme` -- 不散落 `.sp`/`.alpha`/hex 字面量（hex 仅两处集中例外：源品牌色 `ui/more/SourceBrandColors.kt`、词云调色板 `ui/trends/CloudWordColors.kt`）。列表排名 / 统计 / 章节条 / 骨架屏统一复用 `ui/components/` 现有组件，不新建私有拷贝。
- **UI 文案一律走 string 资源，不写硬编码字面量**，新 feature 必须同步 `values/`（中文全集）+ `values-en/` 双语；语言切换机制与共用词条约定见 i18n 篇。
- 协程 + Flow：`StateFlow` 驱动 UI，`collectAsStateWithLifecycle` 订阅；网络在 Repository 内切 `Dispatchers.IO`；并发去重用 `Mutex.withLock`。
- release 开启 R8 + shrinkResources；数据层**无**整包 keep（`app/proguard-rules.pro` 仅 `@Parcelize` 数据类限定保留），新增依赖反射 / 序列化的类时必须同步补 keep 规则。

## 深入文档（动对应领域前先读）

| 任务领域 | 文档 | 内含关键强约束 |
|---|---|---|
| 产品定位 / 需求评审 / 防偏航 | [docs/product-positioning.md](docs/product-positioning.md) | 三大核心支柱（自定义源 / Web 精读与克制 AI / 稍后读）、明确不做什么清单、新需求准入三问 |
| 导航 / 新增二级页 / WebView / 深链 | [docs/agents/navigation.md](docs/agents/navigation.md) | 新页三处同步、列表状态上提、`openUrl` 唯一入口、二级页统一 PUSH 转场 |
| 文案 / 双语资源 / 语言切换 | [docs/agents/i18n.md](docs/agents/i18n.md) | 双语同步、`AppLocale.kt` 单点机制、流水线内容恒中文 |
| 数据源 / Repository | [docs/agents/data-layer.md](docs/agents/data-layer.md) | 恒定归档、归档禁 raw 直链（WAF）、批次表经数据仓库 `app_config.json` 远程覆盖、`SourceKeys.kt` 唯一真相源 |
| DataStore / Room / 缓存 | [docs/agents/persistence.md](docs/agents/persistence.md) | prefs 键清单、favorites 表迁移与清理红线 |
| 单元测试（App / 流水线） | [docs/agents/testing.md](docs/agents/testing.md) | 必测层清单、fixture 存放与裁剪、object 单例重置、pytest 约定 |
| `scripts/` 流水线 / CI/CD | [docs/agents/pipeline.md](docs/agents/pipeline.md) | 4 个必需环境变量、失败继承语义、日期统一北京时间 |

## 提交规范

- **Conventional Commits 风格**：`type(scope): subject`，type 用 `feat`/`fix`/`refactor`/`docs`/`chore` 等，scope 可选（如 `feat(build):`、`refactor(settings):`）。
- **commit message 一律用英文**（subject + body 都用英文）。

## 安全红线

- **签名密钥绝不入库**：`*.jks`、`*.keystore`、`keystore.properties` 均已 gitignore；本地 release 需自行放 `keystore.properties` + `app/release.jks`，CI 从 secrets 还原。
- **`GITCODE_TOKEN` 与流水线 AI 配置仅经环境变量注入**，代码里不得硬编码任何 key。
- `network_security_config.xml` 全域名禁明文流量、仅系统 CA -- 不要为调试放开 cleartext。
- AI / 翻译 key 由用户自填、存 App 私有目录（DataStore），不进 APK、不进日志、不上报。

## 维护

改动导航机制、数据源模式、流水线行为时，同步更新 `docs/agents/` 对应文件与相关代码文档注释；领域细节不要回填到根文件，保持根文件精简。
