"""各源抓取器的纯函数回归(零网络零落盘)。

覆盖:parse_count(sources/github_trending)/ rundown RSS 主路径与 DOM 卡片
(sources/rundown_ai:RSS 解析、pubDate 换算、DOM 卡片字段)/ 厂商新闻日期解析与
Anthropic 列表页通用抽取(sources/openai_anthropic_news)/ 索引结构清洗 /
_retain_recent 历史合并矩阵(仍在 fetch_data 的索引层)。抓取器编排层(RSS 失败退
兜底、子源失败语义、Claude Blog 卡片)在 test_sources_fetch。
_retain_recent 是 history.json 与 overview_history.json 继承语义的唯一实现点,
矩阵钉死后拆分阶段不许漂移。
"""

import fetch_data as fd
from sources import github_trending as gh
from sources import openai_anthropic_news as vendor
from sources import rundown_ai as rundown


# ===== parse_count =====

def test_parse_count_逗号千分位与空白():
    assert gh.parse_count("64,846") == 64846
    assert gh.parse_count(" 12 ") == 12
    assert gh.parse_count("") == 0
    assert gh.parse_count(None) == 0


def test_parse_count_非纯数字归零():
    assert gh.parse_count("1,234 stars") == 0
    assert gh.parse_count("-5") == 0
    assert gh.parse_count("12.5") == 0


# ===== rundown:RSS 主路径(https://www.therundown.ai/feed,标准 RSS 2.0) =====

# 每条含 title / link / pubDate / description(PLUS 副标题)/ category;顺序刻意打乱,
# 并混入重复 slug、无链接条目与坏日期,验证排序 / 去重 / 容错。编排层(RSS 失败退
# DOM 兜底、卡片补封面)的用例在 test_sources_fetch。
RUNDOWN_RSS = """<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0"><channel>
<title>The Rundown AI</title><link>https://www.therundown.ai</link>
<item><title>Older issue</title>
<link>https://www.therundown.ai/articles/older-issue?utm_source=x</link>
<pubDate>Fri, 20 Nov 2026 10:00:00 GMT</pubDate>
<description>PLUS: Use AI to find a job</description><category>ai</category></item>
<item><title>Newest issue</title>
<link>https://www.therundown.ai/articles/newest-issue</link>
<pubDate>Tue, 24 Nov 2026 11:00:00 GMT</pubDate>
<description>plus: Go beyond the browser</description></item>
<item><title>Bad date issue</title>
<link>https://www.therundown.ai/articles/bad-date-issue</link>
<pubDate>not a date</pubDate><description>plain subtitle</description></item>
<item><title>重复 slug 应被去重</title>
<link>https://www.therundown.ai/articles/newest-issue</link>
<pubDate>Wed, 25 Nov 2026 11:00:00 GMT</pubDate></item>
<item><title>无链接条目跳过</title></item>
</channel></rss>"""


def test_rundown_items_from_rss_排序去重_plus剥离_时区换算():
    items = rundown._rundown_items_from_rss(RUNDOWN_RSS)
    # 5 条输入 → 3 条:重复 slug 与无链接条目被跳过(App 列表以 slug 为 key,重复会崩)
    assert [o["slug"] for o in items] == ["newest-issue", "older-issue", "bad-date-issue"]

    newest = items[0]
    assert newest["rank"] == 1
    assert newest["url"] == "https://www.therundown.ai/articles/newest-issue"
    assert newest["subtitle"] == "Go beyond the browser"  # 「plus: 」前缀不分大小写剥掉
    # pubDate RFC 822 → 北京时间:11:00 GMT = 19:00 CST
    assert newest["publishedAt"] == "2026-11-24 19:00"
    # RSS 不带作者与封面:留空串而不是 None(App 端 optString 会把 null 读成 "null"),
    # 由 fetch_rundown_ai 用 /articles 卡片补全
    assert newest["authors"] == "" and newest["coverUrl"] == ""

    older = items[1]
    assert older["rank"] == 2
    assert older["url"] == "https://www.therundown.ai/articles/older-issue"  # 去掉跟踪参数
    assert older["publishedAt"] == "2026-11-20 18:00"

    bad = items[2]
    assert bad["publishedAt"] == ""  # 坏日期解析失败留空,不抛错
    assert bad["subtitle"] == "plain subtitle"  # 无 PLUS 前缀的 description 原样
    assert bad["rank"] == 3  # 无日期条目沉底


