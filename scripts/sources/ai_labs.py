"""数据源 openai-anthropic-news —— 头部 AI 厂商官方动态(八子源合并)。

OpenAI RSS + Anthropic /news + Claude Blog + Anthropic Engineering +
Google DeepMind RSS + Google AI RSS + HuggingFace Blog RSS + Cloudflare AI RSS
分别抓取合并,任一子源失败不阻断其余(全部失败才抛异常触发源级重试)。
items 字段:rank / title / url / summary / vendor(OpenAI|Anthropic|Google|
HuggingFace|Cloudflare)/ category / publishedAt(RSS 源为 ISO 带时区,
Anthropic 三家为纯日期)。
meta:{feedTitle, subsourceStatus(各子源 ok / error,落进快照顶层供排查)};时间窗口
硬过滤 VENDOR_NEWS_MAX_AGE_DAYS 天,窗口内可无新文 → 正常返回空列表(在
sources.EMPTY_OK_SOURCES 豁免);抓取器契约见 sources/__init__.py。
"""

import re
import sys
from datetime import timedelta

from bs4 import BeautifulSoup

from common import now_cst

from .httpio import fetch_text

# ===== 数据源 9:头部 AI 厂商官方动态(OpenAI / Anthropic / Google / HuggingFace / Cloudflare) =====

# 八子源合并:保留原 SOURCE_KEY='openai-anthropic-news' 以零改 App 端兼容,
# App 端 VendorBadge 直接渲染 vendor 字符串,新增厂商无需发版即可展示。
OPENAI_RSS_URL = "https://openai.com/news/rss.xml"
ANTHROPIC_NEWS_URL = "https://www.anthropic.com/news"
CLAUDE_BLOG_URL = "https://claude.com/blog"
ANTHROPIC_ENGINEERING_URL = "https://www.anthropic.com/engineering"
DEEPMIND_RSS_URL = "https://deepmind.google/blog/rss.xml"
GOOGLE_AI_RSS_URL = "https://blog.google/technology/ai/rss/"
HUGGINGFACE_BLOG_RSS_URL = "https://huggingface.co/blog/feed.xml"
CLOUDFLARE_AI_RSS_URL = "https://blog.cloudflare.com/tag/ai/rss/"

# 合并后保留的最新条目数(用户确认:最多 20 条)
VENDOR_NEWS_MAX = 20
# 单个子源在时间窗口内最多贡献的条目数,防止高频子源(如 HuggingFace 社区博客)
# 单日集中发帖把其他厂商挤出前 20
_SUBSOURCE_WINDOW_MAX = 6
# 只保留最近 N 天的条目(用户确认:硬过滤 2 天)。以 CST 当天为基准,纯日期 publishedAt
# 也按日期比较。过滤后整源可能为空(尤其 Claude Blog/Engineering 是月级更新),此时不抛
# 异常,正常返回空列表,index 继承兜底让 App 拿到上次成功快照。
VENDOR_NEWS_MAX_AGE_DAYS = 2

# 子源解析下限:列表页 / RSS 解析出的条目数(时间窗口过滤之前)低于它即按失败处理。
# 这几个页面恒有内容,解析出 0 条只可能是源站改版后选择器失效 —— 2026-10-21 起
# Anthropic 三个子源整整一个月返回 0 条且不报错(「空列表不算失败」+ min_items=0
# 豁免),窗口内 244 条全是 OpenAI;期间 5 个全空快照还盖掉了 index.latest。
_SUBSOURCE_MIN_ITEMS = 1

_HTML_HEADERS = {
    "Accept": "text/html,application/xhtml+xml",
    "Accept-Language": "en-US,en;q=0.9",
}

# Anthropic 列表页日期格式(Jul 22, 2026)
_ANTHROPIC_DATE_RE = re.compile(r"^([A-Z][a-z]{2})\s+(\d{1,2}),\s*(\d{4})$")
_ANTHROPIC_MONTHS = {
    "Jan": 1, "Feb": 2, "Mar": 3, "Apr": 4, "May": 5, "Jun": 6,
    "Jul": 7, "Aug": 8, "Sep": 9, "Oct": 10, "Nov": 11, "Dec": 12,
}

