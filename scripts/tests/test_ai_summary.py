"""ai_summary.py 纯函数回归(零 IO,不触 AI/网络)。

钉住两块契约:
 - titleEcho 条目核验 —— 与 overview_summary 同款失败模式:单次调用选条+写作,
   偶发把 A 事件的描述写到 B 条的 ref 上(总览侧 2026-09 回放实锤过 Cursor
   条目配芯片点评;分源摘要卡整卡都是 AI 文本,错配比总览更伤),错绑整条丢弃、
   缺失从宽(防模型整体漏字段时全量误杀)、无效 ref 无从核验从宽;
 - summary_fingerprint 摘要继承指纹 —— top-N (标题,URL) 序列完全相等才允许
   继承上一期 ai_summary_v2(同数据不换皮重写、省一次调用);顺序/标题/URL
   任一变化都不得继承,超出 top-N 的尾部变化不影响(摘要输入只看 top-N);
 - summary_inheritable 继承判定 —— 五道闸(上期快照存在 / 上期有摘要 / prompt
   版本相同 / 指纹一致 / 快照年龄在 INHERIT_MAX_AGE_MINUTES 内)逐个拦截,年龄闸
   含端点、缺 fetched_at_ms 按超龄(指纹不含指标,跨批继承会带过期数字)。
"""

import pytest

import ai_summary as asm


def _hn(title, url, score=100):
    return {"title": title, "target_url": url, "score": score, "descendants": 10}


# ===== _item_title:echo 核验的锚定口径(与各 _fmt_* builder 输入行的标题部分一致) =====

def test_item_title_按源取输入行标题字段():
    assert asm._item_title("hackernews", _hn("T", "https://x.dev/a")) == "T"
    assert asm._item_title("github-trending",
                           {"owner": "o", "name": "r", "url": "https://x.dev/g"}) == "o/r"
    assert asm._item_title("stormzhang-ai",
                           {"summary": "中文摘要当标题", "url": "https://x.dev/s"}) == "中文摘要当标题"
    assert asm._item_title("producthunt", {"name": "App", "url": "https://x.dev/p"}) == "App"
    assert asm._item_title("aihot-featured", {"title": "精选", "url": "https://x.dev/f"}) == "精选"
    # 未知源兜底 title;非 dict 兜底空串
    assert asm._item_title("no-such-source", {"title": "T", "url": "u"}) == "T"
    assert asm._item_title("hackernews", "not-a-dict") == ""


# ===== _clean_entries:titleEcho 核验 + ref 回填 =====

def test_clean_echo不匹配整条丢弃():
    # AI 以为 ref 0 是芯片报道(echo 抄的芯片标题开头),实际是 Cursor 条目
    sliced = [_hn("OpenAI cuts out SpaceX-owned Cursor", "https://x.dev/cursor"),
              _hn("Other story", "https://x.dev/o")]
    parsed = [
        {"title": "芯片发布", "desc": "OpenAI 自研芯片落地", "ref": 0,
         "titleEcho": "OpenAI's first"},
        {"title": "对的故事", "desc": "d", "ref": 1, "titleEcho": "Other stor"},
    ]
    cleaned, present, dropped = asm._clean_entries(parsed, "hackernews", sliced)
    assert [c["title"] for c in cleaned] == ["对的故事"]
    assert present == 2 and dropped == 1
    assert cleaned[0]["url"] == "https://x.dev/o"


def test_clean_echo匹配前缀容忍():
    # 模型抄的长度有漂移(10 字符上下),只要是被锚定标题的前缀即算匹配
    sliced = [_hn("Chrome drops MV2 extensions", "https://x.dev/mv2")]
    parsed = [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "Chrome drop"}]
    cleaned, _, dropped = asm._clean_entries(parsed, "hackernews", sliced)
    assert len(cleaned) == 1 and dropped == 0


def test_clean_echo缺失从宽保留():
    sliced = [_hn("Solo story", "https://x.dev/s")]
    parsed = [{"title": "t", "desc": "d", "ref": 0}]
    cleaned, present, dropped = asm._clean_entries(parsed, "hackernews", sliced)
    assert len(cleaned) == 1 and present == 0 and dropped == 0


