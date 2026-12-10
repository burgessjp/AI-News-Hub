# AI-News-Hub-Data 数据用法

数据仓库:[gitcode.com/peng1818/AI-News-Hub-Data](https://gitcode.com/peng1818/AI-News-Hub-Data)
分支:`news-hub-data`

本仓库定时抓取 [AI HubReader](../) App 浏览区域(更多 → 信息源)的 8 个数据源(7 个第三方站点源 + AIHot 精选 TOP20,后者来自第三方服务 aihot.news),解析成 JSON 后按日期归档。本文档说明数据结构、获取方式与消费示例。

## 更新频率

- **定时**:每日一更(GitHub Actions `fetch-data.yml` cron 配在 UTC 23:30 = 北京时间 07:30,避开整点分钟减轻排队延迟);默认有每日防重跑闸(`--check-today`),人工触发后当日 schedule 自动跳过
- **手动**:workflow 支持 `workflow_dispatch`(带 `force` 布尔开关可强制同日重跑)
- 任何源抓取失败会自动重试最多 3 次(间隔 2s/4s);3 次全败才跳过,不影响其余源
- 失败源的 `index.json` latest 指针会保留上一次成功的指向(见下「失败保留机制」)

## 仓库结构

```
news-hub-data 分支/
├── index.json                          ← 入口:即时字段(updated_at / updated_at_ms /
│                                         latest / latest_overview)
├── history.json                        ← 摘要历史索引:{源名: {日期: relpath}}(每源 31 天)
├── overview_history.json               ← 总览归档索引:{日期: relpath}(保留 90 天)
├── daily_history.json                  ← 每日合刊归档索引:{日期: relpath}(保留 90 天,App 过刊单请求寻址)
├── trends.json                         ← 热词趋势榜(统计+可选 AI 精修,每次批次整文件覆盖)
├── trends_cloud.json                   ← 趋势词云(纯统计 top ~60 词云候选,专用文件,不归档)
├── trends_history.json                 ← 趋势归档索引:{日期: relpath}(保留 90 天;App 热词页「历史热词」按日期寻址,流水线亦用作排名变化基准)
├── weekly.json                         ← AI 周刊最新一期(每周一首批生成上周刊,成功才写)
├── weekly_history.json                 ← 周刊归档索引:{周一日期: relpath}(倒序,保留 52 期;App 周刊页往期按周寻址)
├── today.json                          ← 今日聚合包(App「今天」页单请求载体:latest_overview + 各源
│                                         ai_summary_v2 + 最新周刊,每次批次组装覆盖,成功才写)
├── manifest.json                       ← 最近一次运行总览(成功/失败状态 + 全链路 AI 用量)
├── daily/                              ← 每日合刊按日归档(与 today.json 去掉 weekly 同构,过刊单请求载体)
│   └── 2026-12-10/
│       └── 07-30-data.json
├── overview/                           ← 今日总览按日归档(内容与 index 的 latest_overview 同构)
│   └── 2026-08-15/
│       └── 11-49-data.json
├── trends/                             ← 热词趋势榜按日归档(内容与当期 trends.json 同构)
│   └── 2026-08-15/
│       └── 18-00-data.json
├── weekly/                             ← AI 周刊按周归档(目录名 = 周一日期,内容与 weekly.json 同构)
│   └── 2026-10-12/
│       └── 21-40-data.json
├── hackernews/
│   ├── 2026-07-14/
│   │   └── 08-00-data.json
│   └── 2026-07-15/
│       └── 08-00-data.json
├── github-trending/
│   └── 2026-07-15/
│       └── 08-00-data.json
├── stormzhang-ai/
│   └── 2026-07-15/
│       └── 08-00-data.json
├── huggingface-papers/
│   └── 2026-07-15/
│       └── 08-00-data.json
├── producthunt/                         ← 需 PRODUCT_HUNT_KEY;token 失效时可能指向旧日期
│   └── 2026-07-15/
│       └── 08-00-data.json
├── rundown-ai/                          ← The Rundown AI 文章列表(官方 RSS /feed 为主,/articles 卡片补封面与兜底;无 token)
│   └── 2026-07-15/
│       └── 08-00-data.json
└── aihot-featured/                      ← AIHot 精选(第三方服务 aihot.news /api/v1/items?mode=selected&limit=20,公开 API,无 token)
    └── 2026-07-15/
        └── 08-00-data.json
```

路径规则:`<源名>/<YYYY-MM-DD>/<HH-MM>-data.json`,日期与时间均为**北京时间(UTC+8)**。

## 快速开始:拉最新数据

**第一步:读 `index.json` 拿到各源最新路径。**

```json
{
  "updated_at": "2026-07-15T08:00:12+0800",
  "updated_at_ms": 1784073612000,
  "latest": {
    "hackernews": "2026-07-15/08-00-data.json",
    "github-trending": "2026-07-15/08-00-data.json",
    "stormzhang-ai": "2026-07-15/08-00-data.json",
    "huggingface-papers": "2026-07-15/08-00-data.json",
    "producthunt": "2026-07-15/08-00-data.json",
    "rundown-ai": "2026-07-15/08-00-data.json",
    "aihot-featured": "2026-07-15/08-00-data.json",
    "openai-anthropic-news": "2026-07-15/08-00-data.json"
  },
  "latest_overview": {
    "generatedAt": 1784073612000,
    "dataFetchedAt": 1784073600000,
    "missingSources": ["openai-anthropic-news"],
    "digest": "2-3 句跨源今日综述",
    "items": [
      {
        "source": "hackernews",
        "title": "...", "url": "...", "metrics": "得分 630 · 评论 61",
        "comment": "AI 短评(80~160 字 2~4 句)",
        "breaking": false, "breakingReason": ""
      }
    ]
  }
}
```

`index.json` 只含**即时字段**(每次批次整体刷新,体量有界不随保留期增长)。其余内容在根级独立文件按需拉取:`trends.json`(热词趋势)、`history.json`(摘要历史索引)与 `overview_history.json`(总览归档索引),详见下文对应章节。另有 `trends_history.json`(趋势归档索引,App 热词页「历史热词」经其按日期寻址,流水线以「昨日最后一期」归档为排名变化基准,详见「趋势历史归档」)与 `weekly.json` / `weekly_history.json`(AI 周刊最新期与往期索引,详见「AI 周刊」章节)。

`latest` 里的路径是**相对于源目录**的。设计行为:某源当天抓取失败时,`index.json` 会保留它最后一次成功的指向(可能落在前一天),客户端永远能拿到有效数据。

`latest_overview` 是**今日总览**(流水线预生成的跨源综合分析,详见下文「今日总览 latest_overview」)。App「今天」页(综述 Hero + 今日重点)直接读这个字段,不再端侧调 AI。

`latest_audio` 是**语音速报预生成音频描述**(流水线 `tts_broadcast.py` 用 Qwen3-TTS 按当日总览综述预合成的单段 MP3(仅 digest),详见下文「语音速报音频」章节)。**当前停产**(2026-09-19 起,见该章节顶部注记),新批次不再产出该字段;App 端「语音速报」功能亦已随 v1.4.0 移除,以下为格式备查。

按日期回看的数据走根级独立索引文件(不在 index.json 里,按需拉取):`history.json`(摘要历史,`{源名: {日期: relpath}}`,详见「按日期取历史快照」)与 `overview_history.json`(总览归档,`{日期: relpath}`,详见「历史总览归档」)。

**第二步:拼完整路径拉数据。** `index.latest.<源>` 前面加上 `<源>/` 即得完整路径。

### 文件直链(URL 模板)

**推荐用 gitcode 官方 REST API**(稳定,公开仓库匿名可读):

```
https://api.gitcode.com/api/v5/repos/peng1818/AI-News-Hub-Data/raw/<完整路径>?ref=news-hub-data
```

例如拉 2026-07-15 的 hackernews:

```
https://api.gitcode.com/api/v5/repos/peng1818/AI-News-Hub-Data/raw/hackernews/2026-07-15/08-00-data.json?ref=news-hub-data
```

也支持 raw 直链 `https://raw.gitcode.com/peng1818/AI-News-Hub-Data/raw/news-hub-data/<路径>`,但 raw 背后是华为云 WAF,部分网络环境(数据中心 IP)会被拦 403,**优先用 API 端点**。

> 📌 **API 返回 Content-Type 为 `application/octet-stream`**(非 `application/json`)。多数客户端按响应体内容解析 JSON 不受影响;若用严格按响应头判断类型的封装,需手动按 JSON 解析。

### 消费示例

**JavaScript / 浏览器:**

```javascript
const BASE = 'https://api.gitcode.com/api/v5/repos/peng1818/AI-News-Hub-Data/raw'
const REF = 'news-hub-data'

// 1. 读 index(API 返回 application/octet-stream,.json() 按内容解析无碍)
const index = await fetch(`${BASE}/index.json?ref=${REF}`).then(r => r.json())

// 2. 拼完整路径拉某源最新数据
async function getLatest(source) {
  const rel = index.latest[source]            // "2026-07-15/08-00-data.json"
  const r = await fetch(`${BASE}/${source}/${rel}?ref=${REF}`)
  return r.json()
}

const hn = await getLatest('hackernews')
console.log(hn.items[0].title)
```

**Python:**

```python
import requests

BASE = 'https://api.gitcode.com/api/v5/repos/peng1818/AI-News-Hub-Data/raw'
REF = 'news-hub-data'

index = requests.get(f'{BASE}/index.json', params={'ref': REF}, timeout=15).json()

def get_latest(source):
    rel = index['latest'][source]
    return requests.get(f'{BASE}/{source}/{rel}', params={'ref': REF}, timeout=15).json()

hn = get_latest('hackernews')
print(hn['items'][0]['title'])
```

## 按日期取历史快照(history.json 独立文件)

摘要历史索引在根级独立文件 `history.json`(已拆出 index.json,结构为 `{源名: {日期: relpath}}`,内容与原 index 内联 `history` 字段完全一致):

```json
{
  "hackernews": {
    "2026-07-19": "2026-07-19/10-12-data.json",
    "2026-07-18": "2026-07-18/15-00-data.json"
  }
}
```

- **日期 → 当日最后一次快照**:键为北京时间日期(`YYYY-MM-DD`);一天抓多次时,当天较早的那份不进索引。
- **每源只保留最近 31 天,且不早于 2026-07-18**(历史摘要功能起始日;更早的快照源覆盖不全,日期目录已从仓库删除——`backfill_history.py --prune` 执行,推送的 `_overlay` 只增不删,删除只能显式做)。
- `relpath` 与 `latest` 一样是**相对于源目录**的,消费方式相同:拼上 `<源>/` 前缀后走 gitcode raw API(见上「文件直链」),如 `hackernews/2026-07-19/10-12-data.json`。
- **用途**:App「过刊」页的分源摘要段按日期查看当日快照与 `ai_summary_v2`(受每源 31 天窗口限制);其它消费方亦可据此按日回溯。

## 今日总览(latest_overview 字段)

`index.json` 顶层还有 `latest_overview` 字段——**今日总览**,流水线在抓取后做跨源综合分析预生成,App「今天」页直接读这个字段(不再端侧调 AI)。

```json
{
  "latest_overview": {
    "generatedAt": 1784073612000,
    "dataFetchedAt": 1784073600000,
    "missingSources": ["openai-anthropic-news"],
    "digest": "今天的主线集中在……",
    "items": [
      {
        "source": "hackernews",
        "title": "PGSimCity - How PostgreSQL Works",
        "url": "https://...",
        "metrics": "得分 630 · 评论 61",
        "comment": "AI 短评(80~160 字 2~4 句)",
        "breaking": false,
        "breakingReason": ""
      }
    ]
  }
}
```

| 字段 | 说明 |
|------|------|
| `generatedAt` | 流水线生成时刻,Unix 毫秒时间戳 |
| `dataFetchedAt` | 输入快照里最大的 `fetched_at_ms`(「数据截至」) |
| `missingSources` | 本批没有落盘快照的源 key 数组(抓取失败,或本地 `out/` 里只剩上一次的旧快照——2026-11 起总览只认本批快照;页脚标注用) |
| `digest` | 跨源「今日综述」(3-4 句简体中文,AI 生成;长度上限演变:初版 ≤120 字 → 2026-09-26 收紧 3-4 句/≤180 → 2026-10-01 放宽 ≤300 字符,现产出 262-295 字)。可能为空串(AI 未返回/旧数据无此字段),消费方空串不渲染 |
| `items` | 今日热点 Top10,breaking 条目排最前。每项含 `source`/`title`/`url`/`metrics`(从快照回填的最终值) + `comment`(AI 短评;长度演变:初版一句话 ≤40 字 → 2026-10-29 放宽 80~160 字、2~4 句、首句给结论) + `breaking` + `breakingReason`(仅 breaking=true 有,同步放宽至 80~160 字) |

**与单源 `ai_summary_v2` 的区别**:`ai_summary_v2` 是各源快照内的分源要点(8 个独立摘要);`latest_overview` 是跨 8 源的综合研判(1 个总榜),AI 会按跨源归一化热度档位排序、合并同事件、标 breaking。

**候选时效**:每源只取发布在数据日期前 7 天内的前 8 条进候选池(2026-11 起在切片前过滤,过期条目不占名额;无发布日期的条目保留),所以 `items` 里不会出现发布超过 7 天的条目。

**失败保留**:本次总览 AI 生成失败时,`latest_overview` 继承上一次的值(同 `latest` 指针的失败保留机制),避免一次失败导致 App 端总览空掉。字段完全缺失时,App 走「今日总览尚未生成」空态。

## 历史总览归档(overview/ 目录 + overview_history.json 独立索引)

`latest_overview` 只保留最新一份,历史版本以**按日归档文件**形式留痕:总览生成成功时,流水线把同一对象落盘到 `overview/<YYYY-MM-DD>/<HH-MM>-data.json`(路径规则与各源快照一致,北京时间),并在根级独立文件 `overview_history.json` 维护索引(已拆出 index.json):

```json
{
  "2026-08-15": "2026-08-15/11-49-data.json",
  "2026-08-14": "2026-08-14/18-00-data.json"
}
```

- **日期 → 当日最后一次总览**:一天多批次(08:00 / 18:00)时索引取最后一次;当日全部批次都失败时该日不在索引中(当天早批次的归档仍保留)。
- **保留最近 90 天,且不早于 2026-07-18**。归档文件每份数 KB,历史日期可追至 2026-07-28(总览功能上线日,更早的总览未留痕;2026-08 之前的归档由 `backfill_overview.py` 从 git 历史一次性回填)。
- **relpath 相对 `overview/` 目录**,拼前缀后走 gitcode raw API(同 history 消费方式),如 `overview/2026-08-15/11-49-data.json`。
- **归档文件内容与当日 `latest_overview` 完全同构**(同一对象两处落盘):`generatedAt` / `dataFetchedAt` / `missingSources` / `digest`(2026-08-10 前生成的旧总览可能无此字段,空串不渲染)/ `items`。
- **用途**:App「过刊」页的总览段按日期回看;总览是流水线唯一花钱调 AI 且覆盖即失的产物(AI 摘要随快照留痕、趋势可从快照重算),归档即它的历史。

## 热词趋势(trends.json 独立文件)

根级独立文件 `trends.json` ——**跨源热词趋势榜**,流水线(`scripts/trend_keywords.py`)在 push 阶段扫近 14 天各源快照做**词频统计 + 每批至多一次 AI 精修**(统计部分确定性可全量重算;AI 精修只做合并同话题/剔除泛词/规范 display,失败零降级回退统计榜),每次批次整文件覆盖,App 热词二级页直接读这个文件(内容与原 index 内联 `latest_trends` 字段同构)。

```json
{
  "generatedAt": 1786277998615,
  "windowDays": 14,
  "days": ["2026-07-27", "2026-07-28", "...", "2026-08-09"],
  "keywords": [
    {
      "term": "gpt-5",
      "display": "GPT-5",
      "total": 87,
      "daysActive": 9,
      "daily": [0, 3, 5, "...", 12],
      "trend": "up",
      "rankChange": 2,
      "items": [
        {"title": "...", "url": "...", "source": "hackernews", "date": "2026-08-09"}
      ]
    }
  ]
}
```

| 字段 | 说明 |
|------|------|
| `generatedAt` | 流水线生成时刻,Unix 毫秒时间戳 |
| `windowDays` | 统计窗口天数(当前 14) |
| `days` | 窗口内日历日期序列(yyyy-MM-dd,北京时间,连续 WINDOW_DAYS 天;缺数据的日期命中计 0),与各 keyword 的 `daily` 按下标对齐 |
| `keywords` | 热词榜,按**动量加权分**降序(近 7 日命中和 × min(动量比, 2.5),动量比 = (近3日+1)/(前3日+1)),恒 10 个(数据稀薄期候选耗尽时允许更少)。入榜门槛:窗口期 `total ≥ 3` 且 `daysActive ≥ 2`;非别名归一的自由 unigram 不直接入榜,按分值序补位 |

`keywords[]` 单项:

| 字段 | 说明 |
|------|------|
| `term` | 归一化 canonical key(小写,如 `gpt-5`) |
| `display` | 展示形(内置 AI 实体映射表指定形,如 `GPT-5`;语料中最常见的原始大小写写法;或 AI 精修命名,可为中文) |
| `total` | 窗口期总命中次数(按「条目命中」计:一个词在一条条目中出现算 1 次) |
| `daysActive` | 窗口期活跃天数(当日命中 ≥1 即活跃) |
| `daily` | 每日命中序列,与 `days` 对齐(sparkline 数据源) |
| `trend` | 涨跌标记:`up` / `down` / `flat`(近 3 日命中和 vs 前 3 日,±max(1, 前3日×15%) 容差带内算 `flat`) |
| `rankChange` | 排名变化(较昨日最后一期榜单):正 = 上升 N 名、0 = 持平、负 = 下降。仅流水线有历史基准时输出(首期运行 / 基准归档缺失时整个字段不输出,App 不显示标记) |
| `isNewEntry` | 新上榜标记(昨日最后一期不在榜),与 `rankChange` 互斥;同样仅在存在历史基准时输出 |
| `items` | ≤3 条代表条目(日期新的优先,按 URL 去重,源尽量多样),每项含 `title`/`url`/`source`/`date` |

**统计口径**:文本取自各源条目标题/简介(aihot-featured 优先 `titleEn`,stormzhang-ai 优先 `english` 并截掉 "PLUS:" 赞助尾巴);英文按 `[a-z0-9]+` 分词去停用词后取 unigram + 相邻 bigram,内置 AI 实体别名表做归一(GPT-5/OpenAI/Claude/千问 等);中文不分词,只对别名表内含 CJK 的词做子串匹配。

**AI 精修**:统计产出候选池(按动量分值序 top 25,宽口径含被自由 unigram 护栏拦下的词)后,流水线调一次 LLM 从中选 10 个、合并同话题候选(被吸收词条的 `daily`/`items` 并入主词后重算统计)、剔除泛词、给出规范 display(可为中文);AI 未选满时按分值序用统计候选补齐,榜单长度恒定。term/absorb 必须来自候选池且不重复、数量与 display 长度校验不过 → 整体回退统计回退榜;AI 配置缺失时跳过。排序语义(动量加权)切换后的首批 `rankChange` 会有一次性全榜跳变,属预期过渡。

**失败语义**:趋势生成失败不阻断推送,当次 `trends.json` 暂缺(clone 自带上一版时实际继承上一期;下次运行自愈。统计部分可从快照全量重算,AI 精修失败退回统计回退榜,均无继承语义);文件完全缺失时 App 走「热词趋势尚未生成」空态。

## 趋势词云(trends_cloud.json 独立文件)

根级独立文件 `trends_cloud.json` ——**趋势词云候选词表**,App「趋势词云」页(热词页 caption 行进入)的数据源。流水线(`trend_keywords.py` 的 `write_trends`)与 `trends.json` **同批生成**:词频统计口径、入榜门槛(total ≥ 3 且 daysActive ≥ 2)、动量分值排序完全一致,取护栏词 top **60** 个(护栏词不足才用自由 unigram 补位)——榜单看头部,词云看全景。**恒为纯统计产出,AI 精修只作用于 `keywords`,不触碰词云**;不进按日归档(词云是即时全景可视化,无历史回看),每次批次整文件覆盖。

```json
{
  "generatedAt": 1786277998615,
  "windowDays": 14,
  "days": ["2026-07-27", "2026-07-28", "...", "2026-08-09"],
  "words": [
    {"term": "agent", "display": "Agent", "total": 489},
    {"term": "claude", "display": "Claude", "total": 145}
  ]
}
```

| 字段 | 说明 |
|------|------|
| `generatedAt` | 流水线生成时刻,Unix 毫秒时间戳(与同批 `trends.json` 一致) |
| `windowDays` | 统计窗口天数(与 `trends.json` 一致,当前 14) |
| `days` | 窗口内日历日期序列(App caption 取末位作「数据截至」) |
| `words` | 词云候选词,按动量加权分降序,轻量词条只有 `term`/`display`/`total` 三个字段(不带 `daily`/`items`,控制体积)。App 按词频映射字号与放置顺序,不依赖数组顺序 |

**失败语义**:与 `trends.json` 同批生成但独立落盘——词云文件写入失败仅告警,不影响热词榜推送;文件缺失(404)或 `words` 为空时 App「趋势词云」页走空态,下次批次自愈。

## 趋势历史归档(trends/ 目录 + trends_history.json 独立索引)

`trends.json` 只保留最新一期,历史版本以**按日归档文件**留痕:趋势生成成功时,流水线把同一对象落盘到 `trends/<YYYY-MM-DD>/<HH-MM>-data.json`(北京时间),并在根级独立文件 `trends_history.json` 维护索引(结构与 `overview_history.json` 同构):

```json
{
  "2026-08-15": "2026-08-15/18-00-data.json",
  "2026-08-14": "2026-08-14/18-00-data.json"
}
```

- **日期 → 当日最后一期榜单**:一天多批次(08:00 / 18:00)时索引取最后一次;当日趋势生成失败的批次不落归档(该日期沿用早批次指向)。
- **保留最近 90 天指针**;旧归档目录只增不删,超出保留期的日期仅不再被索引指向。
- **历史日期可追至 2026-08-10**(趋势功能上线日,更早无数据)。存量历史由 `backfill_trends.py` 从数据仓库 git 历史一次性回填(遍历每次提交的 `trends.json`,拆分前回退读 index.json 内联 `latest_trends`,按 `generatedAt` 去重)。
- **relpath 相对 `trends/` 目录**,拼前缀后走 gitcode raw API(同 history / overview_history 消费方式)。
- **归档文件内容与当期 `trends.json` 完全同构**(同一对象两处落盘)。
- **用途**:① 每期 `rankChange` / `isNewEntry` 以「昨日最后一期」归档为基准计算(基准读取失败只是少这两个字段,不影响榜单本身);② App 热词页「历史热词」按日期回看(经 `trends_history.json` 寻址,复用 `fetchSnapshot` 路径缓存,归档内容与当期榜单同构渲染)。

## AI 周刊(weekly.json 独立文件)

根级独立文件 `weekly.json` ——**AI 周刊最新一期**,杂志式周度读物:一期 = 北京时间周一 00:00 ~ 周日 24:00,含 AI 总综述(`digest`)+ 3-6 个主题板块(`sections`,每板块 AI 短评 + 精选条目)。流水线(`scripts/weekly_digest.py`)在每周一首批 push 时读上周 7 天 `overview/` 归档(每日 digest + Top10,即现有日报数据,零新增抓取)生成「上周刊」——AI 只产出综述/短评/候选 URL 引用,数据侧逐字符核验后把条目按 URL 回填成完整对象嵌入(条目字段逐字来自归档原文,防幻觉)。幂等:索引已含该周即跳过,周中后续批次不重复生成;AI 失败本期缺刊,下批自动重试(无降级)。

```json
{
  "schemaVersion": 1,
  "promptVersion": 1,
  "weekStart": "2026-10-12",
  "weekEnd": "2026-10-18",
  "coverageStart": "2026-10-12",
  "coverageEnd": "2026-10-18",
  "coverageDays": 7,
  "issueNo": 4,
  "generatedAt": 1792831420659,
  "digest": "本周主线是……(3-5 句总综述,AI 生成)",
  "sections": [
    {
      "title": "模型发布",
      "summary": "这条线本周怎么演进、意味着什么……(2-4 句板块短评,AI 生成)",
      "items": [
        {
          "title": "Kimi K3.1 Pro and K3.1 Pro Highspeed",
          "url": "https://www.kimi.ai/blog/kimi-k3-1-pro",
          "source": "hackernews",
          "date": "2026-10-15",
          "metrics": "得分 892 · 评论 524",
          "comment": "AI 短评(来自日报总览,80~160 字)",
          "breaking": false,
          "daysSeen": 3
        }
      ]
    }
  ]
}
```

| 字段 | 说明 |
|------|------|
| `schemaVersion` / `promptVersion` | 数据契约版本 / 周刊 prompt 版本(语义性改 prompt 必须 +1;消费方可忽略) |
| `weekStart` / `weekEnd` | 本期周一/周日日期(yyyy-MM-dd,北京时间;`weekStart` 即归档目录名与索引键) |
| `coverageStart` / `coverageEnd` / `coverageDays` | 实际读到归档的天数范围与天数(overview 缺日的周 <7,如实标注) |
| `issueNo` | 期号,自纪元周 2026-09-21 起确定性推算(`(weekStart-纪元)/7+1`) |
| `generatedAt` | 流水线生成时刻,Unix 毫秒时间戳 |
| `digest` | 本周总综述(3-5 句简体中文,AI 生成;空串消费方不渲染) |
| `sections` | 主题板块 3-6 个,每板块 `title`(≤12 字)+ `summary`(≤200 字短评;AI 超长时流水线按句界截断——在前 260 字内找最后一个句末标点、保整句,无句界才硬切并补省略号,2026-11 起;空串不渲染)+ `items`(3-6 条精选条目,全刊 URL 唯一) |
| `items[].daysSeen` | 该条目本周在 overview Top10 的在榜天数(持续主线信号,≥2 优先入选) |
| `items[].date` | 条目所在 overview 归档日(「哪天上的榜」) |

**失败语义**:与 `trends.json` 同款「成功才写」——生成失败(含上周归档 <5 天的 coverage 闸)的批次 `weekly.json` 暂缺,404 是正常暂态,下次批次(最迟次日)自愈;App 今天页报头「周刊」动作随之隐藏,不显示占位。

## 周刊历史归档(weekly/ 目录 + weekly_history.json 独立索引)

`weekly.json` 只保留最新一期,历史版本以**按周归档文件**留痕:流水线生成成功时把同一对象落盘到 `weekly/<weekStart>/<HH-MM>-data.json`(目录名 = 周一日期,北京时间),并在根级独立文件 `weekly_history.json` 维护索引(结构与 `overview_history.json` 同构,键为周一日期):

```json
{
  "2026-10-12": "2026-10-12/21-40-data.json",
  "2026-10-05": "2026-10-05/21-40-data.json"
}
```

- **倒序保留最近 52 期(一年)**;旧归档目录只增不删,超出保留期的周仅不再被索引指向。
- **relpath 相对 `weekly/` 目录**,拼前缀后走 gitcode raw API(同 history / overview_history 消费方式)。
- **归档文件内容与当期 `weekly.json` 完全同构**(同一对象两处落盘)。
- **历史期次可追至 2026-09-21 周**(周刊纪元;2026-10-24 上线时的往期由 `backfill_weekly.py` 一次性回填)。
- **用途**:App 周刊页期次条切换往期(经 `weekly_history.json` 寻址,归档按路径不可变,切换零重复下载)。

## 今日聚合包(today.json 独立文件)

「今天」页冷启动的**单请求载体**(`scripts/today_bundle.py` 在 push 阶段组装):一个文件聚合当天首屏全部内容——`latest_overview` + 8 源 `ai_summary_v2` + 最新一期周刊,App 端命中即 1 次请求完成 Hero / Top10 / 分源摘要 / 关注语料 / 周刊入口(冷启动总请求 11 → 2)。各段语义与原路径完全一致,聚合只是搬运不改写:

```json
{
  "schema": 1,
  "generatedAt": 1793285695000,
  "dataFetchedAt": 1793285694275,
  "overview": { "…与 index.json 顶层 latest_overview 完全同构,原样内嵌…" },
  "sources": {
    "hackernews": {
      "fetchedAtMs": 1793285694275,
      "summary": [ { "title": "…", "desc": "…", "url": "…" } ]
    }
  },
  "weekly": { "…与根级 weekly.json 完全同构,原样内嵌…" }
}
```

- **`overview`**:index `latest_overview` 原样内嵌;缺失 → 键缺席,App 总览段回退 index 路径。
- **`sources.<key>.summary`**:该源 latest 快照顶层 `ai_summary_v2` **全量条目**(「查看全部」弹层同源);`fetchedAtMs` = 快照 `fetched_at_ms`(App「已查看」指纹与断供判定依赖)。快照缺失 / 无 `ai_summary_v2`(v1 纯文本批次)→ 该源键缺席,App 单源回退快照路径。
- **`weekly`**:根级 `weekly.json` 原样内嵌;缺失(周一前/缺刊批次)→ 键缺席,App 周刊回退 `weekly.json` 路径。
- **失败语义**:成功才写(组装异常保持上一版),每次批次覆盖,无继承语义;体量 ≈50~150KB。
- **App 回退完整保留**:文件 404(流水线旧版本/组装失败)时 App 自动走既有 index + 快照多请求路径,新旧两态并存,灰度安全。

## 每日合刊归档(daily/ 目录 + daily_history.json 独立索引)

与 `today.json` 同批落盘(`scripts/today_bundle.py`):把当日 `overview` + 8 源 `sources.<key>.{fetchedAtMs, summary}` 打包为 `daily/<YYYY-MM-DD>/<HH-MM>-data.json`(与 `today.json` 去掉 `weekly` 后完全同构,顶层带 `schemaVersion: 1` 与 `date`,单文件 ≈30KB),并维护根级索引 `daily_history.json`(倒序保留 90 天)。App「过刊」页切日优先读此合刊包(9 → 1 次请求,且分源摘要窗口由 31 天拉齐到 90 天),索引 404 或缺日时平滑回退 `overview_history.json` + `history.json` 旧路径。历史日期可通过 `scripts/backfill_daily.py` 从已有归档一次性回填。

## 语音速报音频(audio/ 目录 + index.json 顶层 latest_audio 字段)

> ⚠️ **当前停产**(2026-09-19 起):App 端语音速报已随 v1.4.0 移除,本仓库 workflow 以 `AI_NEWS_HUB_TTS_DISABLE=1` 跳过整个 TTS 阶段,新批次不再产出 `latest_audio` 与 `audio/` 文件(存量文件仍可按下文格式消费)。引擎与缓存链路完好,恢复仅需去掉该环境变量;以下格式说明保留备查。

App「语音速报」的预生成神经语音:流水线(`scripts/tts_broadcast.py`,fetch 与 push 之间)按当日 `latest_overview` 的**综述 digest**(仅综述,不含 Top10 条目明细;文本与 App 端兜底朗读一致)用 Qwen3-TTS(Qwen3-TTS-12Hz-0.6B-CustomVoice,Apache-2.0,音色 serena,经 qwentts.cpp 纯 C++ 推理)合成为**单段 MP3**落盘 `audio/<YYYY-MM-DD>/broadcast.mp3`(北京时间),并把描述写进 `index.json` 顶层即时字段 `latest_audio`:

```json
{
  "latest_audio": {
    "generatedAt": 1784073612000,
    "voice": "serena",
    "model": "qwen3-tts-0.6b-customvoice",
    "file": "audio/2026-08-15/broadcast.mp3",
    "title": "今日速报",
    "durationMs": 42000,
    "bytes": 252000
  }
}
```

| 字段 | 说明 |
|------|------|
| `generatedAt` | 与同批 `latest_overview.generatedAt` **严格同值**(音频按综述文本合成,批次绑定;App 比对判定新鲜度,不一致回落系统 TTS) |
| `voice` / `model` | 音色名 / 模型名(信息字段) |
| `file` | 单段音频的仓库根相对路径,走 gitcode raw API 直读(见上「文件直链」) |
| `title` | 音频标题(清单参考值,App 端仍用本地化标题) |
| `durationMs` | 音频时长,毫秒(流水线按 wav 帧数预读) |
| `bytes` | 文件大小,字节 |

- **MP3 规格**:单声道 24kHz 48kbps(≈0.36MB/分钟;综述百字级约 0.5-1 分钟 ≈0.2-0.4MB/天,引擎原生 24kHz 输出不升采样)。
- **单段综述**:综述百字级,单次合成远低于引擎 2048 帧上限,无需分段拼接;App 以单条播放(无上一条/下一条概念);合成失败(重试 1 次后)当批不写 `latest_audio`(App 整批回落系统 TTS,下次批次自愈)。
- **同日覆盖**:文件名恒为 `broadcast.mp3`,同日多批次天然覆盖不累积。
- **保留 14 天**:`audio/` 下过期日期目录由 `push_data.py` 在 overlay 后显式删除(overlay 只增不删),仓库工作区稳定 ≈34MB。
- **失败语义**:语音合成任何失败(引擎/模型缺失/综述合成失败/整阶段异常/阶段墙钟预算耗尽)只告警不阻断推送,当次不写 `latest_audio`(App 回落系统 TTS,下次批次自愈)。

## 单个数据文件的通用结构

每个 `<HH-MM>-data.json` 顶层结构相同:

```json
{
  "source": "github-trending",
  "fetched_at": "2026-07-15T08:00:12+0800",
  "fetched_at_ms": 1784073612000,
  "count": 25,
  "items": [ ... ],
  "ai_summary_v2": [
    { "title": "owner/name(价值定位)", "desc": "... 中文 AI 要点 ...", "url": "https://..." },
    { "title": "...", "desc": "...", "url": "..." }
  ]
}
```

| 字段 | 说明 |
|------|------|
| `source` | 源标识,同目录名 |
| `fetched_at` | 抓取时刻,ISO 8601 带时区(北京时间) |
| `fetched_at_ms` | 抓取时刻,Unix 毫秒时间戳 |
| `count` | `items` 数组长度 |
| `items` | 该源的条目数组,结构因源而异(见下) |
| `ai_summary_v2` | 本次数据的简体中文 AI 要点,JSON 数组(6-10 个对象,每个含 `title` 加粗导语 + `desc` 2-3 句正文 + `url` 对应原始条目链接)。`url` 由数据侧按 AI 返回的条目编号回填(AI 不输出 URL);编号无效时为空串,消费方应把空串条目按只读处理(App 端即不可点)。8 个稳定源都有(hackernews / github-trending / openai-anthropic-news / huggingface-papers / stormzhang-ai / producthunt / rundown-ai / aihot-featured);AI 调用失败时该字段缺省。**新快照只写 `ai_summary_v2`**;旧快照仅有 `ai_summary`(纯文本 `• **标题**：描述` 串),App 兼容回退 |
| `summary_prompt_version` | 分源摘要 prompt 版本号(2026-10-01 起,additive)。流水线「摘要继承」的版本闸——仅当上一期快照该值与当前版本一致、且该快照 `fetched_at_ms` 距本次运行不超过 2 小时(2026-11 起的年龄闸 `INHERIT_MAX_AGE_MINUTES`:指纹不含指标,跨批继承会带过期的 star/得分数字)才沿用旧摘要,否则该源全量重写;消费方可忽略 |
| (源专属 meta) | 抓取器随 items 返回的 meta 被流水线拍扁进快照顶层,仅对应源有:stormzhang-ai 的 `pageDate`;openai-anthropic-news 的 `feedTitle` 与 `subsourceStatus`(2026-11 起,各子源 ok / error 原因);rundown-ai 的 `listSource`(2026-11 起,`rss` 主路径 / `dom-fallback` 兜底)。消费方可忽略 |

部分源会有额外顶层字段(如 stormzhang-ai 带 `pageDate`)。

## 各源 items 字段说明

### hackernews(HackerNews Top Stories)

HackerNews 热门榜,取前 20 条。两步拉取:先取 topstories id 数组,再并发拉每条详情。

| 字段 | 类型 | 说明 |
|------|------|------|
| `id` | int | 故事 id |
| `title` | string | 标题 |
| `url` | string | 外链原文地址;Ask HN 等文本帖为空 |
| `by` | string | 作者 |
| `score` | int | 得分 |
| `descendants` | int | 评论数 |
| `time` | int | 发布时刻,Unix 秒 |
| `time_iso` | string | 发布时刻,ISO 8601(UTC) |
| `discussion_url` | string | HN 讨论页 `https://news.ycombinator.com/item?id=<id>` |
| `target_url` | string | `url` 非空时为 `url`,否则为 `discussion_url`(点击落地页) |

### github-trending(GitHub Trending 仓库)

GitHub Trending 日榜,默认 daily 窗口。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起,由页面位置决定) |
| `owner` | string | 仓库所有者 |
| `name` | string | 仓库名 |
| `url` | string | 仓库完整地址 `https://github.com/<owner>/<name>` |
| `description` | string | 一句话描述 |
| `language` | string | 主语言;无则为空 |
| `languageColor` | string | 语言色点十六进制(如 `#3178c6`);无则为空 |
| `totalStars` | int | 累计 star 数 |
| `forks` | int | fork 数 |
| `starsToday` | int | 今日新增 star 数(daily 窗口) |

