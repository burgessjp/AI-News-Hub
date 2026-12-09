package com.peng.ainewshub.ui.webview

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.StyleSpan
import android.util.Log
import android.webkit.WebView
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.ArticleSummary
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.DarkColors
import com.peng.ainewshub.ui.theme.LightColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 杂志风分享卡片渲染与落盘出口 —— 沿用「纸墨日报」视觉系统(Color.kt 亮/暗双色板 + 宋体衬线)。
 *
 * 构成:
 *  - [extractPageShareMeta]: 从当前网页 DOM 轻量抽取摘要与站点名(og:description / og:site_name 等)
 *  - [renderShareCard]: 离线 Canvas 绘制 1080px 宽自适应高卡片 Bitmap(纸白 / 墨底双版 + 原文二维码)
 *  - [shareCardBitmap]: 落盘 cacheDir/share_cards/ 经 FileProvider 唤起系统图片分享
 *  - [saveCardBitmap]: 写入系统相册(Pictures/AI HubReader)
 */

internal data class ShareCardData(
    val title: String,
    val url: String,
    val source: String?,
    val excerpt: String?,
    val dateLabel: String,
    val brandLabel: String,
    val scanHint: String,
    /** 底栏第二行场景/报尾副文案;空串时主行自动垂直居中。 */
    val footerSubtitle: String = "",
    /** 非空时切换为「划词金句卡片」版式:大号引语作主角,原标题退为底部出处落款。 */
    val quote: String? = null,
    /** 非空时切换为「AI 总结卡片」版式:标题 + 核心结论 + 要点列表 + 可选首条 AI 洞察。 */
    val summary: ArticleSummary? = null,
    val summaryBadgeLabel: String = "",
    val summaryTldrLabel: String = "",
    val summaryPointsLabel: String = "",
    val summaryInsightLabel: String = ""
)

/** 从当前网页 DOM 一次性抽取的分享元信息(导语摘要 + 站点名)。 */
internal data class PageShareMeta(
    val excerpt: String? = null,
    val siteName: String? = null
)

private const val CARD_WIDTH = 1080
private const val FRAME_INSET = 32f
private const val CONTENT_PADDING_X = 76f
private const val QR_BOX_SIZE = 188f
private const val QR_QUIET_PADDING = 14f
private const val MAX_EXCERPT_CHARS = 180
private const val SHARE_CARDS_DIR = "share_cards"
private const val MAX_CACHED_CARDS = 5

/** 生成卡片报头日期(如 `2026.12.03`)。 */
internal fun formatCardDate(nowMillis: Long = System.currentTimeMillis()): String =
    SimpleDateFormat("yyyy.MM.dd", Locale.US).format(Date(nowMillis))

/**
 * 从当前 WebView DOM 轻量提取页面摘要与站点名(供分享卡片使用)。
 * - 摘要优先级: og:description -> twitter:description -> meta[name=description] -> 首个较长正文段落。
 * - 站点名优先级: og:site_name -> application-name -> apple-mobile-web-app-title(过滤域名与过长串)。
 */
internal suspend fun extractPageShareMeta(webView: WebView): PageShareMeta {
    val js = """
        (function(){
          try {
            var pick = function(sel) {
              var el = document.querySelector(sel);
              return el ? (el.getAttribute('content') || '').trim() : '';
            };
            var desc = pick('meta[property="og:description"]')
              || pick('meta[name="twitter:description"]')
              || pick('meta[name="description"]');
            if (!desc || desc.length < 20) {
              var ps = document.querySelectorAll('#ainewshub-reader p, article p, main p, p');
              for (var i = 0; i < ps.length && i < 20; i++) {
                var t = (ps[i].innerText || '').replace(/\s+/g, ' ').trim();
                if (t.length >= 30) { desc = t; break; }
              }
            }
            var site = pick('meta[property="og:site_name"]')
              || pick('meta[name="application-name"]')
              || pick('meta[name="apple-mobile-web-app-title"]');
            return JSON.stringify({ excerpt: desc || null, siteName: site || null });
          } catch (e) { return null; }
        })();
    """.trimIndent()
    val raw = evaluateJs(webView, js) ?: return PageShareMeta()
    val jsonStr = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return PageShareMeta()
    val obj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return PageShareMeta()
    val rawExcerpt = obj.optString("excerpt", "").replace(Regex("\\s+"), " ").trim()
    val excerpt = when {
        rawExcerpt.length < 12 -> null
        rawExcerpt.length > MAX_EXCERPT_CHARS -> rawExcerpt.take(MAX_EXCERPT_CHARS - 1).trimEnd() + "…"
        else -> rawExcerpt
    }
    val siteName = normalizeSiteName(obj.optString("siteName", ""))
    return PageShareMeta(excerpt = excerpt, siteName = siteName)
}

