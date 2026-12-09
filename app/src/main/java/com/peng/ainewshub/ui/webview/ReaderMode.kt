package com.peng.ainewshub.ui.webview

import android.webkit.WebView
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.repo.TranslationRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 阅读模式 + AI 原位双语翻译 —— WebView 页内功能,全部经 JS 注入实现。
 *
 * 工作流程:
 *  1. [extractReaderArticle]: 把 assets/readability.js(Mozilla Readability,Apache-2.0)
 *     与抽取脚本拼成一次 [WebView.evaluateJavascript] 调用,在原页 DOM 上解析出
 *     标题/署名/正文 HTML([ReaderArticle]);
 *  2. [buildReaderHtml]: 把正文套进自带亮/暗双主题与原位双语样式的干净模板,由调用方
 *     `loadDataWithBaseURL(原 URL + [READER_SENTINEL], …)` 渲染;
 *  3. 原位双语翻译: [extractBlockTexts] 取出阅读页所有文本块 → 逐批调
 *     [TranslationRepository] → [applyInlineTranslations] 将译文直接插入对应段落节点下,
 *     完整保留图片、代码块、表格与超链接;经 [setTranslationDisplayMode] 瞬时切换
 *     双语 / 仅译文 / 原文三态。
 */

/** 阅读页 baseUrl 的哨兵 fragment。WebView 各回调的 url 参数原样保留它,据此判定阅读模式。 */
const val READER_SENTINEL = "#ainewshub-reader"

/** 阅读页内参与翻译的文本块选择器(抽取与写回必须用同一选择器,保证下标对齐)。 */
private const val BLOCK_SELECTOR =
    "#ainewshub-reader h1,#ainewshub-reader h2,#ainewshub-reader h3,#ainewshub-reader h4," +
        "#ainewshub-reader p,#ainewshub-reader li,#ainewshub-reader blockquote,#ainewshub-reader figcaption"

/** 单次整页翻译的原文总字符上限:超出部分的块保留原文,防长文烧光额度。 */
private const val MAX_TRANSLATE_CHARS = 12000

/** 翻译并发批大小:每批块数,批间渐进写回,用户能看到逐段变中文。 */
private const val TRANSLATE_BATCH = 4

/** 原位翻译的三种展示形态(对应 HTML `body[data-tr-mode]`)。 */
internal enum class TranslateDisplayMode(val attrValue: String) {
    Bilingual("bilingual"),
    TranslatedOnly("translated"),
    OriginalOnly("original");

    /** 点击底部栏「翻译」按钮时在三态间循环切换。 */
    fun next(): TranslateDisplayMode = when (this) {
        Bilingual -> TranslatedOnly
        TranslatedOnly -> OriginalOnly
        OriginalOnly -> Bilingual
    }
}

/** Readability 抽取结果。contentHtml 为 Readability 清洗后的正文 HTML(可直接渲染)。 */
data class ReaderArticle(
    val title: String,
    val byline: String,
    val contentHtml: String
)

/**
 * 挂起版 [WebView.evaluateJavascript]。返回 JS 完成值的 JSON 编码
 * (字符串结果带引号;null 结果为 "null"),解析交给各调用方。
 *
 * 直接切主线程执行而非调用 [WebView.post]：未 attach 到 Window 的离屏 WebView（后台快照提取）
 * 上 `View.post` 会把任务积压在 `HandlerActionQueue` 中永不执行，导致提取超时。
 */
suspend fun evaluateJs(webView: WebView, js: String): String? =
    withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(js) { result ->
                if (cont.isActive) cont.resume(result)
            }
        }
    }

/**
 * Readability 解析前的克隆 DOM 预处理脚本：
 *  1. 还原常见懒加载图片属性（`data-src`/`data-original`/`data-actualsrc` 等，覆盖微信 `mmbiz.qpic.cn`
 *     无扩展名 URL 与 `data:image/svg+xml` 占位图场景，弥补 Readability `_fixLazyImages` 漏处理）；
 *  2. 还原 `<source data-srcset>` 及紧邻 `<noscript>` 内的降级 `<img>`；
 *  3. 规范化图片相对路径为绝对 URL，并移除懒加载占位引起的 `visibility: hidden` / `hidden` / `loading="lazy"`，
 *     避免后台离屏 WebView（未滚动且禁图）提取快照时图片被 Readability `_isProbablyVisible` 误删。
 */