# Claude Blog 列表页日期有两种格式:缩写月(Jul 24, 2026,新文)与全月名(June 18, 2026,旧文)。
# 用统一正则同时匹配两种,再在 _CLAUDE_MONTHS 里查(键统一小写)。
_CLAUDE_DATE_RE = re.compile(
    r"^([A-Za-z]+)\s+(\d{1,2}),\s*(\d{4})$",
)
_CLAUDE_MONTHS = {
    # 缩写(对齐 _ANTHROPIC_MONTHS)
    "jan": 1, "feb": 2, "mar": 3, "apr": 4, "may": 5, "jun": 6,
    "jul": 7, "aug": 8, "sep": 9, "oct": 10, "nov": 11, "dec": 12,
    # 全月名
    "january": 1, "february": 2, "march": 3, "april": 4, "june": 6,
    "july": 7, "august": 8, "september": 9, "october": 10, "november": 11, "december": 12,
}


def _anthropic_date_to_iso(s):
    """Anthropic 列表页日期 'Jul 22, 2026' → ISO '2026-07-22'。无法解析返回空串。"""
    m = _ANTHROPIC_DATE_RE.match(s.strip())
    if not m:
        return ""
    mon = _ANTHROPIC_MONTHS.get(m.group(1))
    if not mon:
        return ""
    return f"{int(m.group(3)):04d}-{mon:02d}-{int(m.group(2)):02d}"


_RSS_HEADERS = {
    "Accept": "application/rss+xml,application/xml,text/xml",
    "Accept-Language": "en-US,en;q=0.9",
}


def _clean_rss_summary(raw):
    """清洗 RSS description:剥离 HTML 标签(如 Google AI RSS 中的 <img>)并压缩空白。"""
    text = (raw or "").strip()
    if not text:
        return ""
    if "<" in text and ">" in text:
        soup = BeautifulSoup(text, "html.parser")
        for img in soup.find_all("img"):
            img.decompose()
        text = soup.get_text(" ", strip=True)
    return re.sub(r"\s+", " ", text).strip()


def _pick_rss_category(item_el, default_category="", skip_categories=()):
    """从 RSS <item> 中提取分类标签;可跳过泛标签(如 Cloudflare 的 'AI')。"""
    skip = {s.lower() for s in skip_categories}
    cats = [c.get_text(strip=True) for c in item_el.find_all("category") if c.get_text(strip=True)]
    for c in cats:
        if c.lower() not in skip:
            return c
    return cats[0] if cats else default_category


def _fetch_rss_items(url, vendor, default_category="", skip_categories=()):
    """通用 RSS 2.0 子源抓取,返回 item dict 列表(未编号)。失败抛异常。"""
    from email.utils import parsedate_to_datetime
    xml = fetch_text(url, extra_headers=_RSS_HEADERS)
    soup = BeautifulSoup(xml, "xml")
    items = []
    for it in soup.find_all("item"):
        title = it.find("title").get_text(strip=True) if it.find("title") else ""
        link = it.find("link").get_text(strip=True) if it.find("link") else ""
        if not title or not link:
            continue
        desc = it.find("description")
        summary = _clean_rss_summary(desc.get_text(strip=True) if desc else "")
        category = _pick_rss_category(
            it, default_category=default_category, skip_categories=skip_categories,
        )
        pub = it.find("pubDate")
        pub_text = pub.get_text(strip=True) if pub else ""
        published_at = ""
        if pub_text:
            try:
                dt = parsedate_to_datetime(pub_text)
                if dt is not None:
                    published_at = dt.strftime("%Y-%m-%dT%H:%M:%S%z").replace("+0000", "Z")
            except (TypeError, ValueError):
                pass
        items.append({
            "title": title,
            "url": link,
            "summary": summary,
            "vendor": vendor,
            "category": category,
            "publishedAt": published_at,
        })
    return items


