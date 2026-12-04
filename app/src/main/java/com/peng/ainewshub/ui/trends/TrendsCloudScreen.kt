package com.peng.ainewshub.ui.trends

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.TrendCloudWord
import com.peng.ainewshub.data.repo.TrendsCloudDigest
import com.peng.ainewshub.ui.EmptyState
import com.peng.ainewshub.ui.ErrorKind
import com.peng.ainewshub.ui.ErrorState
import com.peng.ainewshub.ui.UiState
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.functionalCardColor
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * 趋势词云页 —— 近窗口期热词的全景可视化(热词页进入的二级页)。
 *
 * 数据走根级独立文件 `trends_cloud.json`(流水线与热词榜同批生成的纯统计词云候选 top ~60);
 * 文件暂缺走空态,下次批次自愈。
 *
 * 视觉架构:
 *  - 浅底功能画布([functionalPageColor]) + 顶部周期与热词数概览 + TOP 3 领衔热词速览胶囊;
 *  - 主词云装入精致描边卡片([AppCard] + [functionalCardColor]),底层铺极淡微点阵底纹;
 *  - 仅保留经典阿基米德螺线排布([layoutSpiralCloud]),头部前 6 个大词强制横排保证可读性;
 *  - 按压词条时绘制同色系高亮圆角底框 + 轻触感,点击带词进本地搜索。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrendsCloudScreen(
    onBack: () -> Unit,
    onOpenLocalSearch: (String) -> Unit,
    vm: TrendsCloudViewModel = viewModel()
) {
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        containerColor = functionalPageColor(),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.trends_cloud_title),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = { TopBarBackButton(onClick = onBack) }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (val s = state) {
                is UiState.Loading -> TrendsCloudLoading()
                is UiState.Error -> if (s.kind == ErrorKind.NoData) {
                    EmptyState(
                        title = stringResource(R.string.trends_cloud_no_data_title),
                        subtitle = stringResource(R.string.trends_cloud_no_data_subtitle),
                        actionLabel = stringResource(R.string.common_retry),
                        onAction = { vm.retry() }
                    )
                } else {
                    ErrorState(
                        message = s.message,
                        onRetry = { vm.retry() },
                        title = stringResource(R.string.trends_cloud_load_failed)
                    )
                }
                is UiState.Success -> TrendsCloudContent(
                    digest = s.data,
                    onWordTap = onOpenLocalSearch
                )
            }
        }
    }
}

/** 加载中:居中转圈 + 说明(词云页无列表骨架,不借用排名行 skeleton)。 */
@Composable
private fun TrendsCloudLoading() {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(
            color = cs.primary,
            strokeWidth = 2.dp,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.trends_loading),
            style = AppText.bodySmall,
            color = cs.onSurfaceVariant
        )
    }
}