### stormzhang-ai(stormzhang AI 资讯)

stormzhang AI Daily 每日资讯聚合(中文摘要 + 英文原文),聚合 Hacker News / Reddit / Product Hunt / The Rundown AI / TLDR AI 等信源。

顶层额外字段:`pageDate`(string,页面声明的资讯日期,如 `2026.07.15`,取自页面 title,可能为空)。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(取自页面 `.item-index`) |
| `url` | string | 资讯原文完整 HTTPS 地址 |
| `summary` | string | 中文摘要(AI 生成,主标题) |
| `english` | string | 英文原文一句话;部分条目为空 |
| `source` | string | 来源信源名,如 `Hacker News` / `Reddit` / `Product Hunt` / `The Rundown AI` / `TLDR AI` |
| `time` | string | 发布时间原文,如 `2026-07-15 20:00` |

### huggingface-papers(HuggingFace Trending Papers)

HuggingFace Trending Papers(AK 每日精选 arXiv 论文,按社区 upvote 排序)。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起,由列表位置决定) |
| `id` | string | 论文 id,即 arXiv 编号,如 `2403.08299` |
| `url` | string | 论文页地址 `https://huggingface.co/papers/<id>` |
| `title` | string | 论文标题 |
| `summary` | string | 一句话摘要;可能为空 |
| `upvotes` | int | 社区 upvote 数(热度主指标) |
| `published` | string | 发布日期原文,如 `Jul 8, 2026` |
| `authors` | string | 作者信息,如 `5 authors`;取不到则为空 |
| `githubUrl` | string | 关联 GitHub 仓库地址;无则为空 |

