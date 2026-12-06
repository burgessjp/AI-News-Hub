"""overview_summary.py 纯函数回归(零 IO,不触 AI/网络)。

钉住:标题判重三规则(原「token<3 豁免」移除)——跨语言同事件重复是历史实锤
(2026-09 回测 47 天 202 期归档 15 对漏网:Shopify/GLM-5.3/GPT-6 Astra/Kimi K3/
DeepSeek V4 Pro/Hy4 等),错一个就是用户可见的重复条目;泛词锚点防误杀
(mattpocock/skills vs Claude Skills API、同公司两条不同新闻)。以及
_parse_result 的「去重后不足 10 条按热度回填」契约——常规批次恒输出 10 条、
回填不破单源 ≤3 / 7 天时效 / URL 去重、回填条目恒非 breaking 且无 AI 点评;
增量批次契约——与上一期 Top10 同事件(URL/标题判重)的条目软降位到非头条
区末尾、不参与回填,breaking 条目豁免。breaking 硬校验——supportRefs 佐证
去重后 ≥2 源且 ≥1 有指标源,breakingReason 含内部黑话(权重/档位/日期…)整条
降级,佐证或行文不达标宁可不上「头条」。
"""

from collections import Counter
from datetime import datetime
import json

import pytest

from common import BEIJING_TZ

import overview_summary as ov


# ===== _tokenize_title:中英边界二次切分 + 英文虚词丢弃 =====

def test_tokenize_中英连写段按边界切开():
    # 「Pro与Grok」若黏成一个 token,containment 判重时 pro 永远匹配不上
    tokens = ov._tokenize_title("DeepSeek V4 Pro与Grok 4.6同日发布")
    assert "pro" in tokens and "grok" in tokens


def test_tokenize_两字符英文虚词丢弃():
    # on 丢弃后「Kimi-K3 on HuggingFace」只多 1 个 token 差,近似包含才能命中
    assert ov._tokenize_title("Kimi-K3 on HuggingFace") == {"kimi", "k3", "huggingface"}


def test_tokenize_中文段保留单字丢弃():
    tokens = ov._tokenize_title("GLM-5.3 和 编程能力开源第一")
    assert "glm" in tokens and "编程能力开源第一" in tokens
    assert "和" not in tokens and "5" not in tokens


# ===== _title_not_duplicate:三规则判重 =====

def _is_dup(first, second):
    """跨源判定:首个标题登记为源 a,判源 b 的第二个标题是否重复。"""
    history = []
    assert ov._title_not_duplicate(first, history, "a")
    return not ov._title_not_duplicate(second, history, "b")


def test_判重_同源近似条目不误杀():
    # GitHub 同 owner 不同仓:owner 共享、只差 1 token,近似包含在同源内会误杀
    # ——语义规则(②③)仅跨源生效,同源内靠 URL 精确去重兜底
    history = []
    assert ov._title_not_duplicate("langchain-ai/langchain", history, "github-trending")
    assert ov._title_not_duplicate("langchain-ai/langgraph", history, "github-trending")
    assert ov._title_not_duplicate("repo-one", history, "github-trending")
    assert ov._title_not_duplicate("repo-two", history, "github-trending")


def test_判重_裸产品名短标题被长标题包含():
    # 2026-08-15 实锤:PH「GLM-5.3」与 aihot 中文报道同事件双条目(token<3 豁免曾放行)
    assert _is_dup("GLM-5.3", "GLM-5.3 发布:编程能力开源第一,并涌现网络安全能力")
    assert _is_dup("GPT-6 Astra", "OpenAI 发布 GPT-6 Astra:1.05M 上下文的计算机操作模型")


def test_判重_完全同token短标题():
    # 2026-08-30 实锤:「Hy4 preview」PH/HN 双条目,Jaccard=1.0 仍被豁免放行
    assert _is_dup("Hy4 preview", "Hy4 preview")


def test_判重_近似包含允许恰多一个token且锚点非泛词():
    # 2026-07-28 实锤:Kimi K3 中英报道,交集 {kimi,k3} 均为专名锚点
    assert _is_dup(
        "Kimi-K3 on HuggingFace",
        "Kimi K3 开源:2.8T MoE 模型与技术报告")


def test_判重_跨语言长标题走重合度规则():
    # 2026-09-11 实锤:Shopify 中英报道,交集 5 个专名、Jaccard≈0.42,够不着 0.5
    assert _is_dup(
        "Shopify is moving from React Native back to Swift and Kotlin",
        "Shopify 宣布从 React Native 全面迁回 Swift 和 Kotlin 原生开发")


def test_判重_跨站英文同事件走重合度规则():
    # 2026-08-18 实锤:Cursor Origin 两条报道,交集 {cursor,origin,github}
    assert _is_dup(
        "Cursor 推出 Origin 代码托管服务,作为 GitHub 的替代方案",
        "Cursor's Origin hits GitHub on its worst day")


def test_判重_纯英文高重合原路径保留():
    assert _is_dup("Foo bar baz qux quux", "Foo bar baz qux zzz")


def test_防误杀_泛词锚点拦住skills同名不同事件():
    # 2026-08-21 实锤反例:skills 是泛词,仓库 vs 平台 API 不是同事件
    assert not _is_dup(
        "mattpocock/skills",
        "Claude Platform 正式上线 Computer Use、Skills API 与 Files API,新增浏览器操作工具")


def test_防误杀_同公司两条不同新闻():
    # 只有公司名/泛词重合,交集无专名锚点、重合度不够,均不得误杀
    assert not _is_dup(
        "OpenAI 正为一切构建 AI 智能体,但用户会愿意交出控制权吗?",
        "OpenAI 首席全球事务官勒汉恩:公众、企业要为 AI 网络攻击做好防御准备")
    assert not _is_dup(
        "Cloudflare 推出 Billable Usage API:为自助账户提供程序化成本可见性",
        "Cloudflare 推出 @cloudflare/computer 预览版:为智能体提供虚拟文件系统")
    assert not _is_dup(
        "Anthropic 让 Claude 自主训练模型以缓解对齐失败",
        "联邦法官裁定特朗普政府将 Anthropic 列入黑名单违法")


def test_防误杀_池级压测实锤的弱锚点类():
    # 全部来自 2026-09 池级压测(8 源 × top8 整池送判重)的真实误杀样本:
    # 产品线名/协议名/型号后缀/参数规模/通用名词,单靠它们当锚点必误杀
    assert not _is_dup(  # chatgpt:同产品两条不同功能新闻
        "Testing ads in ChatGPT",
        "ChatGPT 桌面端支持导入其他智能体工作数据")
    assert not _is_dup(  # flash 型号后缀:不同厂商共用
        "GLM-5.3-Flash", "Qwen3.8-Flash-Next 开源:Qwen4 架构早期预览")
    assert not _is_dup(  # labs 公司后缀
        "Black Forest Labs teaches video AI to run robots", "Poth Labs")
    assert not _is_dup(  # 3b 参数规模:不同模型
        "Tines 3B", "Ling-3.0-tiny 正式开源:1.3B 激活参数如何进入真实任务")
    assert not _is_dup(  # code 产品线:Claude Code 两条不同新闻
        "Auto mode is now the default in Claude Code for Pro",
        "Claude Code 会话间可互发消息")
    assert not _is_dup(  # world 通用名词
        "Code as Worlds: Agentic Discovery of Executable", "GPU World")
    assert not _is_dup(  # 虚词凑交集:for/the/language 曾凑满 3 个交集
        "Flint: A Visualization Language for the AI Era",
        "Kronos: A Foundation Model for Financial Markets")


# ===== _parse_result:ref 回填 + 去重 + 回填补足 10 条 =====