/**
 * 离线绘制「纸墨日报」风分享卡片图。
 * 颜色全部取自 [LightColors]/[DarkColors],不硬编码额外色板。
 */
internal fun renderShareCard(data: ShareCardData, darkStyle: Boolean): Bitmap {
    val scheme = if (darkStyle) DarkColors else LightColors
    val bgColor = scheme.surface.toArgb()
    val cardSubBgColor = scheme.surfaceContainerLow.toArgb()
    val fgColor = scheme.onSurface.toArgb()
    val mutedColor = scheme.onSurfaceVariant.toArgb()
    val lineColor = scheme.outlineVariant.toArgb()
    val accentColor = scheme.primary.toArgb()
    val onAccentColor = scheme.onPrimary.toArgb()
    val accentSoftBgColor = scheme.primary.copy(alpha = AppAlpha.badgeOverlay).toArgb()

    val cleanUrl = cleanShareUrl(data.url)
    val displayHost = extractDisplayHost(cleanUrl)
    val summary = data.summary
    val resolvedSource = resolveShareCardSource(data.source, null)
    val sourceTag = when {
        summary != null -> data.summaryBadgeLabel.ifBlank { resolvedSource.orEmpty() }
        else -> resolvedSource.orEmpty()
    }
    val qrMatrix = QrCodeEncoder.encode(cleanUrl)

    val contentWidth = (CARD_WIDTH - CONTENT_PADDING_X * 2).toInt()
    val serifBold = Typeface.create(Typeface.SERIF, Typeface.BOLD)
    val serifNormal = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
    val serifItalic = Typeface.create(Typeface.SERIF, Typeface.ITALIC)

    val normalizedQuote = if (summary == null) data.quote?.let { normalizeSelectionQuote(it) } else null
    val articleTitleText = data.title.trim().ifBlank { displayHost.ifBlank { cleanUrl } }

    // AI 总结卡片版式预排布局（内容完整渲染，不截断行数或条目数）
    val summaryTitleLayout = if (summary != null) {
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 46f
            typeface = serifBold
        }
        buildStaticLayout(
            text = articleTitleText,
            paint = titlePaint,
            width = contentWidth,
            maxLines = Int.MAX_VALUE,
            lineSpacingMult = 1.32f
        )
    } else null

    val summaryTldrPaddingH = 28f
    val summaryTldrPaddingV = 22f
    val summaryTldrLayout = if (summary != null && summary.isStructured && summary.tldr.isNotBlank()) {
        val tldrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 33f
            typeface = serifNormal
        }
        buildStaticLayout(
            text = summary.tldr.trim(),
            paint = tldrPaint,
            width = (contentWidth - summaryTldrPaddingH * 2 - 8f).toInt(),
            maxLines = Int.MAX_VALUE,
            lineSpacingMult = 1.48f
        )
    } else null

    val summaryBulletIndent = 30f
    val summaryPointLayouts = if (summary != null && summary.isStructured) {
        val pointPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 31f
            typeface = serifNormal
        }
        summary.keyPoints.filter { it.isNotBlank() }.map { point ->
            buildStaticLayout(
                text = buildInlineBoldSpannable(point.trim()),
                paint = pointPaint,
                width = (contentWidth - summaryBulletIndent).toInt(),
                maxLines = Int.MAX_VALUE,
                lineSpacingMult = 1.46f
            )
        }
    } else emptyList()

    val summaryInsightPaddingH = 26f
    val summaryInsightPaddingV = 20f
    val summaryInsightGap = 16f
    val summaryInsightBulletIndent = 26f
    val summaryInsightNotes = if (summary != null && summary.isStructured) {
        summary.contextNotes.map { it.trim() }.filter { it.isNotEmpty() }
    } else emptyList()
    val summaryInsightShowDash = summaryInsightNotes.size > 1
    val summaryInsightLayouts = if (summaryInsightNotes.isNotEmpty()) {
        val insightPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 29f
            typeface = serifNormal
        }
        val insightWidth = (
            contentWidth - summaryInsightPaddingH * 2 -
                if (summaryInsightShowDash) summaryInsightBulletIndent else 0f
            ).toInt()
        summaryInsightNotes.map { note ->
            buildStaticLayout(
                text = buildInlineBoldSpannable(note),
                paint = insightPaint,
                width = insightWidth,
                maxLines = Int.MAX_VALUE,
                lineSpacingMult = 1.46f
            )
        }
    } else emptyList()

    val summaryFallbackLayout = if (summary != null && !summary.isStructured && summary.fallbackText.isNotBlank()) {
        val fallbackPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 31f
            typeface = serifNormal
        }
        buildStaticLayout(
            text = summary.fallbackText.trim(),
            paint = fallbackPaint,
            width = contentWidth,
            maxLines = Int.MAX_VALUE,
            lineSpacingMult = 1.48f
        )
    } else null

    // 金句版式布局(大号引语作主角 + 文章标题作底部出处)
    val quoteLayout = normalizedQuote?.let {
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 46f
            typeface = serifNormal
        }
        buildStaticLayout(
            text = it,
            paint = quotePaint,
            width = contentWidth,
            maxLines = 10,
            lineSpacingMult = 1.52f
        )
    }
    val attributionLayout = if (quoteLayout != null && articleTitleText.isNotBlank()) {
        val attrPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 29f
            typeface = serifNormal
        }
        buildStaticLayout(
            text = articleTitleText,
            paint = attrPaint,
            width = contentWidth,
            maxLines = 2,
            lineSpacingMult = 1.38f
        )
    } else {
        null
    }

    // 文章版式布局(标题 + 可选摘要导语)
    val titleLayout = if (summary == null && quoteLayout == null) {
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 54f
            typeface = serifBold
        }
        buildStaticLayout(
            text = articleTitleText,
            paint = titlePaint,
            width = contentWidth,
            maxLines = 4,
            lineSpacingMult = 1.32f
        )
    } else {
        null
    }

    val excerptText = if (summary == null && quoteLayout == null) data.excerpt?.trim()?.takeIf { it.isNotEmpty() } else null
    val excerptIndent = 26f
    val excerptLayout = excerptText?.let {
        val excerptPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 33f
            typeface = serifNormal
        }
        buildStaticLayout(
            text = it,
            paint = excerptPaint,
            width = (contentWidth - excerptIndent).toInt(),
            maxLines = 5,
            lineSpacingMult = 1.52f
        )
    }

    // 计算动态总高度
    val mastheadRowY = 116f
    val mastheadDividerY = mastheadRowY + 30f

    val bodyTopY = mastheadDividerY + 48f
    val quoteMarkBaselineY = bodyTopY + 72f
    val quoteTextTopY = bodyTopY + 86f
    val quoteRuleTopY = if (quoteLayout != null) quoteTextTopY + quoteLayout.height + 44f else bodyTopY
    val attributionTopY = quoteRuleTopY + 22f

    val titleBottomY = if (titleLayout != null) bodyTopY + titleLayout.height else bodyTopY
    val excerptTopY = if (excerptLayout != null) titleBottomY + 40f else titleBottomY
    val excerptBottomY = if (excerptLayout != null) excerptTopY + excerptLayout.height else titleBottomY

    // AI 总结版式纵坐标
    val summarySectionLabelH = 34f
    val summaryPointGap = 20f
    var summaryCursorY = bodyTopY
    val summaryTitleY = summaryCursorY
    if (summaryTitleLayout != null) {
        summaryCursorY += summaryTitleLayout.height + 34f
    }
    val summaryTldrTopY = summaryCursorY
    val summaryTldrBoxH = if (summaryTldrLayout != null) {
        val labelBlock = if (data.summaryTldrLabel.isNotBlank()) summarySectionLabelH + 10f else 0f
        labelBlock + summaryTldrLayout.height + summaryTldrPaddingV * 2
    } else 0f
    if (summaryTldrLayout != null) {
        summaryCursorY += summaryTldrBoxH + 34f
    }
    val summaryPointsHeaderY = summaryCursorY
    if (summaryPointLayouts.isNotEmpty()) {
        if (data.summaryPointsLabel.isNotBlank()) {
            summaryCursorY += summarySectionLabelH + 14f
        }
        summaryPointLayouts.forEachIndexed { idx, layout ->
            summaryCursorY += layout.height
            if (idx < summaryPointLayouts.lastIndex) summaryCursorY += summaryPointGap
        }
        summaryCursorY += 32f
    }
    val summaryInsightTopY = summaryCursorY
    val summaryInsightBoxH = if (summaryInsightLayouts.isNotEmpty()) {
        val labelBlock = if (data.summaryInsightLabel.isNotBlank()) summarySectionLabelH + 10f else 0f
        val notesHeight = summaryInsightLayouts.sumOf { it.height }.toFloat() +
            (summaryInsightLayouts.size - 1).coerceAtLeast(0) * summaryInsightGap
        labelBlock + notesHeight + summaryInsightPaddingV * 2
    } else 0f
    if (summaryInsightLayouts.isNotEmpty()) {
        summaryCursorY += summaryInsightBoxH
    }
    val summaryFallbackTopY = summaryCursorY
    if (summaryFallbackLayout != null) {
        summaryCursorY += summaryFallbackLayout.height
    }

    val bodyBottomY = when {
        summary != null -> summaryCursorY
        quoteLayout != null -> if (attributionLayout != null) {
            attributionTopY + attributionLayout.height
        } else {
            quoteTextTopY + quoteLayout.height
        }
        else -> excerptBottomY
    }

    val footerDividerY = maxOf(bodyBottomY + 54f, 520f)
    val footerContentHeight = if (qrMatrix != null) QR_BOX_SIZE else 110f
    val footerTopY = footerDividerY + 38f
    val totalHeight = (footerTopY + footerContentHeight + 76f).toInt()

    val bitmap = Bitmap.createBitmap(CARD_WIDTH, totalHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    // 1. 纸面底色 + 细线版心外框
    canvas.drawColor(bgColor)
    val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    canvas.drawRect(
        FRAME_INSET,
        FRAME_INSET,
        CARD_WIDTH - FRAME_INSET,
        totalHeight - FRAME_INSET,
        framePaint
    )

    // 2. 报头:左品牌字标(对齐首页 BrandWordmark 朱印方章 + 粗细对比衬线),右日期 + 来源标签
    drawCardBrandWordmark(
        canvas = canvas,
        startX = CONTENT_PADDING_X,
        baselineY = mastheadRowY,
        brandLabel = data.brandLabel,
        fgColor = fgColor,
        accentColor = accentColor,
        onAccentColor = onAccentColor,
        serifBold = serifBold,
        serifItalic = serifItalic
    )

    val metaRightX = CARD_WIDTH - CONTENT_PADDING_X
    val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = mutedColor
        textSize = 24f
        typeface = serifNormal
        textAlign = Paint.Align.RIGHT
    }
    val sourcePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        textSize = 24f
        typeface = serifBold
        textAlign = Paint.Align.RIGHT
    }
    val clippedSource = TextUtils.ellipsize(
        sourceTag,
        TextPaint(sourcePaint),
        340f,
        TextUtils.TruncateAt.END
    ).toString()
    if (clippedSource.isNotEmpty()) {
        canvas.drawText(clippedSource, metaRightX, mastheadRowY, sourcePaint)
        val sourceWidth = sourcePaint.measureText(clippedSource)
        canvas.drawText("${data.dateLabel}  ·  ", metaRightX - sourceWidth, mastheadRowY, datePaint)
    } else {
        canvas.drawText(data.dateLabel, metaRightX, mastheadRowY, datePaint)
    }

    // 报头下方发丝线
    val hairlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        strokeWidth = 1.5f
    }
    canvas.drawLine(CONTENT_PADDING_X, mastheadDividerY, CARD_WIDTH - CONTENT_PADDING_X, mastheadDividerY, hairlinePaint)

    // 4 & 5. 正文区:AI 总结版式 vs 金句版式 vs 文章版式
    if (summary != null) {
        val sectionLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 24f
            typeface = serifBold
            letterSpacing = 0.06f
        }
        val mutedSectionLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 24f
            typeface = serifBold
            letterSpacing = 0.06f
        }

        if (summaryTitleLayout != null) {
            canvas.save()
            canvas.translate(CONTENT_PADDING_X, summaryTitleY)
            summaryTitleLayout.draw(canvas)
            canvas.restore()
        }

        if (summaryTldrLayout != null) {
            val boxRect = RectF(
                CONTENT_PADDING_X,
                summaryTldrTopY,
                CARD_WIDTH - CONTENT_PADDING_X,
                summaryTldrTopY + summaryTldrBoxH
            )
            val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cardSubBgColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(boxRect, 14f, 14f, boxPaint)

            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(
                RectF(boxRect.left, boxRect.top, boxRect.left + 8f, boxRect.bottom),
                4f,
                4f,
                barPaint
            )

            var innerY = summaryTldrTopY + summaryTldrPaddingV
            if (data.summaryTldrLabel.isNotBlank()) {
                canvas.drawText(
                    data.summaryTldrLabel,
                    CONTENT_PADDING_X + summaryTldrPaddingH + 6f,
                    innerY + 24f,
                    sectionLabelPaint
                )
                innerY += summarySectionLabelH + 10f
            }
            canvas.save()
            canvas.translate(CONTENT_PADDING_X + summaryTldrPaddingH + 6f, innerY)
            summaryTldrLayout.draw(canvas)
            canvas.restore()
        }

        if (summaryPointLayouts.isNotEmpty()) {
            var y = summaryPointsHeaderY
            if (data.summaryPointsLabel.isNotBlank()) {
                canvas.drawText(
                    data.summaryPointsLabel,
                    CONTENT_PADDING_X,
                    y + 24f,
                    mutedSectionLabelPaint
                )
                y += summarySectionLabelH + 14f
            }
            val bulletPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = 34f
                typeface = serifBold
            }
            summaryPointLayouts.forEachIndexed { idx, layout ->
                canvas.drawText("•", CONTENT_PADDING_X + 2f, y + 32f, bulletPaint)
                canvas.save()
                canvas.translate(CONTENT_PADDING_X + summaryBulletIndent, y)
                layout.draw(canvas)
                canvas.restore()
                y += layout.height
                if (idx < summaryPointLayouts.lastIndex) y += summaryPointGap
            }
        }

        if (summaryInsightLayouts.isNotEmpty()) {
            val insightRect = RectF(
                CONTENT_PADDING_X,
                summaryInsightTopY,
                CARD_WIDTH - CONTENT_PADDING_X,
                summaryInsightTopY + summaryInsightBoxH
            )
            val insightBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentSoftBgColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(insightRect, 14f, 14f, insightBgPaint)

            var innerY = summaryInsightTopY + summaryInsightPaddingV
            if (data.summaryInsightLabel.isNotBlank()) {
                canvas.drawText(
                    data.summaryInsightLabel,
                    CONTENT_PADDING_X + summaryInsightPaddingH,
                    innerY + 24f,
                    sectionLabelPaint
                )
                innerY += summarySectionLabelH + 10f
            }
            val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = 29f
                typeface = serifBold
            }
            summaryInsightLayouts.forEachIndexed { idx, layout ->
                val textX = CONTENT_PADDING_X + summaryInsightPaddingH +
                    if (summaryInsightShowDash) summaryInsightBulletIndent else 0f
                if (summaryInsightShowDash) {
                    canvas.drawText("–", CONTENT_PADDING_X + summaryInsightPaddingH, innerY + 28f, dashPaint)
                }
                canvas.save()
                canvas.translate(textX, innerY)
                layout.draw(canvas)
                canvas.restore()
                innerY += layout.height
                if (idx < summaryInsightLayouts.lastIndex) innerY += summaryInsightGap
            }
        }

        if (summaryFallbackLayout != null) {
            canvas.save()
            canvas.translate(CONTENT_PADDING_X, summaryFallbackTopY)
            summaryFallbackLayout.draw(canvas)
            canvas.restore()
        }
    } else if (quoteLayout != null) {
        val quoteMarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            textSize = 112f
            typeface = serifBold
        }
        canvas.drawText("\u201C", CONTENT_PADDING_X - 6f, quoteMarkBaselineY, quoteMarkPaint)

        canvas.save()
        canvas.translate(CONTENT_PADDING_X, quoteTextTopY)
        quoteLayout.draw(canvas)
        canvas.restore()

        if (attributionLayout != null) {
            val shortRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(
                RectF(CONTENT_PADDING_X, quoteRuleTopY, CONTENT_PADDING_X + 48f, quoteRuleTopY + 4f),
                2f,
                2f,
                shortRulePaint
            )
            canvas.save()
            canvas.translate(CONTENT_PADDING_X, attributionTopY)
            attributionLayout.draw(canvas)
            canvas.restore()
        }
    } else if (titleLayout != null) {
        canvas.save()
        canvas.translate(CONTENT_PADDING_X, bodyTopY)
        titleLayout.draw(canvas)
        canvas.restore()

        if (excerptLayout != null) {
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.FILL
            }
            val barRect = RectF(
                CONTENT_PADDING_X,
                excerptTopY + 6f,
                CONTENT_PADDING_X + 5f,
                excerptBottomY - 4f
            )
            canvas.drawRoundRect(barRect, 3f, 3f, barPaint)

            canvas.save()
            canvas.translate(CONTENT_PADDING_X + excerptIndent, excerptTopY)
            excerptLayout.draw(canvas)
            canvas.restore()
        }
    }

    // 6. 底栏分隔发丝线
    canvas.drawLine(CONTENT_PADDING_X, footerDividerY, CARD_WIDTH - CONTENT_PADDING_X, footerDividerY, hairlinePaint)

    // 7. 底栏左信息(主行扫码提示 + 副行场景/报尾落款,不展示域名) + 右二维码
    val footerTextMaxWidth = if (qrMatrix != null) {
        contentWidth - QR_BOX_SIZE - 36f
    } else {
        contentWidth.toFloat()
    }
    val primaryFooterPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgColor
        textSize = 28f
        typeface = serifBold
    }
    val clippedScanHint = TextUtils.ellipsize(
        data.scanHint,
        primaryFooterPaint,
        footerTextMaxWidth - 22f,
        TextUtils.TruncateAt.END
    ).toString()

    val footerSubtitle = data.footerSubtitle.trim()
    val infoCenterY = footerTopY + footerContentHeight / 2f
    val primaryY = if (footerSubtitle.isNotEmpty()) infoCenterY - 14f else infoCenterY + 10f
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    canvas.drawCircle(CONTENT_PADDING_X + 6f, primaryY - 9f, 5.5f, dotPaint)
    canvas.drawText(clippedScanHint, CONTENT_PADDING_X + 22f, primaryY, primaryFooterPaint)

    if (footerSubtitle.isNotEmpty()) {
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            textSize = 24f
            typeface = serifNormal
        }
        val clippedSubtitle = TextUtils.ellipsize(
            footerSubtitle,
            subtitlePaint,
            footerTextMaxWidth,
            TextUtils.TruncateAt.END
        ).toString()
        canvas.drawText(clippedSubtitle, CONTENT_PADDING_X, infoCenterY + 32f, subtitlePaint)
    }

    if (qrMatrix != null) {
        val qrLeft = CARD_WIDTH - CONTENT_PADDING_X - QR_BOX_SIZE
        val qrTop = footerTopY
        drawQrBox(canvas, qrMatrix, qrLeft, qrTop, QR_BOX_SIZE, lineColor)
    }

    return bitmap
}