### producthunt(Product Hunt 当日热门)

Product Hunt 当日(Product of the Day 语义)按 upvote 排序的热门产品,取前 20。走 V2 GraphQL API(`api.producthunt.com/v2/api/graphql`,`posts(first:20, order:VOTES, postedAfter: 当日UTC0点)`),需 Developer Token(`PRODUCT_HUNT_KEY`)。

> ⚠️ **token 失效时该源失败**:`PRODUCT_HUNT_KEY` 缺失或 401/403 时该源 3 次重试后跳过,`index.latest.producthunt` 保留上一次成功指向(失败保留机制见下)。token 在 Product Hunt API Dashboard 重新生成即可恢复。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起,由列表位置决定) |
| `id` | string | 产品 id(GraphQL Post.id,字符串形态数字) |
| `slug` | string | 产品 slug |
| `name` | string | 产品名 |
| `tagline` | string | 一句话价值定位;可能为空 |
| `votesCount` | int | 社区 upvote 数(热度主指标) |
| `commentsCount` | int | 评论数 |
| `website` | string | 产品官网/落地页(PH 跳转链接,含 utm;url 为空时回退) |
| `url` | string | PH 产品页(点击优先用此) |
| `createdAt` | string | 上线时刻 ISO 8601(UTC),如 `2026-07-18T07:01:00Z` |
| `dailyRank` | int | PH 当日综合榜排名(0 表示当日未上榜) |
| `topics` | string[] | 话题标签,如 `["Developer Tools", "Artificial Intelligence"]`;至多 3 个 |
| `thumbnailUrl` | string | 产品主图 URL(PH `thumbnail.url`,列表缩略图用);无则为空 |