DAY = "2026-08-29"
FRESH_S = int(datetime(2026, 8, 29, 12, 0, tzinfo=BEIJING_TZ).timestamp())
STALE_S = int(datetime(2026, 8, 10, 12, 0, tzinfo=BEIJING_TZ).timestamp())  # 早于 7 天闸
FETCHED_MS = int(datetime(2026, 8, 29, 8, 0, tzinfo=BEIJING_TZ).timestamp()) * 1000
BREAKING_DATES = {DAY, "2026-08-28"}


def _hn(title, url, score=100, ts=FRESH_S):
    return {"title": title, "target_url": url, "score": score, "descendants": 10, "time": ts}


def _gh(name, url, today=100):
    return {"owner": "o", "name": name, "url": url, "starsToday": today,
            "totalStars": 1000, "description": "d"}


def _ph(name, url, votes=100, rank=1, created="2026-08-29T02:00:00Z"):
    return {"name": name, "url": url, "votesCount": votes, "commentsCount": 5,
            "dailyRank": rank, "createdAt": created}


def _ai(title, url, score=80, published="2026-08-29T02:00:00Z"):
    return {"title": title, "permalink": url, "score": score, "source": "s",
            "summary": "sum", "publishedAt": published}


def _ref(ref, analysis="点评", breaking=False, support_refs=None):
    o = {"ref": ref, "analysis": analysis, "breaking": breaking,
         "breakingReason": "证据" if breaking else ""}
    if support_refs is not None:
        o["supportRefs"] = support_refs
    return o


def _e2e_snapshots():
    """4 源 × 4~5 条;hn:3/4 热度刻意最高(若单源 ≤3 失守,回填会先取 hn 备选)。"""
    return {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Shopify is moving from React Native back to Swift and Kotlin",
                "https://e.dev/shopify", 1153),
            _hn("Alpha launch day notes", "https://e.dev/a", 60),
            _hn("Beta tool reaches v2", "https://e.dev/b", 50),
            _hn("Delta hot spare item", "https://e.dev/d", 900),
            _hn("Echo hot spare item", "https://e.dev/e", 800),
        ]},
        "github-trending": {"fetched_at_ms": FETCHED_MS, "items": [
            _gh("repo-one", "https://gh.dev/1", 500),
            _gh("repo-two", "https://gh.dev/2", 400),
            _gh("repo-three", "https://gh.dev/3", 300),
            _gh("repo-four", "https://gh.dev/4", 200),
        ]},
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            _ph("Anysite.io", "https://ph.dev/1", 400, 1),
            _ph("Cool app", "https://ph.dev/2", 230, 5),
            _ph("Cline Desktop", "https://ph.dev/3", 200, 6),
            _ph("Quiet launch", "https://ph.dev/4", 100, 6),
        ]},
        # 权重 90/80/70/60:备用池中 aihot:1 归一化热度 88%,仅次于被单源闸拦住的 hn 备选
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("Shopify 宣布从 React Native 全面迁回 Swift 和 Kotlin 原生开发",
                "https://aihot.news/x1", 90),
            _ai("Anthropic 裁决与治理观察", "https://aihot.news/x2", 80),
            _ai("卡尔的AI沃茨实测随记", "https://aihot.news/x3", 70),
            _ai("前沿周报精选导读", "https://aihot.news/x4", 60),
        ]},
    }


def test_解析端到端_同事件去重后按热度回填保满10条():
    snapshots = _e2e_snapshots()
    # 10 个 ref:hn:0(breaking,佐证 aihot:0 同事件中文报道)与 aihot:0 本体
    ai_data = {"digest": "综述", "items": [
        _ref("hackernews:0", breaking=True, support_refs=["aihot-featured:0"]),
        _ref("hackernews:1"), _ref("hackernews:2"),
        _ref("github-trending:0"), _ref("github-trending:1"), _ref("github-trending:2"),
        _ref("producthunt:0"), _ref("producthunt:1"), _ref("producthunt:2"),
        _ref("aihot-featured:0"),
    ]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)

    # 契约一:恒 10 条(aI 候选 10 条去重剩 9,回填 1 条)
    assert len(result) == 10
    # 契约二:同事件只留一档位更高的英文原报道,中文转载被去掉
    shopify = [e for e in result if "shopify" in e["title"].lower()]
    assert len(shopify) == 1 and shopify[0]["source"] == "hackernews"
    # 契约三:回填条目无 AI 点评、恒非 breaking,来自单源未满上限的源
    # (PH 模型自选上限 2 条裁掉第 3 条 + aihot:0 与 hn:0 同事件去重,共缺 2 条由 aihot 备选回填)
    backfilled = [e for e in result if e["comment"] == ""]
    assert len(backfilled) == 2
    assert backfilled[0]["title"] == "Anthropic 裁决与治理观察"
    assert backfilled[0]["breaking"] is False
    # 契约四:PH <=2、其余单源 <=3(hn 备选热度全网最高,若闸失守回填会先取 hn 备选)
    counts = Counter(e["source"] for e in result)
    assert counts["producthunt"] == 2
    assert all(c <= 3 for c in counts.values()) and counts["aihot-featured"] == 2
    # 契约五:URL 全唯一 + breaking 排最前
    assert len({e["url"] for e in result}) == 10
    assert result[0]["breaking"] is True and result[0]["breakingReason"]


def test_解析端到端_备用池全过期时不硬凑保持原数():
    # 回填不得为凑数破坏 7 天时效硬闸:备用全 stale → 维持 9 条,不塞旧闻
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Fresh lead story", "https://e.dev/1"),
            _hn("Fresh second story", "https://e.dev/2"),
            _hn("Fresh third story", "https://e.dev/3"),
            _hn("Stale spare one", "https://e.dev/4", ts=STALE_S),
            _hn("Stale spare two", "https://e.dev/5", ts=STALE_S),
        ]},
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            _ph("One", "https://ph.dev/1"), _ph("Two", "https://ph.dev/2"),
            _ph("Three", "https://ph.dev/3"),
            _ph("Stale", "https://ph.dev/4", created="2026-08-01T02:00:00Z"),
        ]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("一", "https://aihot.news/1"), _ai("二", "https://aihot.news/2"),
            _ai("三", "https://aihot.news/3"),
            _ai("旧闻", "https://aihot.news/4", published="2026-08-01T02:00:00Z"),
        ]},
    }
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0"), _ref("hackernews:1"), _ref("hackernews:2"),
        _ref("producthunt:0"), _ref("producthunt:1"), _ref("producthunt:2"),
        _ref("aihot-featured:0"), _ref("aihot-featured:1"), _ref("aihot-featured:2"),
    ]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    # PH 模型自选上限 2 条裁掉第 3 条,且备用池全过期不硬凑 → 维持 8 条
    assert len(result) == 8
    assert all(e["comment"] for e in result)  # 无回填条目


def test_解析端到端_breaking时效窗外强制降级():
    # AI 标了 breaking 但条目日期不在窗口(数据日期/前一天)→ 强制降级。
    # 条目本身在 7 天时效闸内(3 天前),所以仍在候选池里;过期条目见下一个用例
    three_days_ago = int(datetime(2026, 8, 26, 12, 0, tzinfo=BEIJING_TZ).timestamp())
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Big recent launch", "https://e.dev/recent", ts=three_days_ago),
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("hackernews:0", breaking=True)]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert len(result) == 1 and result[0]["breaking"] is False
    assert result[0]["breakingReason"] == ""


def test_解析端到端_过期条目不进候选_AI点名也丢弃():
    # 发布超 7 天的条目在切片前已被滤出候选池(不进 prompt);AI 若仍点名该序号,
    # 解析侧按「候选里没有这个下标」丢弃,而不是把过期条目放回 Top10
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Big old launch", "https://e.dev/old", ts=STALE_S),
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("hackernews:0", breaking=True)]}
    assert ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY) == []
    # 不传 data_today(旧调用方口径):不过滤,行为同 2026-11 之前(保留条目、降级 breaking)
    legacy = ov._parse_result(ai_data, snapshots, BREAKING_DATES)
    assert len(legacy) == 1 and legacy[0]["breaking"] is False


