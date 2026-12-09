# AI HubReader

> **简体中文** | [English](README.md)

> 一款现代纸墨风 Android AI 资讯聚合与精读客户端 -- 速览今日资讯、随手存入稍后读、内置沉浸精读与克制 AI 辅助消化，零账号、零遥测。

[![Build](https://github.com/burgessjp/AI-News-Hub/actions/workflows/build.yml/badge.svg)](https://github.com/burgessjp/AI-News-Hub/actions/workflows/build.yml)
[![Release](https://github.com/burgessjp/AI-News-Hub/actions/workflows/release.yml/badge.svg)](https://github.com/burgessjp/AI-News-Hub/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF.svg)](https://kotlinlang.org)
[![minSdk](https://img.shields.io/badge/minSDK-24%20(Android%207.0)-green.svg)](https://developer.android.com/about/versions/nougat)
[![Platform](https://img.shields.io/badge/Platform-Android-3DDC84.svg)](https://www.android.com)

![AI HubReader 视觉主图](docs/promo/readme_hero.webp)

## 下载

[![Release](https://img.shields.io/github/v/release/burgessjp/AI-News-Hub?label=最新版本)](https://github.com/burgessjp/AI-News-Hub/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/burgessjp/AI-News-Hub/total?label=APK%20下载量)](https://github.com/burgessjp/AI-News-Hub/releases/latest)

从 [Releases](https://github.com/burgessjp/AI-News-Hub/releases/latest) 页面下载最新 APK。

## 核心理念与为什么用它

AI HubReader 是一款面向个人自用（开发者视角）的 Android 资讯聚合与精读客户端，围绕一条低噪音闭环设计：**「速览今日资讯 → 随手存入稍后读 → 内置沉浸精读与克制 AI 辅助消化」**。

- **现代纸墨风，克制留白** -- 单根页「今天」+ 单栈导航，全 App 锁定衬线纸墨排印风格；高频能力通过长按、划词、滚动隐现与轻提示自然触达，不靠堆按钮或常驻悬浮球刷存在感。
- **流水线驱动，打开即看** -- 配套模块化数据流水线每天预生成 8 个高质量源的中文摘要、跨源「今日重点 Top 10」、热词趋势与 AI 周刊，打开即看、零等待；支持按需部署和定制私有数据流水线。
- **内置沉浸精读与克制的 AI** -- 全 App 链接在内置 WebView 打开，不跳外部浏览器；集成阅读模式、按域名自动进入、14 天正文缓存与断点续读。SSE 流式网页总结、原位双语翻译（保留代码块/表格/图片、超长按需续译）与划词「AI 解释」平时隐形，需要时随手可用、用完即走；由用户自填 DeepSeek API Key 驱动，仅存应用私有目录。
- **稍后读与收藏严格分层** -- **稍后读**是「此刻没空看、读完就清理」的消耗型待读队列；**收藏**是带单层分组与扁平 `#标签` 的沉淀型永久书签；生成过的**网页 AI 总结**自动本地落库，随时复看。
- **零账号、零遥测、零打扰** -- 无登录注册与社交社区，不接入第三方统计/崩溃上报 SDK，不做后台常驻保活与推送打扰。

> 完整的产品定位、三大核心支柱与「明确不做什么」红线见 [`docs/product-positioning.md`](docs/product-positioning.md)。

---

## 📖 简介

**AI HubReader** 聚合了 8 个高质量 AI 信息源 -- HackerNews、GitHub Trending、HuggingFace Papers、Product Hunt、stormzhang AI 资讯、The Rundown AI、OpenAI × Anthropic 动态与 AIHot 精选 -- 并结合内置精读 WebView、独立稍后读队列、分组标签收藏与克制的 AI 辅助消化能力，让你在一个应用内顺滑完成每日 AI 资讯的速览、沉淀与精读。

- 技术栈：Kotlin + Jetpack Compose + Material 3
- 单模块工程，包名 `com.peng.ainewshub`
- 目标 Android 7.0（API 24）及以上

---

## ✨ 核心功能

![AI HubReader 核心界面一览](docs/promo/readme_gallery.webp)

### 单根页：今天

**今天**是唯一的根页，一份现代杂志风日报。左对齐报头展示字标与刊期副标题（日期 · 数据截至），右侧为**搜索**、**稍后读**（有待读时带未读圆点）与**更多**图标入口。报头之下依次是可折叠的 AI 每日综述卡、AI 判定的 **Breaking** 突发头条独立 Hero 卡，以及其余「今日重点 Top 10」分组卡 -- 均由流水线预生成。往下是 8 个归档源的横向滑动 AI 摘要预览组，附「全部 8 源」入口直达信息源聚合页、每源「查看全部」全量摘要弹层，以及未查看源的「新内容」提示点；长按任意信息流条目可快速加入稍后读。底部是 **AI 周刊** 杂志横幅卡（仅最新一期就绪时展示）。下滑超过一屏后，右下角淡入回到顶部悬浮按钮。点击任意条目即可在内置 WebView 中直达原文，打开即看。

**搜索页**（由报头右侧搜索图标经共享容器转场进入的二级页）：打开先看到热词榜前八 -- 点一个词直接搜，「完整榜单」进入热词页；下面是搜索历史。**热词页**（也可从更多页进入）：跨源热词排行榜 -- 流水线对近 14 天快照做词频统计、每批至多一次 AI 精修（失败零降级回退统计榜）：窗口命中数、迷你趋势曲线、涨跌与排名变化标记；点击词条展开代表文章与「查看全部命中」；词云与按日期回看的历史热词也在此页。

「今天」页支持**下拉刷新**，绕过归档缓存立即拉取流水线最新批次。

### 内置 WebView 精读与克制的 AI

全 App 链接统一在应用内打开，不跳外部浏览器，让英文技术博客、论文与长文的阅读过程顺滑无干扰：

- **阅读器基座、离线缓存与防删快照**：注入 Mozilla Readability 提取正文，配合纸墨双主题排版；支持按域名自动进入阅读模式；普通浏览正文磁盘缓存 14 天（`ReaderArticleCache`），收藏与稍后读文章同步持久化阅读快照至 Room（`article_snapshots`，列表展示「快照」标记，原文 404 或断网时错误页支持一键「打开本地快照」，取消收藏且移出稍后读后即时清理防膨胀）
- **无干扰阅读与自动续读**：顶底栏随滚动自动隐现，顶部留静默进度细线；长文自动记录真实滚动进度，重开处于 8%–92% 区间时自动回到上次位置（浏览历史与稍后读同步展示进度）
- **SSE 流式 AI 网页总结**（运行时，用户自配 Key）：流式输出并支持实时展开/折叠思考过程，完成后结构化落库 Room（`article_summaries`），支持生成分享洞察卡片
- **原位双语翻译**（运行时，用户自配 Key）：保留图片、代码块与表格，支持双语 / 仅译文 / 原文三态切换；超过 12,000 字符上限时通过悬浮条「继续翻译」按需续译，既不烧 Token 也不静默截断
- **划词「AI 解释」与摘录卡片**：寄生在系统划词菜单中，自动带上所在段落上下文流式解读术语与长难句；同时支持划词生成摘录分享卡与系统级选中文本「译」入口
- **完整网页体验**：图片灯箱、底栏星标收藏（附轻提示一键归类）、顶栏更多菜单加入稍后读、网页下载、HTML5 视频全屏、长按图片/链接操作、自动跟随暗色主题与系统字号

### 稍后读、收藏与个人阅读库

- **稍后读（消耗型待读队列）**：与收藏严格分层，只承接「此刻没空看、读完就清理」的待消化文章
  - **多入口随手收集**：系统外部分享（`ACTION_SEND`）、可选开启的前台剪贴板链接检测、列表手动粘贴（纯 URL 后台自动补抓标题）、桌面快捷方式、今天页报头直达、信息流卡片长按入队与 WebView 更多菜单
  - **清晰整理**：默认按**今天 / 昨天 / 近 7 天 / 更早**四档时间分组（全在同一分组时自动隐藏分组头），展示未读圆点与阅读进度百分比；已有本地 AI 总结的文章行尾显示 `✦` 按钮，直接弹层复看无需重开网页
  - **顺滑消化闭环**：一键「标为已读并移出」（带撤销）或「转入收藏」；在 WebView 读到进度 ≥ 90% 退出时，弹出一次性轻提示「已读完，移出稍后读？」，防误判不静默删除
- **收藏（沉淀型永久书签）**：WebView 底栏星标收藏；支持**单层分组 + 扁平 `#标签`**轻量归类（统一收口在底部弹层），以及分组 + 标签 + 关键词全库联合筛选
- **AI 总结历史**：所有生成过的网页 AI 总结持久化于本地 Room，可在专属列表直接弹层复看、复制或跳转原文
- **本地备份与导出**：在设置页按模块导出稍后读、收藏（含分组与标签）和 AI 总结 -- 支持无损 JSON 备份（含增量合并恢复，支持本地保存与系统分享）及结构化 Markdown 归档（适合导入 Obsidian / Notion 等笔记库），严格排除 API 密钥与缓存
- **桌面快捷方式**：长按应用图标直达稍后读、收藏与 AI 总结，文案自动跟随应用内语言切换

### 流水线预生成 AI 读物

- **AI 中文摘要**：每个归档源的当日要点，打开即看
- **今日重点 Top 10**：跨源综合分析，突发条目带 Breaking 标记，并基于最终 Top 10 二次生成对齐的每日综述
- **AI 周刊**：杂志式周度读物，一期 = 上周（周一至周日，北京时间），含 AI 总综述、主题板块短评与精选条目，支持「往期」弹层换刊
- **用量统计**：运行时 AI 按「模型 × 月」聚合 token（含低谷明细）并估算费用

### 信息源（更多 → 信息源）

8 个信息源磁贴，支持长按拖拽自定义顺序，每个源均有专属二级页：

- **HackerNews** -- Top Stories 热门榜 + 评论树展开（评论实时拉自 Firebase API）
- **GitHub Trending** -- 仓库语言 / 时间窗口筛选
- **OpenAI × Anthropic** -- 两家头部 AI 公司的官方动态聚合
- **HuggingFace Papers** -- 论文热度榜
- **Product Hunt** -- 当日产品榜（仅归档模式）
- **The Rundown AI**、**stormzhang AI 资讯** -- 英文 / 中文 AI Newsletter
- **AIHot 精选** -- 归档自 `aihot.news` 的 AI 精选条目

8 个信息源列表全部恒定读取配套数据流水线生成的归档快照（仅 HackerNews 评论实时拉自 Firebase API）。

### 更多

由「今天」报头右侧更多图标进入，按**内容探索**（信息源 / 热词趋势 / AI 周刊 / 历史日报）、**我的**（稍后读 / 收藏 / AI 总结 / 浏览历史）与**偏好**（AI 服务 / 设置 / 关于）三组收纳：

- **本地搜索**：独立搜索页（今天页报头搜索图标进入），查设备内 Room 索引 -- 联网浏览 8 个源时自动建立，可搜标题与摘要；已读条目弱化，点击直达原文；热词「查看全部命中」与词云词条点击会直接带词搜索
- **已读状态与断网兜底**：打开过的条目在各列表自动弱化（删除对应浏览历史即可恢复未读）；归档数据落盘缓存，断网冷启动仍可查看最近拉取的内容
- **App 内检查更新与直装**（关于页）：对查 GitHub Releases，「发现新版本」底部弹层内下载 APK（支持实时进度与取消），完成后拉起系统安装器，失败时回退 Release 页
- **接收外部分享链接**：在其他应用（浏览器、聊天软件等）通过系统分享菜单将网页链接或包含链接的文本分享到本应用 -- 弹出确认框展示域名与完整 URL，可直接**打开网页**或**加入稍后读**
- **主题与多语言**：全 App 锁定衬线「纸墨」排印风格，支持暗色模式、字号档位以及简体中文 / English 应用内切换

---

## 🛠 从源码构建

### 环境要求

- JDK 17
- Android Studio（任何支持 AGP 8.7.3 的近期版本）或仅命令行 Gradle
- Android SDK Platform 35、Build-Tools 35.x

### Debug 构建

```bash
git clone <本仓库地址>
cd AI-News-Hub
cp local.properties.example local.properties   # 按需修改 SDK 路径（若没有示例文件，手动指定 sdk.dir）
./gradlew assembleDebug                        # 产物：app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug                         # 直装到已连接的设备/模拟器
```

### Release 构建

Release 构建需要本地签名材料（**绝不入库**）：

1. 在工程根放一个 `keystore.properties`：

   ```properties
   storeFile=app/release.jks
   storePassword=***
   keyAlias=***
   keyPassword=***
   ```

2. 把对应的 `release.jks` 放到 `app/` 下。

3. 执行：

   ```bash
   ./gradlew assembleRelease
   # 产物：app/build/outputs/apk/release/app-release.apk
   ```

CI（GitHub Actions）从仓库 secrets 还原 keystore，打 `v*` tag 自动出 Release。

---

## 🔑 配置 AI 服务

AI HubReader 的运行时 AI 能力（流式网页总结、原位双语翻译、划词 AI 解释、系统选中翻译）**不内置任何 key**，由用户在应用内填入（摘要、今日重点、AI 周刊等预生成内容无需 key，打开即看）：

打开 App → **更多 → AI 服务**，填入你的 **DeepSeek API Key**（当前内置使用 `deepseek-flash`），按需开启翻译与网页总结选项 → 保存。

- Key 仅存于应用私有目录（DataStore），不上报、不进日志。
- 按「模型 × 月」聚合的 token 用量（含低谷明细）与费用估算可在「AI 服务」页查看。

---

## 📰 数据来源

| 类别 | 来源 | 说明 |
|------|------|------|
| 第三方 · 归档 | 配套数据流水线 | 每天北京时间 07:30 单批抓取全部 8 个源（CI cron `30 23 * * *` UTC）+ AI 总结 + 推送到 [gitcode 数据仓库](https://gitcode.com/peng1818/AI-News-Hub-Data) |
| 第三方 · 实时（局部） | HackerNews 评论 | 应用内实时拉自 Firebase API；8 个源列表一律读归档快照 |
| 运行时 AI（用户自配 key） | 用户填入 DeepSeek Key | 流式 AI 网页总结、原位双语翻译、划词 AI 解释、系统选中翻译 |

数据仓库格式详见 [`docs/news-hub-data-usage.md`](docs/news-hub-data-usage.md)。

---

## 🗂 项目结构概览

```
app/                       唯一 Android 模块
  src/main/java/com/peng/ainewshub/
    MainActivity.kt        Activity 壳（接收 ACTION_SEND 外部分享链接与桌面快捷方式）；自实现单栈导航在 ui/nav/
    data/                  Repository、数据模型、Room（浏览历史 / 稍后读 / 收藏及分组标签 / AI 总结 / 阅读快照 / 本地搜索）、DataStore、归档数据源
    ui/                    ViewModel + Compose Screen，按功能分包
      nav/                 自实现单栈导航（页面路由 / 状态机 / 桌面快捷方式 / 应用壳）
      overview/            「今天」日报：综述 Hero + Breaking 卡片 + Top 10 + 横向分源摘要预览
      summary/             摘要富文本渲染
      trends/              热词页 + 词云 + 历史热词
      weekly/              AI 周刊杂志页
      items/               各信息源详情页 + 本地搜索 + 稍后读 + 收藏（分组与标签）+ AI 总结 + 浏览历史
      more/                更多页 / 信息源 / 历史日报 / 设置 / AI 服务 / 关于 / 应用内更新日志
      webview/             内置 WebView + 阅读模式 + 14 天正文缓存 + 流式 AI 总结 + 原位翻译 + 划词 AI 解释
      translate/           系统选中翻译入口
      i18n/                应用内语言切换
      components/          复用组件（卡片、徽章、骨架屏、SectionHeader）
      theme/               Material 3 双层主题（规范 + 语义）
      anim/                转场动画规范
  src/main/assets/readability.js   WebView 阅读模式正文提取
scripts/                   Python 数据流水线（scripts/sources/ 模块化各源抓取）+ 图标生成
docs/
  product-positioning.md   产品定位、三大核心支柱与防偏航红线
  news-hub-data-usage.md   数据仓库格式与消费方式
  agents/                  各领域工程约束文档
.github/workflows/         CI（构建）/ 发布 / 数据流水线
gradle/libs.versions.toml  所有依赖版本集中
```

> 想深入了解架构、约定、数据流水线的每个脚本？看 [`AGENTS.md`](AGENTS.md)。

---

## 🤖 数据流水线（可选）

如果你需要自己跑数据流水线（例如部署私有数据源）：

```bash
pip install -r scripts/requirements.txt

export AI_NEWS_HUB_AI_BASE_URL=...
export AI_NEWS_HUB_AI_MODEL=...
export AI_NEWS_HUB_AI_API_KEY=...
export GITCODE_TOKEN=...
export PRODUCT_HUNT_KEY=...                          # 可选，缺失则该源跳过

bash scripts/pipeline.sh
```

流水线编排入口是 `scripts/pipeline.sh`，缺任一硬依赖环境变量会直接退出。单源失败不影响其他源，`index.json` 的 latest 指针从上一次成功快照继承，客户端永远拿到有效数据。

---

## 🧰 技术栈

| 组件 | 版本 |
|------|------|
| Kotlin | 2.0.21 |
| Jetpack Compose | BOM 2024.12.01 |
| Material 3 | — |
| AGP | 8.7.3 |
| OkHttp | 4.12.0 |
| Coil | 2.7.0 |
| Room | 2.6.1 |
| DataStore | 1.1.1 |
| KSP | 2.0.21-1.0.28 |
| minSdk | 24 (Android 7.0) |
| targetSdk / compileSdk | 35 |

不引入 Retrofit / Gson / Moshi，网络统一走 `OkHttp`，JSON 用内置 `org.json`，HTML 抓取全部由 Python 流水线承担，App 端不做。

---

## ⚠️ 已知限制

- **Product Hunt 仅归档** -- Developer Token 是服务端 secret 不进 APK，恒定读取流水线归档快照。
- **运行时 AI 依赖用户自配 DeepSeek Key** -- 未配置 API Key 时，流式网页总结、原位翻译、划词 AI 解释与系统选中翻译不可用（摘要、今日重点、AI 周刊等预生成内容不受影响）。
- **源列表仅归档模式** -- 各信息源列表均读取配套流水线的归档快照（网络异常或限频时回退本地磁盘缓存，否则展示 Error 态）；仅 HackerNews 评论实时拉取。

---

## 📜 开源依赖致谢

本项目基于以下优秀的开源组件构建：

### 核心资源

| 库 / 资源 | 用途 | License |
|---|---|---|
| [Mozilla Readability](https://github.com/mozilla/readability) | WebView 阅读模式正文提取 | Apache-2.0 |

### AndroidX / Jetpack

| 库 | 用途 | License |
|---|---|---|
| [Jetpack Compose](https://developer.android.com/jetpack/compose) + [Material 3](https://m3.material.io/) | 声明式 UI 框架与设计系统 | Apache-2.0 |
| [Activity-Compose](https://developer.android.com/jetpack/androidx/releases/activity) | Compose 集成（含预测返回手势） | Apache-2.0 |
| [Lifecycle](https://developer.android.com/jetpack/androidx/releases/lifecycle) + [ViewModel](https://developer.android.com/topic/libraries/architecture/viewmodel) | 生命周期与状态管理 | Apache-2.0 |
| [DataStore](https://developer.android.com/topic/libraries/architecture/datastore) | 偏好持久化 | Apache-2.0 |
| [Room](https://developer.android.com/jetpack/androidx/releases/room) | SQLite 抽象层（浏览历史、稍后读、收藏及分组标签、AI 总结、阅读快照、本地搜索索引） | Apache-2.0 |
| [WebKit](https://developer.android.com/jetpack/androidx/releases/webkit) | 内置 WebView 能力增强 | Apache-2.0 |
| [Core KTX](https://developer.android.com/kotlin/ktx/extensions) | Kotlin 扩展 | Apache-2.0 |

### 网络与媒体

| 库 | 用途 | License |
|---|---|---|
| [OkHttp](https://square.github.io/okhttp/) | HTTP 客户端 | Apache-2.0 |
| [Coil](https://coil-kt.github.io/coil/) | 图片加载 | Apache-2.0 |

### 交互

| 库 | 用途 | License |
|---|---|---|
| [reorderable](https://github.com/aclassen/ComposeReorderable) | 信息源磁贴长按拖拽排序 | Apache-2.0 |

### 构建工具链

| 库 | 用途 | License |
|---|---|---|
| [Android Gradle Plugin](https://developer.android.com/build) (AGP) | Android 构建 | Apache-2.0 |
| [Kotlin](https://kotlinlang.org) + [Compose Compiler Plugin](https://android.googlesource.com/platform/external/kotlin-native/) | 语言与 Compose 编译 | Apache-2.0 |
| [KSP](https://github.com/google/ksp) | Kotlin Symbol Processing（Room 注解处理） | Apache-2.0 |

> 上述 License 信息基于各项目官方声明。本项目自身遵循 [MIT License](LICENSE) 发布。

---

## 🤝 贡献

欢迎提 Issue 和 Pull Request。请先阅读 [贡献指南](CONTRIBUTING.md) 和 [行为准则](CODE_OF_CONDUCT.md)。

版本历史见 [CHANGELOG.md](CHANGELOG.md)。

---

## 📄 许可

本项目基于 [MIT License](LICENSE) 开源，欢迎自由使用、修改与分发（包括商用），只需保留版权与许可声明。

> 数据源（HackerNews / GitHub / Product Hunt 等）的内容版权归各源所有。本项目仅做客户端聚合展示，不存储或再分发原始内容。二次开发或部署私有数据流水线时，请遵守各信息源的访问频率限制与服务条款。