def test_rundown_items_from_rss_截到上限并重新编号():
    def _issue(i):
        day = 1 + i % 28  # 30 条铺在 1~28 号(头尾各重复两个日期)
        return (f"<item><title>Issue {i}</title>"
                f"<link>https://www.therundown.ai/articles/issue-{i}</link>"
                f"<pubDate>Sat, {day} Nov 2026 11:00:00 GMT</pubDate></item>")

    xml = "<rss><channel>" + "".join(_issue(i) for i in range(30)) + "</channel></rss>"
    items = rundown._rundown_items_from_rss(xml)
    assert len(items) == rundown.RUNDOWN_MAX_ITEMS
    assert [o["rank"] for o in items] == list(range(1, rundown.RUNDOWN_MAX_ITEMS + 1))
    # 留下的是最新的那些(28 号 … 9 号),最旧的 8 个日期被截掉
    assert items[0]["slug"] == "issue-27" and items[-1]["slug"] == "issue-8"


def test_rundown_items_from_rss_非feed内容与空输入返回空():
    # RSS 地址返回 HTML(源站改版 / 拦截页)、空正文、或条目全部无链接:不抛错,
    # 返回空列表交调用方退 DOM 兜底
    assert rundown._rundown_items_from_rss("<html><body>not a feed</body></html>") == []
    assert rundown._rundown_items_from_rss("") == []
    no_link = "<rss><channel><item><title>无链接</title></item></channel></rss>"
    assert rundown._rundown_items_from_rss(no_link) == []


def test_rundown_pub_date_to_cst_容错():
    assert rundown._pub_date_to_cst("Mon, 23 Nov 2026 15:30:13 GMT") == "2026-11-23 23:30"
    assert rundown._pub_date_to_cst("") == ""
    assert rundown._pub_date_to_cst(None) == ""
    assert rundown._pub_date_to_cst("not a date") == ""


# ===== rundown:/articles DOM 卡片(RSS 正常时补作者封面,失败时整段兜底) =====

def test_rundown_items_from_dom_卡片字段与去重():
    from bs4 import BeautifulSoup

    html = (
        '<a href="/articles/dom-post?utm=x">'
        "<h3>Dom Title</h3>"
        "<p>PLUS: dom sub</p>"
        "<p>Ann \u2022 5 minutes</p>"
        '<img src="https://beehiiv-images-production.s3/pic.jpg">'
        "</a>"
        '<a href="/articles/dom-post"><h3>重复卡</h3></a>'
        '<a href="/articles/no-title"><span>无 h3 标题跳过</span></a>'
        '<a href="https://elsewhere.com/x"><h3>非本站链接跳过</h3></a>'
    )
    items = rundown._rundown_items_from_dom(BeautifulSoup(html, "lxml"))
    assert len(items) == 1
    item = items[0]
    assert item["slug"] == "dom-post"
    assert item["title"] == "Dom Title"
    assert item["subtitle"] == "dom sub"
    assert item["authors"] == "Ann"
    assert item["coverUrl"] == "https://beehiiv-images-production.s3/pic.jpg"
    assert item["publishedAt"] == ""  # DOM 卡片路径天然无日期
    assert item["rank"] == 1


# ===== 厂商新闻日期解析 =====

def test_anthropic_date_to_iso_缩写月():
    assert vendor._anthropic_date_to_iso("Jul 22, 2026") == "2026-07-22"
    assert vendor._anthropic_date_to_iso("Dec 1, 2025") == "2025-12-01"
    assert vendor._anthropic_date_to_iso("22/07/2026") == ""
    assert vendor._anthropic_date_to_iso("") == ""


def test_claude_date_to_iso_缩写月与全月名():
    assert vendor._claude_date_to_iso("Jul 24, 2026") == "2026-07-24"
    assert vendor._claude_date_to_iso("June 18, 2026") == "2026-06-18"
    assert vendor._claude_date_to_iso("Frob 1, 2026") == ""


def test_parse_engineering_date_两级回退():
    assert vendor._parse_engineering_date("Jul 22, 2026") == "2026-07-22"
    assert vendor._parse_engineering_date("2026-05-25") == "2026-05-25"  # ISO 直通
    assert vendor._parse_engineering_date("") == ""
    assert vendor._parse_engineering_date("3 days ago") == ""


