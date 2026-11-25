"""数据源 rundown-ai —— The Rundown AI(RSS 主路径 + /articles DOM 卡片兜底与封面补全)。

items 字段:rank / slug / url / title / subtitle(已剥「PLUS: 」前缀)/
authors(「首作者, +N」)/ coverUrl / publishedAt(北京时间 yyyy-MM-dd HH:mm;
DOM 兜底路径恒空)。返回 (items, meta);meta 含 listSource("rss" 或
"dom-fallback"),fetch_data.write_snapshot 会拍扁进快照顶层。抓取器契约见
sources/__init__.py。
"""

import re
import sys
from datetime import timezone
from email.utils import parsedate_to_datetime
from urllib.parse import urlparse

from bs4 import BeautifulSoup

from common import BEIJING_TZ as CST

from .httpio import fetch_text

# ===== 数据源 4.5:The Rundown AI(beehiiv 托管的 AI newsletter) =====

RUNDOWN_RSS_URL = "https://www.therundown.ai/feed"
RUNDOWN_ARTICLES_URL = "https://www.therundown.ai/articles"

# 快照保留的最新条目数(约两周刊量:工作日每日 2 刊)。RSS 一次给 50 条(约 5 周),
# 不截会整段进趋势统计 —— 趋势对每源每日快照的全部条目计命中,rundown 的权重
# 会被一次性抬高约 6 倍;20 条与 openai-anthropic-news 的 VENDOR_NEWS_MAX 同档。
RUNDOWN_MAX_ITEMS = 20

_RSS_HEADERS = {
    "Accept": "application/rss+xml,application/xml,text/xml",
    "Accept-Language": "en-US,en;q=0.9",
}
_HTML_HEADERS = {
    "Accept": "text/html,application/xhtml+xml",
    "Accept-Language": "en-US,en;q=0.9",
}


def _pub_date_to_cst(text):
    """RSS pubDate(RFC 822,如 'Tue, 24 Nov 2026 11:00:00 GMT')→ 北京时间
    'yyyy-MM-dd HH:mm'。解析失败或空值返回空串(该条沉底,不丢弃)。"""
    try:
        dt = parsedate_to_datetime((text or "").strip())
    except (TypeError, ValueError):
        return ""
    if dt is None:
        return ""
    if dt.tzinfo is None:  # RFC 822 允许省略时区,按 UTC 处理
        dt = dt.replace(tzinfo=timezone.utc)
    return dt.astimezone(CST).strftime("%Y-%m-%d %H:%M")


def _rundown_items_from_rss(xml):
    """主路径:RSS → 落盘 item 列表(按发布时间倒序,截 RUNDOWN_MAX_ITEMS 条)。

    RSS 每条含 title / link / pubDate / description(PLUS 副标题),不带作者与封面
    —— 这两项由 fetch_rundown_ai 事后用 /articles 卡片按 slug 补全。slug 去重
    (App 列表以 slug 为 key,重复会崩);解析失败的 pubDate 留空并沉底。
    """
    soup = BeautifulSoup(xml, "xml")
    items = []
    seen = set()
    for entry in soup.find_all("item"):
        title_el = entry.find("title")
        link_el = entry.find("link")
        title = title_el.get_text(strip=True) if title_el else ""
        href = (link_el.get_text(strip=True) if link_el else "").strip()
        if not title or not href:
            continue
        href = href.split("?")[0].split("#")[0]
        if href.startswith("/"):  # 相对链接兜底成绝对地址
            href = f"https://www.therundown.ai{href}"
        slug = urlparse(href).path.rstrip("/").rsplit("/", 1)[-1]
        if not slug or slug in seen:
            continue
        seen.add(slug)
        desc_el = entry.find("description")
        # subtitle 自带「PLUS: 」前缀,剥掉对齐旧快照格式
        subtitle = re.sub(r"^PLUS:\s*", "", desc_el.get_text(strip=True) if desc_el else "",
                          flags=re.IGNORECASE)
        pub_el = entry.find("pubDate")
        items.append({
            "rank": 0,  # 排序截断后统一编号
            "slug": slug,
            "url": href,
            "title": title,
            "subtitle": subtitle,
            "authors": "",
            "coverUrl": "",
            "publishedAt": _pub_date_to_cst(pub_el.get_text(strip=True) if pub_el else ""),
        })
    # RSS 本身按时间倒序,仍显式排一次:无日期条目("" 字典序最小)沉底
    items.sort(key=lambda o: o["publishedAt"], reverse=True)
    items = items[:RUNDOWN_MAX_ITEMS]
    for idx, o in enumerate(items):
        o["rank"] = idx + 1
    return items