def _fetch_openai_rss_items():
    """拉 OpenAI RSS,返回 item dict 列表(未编号)。失败抛异常,交由重试机制处理。"""
    return _fetch_rss_items(OPENAI_RSS_URL, vendor="OpenAI")


def _fetch_deepmind_rss_items():
    """拉 Google DeepMind 官方博客 RSS。vendor 归 'Google',category 默认 'DeepMind'。"""
    return _fetch_rss_items(DEEPMIND_RSS_URL, vendor="Google", default_category="DeepMind")


def _fetch_google_ai_rss_items():
    """拉 Google AI 官方博客 RSS。vendor 归 'Google',与 DeepMind 同 vendor 便于跨站同 slug 去重。"""
    return _fetch_rss_items(GOOGLE_AI_RSS_URL, vendor="Google", default_category="AI")


def _fetch_huggingface_blog_rss_items():
    """拉 Hugging Face 官方博客 RSS(工程实战、开源模型发布长文,与 HF Papers 互补)。"""
    return _fetch_rss_items(HUGGINGFACE_BLOG_RSS_URL, vendor="HuggingFace", default_category="Blog")


def _fetch_cloudflare_ai_rss_items():
    """拉 Cloudflare AI 标签 RSS(边缘推理、Agent 基础设施、工程复盘)。"""
    return _fetch_rss_items(
        CLOUDFLARE_AI_RSS_URL,
        vendor="Cloudflare",
        default_category="AI",
        skip_categories=("AI",),
    )


# ===== Anthropic 列表页通用抽取(/news 与 /engineering 同栈,2026-11 改版后的结构) =====
#
# 2026-10 改版(实测 2026-11-23 存档页)后三种卡片并存:
#   - /news 列表行    li[data-listing-row]:标题 h3 + 链接 + 描述 p + 分类链接 + time
#   - /news 精选/平铺  article:header(time + 分类链接)+ 标题 h2/h3 + data-component="Body"
#   - /engineering    article[data-listing-row](time + 标题 h3 > a,无摘要)与顶部轮播
#                     (标题 h2 + data-component="Body" 描述,与列表行重复)
# 文章链接不再统一带 /news/ 前缀(顶级 slug、/research/<slug>),所以不能再按
# a[href^="/news/"] 抓;构建期哈希 class(W1FydW_ / nUeDbq_)每次发版都变,不认。
# 只认稳定属性(data-listing-row / data-component)与结构(卡片 = 含 time 且只含
# 一个标题的容器)。

def _card_box_of(heading):
    """
    标题所在的卡片容器:向上找第一个「含 <time> 且只含这一个标题」的祖先。

    以结构划卡片边界 —— 卡片 header 里有 <time>,而一个卡片只放一个标题;找不到
    (标题不在任何带时间的卡片里,如页脚栏目名)返回 None。
    """
    for parent in heading.parents:
        if parent.name in ("body", "html", "[document]"):
            return None
        if parent.find("time") is not None and len(parent.find_all(["h2", "h3", "h4"])) == 1:
            return parent
    return None