# ===== 厂商新闻:Anthropic 列表页通用抽取(2026-11 改版后的结构) =====
#
# 2026-10 改版后 /news、/engineering、claude.com/blog 三个子源解析出 0 条且不报错,
# Anthropic 侧断供一个月(窗口内 244 条全是 OpenAI)。内联 HTML 取自 2026-11-23 存档
# 页面裁剪:class 名保留当期的哈希前缀,断言只依赖结构 —— 解析器不许认哈希 class。

def _soup(html):
    from bs4 import BeautifulSoup

    return BeautifulSoup(html, "lxml")


ANTHROPIC_NEWS_HTML = """
<li class="bxgyUW_row" data-listing-row="row-ipo">
  <div class="bxgyUW_summary">
    <div class="bxgyUW_title"><a class="bxgyUW_title-link" href="/news/ipo-close"><span>
      <h3 class="font-medium">Anthropic announces closing of IPO</h3></span></a></div>
    <div class="bxgyUW_description"><a class="bxgyUW_above-link" href="/news/ipo-close" tabindex="-1">
      <span><p>Today Anthropic announced the closing of its IPO.</p></span></a></div>
    <div class="bxgyUW_category"><a class="wN10Da_link bxgyUW_category-link" href="/news/announcements">Announcements</a></div>
    <div class="bxgyUW_date"><time>Nov 20, 2026</time></div>
  </div>
  <div class="bxgyUW_details" inert="" aria-hidden="true">
    <a class="bxgyUW_details-title" href="/news/ipo-close"><h3>Anthropic announces closing of IPO</h3></a>
  </div>
</li>
<li class="bxgyUW_row" data-listing-row="row-model">
  <div class="bxgyUW_summary">
    <div class="bxgyUW_title"><a class="bxgyUW_title-link" href="/claude-fable-and-mythos-5-2"><span>
      <h3 class="font-medium">Introducing Claude Fable 5.2</h3></span></a></div>
    <div class="bxgyUW_description"><a class="bxgyUW_above-link" href="/claude-fable-and-mythos-5-2">
      <span><p>Our most capable models for daunting technical work.</p></span></a></div>
    <div class="bxgyUW_category"><a class="wN10Da_link" href="/news/announcements">Announcements</a></div>
    <div class="bxgyUW_date"><time>Nov 9, 2026</time></div>
  </div>
</li>
<article class="W1FydW_featured">
  <header class="nUeDbq_header"><p><a class="wN10Da_link" href="/news/announcements">Announcements</a></p>
    <time>Nov 9, 2026</time></header>
  <a class="W1FydW_tileLink" href="/claude-fable-and-mythos-5-2">
    <h2 class="W1FydW_featuredTitle" data-component="Headline">Introducing Claude Fable 5.2</h2>
    <p class="W1FydW_featuredSummary" data-component="Body">Our most capable models for daunting technical work.</p>
  </a>
</article>
<article class="W1FydW_tile">
  <header class="nUeDbq_header"><p><a class="wN10Da_link" href="/news/science">Science</a></p>
    <time>Oct 27, 2026</time></header>
  <a class="W1FydW_mediaLink" href="/research/early-progress-drug-development"><img alt="x" src="https://assets.claude.com/a.jpg"></a>
  <a class="W1FydW_tileLink" href="/research/early-progress-drug-development">
    <h3 class="W1FydW_tileTitle" data-component="Headline">Early progress on accelerating drug development</h3>
    <p class="W1FydW_summary" data-component="Body">How Claude accelerates research.</p>
  </a>
</article>
<nav><h3><a href="/company">Company</a></h3>
  <a tabindex="-1" href="/research/team/alignment">Alignment team</a></nav>
"""