internal const val READER_PREPROCESS_IMAGES_JS: String = """
    function normalizeUrl(raw, baseUri) {
      if (!raw) return '';
      var trimmed = String(raw).trim();
      if (!trimmed || /^(?:data:|javascript:|about:|blob:)/i.test(trimmed)) return '';
      try { return new URL(trimmed, baseUri).href; } catch (e) { return trimmed; }
    }
    function isPlaceholderSrc(src, pageHref) {
      if (!src) return true;
      var s = String(src).trim();
      if (!s) return true;
      if (/^(?:data:|javascript:|about:blank)/i.test(s)) return true;
      if (pageHref && s === pageHref) return true;
      return false;
    }
    function pickLazyAttr(el, attrs) {
      for (var i = 0; i < attrs.length; i++) {
        var v = el.getAttribute(attrs[i]);
        if (v && v.trim() && !/^(?:data:|javascript:|about:)/i.test(v.trim())) {
          return v.trim();
        }
      }
      return '';
    }
    function extractNoscriptImgSrc(el, baseUri) {
      var siblings = [el.nextElementSibling, el.previousElementSibling];
      for (var i = 0; i < siblings.length; i++) {
        var sib = siblings[i];
        if (!sib || sib.tagName !== 'NOSCRIPT') continue;
        var html = sib.textContent || sib.innerHTML || '';
        var m = html.match(/<img[^>]+src\s*=\s*["']([^"']+)["']/i);
        if (m && m[1]) {
          var abs = normalizeUrl(m[1], baseUri);
          if (abs) return abs;
        }
      }
      return '';
    }
    function preprocessLazyImages(doc, baseUri, pageHref) {
      var jsContent = doc.getElementById('js_content');
      if (jsContent && jsContent.style && jsContent.style.visibility === 'hidden') {
        jsContent.style.visibility = '';
      }
      var lazySrcAttrs = [
        'data-src', 'data-original', 'data-actualsrc', 'data-lazy-src',
        'data-lazy', 'data-url', 'data-echo', 'data-hi-res-src',
        'data-img', 'data-image-src', 'data-original-src', 'data-lazyload',
        'data-src-retina', 'data-ks-lazyload'
      ];
      var lazySrcsetAttrs = ['data-srcset', 'data-lazy-srcset', 'data-original-srcset'];
      var imgs = doc.querySelectorAll('img');
      for (var i = 0; i < imgs.length; i++) {
        var img = imgs[i];
        var rawSrc = img.getAttribute('src') || '';
        var lazySrc = pickLazyAttr(img, lazySrcAttrs);
        var resolvedSrc = '';
        if (lazySrc && isPlaceholderSrc(rawSrc, pageHref)) {
          resolvedSrc = normalizeUrl(lazySrc, baseUri);
        } else if (!isPlaceholderSrc(rawSrc, pageHref)) {
          resolvedSrc = normalizeUrl(rawSrc, baseUri);
        } else if (lazySrc) {
          resolvedSrc = normalizeUrl(lazySrc, baseUri);
        } else {
          resolvedSrc = extractNoscriptImgSrc(img, baseUri);
        }
        if (resolvedSrc) {
          img.setAttribute('src', resolvedSrc);
        }
        var rawSrcset = img.getAttribute('srcset') || '';
        if (!rawSrcset || rawSrcset === 'null' || /^data:/i.test(rawSrcset.trim())) {
          var lazySrcset = pickLazyAttr(img, lazySrcsetAttrs);
          if (lazySrcset) img.setAttribute('srcset', lazySrcset);
        }
        var hasValidImg = !isPlaceholderSrc(img.getAttribute('src'), pageHref) ||
          !!(img.getAttribute('srcset') && img.getAttribute('srcset') !== 'null');
        if (hasValidImg) {
          img.removeAttribute('hidden');
          img.removeAttribute('loading');
          if (img.style) {
            if (img.style.visibility === 'hidden') img.style.visibility = '';
            if (img.style.opacity === '0') img.style.opacity = '';
            if (lazySrc && img.style.display === 'none') img.style.display = '';
          }
        }
      }
      var sources = doc.querySelectorAll('picture source');
      for (var j = 0; j < sources.length; j++) {
        var source = sources[j];
        var curSrcset = source.getAttribute('srcset') || '';
        if (!curSrcset || /^data:/i.test(curSrcset.trim())) {
          var lss = pickLazyAttr(source, lazySrcsetAttrs);
          if (lss) source.setAttribute('srcset', lss);
        }
      }
    }
"""

/**
 * 在当前页 DOM 上跑 Readability,解析出正文。返回 null 表示该页不是文章页
 * (或页面结构不兼容),调用方据此提示「未能提取正文」。
 */