# ===== 时效闸前移:过期条目在切片前滤出候选池(2026-11) =====
#
# 此前 7 天闸只管回填,AI 自选条目没有数据侧闸 —— 2026-10-24~11-23 一个月里 34 条
# 发布超 7 天的 Top10 条目(全是 HF Papers:老论文持续受关注,列表前 10 里常只有
# 1 篇是 7 天内发布的),全凭模型自觉遵守 prompt 的时效规则。

def _paper(title, url, upvotes, published):
    return {"title": title, "url": url, "upvotes": upvotes, "summary": "s",
            "published": published}


def test_extract_items_过期条目在切片前过滤_名额让给后面更新的():
    # 12 篇里前 10 篇是老论文,只有末尾 2 篇是 7 天内发布:前 8 条的名额不该被占满
    items = [_paper(f"Old paper {i}", f"https://hf.dev/old{i}", 100 - i, "Aug 10, 2026")
             for i in range(10)]
    items += [_paper("New paper A", "https://hf.dev/new-a", 30, "Aug 28, 2026"),
              _paper("New paper B", "https://hf.dev/new-b", 20, "Aug 23, 2026")]
    snap = {"fetched_at_ms": FETCHED_MS, "items": items}
    got = ov._extract_items("huggingface-papers", snap, data_today=DAY)
    assert [(g[0], g[1]) for g in got] == [(10, "New paper A"), (11, "New paper B")]
    # 归一化按入选条目重算并受 SOURCE_HEAT_CAP(HF Papers=85%)封顶;
    # 第 2 篇发布于 Aug 23(距 Aug 29 共 6 天),叠乘 AGE_DECAY_3D_PLUS(0.75):int(56 * 0.75) = 42
    assert [g[6] for g in got] == [85, 42]


def test_extract_items_时效闸含边界_无日期条目保留():
    snap = {"fetched_at_ms": FETCHED_MS, "items": [
        _paper("Boundary paper", "https://hf.dev/b", 50, "Aug 22, 2026"),  # 恰好第 7 天:保留
        _paper("Over boundary", "https://hf.dev/o", 50, "Aug 21, 2026"),    # 第 8 天:滤掉
    ]}
    got = ov._extract_items("huggingface-papers", snap, data_today=DAY)
    assert [g[1] for g in got] == ["Boundary paper"]
    # 无日期条目(判断不了)保留:GitHub trending 用抓取日兜底、厂商新闻缺 publishedAt
    # 时 date_key 为空,都不该被时效闸误杀
    gh = {"fetched_at_ms": FETCHED_MS, "items": [_gh("repo", "https://gh.dev/1")]}
    assert len(ov._extract_items("github-trending", gh, data_today=DAY)) == 1
    oa = {"fetched_at_ms": FETCHED_MS, "items": [
        {"title": "No date", "url": "https://oa.dev/1", "vendor": "OpenAI", "publishedAt": ""}]}
    assert len(ov._extract_items("openai-anthropic-news", oa, data_today=DAY)) == 1


def test_extract_items_不传data_today不过滤():
    # 单测 / 旧调用方不传数据日期:行为同 2026-11 之前,过期条目照常入选
    snap = {"fetched_at_ms": FETCHED_MS, "items": [
        _paper("Old paper", "https://hf.dev/old", 90, "Aug 10, 2026")]}
    assert len(ov._extract_items("huggingface-papers", snap)) == 1


def test_count_stale_只统计过期条目():
    snap = {"fetched_at_ms": FETCHED_MS, "items": [
        _paper("Old", "https://hf.dev/old", 90, "Aug 10, 2026"),
        _paper("New", "https://hf.dev/new", 90, "Aug 28, 2026"),
        "not-a-dict",
    ]}
    assert ov._count_stale("huggingface-papers", snap, DAY) == 1
    assert ov._count_stale("huggingface-papers", snap, "") == 0  # 无数据日期不过滤


def test_总览输入段_过期条目不进prompt_序号保留原始下标():
    items = [_paper("Old paper", "https://hf.dev/old", 90, "Aug 10, 2026"),
             _paper("New paper", "https://hf.dev/new", 30, "Aug 28, 2026")]
    text = ov._build_section("huggingface-papers",
                             {"fetched_at_ms": FETCHED_MS, "items": items}, DAY)
    assert "Old paper" not in text
    # 序号仍是快照里的原始下标(1),解析侧按同一口径取条目
    assert "[1] New paper" in text


# ===== ref 按原始下标回填:候选列表里前面的条目被跳过时不得错位 =====

def test_解析端到端_跳过的条目不挤占ref序号():
    """ref 序号 = 快照原始下标。下标 0 是空标题条目(被跳过)时,旧实现按「候选列表
    位置」取条目,hackernews:1 会错位到下标 2 的条目上 —— 点评写到隔壁条目,且
    没有 titleEcho 时根本发现不了。时效过滤让「前面有条目被跳过」成为常态。"""
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("", "https://e.dev/blank"),                          # 下标 0:空标题,跳过
            _hn("Real target story", "https://e.dev/real", 500),    # 下标 1
            _hn("Neighbour story", "https://e.dev/neighbour", 100),  # 下标 2
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("hackernews:1", analysis="给目标的点评")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    target = [e for e in result if e["url"] == "https://e.dev/real"]
    assert [e["title"] for e in target] == ["Real target story"]
    assert target[0]["comment"] == "给目标的点评"  # 点评落在目标条目上
    # 其余条目都是回填来的(无点评):邻居条目没有拿到本该属于目标的点评
    assert all(e["comment"] == "" for e in result if e["url"] != "https://e.dev/real")


def test_breaking_佐证条目前面有跳过项仍能核验通过():
    # producthunt 下标 0 是空名条目(跳过):旧实现按位置核验会把 ph:2 判成越界,
    # 佐证被吞掉 → 本来满足双源条件的 breaking 被误降级
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Launch day", "https://e.dev/launch", 900)]},
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            _ph("", "https://ph.dev/blank"),
            _ph("Other product", "https://ph.dev/other"),
            _ph("Launch tool", "https://ph.dev/tool", 400),
        ]},
    }
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0", breaking=True, support_refs=["producthunt:2"])]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["title"] == "Launch day" and result[0]["breaking"] is True


def test_解析端到端_同URL双条目仅留一条():
    snapshots = {
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            _ph("Same product", "https://ph.dev/1"),
            _ph("Same product again", "https://ph.dev/1"),
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("producthunt:0"), _ref("producthunt:1")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert len(result) == 1


# ===== breaking 硬校验:supportRefs 佐证 + breakingReason 黑话闸 =====
#
# prompt 规则②(≥2 源且 ≥1 有指标源)原先只靠 AI 自觉,现由数据侧硬校验:
# 佐证源 = 主 ref 源 ∪ supportRefs(逐个按 ref 有效性核验)。

def test_breaking_无佐证单源强制降级():
    # AI 标了 breaking 但没给 supportRefs → 佐证仅主源 1 个,不满足规则②
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Solo big launch", "https://e.dev/solo"),
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("hackernews:0", breaking=True)]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is False and result[0]["breakingReason"] == ""


def test_breaking_佐证全同源不算双源():
    # supportRefs 指向同一源的其它条目:源集合去重后仍只有 1 个源
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Same source event", "https://e.dev/a"),
            _hn("Same source follow-up", "https://e.dev/b"),
        ]},
    }
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0", breaking=True, support_refs=["hackernews:1"])]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is False