def _listing_card_fields(box):
    """
    从一张卡片 / 列表行里取 (href, title, summary, category, date_text)。

    不是文章(无标题或无链接)返回 None。summary / category / date_text 取不到为空串,
    由子源决定默认值;调用方不要依赖哈希 class。
    """
    time_el = box.find("time")
    heading = box.find(["h2", "h3"])
    if heading is None:
        return None
    title = heading.get_text(strip=True)
    link = heading.find_parent("a") or heading.find("a")
    href = (link.get("href") or "").strip() if link else ""
    if not title or not href:
        return None
    # 分类:盒内既不包裹标题 / 摘要、也不是标题链接的那个带文字的链接(卡片 header 的
    # <p><a>Category</a></p>、列表行的分类列);拿不到留空
    category = ""
    for a in box.find_all("a"):
        if a is link or a.find(["h2", "h3", "h4", "p"]) is not None:
            continue
        text = a.get_text(strip=True)
        if text and text != title:
            category = text
            break
    # 摘要:卡片走 data-component="Body";列表行的描述是盒内第一个不含链接的 <p>
    summary = ""
    body = box.find(attrs={"data-component": "Body"})
    if body is not None:
        summary = body.get_text(strip=True)
    else:
        for p in box.find_all("p"):
            text = p.get_text(strip=True)
            if text and p.find("a") is None:
                summary = text
                break
    return href, title, summary, category, (time_el.get_text(strip=True) if time_el else "")


def _items_from_listing(soup, parse_date, default_category=""):
    """
    Anthropic 列表页(/news、/engineering)通用抽取 → item dict 列表(未编号)。

    列表行按 data-listing-row 取;卡片按「标题所在的带时间容器」取(轮播 / 精选卡
    没有该属性)。同一篇文章会同时出现在轮播和列表里:按 URL 去重,摘要 / 分类 /
    日期哪边有取哪边。/research/team/… 是团队介绍页不是文章,排除。
    parse_date: 日期文本 → publishedAt 的解析函数(两家日期格式不同)。
    """
    boxes, seen_boxes = [], set()
    for row in soup.select("li[data-listing-row]"):
        boxes.append(row)
        seen_boxes.add(id(row))
    for heading in soup.find_all(["h2", "h3"]):
        box = _card_box_of(heading)
        if box is not None and id(box) not in seen_boxes:
            seen_boxes.add(id(box))
            boxes.append(box)

    items, index_of = [], {}
    for box in boxes:
        fields = _listing_card_fields(box)
        if fields is None:
            continue
        href, title, summary, category, date_s = fields
        if "/research/team/" in href:
            continue
        url = href if href.startswith("http") else f"https://www.anthropic.com{href}"
        entry = {
            "title": title,
            "url": url,
            "summary": summary,
            "vendor": "Anthropic",
            "category": category or default_category,
            "publishedAt": parse_date(date_s),
        }
        if url in index_of:
            # 同一篇文章的另一处出现:补齐这一处缺的字段
            kept = items[index_of[url]]
            for key in ("summary", "category", "publishedAt"):
                if not kept[key] and entry[key]:
                    kept[key] = entry[key]
            continue
        index_of[url] = len(items)
        items.append(entry)
    return items


def _fetch_anthropic_html_items():
    """抓 Anthropic 新闻列表页 HTML,返回 item dict 列表(未编号)。

    页面结构见本节注释;列表行带描述与分类,精选卡只作补充。解析出 0 条视为
    源站改版,由 fetch_ai_labs 按子源失败处理。失败抛异常。
    """
    html = fetch_text(ANTHROPIC_NEWS_URL, extra_headers=_HTML_HEADERS)
    soup = BeautifulSoup(html, "lxml")
    return _items_from_listing(soup, _claude_date_to_iso)


def _claude_date_to_iso(s):
    """Claude Blog 列表页日期 → ISO 'YYYY-MM-DD'。无法解析返回空串。

    支持两种格式:缩写月(Jul 24, 2026,近期文章)与全月名(June 18, 2026,历史文章)。
    月名统一小写后查 _CLAUDE_MONTHS(缩写 + 全月名都收录)。
    """
    m = _CLAUDE_DATE_RE.match(s.strip())
    if not m:
        return ""
    mon = _CLAUDE_MONTHS.get(m.group(1).lower())
    if not mon:
        return ""
    return f"{int(m.group(3)):04d}-{mon:02d}-{int(m.group(2)):02d}"