suspend fun extractReaderArticle(webView: WebView, readabilityJs: String): ReaderArticle? {
    val extractJs = """
        ;(function(){
          try {
            $READER_PREPROCESS_IMAGES_JS
            var cloned = document.cloneNode(true);
            preprocessLazyImages(cloned, document.baseURI || location.href, location.href);
            var article = new Readability(cloned).parse();
            if (!article || !article.content) return null;
            return JSON.stringify({
              title: article.title || '',
              byline: article.byline || '',
              content: article.content
            });
          } catch (e) { return null; }
        })();
    """.trimIndent()
    val raw = evaluateJs(webView, readabilityJs + extractJs) ?: return null
    return withContext(Dispatchers.Default) {
        val inner = (JSONTokener(raw).nextValue() as? String) ?: return@withContext null
        val obj = runCatching { JSONObject(inner) }.getOrNull() ?: return@withContext null
        val content = obj.optString("content")
        if (content.isBlank()) return@withContext null
        ReaderArticle(
            title = obj.optString("title"),
            byline = obj.optString("byline"),
            contentHtml = content
        )
    }
}

/**
 * 阅读页 HTML 模板。
 *
 * 内置亮/暗双主题与原位双语翻译样式(`body[data-tr-mode="bilingual|translated|original"]`):
 *  - bilingual: 原文在上,译文带左侧报纸红竖条紧随其下
 *  - translated: 已翻译原文隐藏,译文升为正文主色(保留图片/代码块/表格/链接)
 *  - original: 隐藏译文节点,恢复纯原文
 */
fun buildReaderHtml(article: ReaderArticle): String {
    val bylineBlock = if (article.byline.isNotBlank()) {
        "<div class=\"byline\">${htmlEscape(article.byline)}</div>"
    } else {
        ""
    }
    return """<!doctype html>
<html>
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="light dark">
<meta name="referrer" content="no-referrer">
<title>${htmlEscape(article.title)}</title>
<style>
:root { color-scheme: light dark; --fg:#1B1A17; --bg:#FBFAF7; --muted:#57534A;
        --line:#E4E0D6; --accent:#B93B1D; --code-bg:#ECE8DE; }
@media (prefers-color-scheme: dark) {
  :root { --fg:#E8E4DA; --bg:#1B1917; --muted:#A8A294;
          --line:#2E2B26; --accent:#E07A56; --code-bg:#2A2721; }
}
body { margin:0; padding:24px 22px 112px; background:var(--bg); color:var(--fg);
       font:16px/1.85 "Noto Serif CJK SC","Songti SC",Georgia,serif;
       word-break:break-word; }
#ainewshub-reader { max-width:680px; margin:0 auto; }
#ainewshub-reader h1 { font-size:1.45em; line-height:1.4; }
#ainewshub-reader h2,#ainewshub-reader h3,#ainewshub-reader h4 { line-height:1.4; }
#ainewshub-reader .byline { color:var(--muted); font-size:.85em; margin:-0.6em 0 1.6em; }
#ainewshub-reader img,#ainewshub-reader video { max-width:100%; height:auto; border-radius:8px; }
#ainewshub-reader a { color:var(--accent); text-decoration:none; }
#ainewshub-reader pre { overflow-x:auto; padding:12px 14px; background:var(--code-bg);
                    border-radius:10px; font-size:.88em; }
#ainewshub-reader code { font-family:ui-monospace,Menlo,monospace; background:var(--code-bg);
                    padding:1px 5px; border-radius:4px; font-size:.9em; }
#ainewshub-reader pre code { background:transparent; padding:0; }
#ainewshub-reader table { display:block; overflow-x:auto; border-collapse:collapse; max-width:100%; }
#ainewshub-reader th,#ainewshub-reader td { border:1px solid var(--line); padding:6px 10px; }
#ainewshub-reader blockquote { margin:1em 0; padding-left:1em;
                           border-left:3px solid var(--line); color:var(--muted); }
/* 原位双语译文样式 */
.ainewshub-tr { margin:-0.45em 0 1.15em; padding-left:12px; border-left:3px solid var(--accent);
                color:var(--muted); font-size:.96em; line-height:1.8; }
.ainewshub-tr[data-tr-tag="H1"] { font-size:1.3em; font-weight:700; line-height:1.4; margin:-0.3em 0 .9em; }
.ainewshub-tr[data-tr-tag="H2"] { font-size:1.15em; font-weight:700; line-height:1.4; margin:-0.3em 0 .8em; }
.ainewshub-tr[data-tr-tag="H3"],.ainewshub-tr[data-tr-tag="H4"] { font-size:1.05em; font-weight:700; line-height:1.4; margin:-0.25em 0 .75em; }
li > .ainewshub-tr { margin:0.35em 0 0.45em; }
body[data-tr-mode="original"] .ainewshub-tr { display:none; }
body[data-tr-mode="translated"] [data-ainewshub-has-tr="1"]:not(li) { display:none; }
body[data-tr-mode="translated"] li[data-ainewshub-has-tr="1"] > .ainewshub-li-orig { display:none; }
body[data-tr-mode="translated"] .ainewshub-tr { margin:0.65em 0 1.05em; padding-left:0;
                                                border-left:none; color:var(--fg); font-size:1em; }
body[data-tr-mode="translated"] .ainewshub-tr[data-tr-tag="H1"] { font-size:1.45em; margin:0.6em 0 0.7em; }
body[data-tr-mode="translated"] .ainewshub-tr[data-tr-tag="H2"] { font-size:1.25em; margin:0.9em 0 0.5em; }
body[data-tr-mode="translated"] .ainewshub-tr[data-tr-tag="H3"],
body[data-tr-mode="translated"] .ainewshub-tr[data-tr-tag="H4"] { font-size:1.1em; margin:0.8em 0 0.45em; }
body[data-tr-mode="translated"] li > .ainewshub-tr { margin:0.15em 0 0.35em; }
</style>
</head>
<body data-tr-mode="bilingual">
<main id="ainewshub-reader">
<h1>${htmlEscape(article.title)}</h1>
$bylineBlock
${article.contentHtml}
</main>
</body>
</html>"""
}

