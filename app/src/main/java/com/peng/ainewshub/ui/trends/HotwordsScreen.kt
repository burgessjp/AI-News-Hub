package com.peng.ainewshub.ui.trends

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.SectionNotice
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppClickableCard
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.RankRowSkeletonList
import com.peng.ainewshub.ui.theme.AppText
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ModalBottomSheet

/**
 * 「热词」二级页 —— 近 N 天热词榜 + 词云入口(原「热词」根 tab 下段拆出)。
 *
 * 内容复用 [TrendsContent](与「历史热词」日期页共享:caption + 榜单 + 页脚),
 * 展开区动作「查看全部命中」保留;词云经 caption 行进入。
 * 入口:搜索页热词栏的「完整榜单 ›」、ainewshub://tab/hotwords 深链。
 *
 * 二级页语义:顶栏带返回、无下拉刷新、底部不额外预留空间;
 * [listState] 由 AiNewsHubApp 按 Page 值上提持有(pageListStates)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HotwordsScreen(
    onBack: () -> Unit,
    onOpenUrl: (url: String, title: String, source: String) -> Unit,
    // 词云二级页入口(caption 行「词云 ›」)
    onOpenCloud: () -> Unit,
    // 展开区「查看全部命中」带词进本地搜索(查设备内索引的全部命中)
    onOpenLocalSearch: (String) -> Unit,
    // 历史热词日期页入口(「历史热词」行选日期进入)
    onOpenTrendsDate: (String) -> Unit,
    listState: LazyListState,
    trendsVm: TrendsViewModel = viewModel()
) {
    val trendsState by trendsVm.state.collectAsStateWithLifecycle()
    // 展开词条上提 VM:进代表条目/本地搜索返回后展开态保持
    val expandedTerm by trendsVm.expandedTerm.collectAsStateWithLifecycle()
    // 历史热词日期弹层(原历史回顾 hub 热词段迁移至此:热词上下文里回看历史榜单)
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val historyVm: TrendsArchiveViewModel = viewModel()
    val historyDates by historyVm.dates.collectAsStateWithLifecycle()
    LaunchedEffect(showHistory) { if (showHistory) historyVm.loadDates() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.tab_hotwords),
                titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 状态分支带淡入淡出(contentKey 取状态类):骨架→内容不再硬切;
            // 同类状态内的数据更新(刷新)不重放动画
            AnimatedContent(
                targetState = trendsState,
                contentKey = { it::class },
                transitionSpec = {
                    ContentTransform(
                        targetContentEnter = fadeIn(tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)),
                        initialContentExit = fadeOut(tween(Motion.SHORT, easing = Motion.EmphasizedAccel)),
                        // 尺寸过渡不裁剪:骨架↔内容高度变化期间不切掉内容边缘
                        sizeTransform = SizeTransform(clip = false)
                    )
                },
                label = "hotwords-state"
            ) { s ->
                when (s) {
                    is TrendsState.Loading -> RankRowSkeletonList(count = 5)
                    is TrendsState.NoData -> SectionNotice(
                        title = stringResource(R.string.trends_no_data_title),
                        message = stringResource(R.string.trends_no_data_subtitle),
                        actionLabel = stringResource(R.string.common_retry),
                        onAction = { trendsVm.load() }
                    )
                    is TrendsState.Error -> SectionNotice(
                        title = stringResource(R.string.trends_load_failed),
                        message = s.message,
                        actionLabel = stringResource(R.string.common_retry),
                        onAction = { trendsVm.load() }
                    )
                    is TrendsState.Success -> TrendsContent(
                        digest = s.digest,
                        listState = listState,
                        onOpenUrl = onOpenUrl,
                        onOpenCloud = null,
                        onSearchTerm = onOpenLocalSearch,
                        header = {
                            HotwordsQuickActions(
                                onOpenCloud = onOpenCloud,
                                onOpenHistory = { showHistory = true }
                            )
                        },
                        expandedTerm = expandedTerm,
                        onToggleTerm = { trendsVm.setExpandedTerm(it) }
                    )
                }
            }
        }
    }

    // 历史热词日期弹层:复用趋势归档日期列表(TrendsArchiveContent,自持滚动状态);
    // 选日期进 Page.TrendsDate 历史榜单页(复用趋势内容渲染)
    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }) {
            TrendsArchiveContent(
                state = historyDates,
                listState = rememberLazyListState(),
                onSelectDate = {
                    showHistory = false
                    onOpenTrendsDate(it)
                },
                onRetry = { historyVm.loadDates() }
            )
        }
    }
}

/**
 * 热词页顶部双入口操作条 —— 「词云全景」与「历史热词」并排轻卡片,清晰直达。
 */
@Composable
private fun HotwordsQuickActions(
    onOpenCloud: () -> Unit,
    onOpenHistory: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        QuickActionCard(
            icon = Icons.Outlined.Cloud,
            label = stringResource(R.string.trends_cloud_entry),
            onClick = onOpenCloud,
            modifier = Modifier.weight(1f)
        )
        QuickActionCard(
            icon = Icons.Outlined.History,
            label = stringResource(R.string.trends_history_row),
            onClick = onOpenHistory,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QuickActionCard(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    AppClickableCard(onClick = onClick, modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = AppText.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurfaceVariant
            )
        }
    }
}
