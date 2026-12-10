"""各源抓取器编排层回归(requests_mock 拦截 sources.httpio.SESSION,零真实网络零落盘)。

钉住 fetch_<name>() 的多子源编排语义 —— 哪些失败只告警降级、哪些必须抛异常交
fetch_with_retry 重试、meta 里落什么供排查。纯解析函数的用例在 test_fetch_pure:
 - rundown_ai:RSS 主路径 + /articles 卡片补作者封面 / RSS 失败退 DOM 兜底;
 - openai_anthropic_news:四子源合并 + 子源解析 0 条即失败 + Claude Blog 卡片。
"""

from datetime import datetime

import pytest
import requests

from common import BEIJING_TZ
from sources import openai_anthropic_news as vendor
from sources import rundown_ai as rundown
from test_fetch_pure import ANTHROPIC_ENGINEERING_HTML, ANTHROPIC_NEWS_HTML, RUNDOWN_RSS

# /articles 首屏卡片(2026-11 改版后每页约 8 张,无日期):封面只认 beehiiv 图
RUNDOWN_DOM = (
    '<a href="/articles/newest-issue?utm_source=x">'
    "<h3>Newest issue</h3>"
    "<p>PLUS: Go beyond the browser</p>"
    "<p>Ann \u2022 5 minutes</p>"
    '<img src="https://beehiiv-images-production.s3/newest.jpg">'
    "</a>"
    '<a href="/articles/older-issue"><h3>Older issue</h3>'
    '<img src="https://img.example/avatar.png"></a>'
    '<a href="/articles/not-in-rss"><h3>Only on page</h3></a>'
)


def _mock_rss(requests_mock, body=None, exc=None):
    if exc is not None:
        requests_mock.get(rundown.RUNDOWN_RSS_URL, exc=exc)
    else:
        requests_mock.get(rundown.RUNDOWN_RSS_URL, text=body)


# ===== rundown_ai:RSS 主路径 + 卡片补全 / 兜底 =====

def test_fetch_rundown_rss正常_卡片只补作者与封面(requests_mock):
    _mock_rss(requests_mock, body=RUNDOWN_RSS)
    requests_mock.get(rundown.RUNDOWN_ARTICLES_URL, text=RUNDOWN_DOM)

    items, meta = rundown.fetch_rundown_ai()

    assert meta == {"listSource": "rss"}
    # 条目以 RSS 为准:卡片里有、RSS 里没有的 not-in-rss 不进快照
    assert [o["slug"] for o in items] == ["newest-issue", "older-issue", "bad-date-issue"]
    newest = items[0]
    assert newest["authors"] == "Ann"
    assert newest["coverUrl"].endswith("/newest.jpg")
    assert newest["title"] == "Newest issue"
    assert newest["publishedAt"] == "2026-11-24 19:00"
    # 非封面图(作者头像)不补
    assert items[1]["coverUrl"] == "" and items[1]["authors"] == ""


def test_fetch_rundown_rss正常_卡片抓取失败只告警_封面留空(requests_mock, capsys):
    _mock_rss(requests_mock, body=RUNDOWN_RSS)
    requests_mock.get(rundown.RUNDOWN_ARTICLES_URL, exc=requests.exceptions.ConnectTimeout())

    items, meta = rundown.fetch_rundown_ai()

    assert meta == {"listSource": "rss"}
    assert len(items) == 3
    assert all(o["coverUrl"] == "" and o["authors"] == "" for o in items)
    assert "封面补全跳过" in capsys.readouterr().err


def test_fetch_rundown_rss失败_退dom兜底并标记来源(requests_mock, capsys):
    _mock_rss(requests_mock, exc=requests.exceptions.ConnectionError())
    requests_mock.get(rundown.RUNDOWN_ARTICLES_URL, text=RUNDOWN_DOM)

    items, meta = rundown.fetch_rundown_ai()

    assert meta == {"listSource": "dom-fallback"}
    assert [o["slug"] for o in items] == ["newest-issue", "older-issue", "not-in-rss"]
    assert [o["rank"] for o in items] == [1, 2, 3]
    assert all(o["publishedAt"] == "" for o in items)  # 兜底路径天然无日期
    assert "RSS 主路径失败" in capsys.readouterr().err