/** 词云内容:顶部周期与 TOP 3 领衔热词胶囊 + 卡片化词云画布 + 底部提示与生成时间。 */
@Composable
private fun TrendsCloudContent(
    digest: TrendsCloudDigest,
    onWordTap: (String) -> Unit
) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val tierColors = cloudTierColors()
    val topWords = remember(digest.words) {
        digest.words.sortedByDescending { it.total }.take(3)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // 顶部元信息行:周期 + 收录热词数徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(
                    R.string.trends_window_caption,
                    digest.windowDays,
                    formatDay(context, digest.days.lastOrNull().orEmpty())
                ),
                style = AppText.caption,
                color = cs.onSurfaceVariant
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(functionalCardColor())
                    .border(0.8.dp, cs.outlineVariant, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = stringResource(R.string.trends_cloud_word_count, digest.words.size),
                    style = AppText.caption,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurfaceVariant
                )
            }
        }

        // TOP 3 领衔热词速览胶囊:一眼锚定最热话题,点即直达本地搜索
        if (topWords.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                topWords.forEachIndexed { idx, word ->
                    val accent = tierColors[idx.coerceAtMost(tierColors.lastIndex)][0]
                    TopHotwordPill(
                        rank = idx + 1,
                        term = word.display,
                        accent = accent,
                        onClick = { onWordTap(word.display) }
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // 主词云画布卡片:微点阵底纹 + 经典阿基米德螺线词云
        AppCard(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            containerColor = functionalCardColor()
        ) {
            WordCloudCanvas(
                words = digest.words,
                onWordTap = onWordTap,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        // 底部轻注脚:左侧操作引导 + 右侧生成时间
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.trends_cloud_tap_hint),
                style = AppText.caption,
                color = cs.onSurfaceVariant
            )
            if (digest.generatedAt > 0) {
                Text(
                    text = stringResource(R.string.trends_generated_at, formatClock(digest.generatedAt)),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
            }
        }
    }
}

/** 顶部 TOP 3 领衔热词胶囊 —— 排名徽章 + 词云主色系柔底 + 弹性按压微缩放。 */
@Composable
private fun TopHotwordPill(
    rank: Int,
    term: String,
    accent: Color,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Motion.SPRING_POP_DAMPING,
            stiffness = Motion.SPRING_STIFFNESS
        ),
        label = "cloud_top_pill_scale"
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(functionalCardColor())
            .border(0.8.dp, cs.outlineVariant, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = AppAlpha.badgeOverlay))
        ) {
            Text(
                text = "$rank",
                style = AppText.caption,
                fontWeight = FontWeight.Bold,
                color = accent
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(
            text = term,
            style = AppText.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 词云画布:BoxWithConstraints 拿到可用像素尺寸后一次性算好全部落位
 * (remember 缓存,数据 / 尺寸 / 字号档变化才重排),Canvas 负责底纹与词条描画。
 *
 * 微动效(入场 / 按压):
 *  - 入场:按落位序(= 热度序)错峰淡入并微微上浮,大词先落位。
 *  - 按压:手指按下词条时绘制该词同色系柔底高亮框 + 轻触感,松手复位。
 */
@Composable
private fun WordCloudCanvas(
    words: List<TrendCloudWord>,
    onWordTap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = rememberHaptics()
    val cs = MaterialTheme.colorScheme
    // 按压中的词条(display;null = 无)—— 仅 draw 阶段读取,不触发重组
    var pressedTerm by remember { mutableStateOf<String?>(null) }

    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val tierStyles = listOf(
            AppText.titleHero, AppText.titleSection, AppText.titleItem,
            AppText.titleCompact, AppText.bodySmall, AppText.caption
        )
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val tierColors = cloudTierColors()
        val dotColor = cs.outlineVariant.copy(alpha = AppAlpha.hairlineOverlay)
        val dotStepPx = with(density) { 20.dp.toPx() }
        val dotRadiusPx = with(density) { 1.dp.toPx() }
        val padHPx = with(density) { 6.dp.toPx() }
        val padVPx = with(density) { 3.dp.toPx() }
        val highlightCornerPx = with(density) { 8.dp.toPx() }
        val strokeWidthPx = with(density) { 0.8.dp.toPx() }

        val placed = remember(words, widthPx, heightPx, tierStyles, density) {
            with(density) {
                layoutSpiralCloud(
                    measurer = measurer,
                    words = words,
                    canvasWidth = widthPx,
                    canvasHeight = heightPx,
                    tierStyles = tierStyles,
                    wordGapPx = 6.dp.toPx(),
                    edgeMarginPx = 6.dp.toPx(),
                    spiralPitchPx = 2.4.dp.toPx()
                )
            }
        }
        val entrance = remember { Animatable(0f) }
        LaunchedEffect(placed) {
            entrance.snapTo(0f)
            entrance.animateTo(1f, tween(700, easing = Motion.EmphasizedDecel))
        }
        val count = placed.size.coerceAtLeast(1)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(placed) {
                    detectTapGestures(
                        onPress = { pos ->
                            hitSpiralWord(placed, pos)?.let { hit ->
                                pressedTerm = hit
                                haptics.tick()
                            }
                            tryAwaitRelease()
                            pressedTerm = null
                        },
                        onTap = { pos ->
                            hitSpiralWord(placed, pos)?.let(onWordTap)
                        }
                    )
                }
        ) {
            // 极淡纸面微点阵底纹:增加专题海报质感而不干扰词条可读性
            var y = dotStepPx / 2f
            while (y < size.height) {
                var x = dotStepPx / 2f
                while (x < size.width) {
                    drawCircle(color = dotColor, radius = dotRadiusPx, center = Offset(x, y))
                    x += dotStepPx
                }
                y += dotStepPx
            }

            placed.forEachIndexed { i, word ->
                val start = i * 0.5f / count
                val p = ((entrance.value - start) / (1f - start)).coerceIn(0f, 1f)
                if (p <= 0f) return@forEachIndexed
                val isPressed = word.term == pressedTerm
                val drift = (1f - p) * 10f
                val baseColor = tierColors[word.tier][word.shade]
                val color = baseColor.copy(alpha = p)
                val topLeft = Offset(
                    word.center.x - word.layout.size.width / 2f,
                    word.center.y - word.layout.size.height / 2f + drift
                )
                val drawBlock: () -> Unit = {
                    if (isPressed) {
                        val rectTopLeft = Offset(topLeft.x - padHPx, topLeft.y - padVPx)
                        val rectSize = Size(
                            word.layout.size.width + padHPx * 2f,
                            word.layout.size.height + padVPx * 2f
                        )
                        val corner = CornerRadius(highlightCornerPx, highlightCornerPx)
                        drawRoundRect(
                            color = baseColor.copy(alpha = AppAlpha.badgeOverlay * p),
                            topLeft = rectTopLeft,
                            size = rectSize,
                            cornerRadius = corner
                        )
                        drawRoundRect(
                            color = baseColor.copy(alpha = AppAlpha.badgeOutline * p),
                            topLeft = rectTopLeft,
                            size = rectSize,
                            cornerRadius = corner,
                            style = Stroke(width = strokeWidthPx)
                        )
                    }
                    drawText(word.layout, color = color, topLeft = topLeft)
                }
                if (word.rotationDeg != 0f) {
                    rotate(degrees = word.rotationDeg, pivot = Offset(word.center.x, word.center.y + drift)) {
                        drawBlock()
                    }
                } else {
                    drawBlock()
                }
            }
        }
    }
}

/** 螺旋模式命中判定:竖排词绕词心转了 90°,可视 AABB 宽高交换。 */
private fun hitSpiralWord(placed: List<PlacedCloudWord>, pos: Offset): String? =
    placed.firstOrNull { word ->
        val vertical = word.rotationDeg != 0f
        val halfW = (if (vertical) word.layout.size.height else word.layout.size.width) / 2f
        val halfH = (if (vertical) word.layout.size.width else word.layout.size.height) / 2f
        abs(pos.x - word.center.x) <= halfW && abs(pos.y - word.center.y) <= halfH
    }?.term

/**
 * 词云词条落位结果:整词一次测量布局 + 词心位置 +
 * 旋转角(度;0 = 正立)+ 字号档与明暗变体序号(两者共同决定调色板取色)。
 */
private data class PlacedCloudWord(
    val layout: TextLayoutResult,
    val center: Offset,
    val rotationDeg: Float,
    val tier: Int,
    val shade: Int,
    val term: String
)

/**
 * 字号档分界(名次占比的累计边界):头部少、尾部多的金字塔分布——60 词时约
 * 3/6/9/15/15/12,最大档只留给头部几个词,避免大词扎堆撑爆画布。
 */
private val TIER_BOUNDS = floatArrayOf(0.06f, 0.16f, 0.32f, 0.55f, 0.80f, 1f)

private fun tierIndexFor(rank: Int, count: Int): Int {
    val p = rank.toFloat() / count
    val idx = TIER_BOUNDS.indexOfFirst { p < it }
    return if (idx < 0) TIER_BOUNDS.lastIndex else idx
}

/**
 * 阿基米德螺线词云排布。
 *
 * 每个词沿螺线 r = pitch·θ 逐点试探(θ 步进 0.12rad):候选位置的 AABB
 * (含词间距 padding;竖排交换宽高)不与已放盒子重叠、且在画布边距内即落位,
 * 否则继续外扩;螺线超出到角的最远距离仍无容身处则丢弃该词。首词从 θ=0
 * (正中心)起步,天然居中;放置顺序按 total 降序,大词先占中心、小词填外围。
 */
private fun layoutSpiralCloud(
    measurer: TextMeasurer,
    words: List<TrendCloudWord>,
    canvasWidth: Float,
    canvasHeight: Float,
    tierStyles: List<TextStyle>,
    wordGapPx: Float,
    edgeMarginPx: Float,
    spiralPitchPx: Float
): List<PlacedCloudWord> {
    if (words.isEmpty() || canvasWidth <= 0f || canvasHeight <= 0f) return emptyList()
    val usableW = canvasWidth - edgeMarginPx * 2f
    val usableH = canvasHeight - edgeMarginPx * 2f
    val cx = canvasWidth / 2f
    val cy = canvasHeight / 2f
    val maxRadius = hypot(cx - edgeMarginPx, cy - edgeMarginPx)
    val ranked = words.sortedByDescending { it.total }
    val placed = mutableListOf<PlacedCloudWord>()
    val boxes = mutableListOf<Rect>()
    val tierPlaced = IntArray(tierStyles.size)
    ranked.forEachIndexed { rank, word ->
        val tier = tierIndexFor(rank, ranked.size)
        val layout = measurer.measure(word.display, tierStyles[tier])
        val w = layout.size.width.toFloat()
        val h = layout.size.height.toFloat()
        if (w > usableW && h > usableH) return@forEachIndexed
        // 头部前 6 个大词恒横排提升可读性,此后每 4 个词竖排 1 个点缀节奏;
        // 横排超宽的长词强制竖排挽救
        val vertical = (rank >= 6 && (rank - 6) % 4 == 0) || (w > usableW && h <= usableH)
        val boxW = (if (vertical) h else w) + wordGapPx * 2f
        val boxH = (if (vertical) w else h) + wordGapPx * 2f
        if (boxW > usableW || boxH > usableH) return@forEachIndexed
        var theta = 0f
        while (true) {
            val r = spiralPitchPx * theta
            if (r > maxRadius) return@forEachIndexed
            val x = cx + r * cos(theta)
            val y = cy + r * sin(theta)
            val box = Rect(
                left = x - boxW / 2f,
                top = y - boxH / 2f,
                right = x + boxW / 2f,
                bottom = y + boxH / 2f
            )
            val collides = box.left < edgeMarginPx || box.top < edgeMarginPx ||
                box.right > canvasWidth - edgeMarginPx || box.bottom > canvasHeight - edgeMarginPx ||
                boxes.any { it.overlaps(box) }
            if (!collides) {
                placed += PlacedCloudWord(
                    layout = layout,
                    center = Offset(x, y),
                    rotationDeg = if (vertical) 90f else 0f,
                    tier = tier,
                    shade = tierPlaced[tier] % 2,
                    term = word.display
                )
                tierPlaced[tier]++
                boxes += box
                break
            }
            theta += 0.12f
        }
    }
    return placed
}