def test_clean_无效ref无从核验从宽保留():
    # ref 越界:url 留空、条目保留;echo 虽在但锚定条目不存在,不参与核验
    sliced = [_hn("Solo story", "https://x.dev/s")]
    parsed = [{"title": "t", "desc": "d", "ref": 99, "titleEcho": "whatever"}]
    cleaned, present, dropped = asm._clean_entries(parsed, "hackernews", sliced)
    assert len(cleaned) == 1 and cleaned[0]["url"] == ""
    assert present == 0 and dropped == 0


def test_clean_空title或desc过滤_全空抛异常():
    sliced = [_hn("T", "https://x.dev/a")]
    parsed = [{"title": "", "desc": "d", "ref": 0}, {"title": "t", "desc": "", "ref": 0}]
    with pytest.raises(RuntimeError):
        asm._clean_entries(parsed, "hackernews", sliced)
    # 全部错绑同样清空 → 抛异常(交给上层业务重试)
    with pytest.raises(RuntimeError):
        asm._clean_entries(
            [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "mismatch"}],
            "hackernews", sliced)


def test_clean_锚定口径_github取owner_name_stormzhang取summary():
    gh_items = [{"owner": "o", "name": "repo-x", "url": "https://x.dev/g"}]
    ok = asm._clean_entries(
        [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "o/repo-x"}],
        "github-trending", gh_items)
    assert len(ok[0]) == 1
    sz_items = [{"summary": "中文条目当标题", "url": "https://x.dev/s", "source": "X",
                 "english": "e", "time": "2026-08-29 10:00"}]
    ok2 = asm._clean_entries(
        [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "中文条目当"}],
        "stormzhang-ai", sz_items)
    assert len(ok2[0]) == 1


def test_clean_echo带源前缀放行():
    # oai 输入行是「[0] [OpenAI] Title(category):summary」形态,模型常把 [OpenAI]
    # 连带当标题开头照抄(2026-09-29 生产实锤:3/3 全败皆因 echo 带 vendor 前缀
    # 被整批判错绑)。核验须认可「行内前缀 + 标题」形态——前缀由数据侧按
    # builder 行形态预拼,不靠猜
    oai_items = [{"title": "The Lenfest Institute grows", "url": "https://x.dev/a",
                  "vendor": "OpenAI", "category": "Company", "summary": "s",
                  "publishedAt": "2026-09-29"}]
    parsed = [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "[OpenAI] T"}]
    cleaned, present, dropped = asm._clean_entries(parsed, "openai-anthropic-news", oai_items)
    assert len(cleaned) == 1 and present == 1 and dropped == 0

    sz_items = [{"summary": "中文条目当标题", "url": "https://x.dev/s", "source": "X",
                 "english": "e", "time": "2026-09-29 10:00"}]
    parsed2 = [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "[X] 中文条"}]
    cleaned2, p2, d2 = asm._clean_entries(parsed2, "stormzhang-ai", sz_items)
    assert len(cleaned2) == 1 and d2 == 0


def test_clean_echo带行尾统计段放行():
    # PH 行形态「[0] Pexo（↑283，💬12）：tagline」:模型把「标题+统计开头」连着抄
    # (2026-10-01 生产实锤:15 张卡 11 张 echo 形如 "Pexo（↑283" 被整批判错绑),
    # 核验须认可「标题 + 行尾统计段开头」形态 —— 与 oai "[OpenAI] " 行前缀同族
    ph_items = [{"name": "Pexo", "url": "https://x.dev/p", "votesCount": 283,
                 "commentsCount": 12, "tagline": "t"}]
    parsed = [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "Pexo（↑283"}]
    cleaned, present, dropped = asm._clean_entries(parsed, "producthunt", ph_items)
    assert len(cleaned) == 1 and present == 1 and dropped == 0

    # HN/GH 同族:标题后紧跟「（得分 X」「（今日 +N★」
    hn = [{"title": "Pexo", "target_url": "https://x.dev/h", "score": 456, "descendants": 9}]
    ok = asm._clean_entries([{"title": "t", "desc": "d", "ref": 0,
                              "titleEcho": "Pexo（得分 456"}], "hackernews", hn)
    assert len(ok[0]) == 1 and ok[2] == 0
    gh = [{"owner": "o", "name": "repo", "url": "https://x.dev/g", "starsToday": 39}]
    ok2 = asm._clean_entries([{"title": "t", "desc": "d", "ref": 0,
                               "titleEcho": "o/repo（今日 +39★"}], "github-trending", gh)
    assert len(ok2[0]) == 1 and ok2[2] == 0


