package com.peng.ainewshub.ui.webview

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.peng.ainewshub.ui.components.AppActionButton
import com.peng.ainewshub.ui.components.AppActionButtonStyle
import com.peng.ainewshub.ui.components.AppBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.ArticleSummary
import com.peng.ainewshub.ui.LoadingState
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WebView 分享底部弹层 —— 杂志风卡片预览与导出(分享图片 / 保存相册)。
 *
 * 布局结构:
 *  - 顶部:「分享」标题 + 卡片样式切换(纸白 / 墨底)
 *  - 中部:实时渲染的杂志风卡片预览图
 *  - 底部:「分享卡片图」「保存图片」双主按钮
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareSheet(
    title: String,
    url: String,
    source: String?,
    siteName: String? = null,
    excerpt: String?,
    initialDarkCard: Boolean,
    onDismiss: () -> Unit,
    quote: String? = null,
    summary: ArticleSummary? = null
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    val cleanUrl = remember(url) { cleanShareUrl(url) }
    val normalizedQuote = remember(quote) { quote?.let { normalizeSelectionQuote(it) } }
    val resolvedSource = remember(source, siteName) { resolveShareCardSource(source, siteName) }
    val brandLabel = stringResource(R.string.webview_share_card_brand)
    val scanHint = stringResource(R.string.webview_share_card_scan_hint)
    val footerSubtitle = when {
        summary != null && resolvedSource != null ->
            stringResource(R.string.webview_share_card_footer_summary_source, resolvedSource)
        summary != null ->
            stringResource(R.string.webview_share_card_footer_summary)
        normalizedQuote != null ->
            stringResource(R.string.webview_share_card_footer_quote)
        else ->
            stringResource(R.string.webview_share_card_footer_article)
    }
    val summaryBadgeLabel = stringResource(R.string.webview_action_summary)
    val summaryTldrLabel = stringResource(R.string.webview_summary_section_tldr)
    val summaryPointsLabel = stringResource(R.string.webview_summary_section_points)
    val summaryInsightLabel = stringResource(R.string.webview_summary_section_context)
    val dateLabel = remember { formatCardDate() }

    var darkCard by remember { mutableStateOf(initialDarkCard) }
    var cardBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    // 异步渲染卡片:切换纸白/墨底或摘要/站点名/金句/总结到达时重新绘制,不阻塞主线程
    LaunchedEffect(
        title, cleanUrl, resolvedSource, excerpt, normalizedQuote, summary, darkCard,
        brandLabel, scanHint, footerSubtitle, summaryBadgeLabel, summaryTldrLabel, summaryPointsLabel, summaryInsightLabel
    ) {
        val data = ShareCardData(
            title = title,
            url = cleanUrl,
            source = resolvedSource,
            excerpt = excerpt,
            dateLabel = dateLabel,
            brandLabel = brandLabel,
            scanHint = scanHint,
            footerSubtitle = footerSubtitle,
            quote = normalizedQuote,
            summary = summary,
            summaryBadgeLabel = summaryBadgeLabel,
            summaryTldrLabel = summaryTldrLabel,
            summaryPointsLabel = summaryPointsLabel,
            summaryInsightLabel = summaryInsightLabel
        )
        cardBitmap = withContext(Dispatchers.Default) {
            renderShareCard(data, darkStyle = darkCard)
        }
    }

    // API < 29 保存卡片到相册的存储权限申请
    val savePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val bmp = cardBitmap
        if (granted && bmp != null) {
            scope.launch {
                busy = true
                try {
                    saveCardBitmapToGallery(context, bmp)
                } finally {
                    busy = false
                }
            }
        } else {
            UiToasts.show(context.getString(R.string.webview_toast_permission_denied))
        }
    }

    fun triggerSaveCard() {
        val bmp = cardBitmap ?: return
        if (busy) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                savePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                return
            }
        }
        scope.launch {
            busy = true
            try {
                saveCardBitmapToGallery(context, bmp)
            } finally {
                busy = false
            }
        }
    }

    AppBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            // 头部:标题 + 纸白/墨底切换
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        when {
                            summary != null -> R.string.webview_share_summary_sheet_title
                            normalizedQuote != null -> R.string.webview_share_quote_sheet_title
                            else -> R.string.webview_share_sheet_title
                        }
                    ),
                    style = AppText.titleSection,
                    color = cs.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                CardStyleSwitch(
                    darkCard = darkCard,
                    onSelect = { darkCard = it }
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 杂志卡片预览框（长图支持框内纵向滚动浏览完整内容，短图居中适配）
            val bmp = cardBitmap
            val isTallCard = bmp != null && (summary != null || bmp.height > bmp.width * 1.35f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = if (summary != null) 420.dp else 300.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(cs.surfaceContainerLow)
                    .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.medium)
                    .padding(10.dp),
                contentAlignment = if (isTallCard) Alignment.TopCenter else Alignment.Center
            ) {
                if (bmp != null) {
                    if (isTallCard) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = stringResource(R.string.webview_share_card_preview_cd),
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(bmp.width.toFloat() / bmp.height.toFloat())
                                    .clip(MaterialTheme.shapes.small)
                            )
                        }
                    } else {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = stringResource(R.string.webview_share_card_preview_cd),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                        )
                    }
                } else {
                    LoadingState()
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // 卡片主动作:分享卡片图 / 保存图片
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AppActionButton(
                    text = stringResource(R.string.webview_share_action_card),
                    onClick = {
                        val currentBmp = cardBitmap ?: return@AppActionButton
                        if (busy) return@AppActionButton
                        scope.launch {
                            busy = true
                            try {
                                shareCardBitmap(context, currentBmp, title)
                                onDismiss()
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = bmp != null && !busy,
                    style = AppActionButtonStyle.Primary,
                    modifier = Modifier.weight(1f)
                )
                AppActionButton(
                    text = stringResource(R.string.webview_share_action_save_card),
                    onClick = { triggerSaveCard() },
                    enabled = bmp != null && !busy,
                    style = AppActionButtonStyle.Secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/** 纸白 / 墨底卡片配色分段切换。 */
@Composable
private fun CardStyleSwitch(
    darkCard: Boolean,
    onSelect: (Boolean) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.small)
            .background(cs.surfaceContainerLow)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StyleChip(
            label = stringResource(R.string.webview_share_card_style_light),
            selected = !darkCard,
            onClick = { onSelect(false) }
        )
        Spacer(modifier = Modifier.width(2.dp))
        StyleChip(
            label = stringResource(R.string.webview_share_card_style_dark),
            selected = darkCard,
            onClick = { onSelect(true) }
        )
    }
}

@Composable
private fun StyleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(if (selected) cs.surface else cs.surfaceContainerLow)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = AppText.caption,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) cs.primary else cs.onSurfaceVariant
        )
    }
}