/** 取阅读页全部文本块(innerText),与 [applyInlineTranslations] 共用 [BLOCK_SELECTOR]。 */
suspend fun extractBlockTexts(webView: WebView): List<String>? {
    val js = """
        (function(){
          var els = document.querySelectorAll('$BLOCK_SELECTOR');
          var arr = [];
          for (var i = 0; i < els.length; i++) {
            var el = els[i];
            if (el.tagName === 'LI') {
              var clone = el.cloneNode(true);
              var trs = clone.querySelectorAll('.ainewshub-tr');
              for (var k = 0; k < trs.length; k++) trs[k].remove();
              arr.push(clone.innerText || '');
            } else {
              arr.push(el.innerText || '');
            }
          }
          return JSON.stringify(arr);
        })();
    """.trimIndent()
    val raw = evaluateJs(webView, js) ?: return null
    return withContext(Dispatchers.Default) {
        val inner = (JSONTokener(raw).nextValue() as? String) ?: return@withContext null
        val arr = runCatching { JSONArray(inner) }.getOrNull() ?: return@withContext null
        List(arr.length()) { arr.optString(it) }
    }
}

/**
 * 将译文列表增量注入到阅读页 DOM 对应段落下方(使用 textContent,零 HTML 注入风险)。
 * 对 LI 节点将原始子节点包进 `.ainewshub-li-orig`,确保「仅译文」模式保留列表符号。
 */
internal fun applyInlineTranslations(
    webView: WebView,
    results: List<String?>,
    mode: TranslateDisplayMode
) {
    val jsonArray = JSONArray().apply {
        results.forEach { put(it ?: JSONObject.NULL) }
    }.toString()
    val js = """
        (function(trs, mode){
          try {
            document.body.setAttribute('data-tr-mode', mode);
            var els = document.querySelectorAll('$BLOCK_SELECTOR');
            var count = Math.min(els.length, trs.length);
            for (var i = 0; i < count; i++) {
              var text = trs[i];
              if (!text) continue;
              var el = els[i];
              el.setAttribute('data-ainewshub-has-tr', '1');
              if (el.tagName === 'LI') {
                if (!el.querySelector(':scope > .ainewshub-li-orig')) {
                  var wrap = document.createElement('span');
                  wrap.className = 'ainewshub-li-orig';
                  while (el.firstChild) wrap.appendChild(el.firstChild);
                  el.appendChild(wrap);
                }
                var existingLi = el.querySelector(':scope > .ainewshub-tr');
                if (!existingLi) {
                  existingLi = document.createElement('div');
                  existingLi.className = 'ainewshub-tr';
                  existingLi.setAttribute('data-tr-idx', String(i));
                  existingLi.setAttribute('data-tr-tag', el.tagName);
                  el.appendChild(existingLi);
                }
                existingLi.textContent = text;
              } else {
                var next = el.nextElementSibling;
                var trEl = (next && next.classList && next.classList.contains('ainewshub-tr') &&
                  next.getAttribute('data-tr-idx') === String(i)) ? next : null;
                if (!trEl) {
                  trEl = document.createElement('div');
                  trEl.className = 'ainewshub-tr';
                  trEl.setAttribute('data-tr-idx', String(i));
                  trEl.setAttribute('data-tr-tag', el.tagName);
                  el.insertAdjacentElement('afterend', trEl);
                }
                trEl.textContent = text;
              }
            }
          } catch (e) {}
        })($jsonArray, '${mode.attrValue}');
    """.trimIndent()
    webView.post { webView.evaluateJavascript(js, null) }
}