/**
 * 绘制分享卡片左上品牌字标 —— 与首页 [com.peng.ainewshub.ui.components.BrandWordmark] 视觉同构:
 * 左侧报纸红实心圆角小方章「AI」 + 右侧「Hub」(粗衬线) + 「Reader」(斜体衬线)。
 * 非默认品牌文案时回退纯衬线大写绘制。
 */
private fun drawCardBrandWordmark(
    canvas: Canvas,
    startX: Float,
    baselineY: Float,
    brandLabel: String,
    fgColor: Int,
    accentColor: Int,
    onAccentColor: Int,
    serifBold: Typeface,
    serifItalic: Typeface
) {
    if (!brandLabel.trim().equals("AI HubReader", ignoreCase = true)) {
        val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fgColor
            textSize = 28f
            typeface = serifBold
            letterSpacing = 0.14f
        }
        canvas.drawText(brandLabel.uppercase(Locale.US), startX, baselineY, fallbackPaint)
        return
    }

    val wordTextSize = 36f
    val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgColor
        textSize = wordTextSize
        typeface = serifBold
        letterSpacing = 0.01f
    }
    val readerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = fgColor
        textSize = wordTextSize
        typeface = serifItalic
        letterSpacing = 0.01f
    }
    val aiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = onAccentColor
        textSize = 21f
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        letterSpacing = 0.08f
    }

    val capBounds = android.graphics.Rect()
    hubPaint.getTextBounds("H", 0, 1, capBounds)
    val visualCenterY = if (capBounds.height() > 0) {
        baselineY + (capBounds.top + capBounds.bottom) / 2f
    } else {
        baselineY - wordTextSize * 0.36f
    }

    val aiText = "AI"
    val aiWidth = aiPaint.measureText(aiText)
    val badgePadH = 12f
    val badgeWidth = aiWidth + badgePadH * 2f
    val badgeHeight = 36f
    val badgeRect = RectF(
        startX,
        visualCenterY - badgeHeight / 2f,
        startX + badgeWidth,
        visualCenterY + badgeHeight / 2f
    )
    val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accentColor
        style = Paint.Style.FILL
    }
    canvas.drawRoundRect(badgeRect, 8f, 8f, badgeBgPaint)

    val aiFm = aiPaint.fontMetrics
    val aiBaselineY = visualCenterY - (aiFm.ascent + aiFm.descent) / 2f
    canvas.drawText(aiText, startX + badgePadH, aiBaselineY, aiPaint)

    val wordX = startX + badgeWidth + 14f
    canvas.drawText("Hub", wordX, baselineY, hubPaint)
    val hubWidth = hubPaint.measureText("Hub")
    canvas.drawText("Reader", wordX + hubWidth, baselineY, readerPaint)
}