def _fetch_claude_blog_items():
    """抓 Claude Blog 列表页(claude.com/blog),返回 item dict 列表(未编号)。

    Claude Blog 是 Anthropic 旗下 Claude 产品的官方公告入口(区别于 anthropic.com/news 的
    公司级新闻),覆盖 artifacts / agents / 工具更新等产品向内容。2026-11 实测该地址是
    「Articles」资源索引:每张卡是一个 a[href^="/resources/articles/"],内有 h3 标题、
    日期(缩写/全月名)、摘要 <p>,以及标题后的话题标签(Claude Code / MCP …)。

    解析:标题取 h3;日期用 _CLAUDE_DATE_RE 在卡片的「|」分段里定位(不依赖哈希
    class);摘要取第一个不是日期的 <p>;摘要之后的话题标签并入 category,没有则用
    'Claude' —— vendor 保持 'Anthropic',App 端 vendor 枚举与 ai_summary 的 prompt
    均无需改动。解析出 0 条按子源失败处理;HTTP 失败抛异常。
    """
    html = fetch_text(CLAUDE_BLOG_URL, extra_headers=_HTML_HEADERS)
    soup = BeautifulSoup(html, "lxml")
    items = []
    seen_slugs = set()
    for card in soup.select('a[href^="/resources/articles/"]'):
        href = (card.get("href") or "").strip().split("?")[0].split("#")[0]
        slug = href.removeprefix("/resources/articles/").strip("/")
        if not slug or slug in seen_slugs:
            continue

        parts = [p.strip() for p in card.get_text("|", strip=True).split("|") if p.strip()]
        date_s = next((p for p in parts if _CLAUDE_DATE_RE.match(p)), "")
        title_el = card.find(["h2", "h3"])
        title = title_el.get_text(strip=True) if title_el else ""
        if not title:
            # 兜底(卡片没有标题标签):按「类型 | 日期 | 标题 | 摘要」的分段定位
            anchor = parts.index(date_s) if date_s else 0
            title = parts[anchor + 1] if len(parts) > anchor + 1 else ""
        if not title:
            continue
        summary_el = next(
            (p for p in card.find_all("p")
             if p.get_text(strip=True) and not _CLAUDE_DATE_RE.match(p.get_text(strip=True))),
            None)
        summary = summary_el.get_text(strip=True) if summary_el else ""

        # 话题标签 = 分段里排在标题 / 摘要之后的短片段
        positions = [parts.index(x) for x in (title, summary) if x and x in parts]
        tags = [p for p in parts[max(positions) + 1:] if len(p) <= 40] if positions else []

        seen_slugs.add(slug)
        items.append({
            "title": title,
            "url": f"https://claude.com{href}",
            "summary": summary,  # 部分卡片(如纯产品公告)没有摘要
            "vendor": "Anthropic",
            "category": " / ".join(tags) if tags else "Claude",
            "publishedAt": _claude_date_to_iso(date_s),
        })
    return items


def _fetch_anthropic_engineering_items():
    """抓 Anthropic Engineering 列表页(anthropic.com/engineering),返回 item dict 列表(未编号)。

    工程博客,覆盖架构/部署/容器化等技术深度文章,与 anthropic.com/news 的产品新闻互补。
    2026-11 实测页面结构:顶部轮播(标题 + 描述)+ 列表 article[data-listing-row]
    (只有标题与日期,全部链到 /research/<slug>);抽取见 _items_from_listing。
    category 固定 'Engineering'。解析出 0 条按子源失败处理;HTTP 失败抛异常。
    """
    html = fetch_text(ANTHROPIC_ENGINEERING_URL, extra_headers=_HTML_HEADERS)
    soup = BeautifulSoup(html, "lxml")
    return _items_from_listing(soup, _parse_engineering_date, default_category="Engineering")


def _looks_like_iso_date(s):
    """快速判断字符串是否形如 YYYY-MM-DD。"""
    return bool(re.match(r"^\d{4}-\d{2}-\d{2}$", s.strip()))