### rundown-ai(The Rundown AI 近况 newsletter)

The Rundown AI(beehiiv 托管的头部英文 AI 日更 newsletter)文章列表。**主路径抓官方 RSS `https://www.therundown.ai/feed`**(标准 RSS 2.0,一次约 50 条 / 5 周,每条带 `title` / `link` / `pubDate` / `description` 即 PLUS 副标题;无 token,robots.txt 未禁),按发布时间倒序截最新 20 条。`/articles` 列表页的 DOM 卡片只用来按 slug 补 `authors` / `coverUrl`(RSS 不带作者与封面;该页 2026-11 起是每页 8 张的分页列表,页面里已无内嵌文章数据),抓取失败仅告警。RSS 失败或解析出 0 条时,退回 `/articles` 首屏卡片当兜底列表(约 8 张、无日期),此时条数低于健康哨兵下限 15 会触发源健康告警;快照顶层 `listSource` 记录实际来源(`rss` / `dom-fallback`)。每篇:主标题(主事件)+ PLUS 副标题(次要工具/技巧)+ 作者段 + 封面图。旧 `/p/<slug>` 链接 301 跳转仍可打开,历史快照不受影响。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起;RSS 路径按发布时间倒序,DOM 兜底按页面卡片顺序) |
| `slug` | string | 文章 slug,用于拼 URL;同时作翻译状态 key |
| `url` | string | 文章完整地址 `https://www.therundown.ai/articles/<slug>`(旧 `/p/` 链接 301 仍可打开) |
| `title` | string | 主标题(当日主事件) |
| `subtitle` | string | PLUS 副标题(次要工具/技巧;RSS 路径取 `description` 并剥掉 `PLUS:` 前缀);可能为空 |
| `authors` | string | 作者段,如 `Zach Mink, +4`(+4 表示还有 4 位合著者);原样展示。RSS 路径只有出现在 `/articles` 首屏卡片的条目才有,其余为空串 |
| `coverUrl` | string | 封面图 URL(beehiiv 图,排除作者头像);RSS 路径只有出现在 `/articles` 首屏卡片的条目才有,无则为空 |
| `publishedAt` | string | 发布时刻,北京时间 `yyyy-MM-dd HH:mm`(RSS 路径每条都有,解析失败留空;DOM 兜底路径为空串;消费端按可选字段处理。流水线总览时效判断优先用真实 publishedAt,无日期的条目回退抓取日期并在输入里标「抓取日期」) |