/** 绘制高对比度白底二维码方块(深色卡片亦保扫码识别率)。 */
private fun drawQrBox(
    canvas: Canvas,
    qr: QrMatrix,
    left: Float,
    top: Float,
    boxSize: Float,
    borderColor: Int
) {
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    val rect = RectF(left, top, left + boxSize, top + boxSize)
    canvas.drawRoundRect(rect, 10f, 10f, bgPaint)

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = borderColor
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    canvas.drawRoundRect(rect, 10f, 10f, borderPaint)

    val innerSize = boxSize - QR_QUIET_PADDING * 2
    val moduleSize = innerSize / qr.size
    val originX = left + QR_QUIET_PADDING
    val originY = top + QR_QUIET_PADDING
    val modulePaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
        isAntiAlias = false
    }
    for (y in 0 until qr.size) {
        for (x in 0 until qr.size) {
            if (qr[x, y]) {
                val mx = originX + x * moduleSize
                val my = originY + y * moduleSize
                // 轻微外扩 0.3px 消除相邻浮点缝隙
                canvas.drawRect(mx, my, mx + moduleSize + 0.3f, my + moduleSize + 0.3f, modulePaint)
            }
        }
    }
}

private fun buildStaticLayout(
    text: CharSequence,
    paint: TextPaint,
    width: Int,
    maxLines: Int,
    lineSpacingMult: Float
): StaticLayout = StaticLayout.Builder
    .obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
    .setLineSpacing(0f, lineSpacingMult)
    .setIncludePad(false)
    .apply {
        if (maxLines < Int.MAX_VALUE) {
            setMaxLines(maxLines)
            setEllipsize(TextUtils.TruncateAt.END)
        }
    }
    .build()