def _rundown_items_from_dom(soup):
    """
    /articles 页 DOM 卡片 → item 列表(仅首屏约 8 张,无日期)。

    2026-11 起不再是「解析失败才走」的兜底,而是两个用途:RSS 正常时按 slug 给
    RSS 条目补 authors / coverUrl(RSS 不带封面);RSS 失败时整段当兜底列表
    (listSource=dom-fallback,条数会低于 META["min_items"] 触发健康哨兵)。
    字段语义对齐旧版卡片解析:h3 标题 + PLUS 段(若渲染)+ 作者行「姓名 • N
    minutes」取 • 前段 + beehiiv 封面图。
    """
    items = []
    seen = set()
    for el in soup.select('a[href^="/articles/"]'):
        href = (el.get("href") or "").strip()
        slug = href.split("?")[0].split("#")[0].removeprefix("/articles/").strip("/")
        if not slug or slug in seen:
            continue
        h3 = el.find("h3")
        title = h3.get_text(strip=True) if h3 else ""
        if not title:
            continue
        subtitle = ""
        authors = ""
        for p in el.find_all("p"):
            txt = p.get_text(" ", strip=True)
            if txt.upper().startswith("PLUS"):
                subtitle = re.sub(r"^PLUS:\s*", "", txt, flags=re.IGNORECASE)
            elif "\u2022" in txt:  # 「姓名 • 5 minutes」
                authors = txt.split("\u2022")[0].strip()
        cover_url = ""
        for img in el.find_all("img"):
            src = (img.get("src") or "").strip()
            if not src or "width=256" in src:
                continue
            if "beehiiv.com/cdn-cgi/image" in src or "beehiiv-images-production" in src:
                cover_url = src
                break
        seen.add(slug)
        items.append({
            "rank": len(items) + 1,
            "slug": slug,
            "url": f"https://www.therundown.ai/articles/{slug}",
            "title": title,
            "subtitle": subtitle,
            "authors": authors,
            "coverUrl": cover_url,
            "publishedAt": "",
        })
    return items


def _dom_cards():
    """/articles 首屏卡片 → {slug: item}(只用其 authors / coverUrl)。

    失败抛异常,由 fetch_rundown_ai 决定是「封面补全失败」还是「兜底也失败」。
    """
    html = fetch_text(RUNDOWN_ARTICLES_URL, extra_headers=_HTML_HEADERS)
    return {o["slug"]: o for o in _rundown_items_from_dom(BeautifulSoup(html, "lxml"))}