def test_fetch_rundown_rss返回非feed页面_按失败退dom兜底(requests_mock):
    # HTTP 200 但正文是 HTML(源站改版 / 拦截页):解析 0 条等同失败
    _mock_rss(requests_mock, body="<!DOCTYPE html><html><body>Maintenance</body></html>")
    requests_mock.get(rundown.RUNDOWN_ARTICLES_URL, text=RUNDOWN_DOM)

    items, meta = rundown.fetch_rundown_ai()

    assert meta == {"listSource": "dom-fallback"}
    assert len(items) == 3


def test_fetch_rundown_rss与卡片均失败_抛异常交重试(requests_mock):
    _mock_rss(requests_mock, exc=requests.exceptions.ConnectionError())
    requests_mock.get(rundown.RUNDOWN_ARTICLES_URL, exc=requests.exceptions.ConnectionError())

    with pytest.raises(RuntimeError):
        rundown.fetch_rundown_ai()


def test_fetch_rundown_健康哨兵能分辨兜底():
    # 契约:RSS 正常条数 ≥ min_items;DOM 兜底(首屏约 8 张)< min_items → 触发哨兵。
    # 旧下限 8 恰等于兜底条数,兜底跑了两个多月零告警
    assert rundown.RUNDOWN_MAX_ITEMS >= rundown.META["min_items"] > 8


# ===== openai_anthropic_news:四子源合并 + 子源解析 0 条即失败 =====
#
# 2026-10 改版后 Anthropic 三个子源解析出 0 条且不报错(「空列表不算失败」+
# min_items=0 豁免),断供一个月无人知;期间 5 个全空快照还盖掉了 index.latest。

VENDOR_NOW = datetime(2026, 11, 21, 12, 0, tzinfo=BEIJING_TZ)  # 2 天窗口的 cutoff = 11-19
VENDOR_QUIET_NOW = datetime(2026, 11, 23, 12, 0, tzinfo=BEIJING_TZ)  # cutoff = 11-21:夹具里最新一条也已出窗
NO_CARDS_HTML = "<html><body>We will be right back</body></html>"

OPENAI_RSS = """<?xml version="1.0"?><rss version="2.0"><channel><title>OpenAI News</title>
<item><title>Introducing GPT-6</title><link>https://openai.com/index/introducing-gpt-6/</link>
<pubDate>Fri, 20 Nov 2026 10:00:00 GMT</pubDate><description>A new model.</description>
<category>Release</category></item>
<item><title>Introducing GPT-6</title><link>https://openai.com/index/introducing-gpt-6/</link>
<pubDate>Fri, 20 Nov 2026 10:00:00 GMT</pubDate></item>
<item><title>Old post</title><link>https://openai.com/index/old/</link>
<pubDate>Mon, 02 Nov 2026 10:00:00 GMT</pubDate></item>
</channel></rss>"""

# claude.com/blog 的「Articles」卡片:类型 | 日期 | 标题 | 摘要 | 话题标签
CLAUDE_BLOG_HTML = """
<a href="/resources/articles/interactive-connectors" class="ResourceCard-module__featured">
  <div class="ResourceCard-module__header"><span class="ResourceCard-module__type">Article</span>
    <span class="ResourceCard-module__meta">Nov 10, 2026</span></div>
  <div class="ResourceCard-module__body">
    <h3 class="ResourceCard-module__title">Your apps can now open in Claude</h3>
    <p>Our partners can now embed their apps directly in Claude.</p>
  </div>
  <div class="ResourceCard-module__tags"><span>Claude apps</span><span>MCP</span></div>
</a>
<a href="/resources/articles/linked-billing" class="ResourceCard-module__card">
  <div class="ResourceCard-module__header"><span>Article</span>
    <span class="ResourceCard-module__meta">Nov 17, 2026</span></div>
  <h3 class="ResourceCard-module__title">Linked billing on the Claude Platform</h3>
  <div class="ResourceCard-module__tags"><span>Claude Platform</span></div>
</a>
<a href="/resources/articles/old-post?utm_source=x">
  <div><span>Article</span><span>June 18, 2026</span></div>
  <h3>Old full-month post</h3>
</a>
<a href="/resources/articles/linked-billing"><h3>重复卡应被去重</h3></a>
"""