def _parse_engineering_date(s):
    """工程站日期解析:先试 Anthropic 缩写月(Jul 22, 2026),再试 ISO 直通(2026-05-25)。

    两者都失败返回空串(publishedAt 留空,该条排到列表末尾)。
    """
    s = s.strip()
    if not s:
        return ""
    iso = _anthropic_date_to_iso(s)
    if iso:
        return iso
    return s if _looks_like_iso_date(s) else ""


# 八个子源:标签 / 抓取函数(合并层的失败语义与 meta.subsourceStatus 都按这份清单走)
_SUB_SOURCES = (
    ("OpenAI", _fetch_openai_rss_items),
    ("Anthropic", _fetch_anthropic_html_items),
    ("Claude Blog", _fetch_claude_blog_items),
    ("Anthropic Eng", _fetch_anthropic_engineering_items),
    ("DeepMind", _fetch_deepmind_rss_items),
    ("Google AI", _fetch_google_ai_rss_items),
    ("HuggingFace", _fetch_huggingface_blog_rss_items),
    ("Cloudflare AI", _fetch_cloudflare_ai_rss_items),
)


def fetch_ai_labs():
    """
    合并源:OpenAI + Anthropic(/news、Claude Blog、Engineering) + Google(DeepMind、
    Google AI) + HuggingFace Blog + Cloudflare AI 八子源。
    对齐 App 端 OpenAiAnthropicNews.fromJson 与 OverviewRepository 的 when 分支。

    八家无官方聚合 feed,此处分别抓取后合并;任一失败不影响其他家(各自独立 try,
    失败的记 stderr 警告后跳过,全部失败才抛异常触发源级重试)。
    「失败」含解析出 0 条(_SUBSOURCE_MIN_ITEMS):这些列表页 / RSS 恒有内容,空结果只可能是
    改版后选择器失效 —— 此前空结果静默当成「窗口内无新文」,Anthropic 侧断供一个月无人知。

    vendor 标识厂商(OpenAI / Anthropic / Google / HuggingFace / Cloudflare),
    同一厂商下不同频道用 category 区分(如 DeepMind / AI / Claude / Engineering),
    App 端 VendorBadge 直接渲染字符串,零改动兼容。

    时间窗口:只保留最近 VENDOR_NEWS_MAX_AGE_DAYS 天(硬过滤 2 天)的条目,
    无 publishedAt 或超期的丢弃;每个子源在窗口内最多保留 _SUBSOURCE_WINDOW_MAX 条,
    防止单一高频子源刷屏挤出其他厂商。合并后按 publishedAt 倒序、取最新 20 条编号 rank。
    过滤后整源可能为空,此时正常返回空列表,index 继承兜底;
    但「有子源失败 且 过滤后为空」按整源失败处理(抛异常走重试,最终由 index 继承上一次
    latest)——否则一次改版会让 App 的这个源直接显示成空页。

    meta.subsourceStatus 记录各子源 ok / error 原因(write_snapshot 拍扁进快照顶层)。

    字段命名 camelCase,对齐 App 端 model 与总览页 ItemView 映射:
      rank / title / url / summary / vendor / category / publishedAt
    """
    cutoff_date = (now_cst() - timedelta(days=VENDOR_NEWS_MAX_AGE_DAYS)).strftime("%Y-%m-%d")
    # 去重:key = vendor|slug,防跨子源 slug 撞库(如 Claude Blog 与 Anthropic /news、
    # DeepMind 与 Google AI 可能共享同一文章的 slug);同 vendor 内重复 slug 也合并。
    # 用 vendor 前缀而非纯 slug 是为了极端情况下不同厂商撞通用 slug 不被误判重复。
    # App 列表以 url 为 key,重复会崩,所以 url 本身也去重。
    seen_keys, seen_urls = set(), set()
    filtered = []
    errors = []
    status = {}
    dropped_old = 0
    for label, fetcher in _SUB_SOURCES:
        try:
            items = fetcher()
            if len(items) < _SUBSOURCE_MIN_ITEMS:
                raise RuntimeError("列表页解析出 0 条(疑似源站改版,选择器失效)")
            status[label] = "ok"
        except Exception as e:  # 单家失败不阻断其他家
            reason = f"{type(e).__name__}: {e}"
            print(f"[WARN] {label} 抓取或解析失败,跳过:{reason}", file=sys.stderr)
            errors.append(label)
            status[label] = f"error: {reason[:200]}"
            continue

        in_window = [
            it for it in items
            if (it.get("publishedAt") or "")[:10] >= cutoff_date
        ]
        dropped_old += len(items) - len(in_window)
        in_window.sort(key=lambda x: x.get("publishedAt") or "", reverse=True)
        added = 0
        for it in in_window:
            if added >= _SUBSOURCE_WINDOW_MAX:
                break
            slug = it["url"].rstrip("/").rsplit("/", 1)[-1]
            key = f'{it.get("vendor", "")}|{slug}'
            if key in seen_keys or it["url"] in seen_urls:
                continue
            seen_keys.add(key)
            seen_urls.add(it["url"])
            filtered.append(it)
            added += 1

    if len(errors) == len(_SUB_SOURCES):
        # 全部失败 → 抛异常让 fetch_with_retry 重试(最终落盘走 index 继承兜底)
        raise RuntimeError(f"全部子源均抓取失败:{', '.join(errors) or '未知错误'}")

    if dropped_old > 0:
        print(f"[INFO] openai-anthropic-news 丢弃 {dropped_old} 条超过 {VENDOR_NEWS_MAX_AGE_DAYS} 天的旧条目",
              file=sys.stderr)

    if not filtered and errors:
        raise RuntimeError(
            f"窗口内无新条目,且子源失败:{', '.join(errors)}(按整源失败处理,不由空快照覆盖 latest)")

    # 按 publishedAt 倒序(过滤后全有日期,直接比较即可)
    filtered.sort(key=lambda x: x.get("publishedAt") or "", reverse=True)

    # 取最新 20 条,统一编号 rank
    top = filtered[:VENDOR_NEWS_MAX]
    items = []
    for idx, it in enumerate(top):
        items.append({
            "rank": idx + 1,
            "title": it["title"],
            "url": it["url"],
            "summary": it.get("summary", ""),
            "vendor": it.get("vendor", ""),
            "category": it.get("category", ""),
            "publishedAt": it.get("publishedAt", ""),
        })
    return items, {"feedTitle": "AI 厂商官方动态", "subsourceStatus": status}