def fetch_rundown_ai():
    """
    抓 The Rundown AI:RSS 主路径 + /articles 卡片补全/兜底。

    改版排查结论(2026-11-24):
      - 2026-08 改版后的主路径(页面 <script> 的 RSC flight payload 内嵌全量文章数组)
        自 2026-09-04 起再未成功:/articles 变成每页 8 张的分页列表(?page=N),payload
        里已无文章数据,只能靠 DOM 兜底 —— 8 条、无 publishedAt、无副标题,条数恰等于
        旧 min_items 所以不告警;总览因无发布日期把 4 天前的刊当成当天头条;
      - https://www.therundown.ai/feed 是标准 RSS 2.0:50 条(约 5 周),每条带
        title / link / pubDate / description(即 PLUS 副标题),robots.txt 未禁;
        不带作者与封面。

    取数顺序:
      1. RSS(全量,发布时间与副标题齐全)→ 按发布时间倒序截 RUNDOWN_MAX_ITEMS;
      2. /articles 首屏卡片:RSS 正常时只用来按 slug 补 authors / coverUrl
         (App 列表只在 coverUrl 非空时渲染缩略图,不补会让封面整页消失),
         抓取失败只告警;RSS 失败或解析 0 条时整段当兜底列表;
      3. 两边都没有条目才抛异常(交 fetch_with_retry 重试,最终由 index 继承兜底)。

    meta.listSource 记录实际来源("rss" / "dom-fallback"),落进快照顶层供排查。

    与旧版快照的兼容:字段集不变;subtitle 继续剥「PLUS: 」前缀;publishedAt 为
    北京时间 yyyy-MM-dd HH:mm(DOM 兜底路径为空串);url 仍是 /articles/<slug>。
    字段命名 camelCase,对齐 App 端 RundownAiArticle.kt 的 fromJson。
    """
    rss_error = None
    items = []
    try:
        xml = fetch_text(RUNDOWN_RSS_URL, extra_headers=_RSS_HEADERS)
        items = _rundown_items_from_rss(xml)
        if not items:
            raise RuntimeError("RSS 解析出 0 条(疑似 feed 结构变更)")
    except Exception as e:
        rss_error = e
        print(f"[WARN] rundown-ai RSS 主路径失败,转 /articles DOM 兜底:"
              f"{type(e).__name__}: {e}", file=sys.stderr)

    try:
        cards = _dom_cards()
    except Exception as e:
        cards = {}
        print(f"[WARN] rundown-ai /articles 卡片抓取失败"
              f"({'封面补全跳过' if items else 'DOM 兜底不可用'}):{type(e).__name__}: {e}",
              file=sys.stderr)

    if items:
        # RSS 正常:卡片只补 authors / coverUrl(RSS 条目自身的标题/日期不动)
        for o in items:
            card = cards.get(o["slug"])
            if card:
                o["authors"] = card["authors"]
                o["coverUrl"] = card["coverUrl"]
        return items, {"listSource": "rss"}

    fallback = list(cards.values())
    if not fallback:
        raise RuntimeError(f"RSS 与 /articles 兜底均无条目(RSS 错误:{rss_error!r})")
    return fallback, {"listSource": "dom-fallback"}


# ===== 源身份与下游适配配置(2026-10 收口:fetch_data/ai_summary/
# overview_summary/trend_keywords 的分源配置表与字段映射全部由此派生) =====

SOURCE_KEY = "rundown-ai"

# 注册表统一入口别名(sources/__init__.SOURCES 经它组装)
fetch = fetch_rundown_ai

# 五键契约(缺失会被 test_sources_registry 的适配契约测试当场红):
#   display_title 总览 prompt 源段标题 / empty_ok 空结果是否合法 /
#   min_items 抓取健康哨兵下限 / top_n 摘要喂 AI 条数 / has_metrics 热度档位有无真实指标
# min_items=15:RSS 正常时恒为 RUNDOWN_MAX_ITEMS=20 条;掉到 DOM 兜底(首屏约 8 张,
# 无日期)即触发哨兵 —— 旧下限 8 恰等于兜底条数,兜底跑了两个多月零告警。
META = {
    "display_title": "The Rundown AI",
    "empty_ok": False,
    "min_items": 15,
    "top_n": 15,
    "has_metrics": False,
}


def item_url(o):
    """落地页 URL(摘要回填 / trend / overview 共用口径)。"""
    return (o.get("url") or "").strip()


def item_title(o):
    """标题字段(fingerprint 口径)。"""
    return (o.get("title") or "").strip()


# ===== overview 适配(总览候选池字段提取,原 overview_summary._extract_items 分支) =====

from common import str_field  # noqa: E402(适配段自含 import)


def overview_fields(o, fallback_date_key):
    """总览输入行字段:(title, url, metrics, blurb, date_key)。

    publishedAt 为北京时间 yyyy-MM-dd HH:mm(RSS 主路径每条都有);DOM 兜底快照无此
    字段,回退抓取日期(消费方标注「抓取日期」)。
    """
    pub = str_field(o, "publishedAt")
    date_key = pub[:10] if len(pub) >= 10 else fallback_date_key
    return (item_title(o), item_url(o), "", str_field(o, "subtitle"), date_key)


# ===== trend 适配(趋势统计字段提取,原 trend_keywords._item_fields 分支) =====

def trend_fields(o):
    """趋势统计字段:(text, title, url)。"""
    title = item_title(o)
    return title, title, item_url(o)