### openai-anthropic-news(OpenAI × Anthropic 官方动态)

四个子源合并:OpenAI 官方 RSS(`openai.com/news/rss.xml`)+ Anthropic 新闻列表(`anthropic.com/news`)+ Claude Blog(`claude.com/blog`)+ Anthropic Engineering(`anthropic.com/engineering`)。只保留发布在最近 2 天(北京时间,`VENDOR_NEWS_MAX_AGE_DAYS`)的条目,合并去重后按发布时间倒序取最新 20 条;窗口内无新文时 `items` 为空数组(合法,该源在 `EMPTY_OK` 豁免内)。

子源健康(2026-11 起):任一子源 HTTP 失败**或解析出 0 条**都按失败处理——告警并记入快照顶层 `subsourceStatus`(如 `{"OpenAI": "ok", "Claude Blog": "error: …"}`);四个子源全败、或有子源失败且窗口内无新条目时,整源按失败处理(`index.json` 的 latest 指针继承上一次,不落 0 条快照)。背景:站点 2026-10 改版后三个 Anthropic 子源的旧解析器返回 0 条且不报错,10-21 ~ 11-23 窗口内 244 条全是 OpenAI;现行解析器只认稳定属性与结构(`li[data-listing-row]`、含 `<time>` 的卡片容器),不依赖每次发版都变的哈希 class。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起,合并后按发布时间倒序) |
| `title` | string | 标题(英文原文) |
| `url` | string | 文章地址(OpenAI / anthropic.com / claude.com 官方页;全源唯一) |
| `summary` | string | 英文摘要;列表页不提供摘要的条目(如 Engineering 列表行)为空串 |
| `vendor` | string | `OpenAI` 或 `Anthropic` |
| `category` | string | OpenAI 取 RSS `category`;Anthropic 新闻取站点分类(Announcements / Product / Policy …);Claude Blog 为文章话题标签(如 `Claude Platform`),无标签时为 `Claude`;Engineering 固定 `Engineering` |
| `publishedAt` | string | 发布时间:OpenAI 为 ISO 带时区(如 `2026-07-18T04:47:25.000Z`),Anthropic 三家为纯日期(如 `2026-07-24`) |