def test_clean_echo带行尾统计段的错绑仍拦截():
    # echo 抄的是 B 条「标题+统计」而 ref 指向 A 条 → 任何形态都不匹配,依旧丢弃
    ph_items = [
        {"name": "Pexo", "url": "https://x.dev/a", "votesCount": 283},
        {"name": "Ferndesk", "url": "https://x.dev/b", "votesCount": 1},
    ]
    parsed = [
        {"title": "错绑卡", "desc": "d", "ref": 0, "titleEcho": "Ferndesk（↑1"},
        {"title": "合法卡", "desc": "d", "ref": 0, "titleEcho": "Pexo（↑283"},
    ]
    cleaned, _, dropped = asm._clean_entries(parsed, "producthunt", ph_items)
    assert [c["title"] for c in cleaned] == ["合法卡"] and dropped == 1


def test_clean_echo带源前缀的错绑仍拦截():
    # echo 抄的是 OpenAI 条目开头(带前缀),ref 却指向 Anthropic 条目 → 依旧丢弃
    # (配一条合法卡:单卡全丢按契约抛 RuntimeError,两卡才能观测到选择性丢弃)
    oai_items = [
        {"title": "The Lenfest grows", "url": "https://x.dev/a", "vendor": "OpenAI"},
        {"title": "Giving companies control", "url": "https://x.dev/b", "vendor": "Anthropic"},
    ]
    parsed = [
        {"title": "错绑卡", "desc": "d", "ref": 1, "titleEcho": "[OpenAI] T"},
        {"title": "合法卡", "desc": "d", "ref": 0, "titleEcho": "[OpenAI] T"},
    ]
    cleaned, present, dropped = asm._clean_entries(parsed, "openai-anthropic-news", oai_items)
    assert [c["title"] for c in cleaned] == ["合法卡"] and dropped == 1




# ===== builder 行形态锚点:_emit 单点登记,锚点与行文本不得漂移 =====

_ANCHOR_CASES = {
    "hackernews": [_hn("Pexo", "https://x.dev/a", score=456)],
    "github-trending": [{"owner": "o", "name": "repo", "url": "https://x.dev/g",
                         "starsToday": 39, "totalStars": 1200, "language": "Rust",
                         "description": "d"}],
    "stormzhang-ai": [{"summary": "中文条目", "url": "https://x.dev/s", "source": "X"}],
    "huggingface-papers": [{"title": "Paper", "url": "https://x.dev/p",
                            "upvotes": 12, "summary": "s"}],
    "producthunt": [{"name": "Pexo", "url": "https://x.dev/p", "votesCount": 283,
                     "commentsCount": 12, "tagline": "t"}],
    "rundown-ai": [{"title": "Newsletter", "url": "https://x.dev/r",
                    "subtitle": "sub"}],
    "aihot-featured": [{"title": "精选", "url": "https://x.dev/f", "score": 80,
                        "summary": "s"}],
    "openai-anthropic-news": [{"title": "The Lenfest Institute grows",
                               "url": "https://x.dev/a", "vendor": "OpenAI",
                               "category": "Company", "summary": "s"}],
}


def test_builder_锚点与行文本自洽():
    """每个登记锚点拼出的 (prefix+title+tail) / (title+tail) 必须是真实输入行的
    后缀 —— 行文本与锚点在 _emit 单点生成,任何一侧漂移当场红。"""
    for src, items in _ANCHOR_CASES.items():
        text, anchors = asm.USER_PROMPT_BUILDERS[src](items)
        assert anchors, src
        for idx, (prefix, title, tail) in anchors.items():
            line = next(l for l in text.splitlines() if l.startswith(f"[{idx}] "))
            assert line.endswith(prefix + title + tail), (src, line)
            assert line.endswith(title + tail), (src, line)


def test_clean_echo抄到行尾深处同条仍放行():
    # tail 为标题后的完整行尾(不再截断到统计段开头):模型把同一条行的更长
    # 连续片段抄进 echo 是更强的同条绑定证据,应放行;错绑(抄别条标题)仍拦。
    ph_items = [{"name": "Pexo", "url": "https://x.dev/p", "votesCount": 283,
                 "commentsCount": 12, "tagline": "AI 工具"}]
    parsed = [{"title": "t", "desc": "d", "ref": 0,
               "titleEcho": "Pexo（↑283，💬12）：AI 工具"}]
    cleaned, _, dropped = asm._clean_entries(parsed, "producthunt", ph_items)
    assert len(cleaned) == 1 and dropped == 0