def test_breaking_佐证全无指标源降级():
    # rundown-ai + stormzhang-ai 都是无指标源,规则②要求 ≥1 个有指标源
    snapshots = {
        "rundown-ai": {"fetched_at_ms": FETCHED_MS, "items": [
            {"title": "无指标事件", "url": "https://r.dev/a", "subtitle": "s",
             "publishedAt": "2026-08-29 09:00"}]},
        "stormzhang-ai": {"fetched_at_ms": FETCHED_MS, "items": [
            {"summary": "无指标转载", "url": "https://s.dev/a", "source": "X",
             "english": "e", "time": "2026-08-29 10:00"}]},
    }
    ai_data = {"digest": "", "items": [
        _ref("rundown-ai:0", breaking=True, support_refs=["stormzhang-ai:0"])]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is False


def test_breaking_有指标源佐证放行():
    # aihot-featured(score)是有指标源:主源 HN + 佐证 aihot = 2 源含指标源
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Cross source event", "https://e.dev/x", 900)]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("跨源事件中文报道", "https://aihot.news/x", 85)]},
    }
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0", breaking=True, support_refs=["aihot-featured:0"])]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is True and result[0]["breakingReason"]


def test_breaking_编造的佐证ref被忽略():
    # supportRefs 里的无效 ref(未知源/越界/坏格式)不参与佐证计数;
    # 剩一个有效佐证仍凑满 2 源 + 1 指标源 → 保持 breaking
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Real event", "https://e.dev/r", 900)]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("真实佐证", "https://aihot.news/r", 80)]},
    }
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0", breaking=True,
             support_refs=["no-such-source:0", "aihot-featured:99", "坏格式", "aihot-featured:0"])]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is True


def test_breaking_reason含内部黑话整条降级():
    # 历史实锤:AI 写出「aihot-featured权重80,日期09-01」直接上屏(App 里
    # breaking 条目的描述位就是 breakingReason)。黑话闸:命中即降级,宁缺毋滥
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Jargon event", "https://e.dev/j", 900)]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("佐证报道", "https://aihot.news/j", 80)]},
    }
    for reason in ("aihot-featured权重80,日期09-01", "热度档位90%多源报道",
                   "HN 899 分,score 溢出", "佐证 ref 见输入序号 3"):
        ai_data = {"digest": "", "items": [
            {"ref": "hackernews:0", "analysis": "点评", "breaking": True,
             "supportRefs": ["aihot-featured:0"], "breakingReason": reason}]}
        result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
        assert result[0]["breaking"] is False, reason


# ===== breaking 传言闸:reason / analysis / 标题露出未确证措辞即降级 =====
#
# 2026-11-13「黄仁勋辞职」传言两批被标突发:理由自己写着「离任传闻…均无可核实细节」,
# 佐证的「第二源」是聚合源转述同一帖子;2026-11-25 两批把「厂商 preprint + 聚合源转述」
# 当成两个来源交叉坐实,短评里却写「若成立」。prompt 规则四④ 让模型自己把关,这里是
# 数据侧兜底。词表按归档 336 条 breaking 回测校准(会降级 18 条,明确误杀 1 条)。

def _two_source_breaking(reason, analysis="点评", title="Big confirmed launch"):
    """主源 HN + 佐证 aihot(有指标源)的 breaking 候选:其余硬闸全部满足,只剩传言闸。"""
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [_hn(title, "https://e.dev/u", 900)]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("佐证报道", "https://aihot.news/u", 80)]},
    }
    ai_data = {"digest": "", "items": [
        {"ref": "hackernews:0", "analysis": analysis, "breaking": True,
         "supportRefs": ["aihot-featured:0"], "breakingReason": reason}]}
    return ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)


@pytest.mark.parametrize("reason", [
    "多家聚合源同日转述其离任传闻,但均无可核实细节,读者应等待官方口径。",
    "消息未经证实,但热度极高,后续任何官方回应都会改写判断。",
    "OpenAI 据称已内部封存该模型,HN 899 分热议,aihot 同步报道。",
    "若成立,这是 AI 首次参与解决千禧年难题,HN 1660 分已是当日全站最热。",
    "若证明成立,这是理论计算机科学数十年核心问题的一次闭合。",
    "The preprint claims a tight bound, but the proof reportedly has a gap.",
    # 待验证的宣称(2026-11-25 回放实锤:规则④ 上线后模型不再写「若成立」,改写成
    # 「被宣布」并拿「Greg Brockman 转发 Bubeck 的消息」当一手出处)
    "矩阵乘法指数被宣布精确为 9/4,HN 843 分热议,Greg Brockman 转发 Bubeck 的消息构成一手出处。",
    "Jalapeño 宣称超越 Blackwell,OpenAI 官方与 aihot 双源报道,属重大发布。",
    # 当事方还没确认(归档里 0 次出现在 breaking 文字中,零误杀证据)
    "该消息尚未得到 Nvidia 官方确认,HN 899 分热议,aihot 同步报道。",
])
def test_breaking传言闸_reason命中措辞降级(reason):
    result = _two_source_breaking(reason)
    assert result[0]["title"] == "Big confirmed launch"
    assert result[0]["breaking"] is False and result[0]["breakingReason"] == ""
    assert result[0]["comment"] == "点评"  # 条目与短评保留,只摘掉突发标


@pytest.mark.parametrize("analysis", [
    # 「如果 ETH 真被推翻」(2026-10-27 回放):模型把结论当成尚待成立的前提
    "如果 ETH 真被推翻,大量以下界为前提的结果都要重估。",
    "若方法真能复现,生物设计工具链的入口将转向通用模型。",
])
def test_breaking传言闸_条件句带真字也降级(analysis):
    result = _two_source_breaking("这是 AI 参与数学研究的标志性结果,HN 843 分、467 条评论。",
                                  analysis=analysis)
    assert result[0]["breaking"] is False, analysis


def test_breaking传言闸_转述词在官方发布面前不生效():
    # 2026-10-20 回放实锤:「DeepSeek 开源推理引擎」(HN 1371 分)的理由写「多家聚合源
    # 同步转述」,被转述词误降级 —— 官方发布、代码开源本身就是确证,聚合源跟着转述
    # 是正常的多源覆盖
    result = _two_source_breaking(
        "DeepSeek 开源其自研推理引擎,HN 1371 分居当日首位,多家聚合源同步转述,属重大开源。")
    assert result[0]["breaking"] is True
    # 一手发布的措辞只认理由里的:短评里的「开源平台」是就事论事,放不开转述词
    # (2026-09-02:Bloomberg 爆料的短评写「开源平台或受影响」)
    result = _two_source_breaking(
        "Bloomberg 报道 Nvidia 拟收购 Hugging Face,aihot 76 分,多家转载。",
        analysis="Nvidia 拟 129 亿美元收购 Hugging Face,开源平台或受影响。")
    assert result[0]["breaking"] is False
    # 「官方」只认发布动作:「等待官方回应」不是官方发布了
    result = _two_source_breaking("多家聚合源同日转述,均无可核实细节,读者应等待官方回应。")
    assert result[0]["breaking"] is False


def test_breaking传言闸_短评命中也降级():
    # 2026-11-13 08:16 实锤:理由里没有任何传言词(「高热度、低确证的状态」),
    # 只有短评写了「传闻」—— 只扫 reason 会漏掉这一批
    result = _two_source_breaking(
        "该说法在 HN 拿到 2798 分,是当日讨论量最高的话题,Rundown 也跟进报道。",
        analysis="热度来自单一帖子,Rundown 同样未给出可核实来源,要盯的是官方回应而非传闻本身。")
    assert result[0]["breaking"] is False
    assert result[0]["comment"].startswith("热度来自单一帖子")  # 短评原样保留