### aihot-featured(AIHot 精选 TOP20,第三方源)

第三方服务 `aihot.news` 的「精选」列表 TOP20,来自 `/api/v1/items?mode=selected&limit=20` 公开 JSON API(无 token,UA 必填否则 nginx 403;2026-11 迁移到 v1,原域名 `aihot.virxact.com` 的旧链接仍可 301 到达)。该服务已聚合多源 RSS/X 等并人工/算法筛选,v1 嵌套字段(`links.original`/`links.aihot`/`source.name`/`originalTitle`)由抓取器映射为下方归档 schema,对齐 App 端 `NewsItem.fromJson`。

> 📌 **归档口径**:App「AIHot 精选」二级页与摘要区均统一走归档快照(`AiHotFeaturedArchiveRepository`),与其余 7 源口径一致。

| 字段 | 类型 | 说明 |
|------|------|------|
| `rank` | int | 排名(1 起,由列表顺序决定) |
| `id` | string | 条目 id(后端 cuid,如 `cmrpwwjho06djbisr218fe8ro`) |
| `title` | string | 中文标题 |
| `titleEn` | string | 英文原标题;可能为空 |
| `summary` | string | 中文一句话摘要;可能为空 |
| `url` | string | 第三方原文地址(TechCrunch / The Verge / X 等) |
| `permalink` | string | 站内中文阅读页深链 `https://aihot.news/items/<id>`(2026-11 前的旧快照为 `aihot.virxact.com` 域名,仍可 301 到达);点击优先用此 |
| `source` | string | 来源信源名,如 `TechCrunch:AI(RSS)` / `X:宝玉 (@dotey)` |
| `publishedAt` | string | 发布时刻 ISO 8601(UTC),如 `2026-07-18T04:47:25.000Z` |
| `category` | string | 分类,如 `tip` / `industry` / `paper`;可能为空 |
| `score` | int | 后端筛选权重(越高越重要) |
| `selected` | bool | 是否入选精选池(此源恒为 true) |