ANTHROPIC_ENGINEERING_HTML = """
<div class="_5NNTzG_carousel-info-body">
  <header class="nUeDbq_header"><p><a class="wN10Da_link" href="/engineering">Engineering</a></p>
    <time class="_5NNTzG_carousel-info-date">Nov 6, 2026</time></header>
  <a class="_5NNTzG_carousel-info-link" href="/research/components-of-agent-memory">
    <h2 class="_5NNTzG_carousel-info-title" data-component="Headline">The components of agent memory</h2>
  </a>
  <p class="_5NNTzG_carousel-info-description" data-component="Body">For Claude to learn from experience, it has to decide what is worth remembering.</p>
</div>
<article class="nUeDbq_article" data-listing-row="article-safety">
  <header class="nUeDbq_header"><time>Nov 13, 2026</time></header>
  <figure class="nUeDbq_imageWrapper"><img alt="" src="https://assets.claude.com/b.jpg"></figure>
  <div class="nUeDbq_meta"><h3 class="nUeDbq_metaTitle" data-component="Headline">
    <a class="nUeDbq_metaTitleLink" href="/research/building-strong-safety-evaluations">Building strong safety evaluations</a></h3></div>
</article>
<article class="nUeDbq_article" data-listing-row="article-memory">
  <header class="nUeDbq_header"><time>Nov 6, 2026</time></header>
  <div class="nUeDbq_meta"><h3 data-component="Headline">
    <a href="/research/components-of-agent-memory">The components of agent memory</a></h3></div>
</article>
<div class="team-strip"><a tabindex="-1" href="/research/team/alignment"><span>Alignment</span></a></div>
"""


def test_vendor_news_列表行_卡片_非news链接_去重():
    items = vendor._items_from_listing(_soup(ANTHROPIC_NEWS_HTML), vendor._claude_date_to_iso)
    by_url = {it["url"]: it for it in items}
    base = "https://www.anthropic.com"

    # 列表行:标题 / 描述 / 分类 / 日期齐全(隐藏的 details 副本不干扰)
    ipo = by_url[f"{base}/news/ipo-close"]
    assert ipo["title"] == "Anthropic announces closing of IPO"
    assert ipo["summary"] == "Today Anthropic announced the closing of its IPO."
    assert ipo["category"] == "Announcements"
    assert ipo["publishedAt"] == "2026-11-20"
    assert ipo["vendor"] == "Anthropic"
    # 文章链接不再统一带 /news/ 前缀:顶级 slug 与 /research/… 也要能收
    assert f"{base}/claude-fable-and-mythos-5-2" in by_url
    research = by_url[f"{base}/research/early-progress-drug-development"]
    assert research["category"] == "Science"
    assert research["summary"] == "How Claude accelerates research."
    assert research["publishedAt"] == "2026-10-27"
    # 同一篇在列表行与精选卡各出现一次 → 按 URL 去重
    assert len(items) == 3
    # 分类页(/news/announcements)与团队页(/research/team/…)不是文章;页脚栏目名没有 time 不算卡片
    assert not any("announcements" in u or "/research/team/" in u or "/company" in u for u in by_url)


def test_vendor_news_同篇两处出现时互补缺失字段():
    # 列表行有描述但没有分类、卡片有分类:合并后两者都有
    html = (
        '<li data-listing-row="r"><a href="/news/x"><span><h3>Title X</h3></span></a>'
        '<div><a href="/news/x"><span><p>Row description.</p></span></a></div>'
        "<time>Nov 20, 2026</time></li>"
        '<article><header><p><a href="/news/product">Product</a></p><time>Nov 20, 2026</time></header>'
        '<a href="/news/x"><h3>Title X</h3></a></article>'
    )
    items = vendor._items_from_listing(_soup(html), vendor._claude_date_to_iso)
    assert len(items) == 1
    assert (items[0]["summary"], items[0]["category"]) == ("Row description.", "Product")


def test_vendor_engineering_轮播带描述_列表行无描述_团队页排除():
    items = vendor._items_from_listing(
        _soup(ANTHROPIC_ENGINEERING_HTML), vendor._parse_engineering_date,
        default_category="Engineering")
    by_url = {it["url"]: it for it in items}
    base = "https://www.anthropic.com"

    memory = by_url[f"{base}/research/components-of-agent-memory"]
    assert memory["summary"].startswith("For Claude to learn from experience")
    assert memory["category"] == "Engineering"
    assert memory["publishedAt"] == "2026-11-06"
    # 列表行只有标题与日期(标题在 <a> 里面,与 /news 卡片相反):分类用子源默认值
    safety = by_url[f"{base}/research/building-strong-safety-evaluations"]
    assert safety["title"] == "Building strong safety evaluations"
    assert safety["summary"] == "" and safety["category"] == "Engineering"
    assert safety["publishedAt"] == "2026-11-13"
    assert len(items) == 2  # 轮播与列表行里的同一篇合并;团队页不计