def test_breaking传言闸_短评里待验证的结论也降级():
    # 2026-11-25 23:52 实锤:理由没露怯,短评自己写「讨论集中在证明是否严谨,
    # 说明社区尚未完全接受」—— 结论还在被验证,不该同时挂突发标
    for analysis in ("HN 上 843 分的讨论集中在证明是否严谨,说明社区尚未完全接受。",
                     "结论仍待数学界逐行核验,应把它当作待验证的信号。"):
        result = _two_source_breaking("这是 AI 参与数学研究的标志性结果,HN 843 分、467 条评论。",
                                      analysis=analysis)
        assert result[0]["breaking"] is False, analysis


@pytest.mark.parametrize("title", [
    "消息称 Anthropic 最快今年 9 月上市",            # 中文传言词(2026-08-11 实锤)
    "Anthropic employee claims general proof of the Riemann Hypothesis",  # 英文宣称
    "Nvidia reportedly nears deal to acquire Hugging Face",
])
def test_breaking传言闸_标题命中降级(title):
    result = _two_source_breaking("多源报道同一事件,HN 899 分,aihot 权重 80。", title=title)
    assert result[0]["breaking"] is False


@pytest.mark.parametrize("reason,analysis", [
    # 官方发布 + 多源「报道」:最常见的正常 breaking,一个词都不能碰
    ("OpenAI 官方发布 GPT-7,HN 1200 分热议,aihot 与 rundown 同日报道,属重大产品发布。", "点评"),
    # 「据报」是「据报道」的子串:署名报道不是传言
    ("据 The Information 报道并经官方确认,协议已签署,HN 800 分,aihot 同步报道。", "点评"),
    # 「据称」排除「数据称」子串(2026-09-08 实锤:「内部数据称」)
    ("OpenAI 官方与 aihot 双源报道,HN 141 分讨论,属重大研究发布。", "OpenAI 发布内部数据称已达到里程碑,HN 141 分讨论。"),
    # 「转发」不收:官方发布配名人转发是把转发当佐证(2026-09-09),不是转载同一条消息
    ("IT之家 78 分 + OpenAI 官方 X 帖 + Emad/Noam 转发,量级罕见。", "点评"),
    # 条件句不带「若…成立/属实/证实/验证/复现」:正常的展望不误杀
    ("OpenAI 官宣开源推理框架,HN 600 分,aihot 同日报道。", "若后续接入主流推理栈,部署成本还会下降。"),
    # 「独立复现」是佐证的意思(2026-09-21 实锤),不是「待复现」
    ("HN 534 分热议 + aihot 76 分独立复现,双源证实跨站追踪。", "点评"),
])
def test_breaking传言闸_正常发布不误杀(reason, analysis):
    result = _two_source_breaking(reason, analysis=analysis)
    assert result[0]["breaking"] is True and result[0]["breakingReason"] == reason


def test_breaking传言闸_简介里的背景传闻不参与():
    # 2026-11-14 实锤:简介写「…而非私生活传闻」是在交代此前的传闻作对比,事件本身
    # (官方回应)已确证 —— 简介不扫,只有 reason / analysis / 标题算数
    snapshots = {
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            dict(_ai("黄仁勋被罢免更多源于高风险业务", "https://aihot.news/u", 85),
                 summary="The Decoder 援引 WSJ 报道称,黄仁勋被罢免更多源于业务风险而非私生活传闻。")]},
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("WSJ on why Huang was ousted", "https://e.dev/u", 700)]},
    }
    ai_data = {"digest": "", "items": [
        {"ref": "aihot-featured:0", "analysis": "点评", "breaking": True,
         "supportRefs": ["hackernews:0"], "breakingReason": "WSJ 与 HN 双源报道,股价跌 5%,属重大进展。"}]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["breaking"] is True


def test_短评防旁白_与分源摘要同一份剥离规则(capsys):
    # 2026-10-20 回放实锤:Top10 短评收尾写「输入未披露具体组件清单与授权条款」——
    # 读者在今日重点里看得到,剥离规则与分源摘要共用
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("DeepSeek just open-sourced its inference engine", "https://e.dev/u", 1371)]}}
    ai_data = {"digest": "", "items": [{"ref": "hackernews:0", "analysis":
        "推理栈开源更能改变部署成本结构。DeepSeek 把内部推理框架全面开源,"
        "HackerNews 上 1371 分居当日首位。输入未披露具体组件清单与授权条款,接入前需自行核对。"}]}
    stats = {}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY, stats=stats)
    assert result[0]["comment"] == (
        "推理栈开源更能改变部署成本结构。DeepSeek 把内部推理框架全面开源,"
        "HackerNews 上 1371 分居当日首位。接入前需自行核对。")
    assert stats["meta_stripped"] == 1
    assert "旁白剥离 1 条" in capsys.readouterr().err


def test_breaking传言闸_stats回收候选与降级数(capsys):
    # 观测值只统计「其余硬闸都过了」的候选:被佐证闸先拦下的不重复计数
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Jensen Huang resigns", "https://e.dev/u", 900)]},
        "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
            _ai("佐证报道", "https://aihot.news/u", 80)]},
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            _ph("Rumor app", "https://ph.dev/r")]},
    }
    ai_data = {"digest": "", "items": [
        # 候选一:佐证齐全,被传言闸降级
        {"ref": "hackernews:0", "analysis": "点评", "breaking": True,
         "supportRefs": ["aihot-featured:0"], "breakingReason": "离任传闻均无可核实细节。"},
        # 候选二:没有佐证(单源,佐证闸先拦),reason 同样带「传闻」但不计入传言闸
        {"ref": "producthunt:0", "analysis": "点评", "breaking": True, "breakingReason": "传闻"},
    ]}
    stats = {}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY, stats=stats)
    assert [e["breaking"] for e in result if e["comment"]] == [False, False]
    assert stats == {
        "echo_present": 0, "echo_dropped": 0, "meta_stripped": 0,
        "breaking_ai": 1, "breaking_demoted": 1,
        "demoted": [{"source": "hackernews", "title": "Jensen Huang resigns", "word": "传闻",
                     "reason": "离任传闻均无可核实细节。"}]}
    assert "breaking 传言闸:降级 1 条(命中措辞:传闻)" in capsys.readouterr().err
    # 不传 stats:返回值不变
    assert len(ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)) == len(result)


# ===== 增量批次:与上一期 Top10 同事件的软降位 =====

def _prev_items(pairs):
    """上一期 Top10 形态:[(source, title, url), ...] → previous_overview['items']。"""
    return [{"source": s, "title": t, "url": u} for s, t, u in pairs]


def test_增量_上期同URL条目软降位到末尾():
    # 两条与上期 URL 精确同命中的条目排在全部新鲜条目之后(稳定排序,
    # 两组内部保持 AI 次序);不再占据榜单头部
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Carryover story", "https://e.dev/carry", 900),
        _hn("Fresh alpha", "https://e.dev/f1", 100),
        _hn("Fresh beta", "https://e.dev/f2", 90),
    ]}}
    prev = _prev_items([("hackernews", "Carryover story yesterday", "https://e.dev/carry")])
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0"), _ref("hackernews:1"), _ref("hackernews:2")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY,
                              previous_items=prev)
    assert [e["title"] for e in result] == ["Fresh alpha", "Fresh beta", "Carryover story"]