_VENDOR_URLS = {
    "OpenAI": vendor.OPENAI_RSS_URL,
    "Anthropic": vendor.ANTHROPIC_NEWS_URL,
    "Claude Blog": vendor.CLAUDE_BLOG_URL,
    "Anthropic Eng": vendor.ANTHROPIC_ENGINEERING_URL,
}


def _vendor_pages(requests_mock, monkeypatch, now=VENDOR_NOW, **overrides):
    """四个子源各返回一份正常页面;overrides 用 标签=正文 或 标签=("exc", 异常) 覆盖。"""
    monkeypatch.setattr(vendor, "now_cst", lambda: now)
    bodies = {
        "OpenAI": OPENAI_RSS,
        "Anthropic": ANTHROPIC_NEWS_HTML,
        "Claude Blog": CLAUDE_BLOG_HTML,
        "Anthropic Eng": ANTHROPIC_ENGINEERING_HTML,
        **overrides,
    }
    for label, url in _VENDOR_URLS.items():
        body = bodies[label]
        if isinstance(body, tuple) and body[0] == "exc":
            requests_mock.get(url, exc=body[1])
        else:
            requests_mock.get(url, text=body)


def test_fetch_vendor_claude_blog_卡片字段与话题标签(requests_mock, monkeypatch):
    _vendor_pages(requests_mock, monkeypatch)
    items = vendor._fetch_claude_blog_items()
    assert [it["url"] for it in items] == [
        "https://claude.com/resources/articles/interactive-connectors",
        "https://claude.com/resources/articles/linked-billing",
        "https://claude.com/resources/articles/old-post",  # 去掉跟踪参数
    ]
    first, billing, old = items
    assert first["title"] == "Your apps can now open in Claude"
    assert first["summary"] == "Our partners can now embed their apps directly in Claude."
    assert first["category"] == "Claude apps / MCP"  # 摘要之后的话题标签
    assert first["publishedAt"] == "2026-11-10" and first["vendor"] == "Anthropic"
    assert billing["summary"] == "" and billing["category"] == "Claude Platform"
    assert old["publishedAt"] == "2026-06-18" and old["category"] == "Claude"  # 全月名日期;无标签用默认


def test_fetch_vendor_四子源正常_合并排序编号并记录子源状态(requests_mock, monkeypatch):
    _vendor_pages(requests_mock, monkeypatch)
    items, meta = vendor.fetch_openai_anthropic_news()
    assert meta["subsourceStatus"] == {label: "ok" for label in _VENDOR_URLS}
    assert meta["feedTitle"]
    # 窗口(cutoff 11-19)内只剩 OpenAI 的 GPT-6(RSS 里重复出现,去重后一条)与
    # Anthropic 的 IPO 新闻;按发布时间倒序、统一编号
    assert [(it["rank"], it["vendor"], it["title"]) for it in items] == [
        (1, "OpenAI", "Introducing GPT-6"),
        (2, "Anthropic", "Anthropic announces closing of IPO"),
    ]
    assert items[0]["category"] == "Release"
    assert items[1]["summary"].startswith("Today Anthropic")