## 辅助文件

### `manifest.json`

最近一次抓取运行的总览,用于排查问题:

```json
{
  "run_at": "2026-07-15T08:00:12+0800",
  "run_at_ms": 1784073612000,
  "sources": {
    "hackernews": {"status": "ok", "count": 20, "file": "..."},
    "producthunt": {"status": "fail", "error": "HTTPError: 401 ..."}
  },
  "ai_usage": {"calls": 9, "prompt_tokens": 20467, "completion_tokens": 8325}
}
```

`status` 取值:`ok`(成功,带 count/file)/ `fail`(失败,带 error,此时该源 3 次重试已全败)。每天会被覆盖,只保留最近一次。`file` 为相对仓库根的路径(如 `hackernews/2026-07-15/08-00-data.json`)。`ai_usage` 为本次 fetch 进程的 AI 用量汇总(2026-09-27 起,additive):`calls` / `prompt_tokens` / `completion_tokens`,由 `ai_client.py` 进程内累计、`fetch_data.py` 写入,供成本观测;push 阶段的趋势精修用量另有单独日志,不在此字段。

## 失败保留机制

某源本次抓取失败(3 次重试后仍失败,如 Cloudflare 拦截)时:

1. **快照不落盘** —— 本次没有该源的新文件,仓库里保留它最后一次成功的快照。
2. **`index.json` 继承旧指向** —— `fetch_data.py` 会在抓取前拉一次上一次的 `index.json`,把失败源的 `latest` 指针原样保留到本次 `index.json`,客户端读到的永远是有效数据路径(不会指空或丢源)。