def test_增量_上期同事件跨语言标题判重也降位():
    # 上一期是英文原报道、本期中文转述(URL 不同),三规则判重命中同样降位
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Fresh story", "https://e.dev/f", 100),
    ]}, "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
        _ai("Shopify 宣布从 React Native 全面迁回 Swift 和 Kotlin 原生开发",
            "https://aihot.news/carry", 90),
    ]}}
    prev = _prev_items([("hackernews",
                         "Shopify is moving from React Native back to Swift and Kotlin",
                         "https://e.dev/old")])
    ai_data = {"digest": "", "items": [
        _ref("aihot-featured:0"), _ref("hackernews:0")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY,
                              previous_items=prev)
    assert result[0]["title"] == "Fresh story"
    assert result[1]["title"].startswith("Shopify 宣布")


def test_增量_breaking条目豁免软降位():
    # 重大事件的后续进展标 breaking(佐证齐全)→ 仍排最前,不被增量降位挤后
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Big saga progress", "https://e.dev/saga", 900),
        _hn("Fresh minor", "https://e.dev/f", 100),
    ]}, "aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": [
        _ai("大事件进展中文报道", "https://aihot.news/saga", 85)]}}
    prev = _prev_items([("hackernews", "Big saga started yesterday", "https://e.dev/saga")])
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0", breaking=True, support_refs=["aihot-featured:0"]),
        _ref("hackernews:1")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY,
                              previous_items=prev)
    assert result[0]["breaking"] is True and result[0]["title"] == "Big saga progress"