def test_fetch_vendor_子源返回无卡片页面_按失败告警并记状态_其余照常(
        requests_mock, monkeypatch, capsys):
    # HTTP 200 但结构全变:解析 0 条 = 子源失败,不再被当成「窗口内无新文」
    _vendor_pages(requests_mock, monkeypatch, Anthropic=NO_CARDS_HTML)
    items, meta = vendor.fetch_openai_anthropic_news()
    assert meta["subsourceStatus"]["Anthropic"].startswith("error: RuntimeError: 列表页解析出 0 条")
    assert meta["subsourceStatus"]["OpenAI"] == "ok"
    assert [it["title"] for it in items] == ["Introducing GPT-6"]  # 其余子源照常
    err = capsys.readouterr().err
    assert "[WARN] Anthropic 抓取或解析失败" in err


def test_fetch_vendor_子源HTTP失败_只告警并记状态(requests_mock, monkeypatch, capsys):
    _vendor_pages(requests_mock, monkeypatch,
                  **{"Claude Blog": ("exc", requests.exceptions.ConnectTimeout())})
    _items, meta = vendor.fetch_openai_anthropic_news()
    assert meta["subsourceStatus"]["Claude Blog"].startswith("error: ConnectTimeout")
    assert "[WARN] Claude Blog 抓取或解析失败" in capsys.readouterr().err


def test_fetch_vendor_全部子源失败_抛异常交重试(requests_mock, monkeypatch):
    exc = requests.exceptions.ConnectionError()
    _vendor_pages(requests_mock, monkeypatch,
                  **{label: ("exc", exc) for label in _VENDOR_URLS})
    with pytest.raises(RuntimeError, match="四个子源均抓取失败"):
        vendor.fetch_openai_anthropic_news()


def test_fetch_vendor_窗口内无新文且无子源失败_正常返回空(requests_mock, monkeypatch):
    # 四个子源都健康,只是最近 2 天没发新文:合法的空结果(EMPTY_OK 豁免)
    _vendor_pages(requests_mock, monkeypatch, now=VENDOR_QUIET_NOW)
    items, meta = vendor.fetch_openai_anthropic_news()
    assert items == []
    assert set(meta["subsourceStatus"].values()) == {"ok"}


def test_fetch_vendor_有子源失败且窗口内无新条目_按整源失败处理(requests_mock, monkeypatch):
    # 以前这种情况照样落一个 0 条快照盖掉 index.latest,App 的这个源直接显示成空页;
    # 现在抛异常走重试 → 仍败则由 index 继承上一次 latest
    _vendor_pages(requests_mock, monkeypatch, now=VENDOR_QUIET_NOW,
                  **{"Anthropic Eng": ("exc", requests.exceptions.ConnectionError())})
    with pytest.raises(RuntimeError, match="窗口内无新条目,且子源失败"):
        vendor.fetch_openai_anthropic_news()


# ===== producthunt:utm_* 跟踪参数剥离 =====

def test_producthunt_剥离utm参数并保留其他查询键(requests_mock, monkeypatch):
    from sources import producthunt as ph

    monkeypatch.setenv(ph.PH_TOKEN_ENV, "tok")
    requests_mock.post(ph.PH_GQL_URL, json={
        "data": {
            "posts": {
                "edges": [{
                    "node": {
                        "id": "101",
                        "slug": "demo",
                        "name": "Demo",
                        "tagline": "tag",
                        "votesCount": 10,
                        "commentsCount": 2,
                        "website": "https://demo.ai/?ref=ph&utm_source=producthunt&utm_medium=api-v2",
                        "url": "https://www.producthunt.com/products/demo?utm_campaign=producthunt-api&utm_source=App",
                        "createdAt": "2026-08-29T07:01:00Z",
                        "dailyRank": 1,
                        "topics": {"edges": []},
                        "thumbnail": {"url": "https://img.example/1.png"},
                    }
                }]
            }
        }
    })

    items, _ = ph.fetch_producthunt()
    assert len(items) == 1
    assert items[0]["url"] == "https://www.producthunt.com/products/demo"
    assert items[0]["website"] == "https://demo.ai/?ref=ph"