/** 瞬时切换阅读页原位译文的显示模式(双语 / 仅译文 / 原文)。 */
internal fun setTranslationDisplayMode(webView: WebView, mode: TranslateDisplayMode) {
    val js = "document.body && document.body.setAttribute('data-tr-mode', '${mode.attrValue}');"
    webView.post { webView.evaluateJavascript(js, null) }
}

/** 拼接非空译文块供「复制译文」使用。 */
internal fun joinTranslatedText(results: List<String?>?): String =
    results.orEmpty()
        .mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
        .joinToString("\n\n")

/** 本批待翻译索引与执行完本批后仍剩余的未翻译非空块数。 */
internal data class TranslationBatchPlan(
    val indices: List<Int>,
    val remainingAfterBatch: Int
)

/**
 * 计算下一批待翻译的段落索引（跳过空白块与已有译文块），单批字符上限 [maxChars]。
 * 返回本批索引列表及本批结束后仍剩余的未译块数，供长文「继续翻译」按需续译。
 */
internal fun selectTranslationBatch(
    texts: List<String>,
    existingResults: List<String?>? = null,
    maxChars: Int = MAX_TRANSLATE_CHARS
): TranslationBatchPlan {
    val indices = mutableListOf<Int>()
    var chars = 0
    var remaining = 0
    texts.forEachIndexed { i, t ->
        if (t.isBlank()) return@forEachIndexed
        val alreadyTranslated = existingResults != null && i < existingResults.size && !existingResults[i].isNullOrBlank()
        if (alreadyTranslated) return@forEachIndexed
        if (chars < maxChars) {
            indices += i
            chars += t.length
        } else {
            remaining += 1
        }
    }
    return TranslationBatchPlan(indices = indices, remainingAfterBatch = remaining)
}

/** 一次分批翻译的执行结果（累计完整译文数组 + 仍剩余未译块数）。 */
internal data class ReaderTranslateResult(
    val results: List<String?>,
    val remainingCount: Int
)

/**
 * 整页翻译（支持续译）:逐块调 [TranslationRepository.translate](自带 sha256 缓存与用量统计),
 * 每批 [TRANSLATE_BATCH] 块并发,批间经 [onBatch] 回传当前完整结果数组,
 * 调用方据此原位渐进写入阅读页 DOM,用户能看到逐段出译文。
 */
internal suspend fun translateReaderBlocksChunk(
    repo: TranslationRepository,
    config: AiConfig,
    texts: List<String>,
    existingResults: List<String?>? = null,
    onBatch: (partial: List<String?>, done: Int, total: Int) -> Unit
): ReaderTranslateResult {
    val results = Array<String?>(texts.size) { i ->
        existingResults?.getOrNull(i)
    }
    val plan = selectTranslationBatch(texts, existingResults)
    val budget = plan.indices
    if (budget.isEmpty()) return ReaderTranslateResult(results.toList(), plan.remainingAfterBatch)

    var done = 0
    try {
        supervisorScope {
            budget.chunked(TRANSLATE_BATCH).forEach { batch ->
                batch.map { i ->
                    async(Dispatchers.Default) {
                        results[i] = repo.translate(texts[i], config, deferPersist = true).getOrNull()
                    }
                }.awaitAll()
                done += batch.size
                onBatch(results.toList(), done, budget.size)
            }
        }
    } finally {
        runCatching { repo.flush() }
    }
    return ReaderTranslateResult(results.toList(), plan.remainingAfterBatch)
}

/**
 * 兼容旧签名入口：单批从头翻译。
 */
suspend fun translateReaderBlocks(
    repo: TranslationRepository,
    config: AiConfig,
    texts: List<String>,
    onBatch: (partial: List<String?>, done: Int, total: Int) -> Unit
): List<String?> = translateReaderBlocksChunk(repo, config, texts, null, onBatch).results

private fun htmlEscape(text: String): String = buildString(text.length) {
    text.forEach { c ->
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            else -> append(c)
        }
    }
}