def test_增量_回填池排除上期同事件条目():
    # 备用池里归一化热度最高的条目若是上期同事件,回填跳过它取次高 AI 相关新鲜条目
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Kept AI one", "https://e.dev/k1", 100),
        _hn("Pool carryover LLM", "https://e.dev/carry", 900),
        _hn("Pool fresh LLM", "https://e.dev/pf", 500),
    ]}}
    prev = _prev_items([("hackernews", "Pool carryover LLM last edition", "https://e.dev/carry")])
    ai_data = {"digest": "", "items": [_ref("hackernews:0")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY,
                              previous_items=prev)
    titles = [e["title"] for e in result]
    assert "Pool carryover LLM" not in titles and "Pool fresh LLM" in titles


def test_回填池_过滤通用源非AI杂讯():
    # HN 非 AI 杂谈(邮件/运维)与 PH 非 AI 工具不参与回填;PH 带 AI topic 放行
    snapshots = {
        "hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
            _hn("Kept AI story", "https://e.dev/k1", 100),
            _hn("Why I cannot sell you a 1 euro email inbox", "https://e.dev/mail", 900),
        ]},
        "producthunt": {"fetched_at_ms": FETCHED_MS, "items": [
            {"name": "Episode", "url": "https://ph.dev/ep", "votesCount": 300,
             "commentsCount": 20, "dailyRank": 1, "tagline": "A/B test pages",
             "topics": ["Marketing automation"], "createdAt": "2026-08-29T07:01:00Z"},
            {"name": "AgentLab", "url": "https://ph.dev/al", "votesCount": 150,
             "commentsCount": 10, "dailyRank": 2, "tagline": "Workflow builder",
             "topics": ["Artificial Intelligence"], "createdAt": "2026-08-29T07:01:00Z"},
        ]},
    }
    ai_data = {"digest": "", "items": [_ref("hackernews:0")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    titles = [e["title"] for e in result]
    assert "Why I cannot sell you a 1 euro email inbox" not in titles
    assert "Episode" not in titles
    assert "AgentLab" in titles


def test_增量_无上一期时行为与旧版一致():
    # previous_items=None:不注入判重状态,排序纯按 breaking + AI 次序
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Story one", "https://e.dev/1", 100),
        _hn("Story two", "https://e.dev/2", 90),
    ]}}
    ai_data = {"digest": "", "items": [_ref("hackernews:0"), _ref("hackernews:1")]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert [e["title"] for e in result] == ["Story one", "Story two"]


# ===== _build_previous_section:跨日增量基线与同日重跑保护 =====

def test_上一期段_同日重跑保护不排除当日事件():
    # 每天只跑一次:同日重跑时 prev_date == data_today,不把当日早先批次当成排除基线
    prev = {"dataFetchedAt": int(datetime(2026, 8, 29, 8, 0, tzinfo=BEIJING_TZ).timestamp()) * 1000,
            "digest": "当日早先重跑综述", "items": [
                {"source": "hackernews", "title": "Same day top one", "url": "https://e.dev/p1"}]}
    assert ov._build_previous_section(prev, DAY) == ""


def test_上一期段_跨日增量与近3日冷却条目():
    prev = {"dataFetchedAt": int(datetime(2026, 8, 28, 8, 0, tzinfo=BEIJING_TZ).timestamp()) * 1000,
            "digest": "昨日综述原文", "items": [
                {"source": "hackernews", "title": "Prev edition item", "url": "https://e.dev/p"}]}
    earlier = [{"source": "github-trending", "title": "obra/superpowers", "url": "https://gh.dev/sp"}]
    section = ov._build_previous_section(prev, DAY, earlier_items=earlier)
    assert "2026-08-28" in section
    assert "上一期综述:昨日综述原文" in section
    assert "Prev edition item" in section and "obra/superpowers" in section
    assert "禁止照抄" in section


def test_上一期段_digest与items双缺当首期():
    # 上一期残缺(无综述且无条目):返回空串,generate_overview 不注入、当首期处理
    prev = {"dataFetchedAt": int(datetime(2026, 8, 28, 18, 0, tzinfo=BEIJING_TZ).timestamp()) * 1000,
            "digest": "", "items": []}
    assert ov._build_previous_section(prev, DAY) == ""
    assert ov._build_previous_section(None, DAY) == ""


# ===== digest 风格告警(replay_overview 人工评读用,非硬闸) =====

def test_digest风格告警_模板腔命中():
    hits = ov.digest_style_warnings("今日主线集中在模型开源,开发者应关注工具链重构。")
    assert "今日主线集中在" in hits and "开发者应关注" in hits


def test_digest风格告警_正常导语零命中():
    hits = ov.digest_style_warnings("OpenAI 终止供模型的余波继续扩大,转售生意的脆弱性暴露无遗。")
    assert hits == []


# ===== 点评-条目对应核验:titleEcho =====
#
# 单次调用让模型同时选条+合并+写作,偶发把 A 事件的点评写到 B 事件的 ref 上
# (2026-09-01 回放实锤:Cursor 条目配了芯片点评)。AI 须照抄所选条目标题开头,
# 数据侧精确比对:对不上 → 保留条目(标题/链接来自真实 ref)但丢弃点评、强制
# 非 breaking;echo 缺失从宽(等同旧版,防模型整体漏字段时全量点评被误杀)。

def test_点评核验_echo不匹配丢点评保条目():
    # AI 以为该 ref 是芯片报道(echo 抄的是芯片标题开头),实际 ref 是 Cursor 条目
    snapshots = {
        "rundown-ai": {"fetched_at_ms": FETCHED_MS, "items": [
            {"title": "OpenAI cuts out SpaceX-owned Cursor", "url": "https://r.dev/cursor",
             "subtitle": "s", "publishedAt": "2026-08-29 09:00"},
        ]},
    }
    ai_data = {"digest": "", "items": [
        {"ref": "rundown-ai:0", "titleEcho": "OpenAI's first AI chip brings",
         "analysis": "OpenAI 自研芯片落地,训练推理效率提升", "breaking": True,
         "breakingReason": "多家报道,事件重大"}]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert len(result) == 1
    assert result[0]["title"] == "OpenAI cuts out SpaceX-owned Cursor"  # 条目保留
    assert result[0]["comment"] == ""                                    # 点评丢弃
    assert result[0]["breaking"] is False                                # 连带不信 breaking


def test_点评核验_echo匹配点评保留():
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Chrome drops MV2 extensions including uBlock Origin", "https://e.dev/mv2", 408)]}}
    ai_data = {"digest": "", "items": [
        {"ref": "hackernews:0", "titleEcho": "Chrome drops MV2 e",
         "analysis": "Chrome 下架 MV2 扩展,广告拦截生态受冲击", "breaking": False}]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["comment"] == "Chrome 下架 MV2 扩展,广告拦截生态受冲击"


def test_点评核验_echo短于标题按前缀容忍():
    # 模型抄的长度有漂移(10 字符上下):只要是被实际标题的前缀即算匹配
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Shopify is moving from React Native back to Swift", "https://e.dev/s", 900)]}}
    ai_data = {"digest": "", "items": [
        {"ref": "hackernews:0", "titleEcho": "Shopify is moving",
         "analysis": "Shopify 迁回原生,跨端技术选型代价显现", "breaking": False}]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["comment"] != ""


def test_点评核验_echo缺失从宽保留点评():
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Solo story", "https://e.dev/s", 100)]}}
    ai_data = {"digest": "", "items": [
        {"ref": "hackernews:0", "analysis": "正常点评", "breaking": False}]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert result[0]["comment"] == "正常点评"


def test_增量_无点评回填条目排在有AI点评的carryover条目之后():
    # 排序契约:有 AI 点评优先于无点评回填(回填强制垫底);有评论组内新鲜优先于 carryover
    snapshots = {"hackernews": {"fetched_at_ms": FETCHED_MS, "items": [
        _hn("Carryover AI story", "https://e.dev/carry", 900),
        _hn("Fresh AI story", "https://e.dev/fresh", 500),
        _hn("Pool fresh AI spare", "https://e.dev/pool", 300),
    ]}}
    prev = _prev_items([("hackernews", "Carryover AI story last edition", "https://e.dev/carry")])
    ai_data = {"digest": "", "items": [
        _ref("hackernews:0"), _ref("hackernews:1")]}  # 去重后 2 条,回填补 1 条
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY,
                              previous_items=prev)
    assert [e["title"] for e in result] == [
        "Fresh AI story",        # 新鲜 AI 条目
        "Carryover AI story",    # 有点评 carryover 条目仍排在无点评回填前
        "Pool fresh AI spare",   # 无点评回填条目垫底
    ]


# ===== _extract_items:每源字段提取(2026-10 迁入各源 overview_fields 后钉住) =====

_EXTRACT_CASES = {
    "hackernews": ({"title": "T", "target_url": "https://x.dev/a", "score": 456,
                    "descendants": 9, "time": 1780000000},
                   ("T", "https://x.dev/a", "得分 456 · 评论 9", "")),
    "github-trending": ({"owner": "o", "name": "repo", "url": "https://x.dev/g",
                         "starsToday": 39, "totalStars": 12345, "description": "A tool"},
                        ("o/repo", "https://x.dev/g", "今日 star +39 · 累计 12,345", "A tool")),
    "huggingface-papers": ({"title": "Paper", "url": "https://x.dev/p", "upvotes": 12,
                            "summary": "s", "published": "Jul 8, 2026"},
                           ("Paper", "https://x.dev/p", "upvotes 12", "s")),
    "producthunt": ({"name": "App", "url": "https://x.dev/p", "votesCount": 283,
                     "commentsCount": 12, "dailyRank": 2, "tagline": "tag",
                     "createdAt": "2026-09-29T07:01:00Z"},
                    ("App", "https://x.dev/p", "票 283 · 评论 12 · 日榜#2", "tag")),
    "stormzhang-ai": ({"summary": "中文标题", "url": "https://x.dev/s", "source": "Reddit",
                       "english": "e", "time": "2026-08-29 10:00"},
                      ("中文标题", "https://x.dev/s", "信源 Reddit", "e")),
    "rundown-ai": ({"title": "News", "url": "https://x.dev/r", "subtitle": "sub",
                    "publishedAt": "2026-09-30 08:05"},
                   ("News", "https://x.dev/r", "", "sub")),
    "aihot-featured": ({"title": "精选", "permalink": "https://x.dev/perma", "score": 80,
                        "summary": "s", "source": "TC"},
                       ("精选", "https://x.dev/perma", "权重 80 · TC", "s")),
    "openai-anthropic-news": ({"title": "News", "url": "https://x.dev/o", "vendor": "OpenAI",
                               "category": "Company", "summary": "s"},
                              ("News", "https://x.dev/o", "厂商 OpenAI · Company", "s")),
}

_FIXED_DATES = {
    "rundown-ai": "2026-09-30",       # publishedAt 前 10 字符
    "stormzhang-ai": "2026-08-29",    # time 前 10 字符
}


@pytest.mark.parametrize("src", sorted(_EXTRACT_CASES))
def test_extract_items_每源字段提取钉死(src):
    from common import (beijing_date_key_of_ms, beijing_date_key_of_iso,
                        beijing_date_key_of_en_date)

    item, expected = _EXTRACT_CASES[src]
    snap = {"items": [item], "fetched_at_ms": 1780000000000}
    got = ov._extract_items(src, snap)
    assert len(got) == 1
    index, title, url, metrics, blurb, date_key, pct = got[0]
    assert index == 0 and (title, url, metrics, blurb) == expected
    # 日期口径逐源钉:各分支用对的 helper / 字段,错配当场红
    if src in _FIXED_DATES:
        assert date_key == _FIXED_DATES[src]
    elif src == "hackernews":
        assert date_key == beijing_date_key_of_ms(1780000000 * 1000)
    elif src == "huggingface-papers":
        assert date_key == beijing_date_key_of_en_date("Jul 8, 2026")
    elif src == "producthunt":
        assert date_key == beijing_date_key_of_iso("2026-09-29T07:01:00Z")
    else:
        # github(fallback 抓取日)/ aihot-featured / oai(无日期字段,空串)
        assert date_key in ("", beijing_date_key_of_ms(1780000000000))
    # 单条目归一化:按 SOURCE_HEAT_CAP 封顶
    expected_pct = ov.SOURCE_HEAT_CAP[src]
    assert pct == expected_pct


# ===== _build_section:rundown-ai 的「(抓取日期)」标注 =====

def test_总览输入段_rundown同日发布不标抓取日期_无日期的才标():
    """「(抓取日期)」标注只给没有 publishedAt 的条目(DOM 兜底快照)。

    标注等于告诉模型「这条的日期不可信」:RSS 主路径每条带真实发布时间,恰与抓取日
    同一天也不能标,否则当天发布的刊会被当成旧闻压低。"""
    from common import beijing_date_key_of_ms

    fetched_ms = 1_800_000_000_000
    data_today = beijing_date_key_of_ms(fetched_ms)
    snap = {"fetched_at_ms": fetched_ms, "items": [
        {"title": "同日发布", "url": "https://x.dev/a", "subtitle": "s",
         "publishedAt": f"{data_today} 19:00"},
        {"title": "无日期(DOM 兜底)", "url": "https://x.dev/b"},
    ]}
    text = ov._build_section("rundown-ai", snap, data_today)
    same_day, no_date = text.splitlines()[-2:]
    assert same_day.endswith(f"| {data_today[5:]}"), same_day  # 真实发布日,不带标注
    assert no_date.endswith(f"| {data_today[5:]}(抓取日期)"), no_date


# ===== 快照读取与入口:_load_snapshots / generate_overview(tmp_path 合成 out 目录,AI 打桩) =====
#
# 本地 out/ 目录会被多次运行复用:某源这一批抓取失败时,目录里还留着上一次的旧快照。
# 旧实现按文件名取「每源最新一笔」、不校验是否本批,过期条目混进当天 Top10 而
# missingSources 报空(2026-10-24~11-23 审计:6 个本地批、27 个 Top10 条目)。

BATCH_MS = FETCHED_MS
OLD_MS = int(datetime(2026, 8, 20, 8, 0, tzinfo=BEIJING_TZ).timestamp()) * 1000
NOW = datetime(2026, 8, 29, 11, 1, tzinfo=BEIJING_TZ)
_FOUR_SOURCES = (
    ("github-trending", lambda: _gh("repo", "https://gh.dev/1")),
    ("producthunt", lambda: _ph("Launch tool", "https://ph.dev/tool")),
    ("aihot-featured", lambda: _ai("精选条目", "https://aihot.news/1")),
    ("stormzhang-ai", lambda: {"summary": "中文条目", "url": "https://s.dev/1", "source": "X",
                               "english": "e", "time": "2026-08-29 10:00"}),
)
_MISSING_FOUR = ["hackernews", "openai-anthropic-news", "huggingface-papers", "rundown-ai"]


def _write_snap(root, source, date, time_str, payload):
    d = root / source / date
    d.mkdir(parents=True, exist_ok=True)
    (d / f"{time_str}-data.json").write_text(json.dumps(payload), encoding="utf-8")


def _write_old_hn(root):
    """上一次运行留下的 hackernews 旧快照(热度最高,被读进来必进 Top10)。"""
    _write_snap(root, "hackernews", "2026-08-20", "08-00",
                {"fetched_at_ms": OLD_MS,
                 "items": [_hn("OLD ITEM", "https://e.dev/old", 99999)]})


def _stub_overview_ai(monkeypatch, captured):
    """打开总览阶段:config 放行 + call_llm 记录 prompt 并返回固定点名。"""
    monkeypatch.setattr(ov, "config_ready", lambda: True)
    for key in (ov.ENV_BASE_URL, ov.ENV_MODEL, ov.ENV_API_KEY):
        monkeypatch.setenv(key, "x")

    def fake_llm(system_prompt, user_prompt, base_url, model, api_key, *,
                 timeout, temperature, expect):
        captured.append(user_prompt)
        return {"digest": "综述",
                "items": [{"ref": "github-trending:0", "analysis": "本批评点"}]}

    monkeypatch.setattr(ov.ai_client, "call_llm", fake_llm)


def test_load_snapshots_传batch_ms只认本批快照_不传则取每源最新(tmp_path, capsys):
    _write_old_hn(tmp_path)
    _write_snap(tmp_path, "github-trending", "2026-08-29", "11-01",
                {"fetched_at_ms": BATCH_MS, "items": [_gh("repo", "https://gh.dev/1")]})

    got = ov._load_snapshots(str(tmp_path), batch_ms=BATCH_MS)
    assert set(got) == {"github-trending"}  # 旧快照按缺失处理,并说明是哪一笔
    assert "hackernews 最新快照不属于本批(2026-08-20/08-00)" in capsys.readouterr().err
    # 旧口径(回放工具物化历史槽位):不传 batch_ms 照取每源最新一笔
    assert set(ov._load_snapshots(str(tmp_path))) == {"hackernews", "github-trending"}


def test_load_snapshots_最新一笔损坏或非对象时该源跳过(tmp_path):
    d = tmp_path / "hackernews" / "2026-08-29"
    d.mkdir(parents=True)
    (d / "10-00-data.json").write_text(
        json.dumps({"fetched_at_ms": BATCH_MS, "items": [_hn("ok", "https://e.dev/ok")]}),
        encoding="utf-8")
    (d / "11-01-data.json").write_text("{not json", encoding="utf-8")
    # 最新一笔损坏不回退到更早一笔:当次没写成就当缺失,不拿旧数据顶
    assert ov._load_snapshots(str(tmp_path)) == {}
    (d / "11-01-data.json").write_text(json.dumps([1, 2]), encoding="utf-8")
    assert ov._load_snapshots(str(tmp_path)) == {}  # 非对象同样跳过


def test_generate_overview_本批之外的旧快照不进总览_失败源如实进missingSources(
        tmp_path, monkeypatch):
    captured = []
    _stub_overview_ai(monkeypatch, captured)
    for i, (src, make_item) in enumerate(_FOUR_SOURCES):
        _write_snap(tmp_path, src, "2026-08-29", "11-01",
                    {"fetched_at_ms": BATCH_MS, "items": [make_item()]})
    _write_old_hn(tmp_path)  # hackernews 本批失败,目录里只剩上一次的旧快照

    overview = ov.generate_overview(str(tmp_path), NOW, batch_ms=BATCH_MS)

    assert overview is not None
    assert overview["missingSources"] == _MISSING_FOUR
    assert "OLD ITEM" not in captured[0]  # 没进 prompt
    assert all(e["title"] != "OLD ITEM" for e in overview["items"])
    assert overview["dataFetchedAt"] == BATCH_MS


def test_generate_overview_不传batch_ms沿用每源最新口径(tmp_path, monkeypatch):
    # 回放工具物化历史槽位:各源快照时刻可以不同、也不按 fetched_at_ms 校验
    captured = []
    _stub_overview_ai(monkeypatch, captured)
    for i, (src, make_item) in enumerate(_FOUR_SOURCES):
        _write_snap(tmp_path, src, "2026-08-29", "11-01",
                    {"fetched_at_ms": OLD_MS + i, "items": [make_item()]})
    overview = ov.generate_overview(str(tmp_path), NOW)
    assert overview is not None
    assert overview["missingSources"] == _MISSING_FOUR
    assert overview["dataFetchedAt"] == OLD_MS + len(_FOUR_SOURCES) - 1


def test_generate_overview_本批可用源不足时不调AI(tmp_path, monkeypatch):
    captured = []
    _stub_overview_ai(monkeypatch, captured)
    _write_snap(tmp_path, "github-trending", "2026-08-29", "11-01",
                {"fetched_at_ms": BATCH_MS, "items": [_gh("repo", "https://gh.dev/1")]})
    for src, make_item in _FOUR_SOURCES[1:]:  # 其余三源只有上一次的旧快照
        _write_snap(tmp_path, src, "2026-08-20", "08-00",
                    {"fetched_at_ms": OLD_MS, "items": [make_item()]})
    # 本批只剩 1 个源(< MIN_SOURCES):不生成、不调 AI,交给 index 继承上一次总览
    assert ov.generate_overview(str(tmp_path), NOW, batch_ms=BATCH_MS) is None
    assert captured == []


def test_parse_result_模型自选单源防极端上限_aihot最多5条():
    items = [_ai(f"新闻条目 {i}", f"https://aihot.news/{i}") for i in range(7)]
    snapshots = {"aihot-featured": {"fetched_at_ms": FETCHED_MS, "items": items}}
    ai_data = {"digest": "", "items": [_ref(f"aihot-featured:{i}") for i in range(7)]}
    result = ov._parse_result(ai_data, snapshots, BREAKING_DATES, DAY)
    assert len(result) == ov.MODEL_SOURCE_MAX_ITEMS["aihot-featured"] == 5


def test_generate_aligned_digest_成功采用二次综述_失败回退首次(monkeypatch):
    top = [{"source": "hackernews", "title": "Anthropic and OpenAI statement",
            "metrics": "得分 900", "comment": "两家联合发布后量子密码声明。", "breaking": True,
            "breakingReason": "罕见联署推动后量子迁移。"}]
    aligned_text = "Anthropic 与 OpenAI 罕见联署推动后量子密码迁移，HN 900 分引发工程界广泛响应，标志着安全迁移进入执行窗口。"
    monkeypatch.setattr(ov.ai_client, "call_llm", lambda *a, **kw: {"digest": aligned_text})
    assert ov._generate_aligned_digest(top, DAY, "u", "m", "k", fallback_digest="旧综述") == aligned_text

    # 异常或过短时回退首次综述
    monkeypatch.setattr(ov.ai_client, "call_llm", lambda *a, **kw: (_ for _ in ()).throw(RuntimeError("boom")))
    assert ov._generate_aligned_digest(top, DAY, "u", "m", "k", fallback_digest="旧综述") == "旧综述"
    monkeypatch.setattr(ov.ai_client, "call_llm", lambda *a, **kw: {"digest": "太短"})
    assert ov._generate_aligned_digest(top, DAY, "u", "m", "k", fallback_digest="旧综述") == "旧综述"