def test_vendor_listing_改版后的无卡片页面解析出0条不抛错():
    # HTTP 200 但结构全变(或返回维护页):返回空列表,由合并层按「子源失败」处理
    assert vendor._items_from_listing(_soup("<html><body>We will be right back</body></html>"),
                                      vendor._claude_date_to_iso) == []
    stray = "<div><time>Nov 20, 2026</time><h3><a href='/news/x'>T</a></h3></div>"
    assert len(vendor._items_from_listing(_soup(stray), vendor._claude_date_to_iso)) == 1


# ===== 上游索引结构清洗(拉到的旧索引可能是任意 JSON) =====

def test_valid_history_map_双层过滤():
    assert fd._valid_history_map("nope") == {}
    assert fd._valid_history_map(None) == {}
    got = fd._valid_history_map({
        "hackernews": {"2026-08-28": "a.json", "bad-date": "", 2026: "x"},
        123: {"2026-08-28": "y"},
        "stormzhang-ai": "not-a-dict",
        "rundown-ai": {"2026-08-28": "r.json"},
    })
    assert got == {
        "hackernews": {"2026-08-28": "a.json"},  # 空路径与非字符串键被滤
        "rundown-ai": {"2026-08-28": "r.json"},
    }


def test_valid_date_map_单层过滤():
    assert fd._valid_date_map([1, 2]) == {}
    got = fd._valid_date_map({"2026-08-28": "o.json", "": "x", "2026-08-27": 9})
    assert got == {"2026-08-28": "o.json"}


# ===== _retain_recent:history / overview_history 继承合并的唯一实现点 =====

def test_retain_recent_本地覆盖旧值并按日期倒序():
    got = fd._retain_recent(
        {"2026-08-27": "old-27.json", "2026-08-28": "old-28.json"},
        {"2026-08-28": "new-28.json", "2026-08-26": "new-26.json"},
        retention_days=31,
    )
    # 同日本地覆盖旧索引;键按日期倒序(dict 插入序,写出的 JSON 可读)
    assert got == {
        "2026-08-28": "new-28.json",
        "2026-08-27": "old-27.json",
        "2026-08-26": "new-26.json",
    }
    assert list(got.keys()) == ["2026-08-28", "2026-08-27", "2026-08-26"]


def test_retain_recent_起始日期下限():
    got = fd._retain_recent(
        {"2026-07-17": "drop.json", "2026-07-18": "keep.json", "2026-07-19": "k2.json"},
        None,
        retention_days=31,
    )
    # HISTORY_START_DATE = 2026-07-18:更早的快照源覆盖不全,索引一律不收录
    assert got == {"2026-07-19": "k2.json", "2026-07-18": "keep.json"}


def test_retain_recent_保留期截断取最新_n_天():
    previous = {f"2026-08-{d:02d}": f"p{d}.json" for d in range(20, 31)}  # 11 天
    previous.update({f"2026-08-{d:02d}": f"p{d}.json" for d in range(1, 10)})  # 再加 9 天
    got = fd._retain_recent(previous, {"2026-08-30": "local.json"}, retention_days=10)
    assert len(got) == 10
    assert got["2026-08-30"] == "local.json"
    assert list(got.keys()) == sorted(got.keys(), reverse=True)
    assert "2026-08-20" not in got  # 最旧的一天被截掉


def test_retain_recent_两侧皆空():
    assert fd._retain_recent(None, None, retention_days=31) == {}


# ===== _previous_snapshot_url:摘要继承的上一期快照 URL 推导 =====

def test_previous_snapshot_url_同仓同ref推导():
    url = fd._previous_snapshot_url(
        "https://api.gitcode.com/api/v5/repos/X/raw/index.json?ref=news-hub-data",
        "hackernews", "2026-08-28/22-00-data.json")
    assert url == ("https://api.gitcode.com/api/v5/repos/X/raw/hackernews/"
                   "2026-08-28/22-00-data.json?ref=news-hub-data")


def test_previous_snapshot_url_无query与非index形态():
    assert fd._previous_snapshot_url(
        "https://example.test/index.json", "s", "r") == "https://example.test/s/r"
    # 不是 <base>/index.json 形态推不出仓库根,返回空串(调用方退回重新摘要)
    assert fd._previous_snapshot_url("https://example.test/idx", "s", "r") == ""