> 例如:producthunt 在 07-15 当天因 token 失效被 401 拦截,`index.latest.producthunt` 仍指向 `2026-07-14/...`,客户端照常能拉到 07-14 的数据。这是设计行为,对应用户「某源偶尔失败不能让 App 空白」的预期。

该机制依赖 gitcode 上一次 `index.json` 可匿名拉取(公开仓库)。首跑(仓库还没有 `index.json`)时无旧指向可继承,失败源在首跑的 `index.json` 中会缺省。

总览同理:本次 AI 生成失败时 `latest_overview` 继承上一次,当日归档文件不落盘(`overview_history` 从上一次索引继承,当天早批次的归档仍可寻址)。

## 限制与注意事项

1. **Product Hunt 源依赖 token**:`PRODUCT_HUNT_KEY`(Developer Token)缺失或失效(401/403)时该源会失败跳过并保留旧指向。token 在 [Product Hunt API Dashboard](https://api.producthunt.com/v2/dashboard) 重新生成、更新仓库 secret 即可恢复。

2. **无历史数据保证**:数据从 workflow 首次成功运行起开始积累。某源若从未成功过,对应目录不会存在。

3. **频率与配额**:每天多批次定时 + 偶发手动触发。不要高频轮询 raw URL,gitcode 有访问频率限制。客户端建议缓存 `index.json` 的 `updated_at` 判断是否需要刷新。

4. **字段可能变化**:各源抓自第三方页面(GitHub Trending / HuggingFace 等)或第三方 API(aihot-featured 来自 aihot.news),若对方改版/接口调整导致字段缺失,会在 `manifest.json` 的 error 中体现。字段语义遵循上述文档,新增字段不破坏旧消费者。

5. **时区**:所有时间戳与文件名路径均为北京时间(UTC+8)。`fetched_at` / `run_at` 带显式 `+0800` 偏移,`_ms` 为 UTC Unix 毫秒(与时区无关)。

6. **gitcode 访问特性**(实测):
   - **优先用官方 API**(`api.gitcode.com/api/v5/.../raw/?ref=news-hub-data`):公开仓库匿名可读,稳定。`raw.gitcode.com` 直链背后是华为云 WAF,部分网络环境(数据中心 IP)会被拦 403。
   - **Content-Type 为 `application/octet-stream`**(API)/ `text/plain`(raw 直链):非 `application/json`。`fetch().json()` / `requests.json()` 按响应体内容解析不受影响;若用严格按响应头判断类型的封装,需手动覆盖类型。
   - **建议缓存**:客户端可缓存 `index.json` 的 `updated_at` 做增量判断,避免无脑轮询。