/** 将 `**小标题**` 转为 Android Spannable 粗体,供 Canvas StaticLayout 渲染。 */
private fun buildInlineBoldSpannable(text: String): CharSequence {
    val sb = SpannableStringBuilder()
    var cursor = 0
    while (cursor < text.length) {
        val start = text.indexOf("**", cursor)
        if (start < 0) {
            sb.append(text.substring(cursor))
            break
        }
        val end = text.indexOf("**", start + 2)
        if (end < 0) {
            sb.append(text.substring(cursor))
            break
        }
        if (start > cursor) {
            sb.append(text.substring(cursor, start))
        }
        val boldSegment = text.substring(start + 2, end)
        if (boldSegment.isNotEmpty()) {
            val spanStart = sb.length
            sb.append(boldSegment)
            sb.setSpan(StyleSpan(Typeface.BOLD), spanStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        cursor = end + 2
    }
    return sb
}

/**
 * 将分享卡片 PNG 写入 cacheDir/share_cards/ 并经 FileProvider 发起系统图片分享。
 * 同时清理旧缓存(仅保留最近 [MAX_CACHED_CARDS] 张)。
 */
internal suspend fun shareCardBitmap(context: Context, bitmap: Bitmap, title: String) {
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, SHARE_CARDS_DIR).apply { mkdirs() }
            pruneOldCardFiles(dir)
            val target = File(dir, "card_${System.currentTimeMillis()}.png")
            FileOutputStream(target).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            target
        }.onFailure { Log.w("ShareCard", "导出分享卡片失败", it) }.getOrNull()
    }
    if (file == null) {
        UiToasts.show(context.getString(R.string.webview_share_card_failed))
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
        // Android 10+ 系统分享面板缩略预览需要 ClipData
        clipData = ClipData.newUri(context.contentResolver, "share_card", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.common_share)))
}

/**
 * 将分享卡片保存到系统相册(Pictures/AI HubReader)。
 * API ≥ 29 走 MediaStore 无需存储权限; API < 29 需调用方先确保 WRITE_EXTERNAL_STORAGE。
 */
internal suspend fun saveCardBitmapToGallery(context: Context, bitmap: Bitmap) {
    val filename = "AIHubReader_${System.currentTimeMillis()}.png"
    val ok = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/AI HubReader"
                    )
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                ) ?: return@runCatching false
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return@runCatching false
                true
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "AI HubReader"
                ).apply { mkdirs() }
                val file = File(dir, filename)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(file.absolutePath),
                    arrayOf("image/png"),
                    null
                )
                true
            }
        }.onFailure { Log.w("ShareCard", "保存分享卡片失败", it) }.getOrDefault(false)
    }
    UiToasts.show(
        context.getString(
            if (ok) R.string.webview_share_card_saved else R.string.webview_share_card_failed
        )
    )
}

private fun pruneOldCardFiles(dir: File) {
    val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
    if (files.size >= MAX_CACHED_CARDS) {
        files.drop(MAX_CACHED_CARDS - 1).forEach { runCatching { it.delete() } }
    }
}