# ===== summary_fingerprint:摘要继承指纹 =====

def test_fingerprint_同topN相等_超出部分不影响():
    a = [_hn(f"t{i}", f"https://x.dev/{i}") for i in range(20)]
    b = list(a[:asm.SOURCE_TOP_N["hackernews"]]) + [_hn("diff", "https://x.dev/z")]
    assert asm.summary_fingerprint("hackernews", a) == asm.summary_fingerprint("hackernews", b)


def test_fingerprint_顺序标题URL变化均不等():
    a = [_hn("t1", "https://x.dev/1"), _hn("t2", "https://x.dev/2")]
    reorder = [a[1], a[0]]
    assert asm.summary_fingerprint("hackernews", a) != asm.summary_fingerprint("hackernews", reorder)
    retitled = [_hn("t1-changed", "https://x.dev/1"), a[1]]
    assert asm.summary_fingerprint("hackernews", a) != asm.summary_fingerprint("hackernews", retitled)
    reurl = [_hn("t1", "https://x.dev/other"), a[1]]
    assert asm.summary_fingerprint("hackernews", a) != asm.summary_fingerprint("hackernews", reurl)


def test_fingerprint_空与非列表():
    assert asm.summary_fingerprint("hackernews", []) == ()
    assert asm.summary_fingerprint("hackernews", None) == ()


# ===== summary_inheritable:摘要继承判定(fetch_data 与 replay_summary 的唯一判定点) =====

_NOW_MS = 1_800_000_000_000
_INHERIT_ITEMS = [_hn("t1", "https://x.dev/1"), _hn("t2", "https://x.dev/2")]


def _prev_snapshot():
    """可继承的上一期快照:带摘要、版本与当前一致、落盘于 30 分钟前。"""
    return {
        "source": "hackernews",
        "items": [dict(o, score=1) for o in _INHERIT_ITEMS],  # 指纹不含指标:得分变了不影响
        "ai_summary_v2": [{"title": "旧标题", "desc": "旧描述", "url": "https://x.dev/1"}],
        "summary_prompt_version": asm.PROMPT_VERSION,
        "fetched_at_ms": _NOW_MS - 30 * 60 * 1000,
    }