# ===== 源身份与下游适配配置(2026-10 收口:fetch_data/ai_summary/
# overview_summary/trend_keywords 的分源配置表与字段映射全部由此派生) =====

SOURCE_KEY = "openai-anthropic-news"

# 注册表统一入口别名(sources/__init__.SOURCES 经它组装)
fetch = fetch_ai_labs

# 五键契约(缺失会被 test_sources_registry 的适配契约测试当场红):
#   display_title 总览 prompt 源段标题 / empty_ok 空结果是否合法 /
#   min_items 抓取健康哨兵下限 / top_n 摘要喂 AI 条数 / has_metrics 热度档位有无真实指标
META = {
    "display_title": "AI Labs",
    "empty_ok": True,
    "min_items": 0,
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

from common import str_field, beijing_date_key_of_iso  # noqa: E402(适配段自含 import)


def overview_fields(o, fallback_date_key):
    """总览输入行字段:(title, url, metrics, blurb, date_key)。"""
    return (
        item_title(o),
        item_url(o),
        f"厂商 {str_field(o, 'vendor')} · {str_field(o, 'category')}",
        str_field(o, "summary"),
        beijing_date_key_of_iso(str_field(o, "publishedAt")),
    )


# ===== trend 适配(趋势统计字段提取,原 trend_keywords._item_fields 分支) =====

def trend_fields(o):
    """趋势统计字段:(text, title, url)。"""
    title = item_title(o)
    return title, title, item_url(o)