def test_summary_inheritable_五道闸逐个拦截():
    ok, why = asm.summary_inheritable(_prev_snapshot(), "hackernews", _INHERIT_ITEMS, _NOW_MS)
    assert (ok, why) == (True, "")

    prev = _prev_snapshot()
    assert asm.summary_inheritable(None, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "no_prev")
    assert asm.summary_inheritable(
        {**prev, "ai_summary_v2": []}, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "no_summary")
    assert asm.summary_inheritable(
        {k: v for k, v in prev.items() if k != "ai_summary_v2"},
        "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "no_summary")
    # 版本闸:上期版本落后 / 领先 / 缺字段,一律不继承(防新旧写作风格混排)
    for bad_version in (asm.PROMPT_VERSION + 1, asm.PROMPT_VERSION - 1, None):
        snap = {**prev, "summary_prompt_version": bad_version}
        if bad_version is None:
            del snap["summary_prompt_version"]
        assert asm.summary_inheritable(
            snap, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "version"), bad_version
    changed = [_hn("t2", "https://x.dev/2"), _hn("t1", "https://x.dev/1")]
    assert asm.summary_inheritable(
        prev, "hackernews", changed, _NOW_MS) == (False, "fingerprint")


def test_summary_inheritable_年龄闸含端点_缺字段按超龄():
    # 指纹不含指标,跨批继承会带过期的得分/star 数字:上一期快照必须够新
    prev = _prev_snapshot()
    limit_ms = asm.INHERIT_MAX_AGE_MINUTES * 60 * 1000
    assert 0 < asm.INHERIT_MAX_AGE_MINUTES <= 180  # 时限须远小于任何排期间隔
    edge = {**prev, "fetched_at_ms": _NOW_MS - limit_ms}
    assert asm.summary_inheritable(edge, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (True, "")
    over = {**prev, "fetched_at_ms": _NOW_MS - limit_ms - 60 * 1000}
    assert asm.summary_inheritable(over, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "age")
    # 缺 fetched_at_ms(0 / 负数 / 时钟倒挂)无从判断年龄 → 拦
    for bad_ms in (0, -1, _NOW_MS + 60 * 1000):
        stale = {**prev, "fetched_at_ms": bad_ms}
        assert asm.summary_inheritable(
            stale, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "age"), bad_ms


def test_summary_inheritable_年龄闸挡住排期间隔的真实场景():
    # 一天一批(间隔约 24h)与晚班→早班(约 10h)两种真实排期都必须重新摘要
    prev = _prev_snapshot()
    for gap_hours in (10, 24, 77):
        aged = {**prev, "fetched_at_ms": _NOW_MS - gap_hours * 3600 * 1000}
        assert asm.summary_inheritable(
            aged, "hackernews", _INHERIT_ITEMS, _NOW_MS) == (False, "age"), gap_hours


# ===== SYSTEM_PROMPTS 组合完整性(2026-10 组合化后钉住) =====

def test_共享规则段在八份_prompt_中各恰出现一次():
    """共享段单点维护后,每份 prompt 必须恰含一次防幻觉规则与 ref 规则——
    0 次 = 组装漏挂(核验/防幻觉静默失效),≥2 次 = 手工往 spec 里复制了旧
    全文(两份漂移的起点)。"""
    for src, text in asm.SYSTEM_PROMPTS.items():
        assert text.count(asm._ANTI_HALLUCINATION_RULE) == 1, src
        assert text.count(asm._ECHO_REF_RULE) == 1, src
        assert "只输出一个 JSON 数组，6 到 10 个对象" in text, src


# ===== prompt v3(2026-11):防旁白 + 聚合源照抄闸 + rundown 输入行带发布日期 =====
#
# 2026-10-24~11-23 数据仓审计:stormzhang-ai 83%、aihot-featured 82% 的卡片与输入摘要近乎
# 相同;读者可见文本里 54 条「输入未披露…」旁白;rundown 79/383 条「值得关注」。

import pytest  # noqa: E402,F811  (上方已 import,此处只为让这一节读起来自洽)


def test_防旁白_按小句剥掉谈论素材的话():
    # 10-24 之后的快照实测 94 句旁白,约三分之一混在有用的句子里:整句丢会把
    # 「标题显示 Gemini 推出了 Decisions API」这个事实一起丢掉
    cases = [
        ("输入未提供更多细节，社区讨论热度集中在模型能力与使用体验上。",
         "社区讨论热度集中在模型能力与使用体验上。"),
        ("该条目得分 862、评论 560，是当日讨论量最大的条目之一，但输入未披露具体攻击面、受影响机型或系统版本。",
         "该条目得分 862、评论 560，是当日讨论量最大的条目之一。"),
        ("标题显示 Gemini 推出了 Decisions API，但原文未提供具体功能、应用场景或开放范围等细节。",
         "标题显示 Gemini 推出了 Decisions API。"),
        ("GPT-6.1 Terra 亮相，但原始信息未披露其功能、性能或发布细节。", "GPT-6.1 Terra 亮相。"),
        ("该版本的具体变更内容输入未提及，但 1.0 里程碑引发社区关注。", "1.0 里程碑引发社区关注。"),
        ("多期讨论 Gemini 4 Carbon 迟迟未推出，标题未给出具体解释，反映外界对其研发进度的关注；TLDR AI 本期也涵盖 GPT-6.2（来源：TLDR AI）",
         "多期讨论 Gemini 4 Carbon 迟迟未推出，反映外界对其研发进度的关注；TLDR AI 本期也涵盖 GPT-6.2（来源：TLDR AI）"),
        # 括号里的旁白只去括号,后半句留着
        ("模型支持 100 万上下文（输入未披露价格），定位企业市场。", "模型支持 100 万上下文，定位企业市场。"),
        # 信源标注原本就没有句末标点,不能被补上一个句号(端侧格式约定是「（来源：X）」收尾)
        ("Freebuff 宣称提供完全免费的编程智能体；原始条目未披露模型、功能范围或限制。（来源：Product Hunt）",
         "Freebuff 宣称提供完全免费的编程智能体。（来源：Product Hunt）"),
    ]
    for desc, expected in cases:
        assert asm.strip_meta_sentences(desc) == expected, desc


def test_防旁白_说事情本身的否定不受影响():
    # 素材指称 + 否定必须成对出现:只认否定词会把「估值尚未披露」这种说事情本身的话砍掉;
    # 「语音输入但没有中文界面」里的「输入」不是主语
    for desc in ("Anthropic 已为首次公开募股定价，上市进程进入关键阶段，但具体定价、募资规模和估值尚未披露。",
                 "工具支持语音输入但没有中文界面，适合英文用户。",
                 "模型支持 100 万上下文，定位企业市场。"):
        assert asm.strip_meta_sentences(desc) == desc, desc


def test_防旁白_全部剥空返回空串():
    assert asm.strip_meta_sentences("输入未披露泄露途径或涉事方回应。") == ""


def test_clean_旁白剥空的条目丢弃_剥过的条目保留():
    sliced = [_hn("Chrome drops MV2 extensions", "https://x.dev/mv2")]
    parsed = [
        {"title": "只有旁白", "desc": "输入未提供更多细节。", "ref": 0},
        {"title": "有内容的卡", "desc": "Chrome 下架 MV2 扩展，广告拦截生态受冲击。输入未披露具体范围。",
         "ref": 0, "titleEcho": "Chrome dro"},
    ]
    stats = {}
    cleaned, present, dropped = asm._clean_entries(parsed, "hackernews", sliced, stats=stats)
    assert [c["title"] for c in cleaned] == ["有内容的卡"]
    assert cleaned[0]["desc"] == "Chrome 下架 MV2 扩展，广告拦截生态受冲击。"
    assert stats == {"meta_stripped": 2, "copy_dropped": 0}


_SZ_SUMMARY = ("Cerebras 宣布部署万亿参数级 AI 模型，展示其晶圆级计算系统承载超大规模模型推理的能力。")


def _sz(summary=_SZ_SUMMARY):
    return [{"summary": summary, "url": "https://x.dev/s", "source": "Hacker News",
             "english": "e", "time": "2026-11-25 10:00"}]


def test_clean_聚合源照抄闸_纯照搬丢弃_有增量分析放行():
    # 纯逐字照搬或仅补几字标签(增量 < COPY_MIN_ADDED_CHARS=15)被判照抄丢弃
    copied_short_add = _SZ_SUMMARY + "（来源：HN）"
    assert asm._copy_similarity(copied_short_add, _SZ_SUMMARY) >= 0.9
    assert asm._is_copied("stormzhang-ai", copied_short_add, {"summary": _SZ_SUMMARY})
    # 在原事实基础上补充 >=15 字增量分析且整体相似度 < 0.9:放行(避免 20 条素材被砍剩 3 条)
    with_analysis = _SZ_SUMMARY + "该消息凸显晶圆级方案在大模型推理场景的进展，对推理硬件格局构成直接挑战。"
    assert not asm._is_copied("stormzhang-ai", with_analysis, {"summary": _SZ_SUMMARY})
    # 压缩成一句 / 换个说法组织过的:保留
    compressed = "Cerebras 宣布部署万亿参数级模型，由其晶圆级系统承载推理。（来源：Hacker News）"
    assert not asm._is_copied("stormzhang-ai", compressed, {"summary": _SZ_SUMMARY})
    stats = {}
    cleaned, _, dropped = asm._clean_entries(
        [{"title": "照搬", "desc": copied_short_add, "ref": 0, "titleEcho": "Cerebras 宣"},
         {"title": "压缩", "desc": compressed, "ref": 0, "titleEcho": "Cerebras 宣"}],
        "stormzhang-ai", _sz(), stats=stats)
    assert [c["title"] for c in cleaned] == ["压缩"] and dropped == 0
    assert stats["copy_dropped"] == 1 and cleaned[0]["url"] == "https://x.dev/s"


def test_clean_照抄闸只对聚合源生效_无摘要不比较():
    # 其它源的 desc 本来就是模型自己写的(输入是标题 + 指标),不设照抄闸;
    # 输入没有 summary 字段时无从比较
    verbatim = [{"title": "t", "desc": _SZ_SUMMARY, "ref": 0, "titleEcho": "Cerebras 宣"}]
    assert len(asm._clean_entries(verbatim, "hackernews", _sz())[0]) == 1
    assert not asm._is_copied("aihot-featured", _SZ_SUMMARY, {"summary": ""})
    assert asm.COPY_CHECK_SOURCES == ("stormzhang-ai", "aihot-featured")


def test_builder_rundown_每行带发布日期_不再带副标题():
    # 2026-11-25 实测:RSS 的副标题是另一条内容的预告,带上它 10/10 的摘要以
    # 「PLUS 副标题提到…」收尾;被摘要的 10 期里 7 期不是近一天的,没有日期分不刷新旧
    text, anchors = asm.USER_PROMPT_BUILDERS["rundown-ai"]([
        {"title": "OpenAI releases GPT-7", "url": "https://x.dev/r1", "subtitle": "PLUS: 另一条预告",
         "publishedAt": "2026-11-25 08:05"},
        {"title": "Older issue", "url": "https://x.dev/r2", "publishedAt": "2026-11-19 13:00"},
        {"title": "No date (DOM fallback)", "url": "https://x.dev/r3", "subtitle": "sub"},
    ])
    lines = text.splitlines()
    assert lines[0].endswith("方括号内是这一期的发布日期）：")
    assert lines[1:] == ["[0] [11-25] OpenAI releases GPT-7",
                         "[1] [11-19] Older issue",
                         "[2] No date (DOM fallback)"]
    assert "PLUS" not in text and "另一条预告" not in text
    # 日期是 prefix 的一部分:模型把「[11-25] 」连带抄进 titleEcho 也能过核验
    assert anchors[0] == ("[11-25] ", "OpenAI releases GPT-7", "")
    cleaned, present, dropped = asm._clean_entries(
        [{"title": "t", "desc": "d", "ref": 0, "titleEcho": "[11-25] OpenAI re"}],
        "rundown-ai", [{"title": "OpenAI releases GPT-7", "url": "https://x.dev/r1",
                        "publishedAt": "2026-11-25 08:05"}])
    assert len(cleaned) == 1 and dropped == 0


def test_prompt_v5_口径落到位():
    assert asm.PROMPT_VERSION == 6
    # 防旁白规则进共享段(八份 prompt 都带)
    for text in asm.SYSTEM_PROMPTS.values():
        assert "不要写「输入未提及」「标题里没有」" in text
    # 聚合源:要输入之外的组织,不再说「重新归纳」;rundown 不再要求「为什么值得关注」、
    # 不再提 PLUS 副标题,并要求按发布日期分新旧
    for src in ("stormzhang-ai", "aihot-featured"):
        text = asm.SYSTEM_PROMPTS[src]
        assert "输入摘要之外的组织" in text and "原样搬" in text
        assert "重新归纳" not in text
    rundown = asm.SYSTEM_PROMPTS["rundown-ai"]
    for gone in ("PLUS", "为什么值得关注", "副标题"):
        assert gone not in rundown, gone
    assert "发布日期" in rundown and "旧刊" in rundown


def test_clean_聚合源照抄闸_保底保留避免20条砍剩1条():
    # 真实批里模型输出 >=6 条,1 条合规 + 6 条被照抄闸拦下时,保底按相似度低到高补足到 COPY_MIN_KEEP(6)
    items = [
        {"summary": _SZ_SUMMARY, "url": f"https://x.dev/s{i}", "source": "HN"}
        for i in range(7)
    ]
    compressed = "Cerebras 宣布部署万亿参数级模型，由其晶圆级系统承载推理。（来源：HN）"
    copied_light = _SZ_SUMMARY + "（来源：HN）"
    copied_heavy = _SZ_SUMMARY
    parsed = [
        {"title": "合规", "desc": compressed, "ref": 0, "titleEcho": "Cerebras 宣"},
        {"title": "轻度照搬", "desc": copied_light, "ref": 1, "titleEcho": "Cerebras 宣"},
    ] + [
        {"title": f"完全照搬{i}", "desc": copied_heavy, "ref": i, "titleEcho": "Cerebras 宣"}
        for i in range(2, 7)
    ]
    stats = {}
    cleaned, _, _ = asm._clean_entries(parsed, "stormzhang-ai", items, stats=stats)
    assert len(cleaned) == asm.COPY_MIN_KEEP
    assert cleaned[0]["title"] == "合规"
    assert cleaned[1]["title"] == "轻度照搬"
    assert stats["copy_dropped"] == 1


def test_clean_全局硬截断10条():
    items = [{"title": f"Item {i}", "url": f"https://x.dev/{i}"} for i in range(15)]
    parsed = [{"title": f"标题{i}", "desc": f"正文内容足够长{i}", "ref": i, "titleEcho": f"Item {i}"}
              for i in range(15)]
    cleaned, _, _ = asm._clean_entries(parsed, "hackernews", items)
    assert len(cleaned) == asm.MAX_SUMMARY_ITEMS == 10
