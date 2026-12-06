package com.peng.ainewshub.ui.items

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppDialog
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.functionalPageColor
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.launch

private const val MAX_RECOMMENDED_TAGS = 12

/**
 * 收藏归类与标签底部弹层 —— 全 App 唯一的单条收藏归类编辑面板。
 *
 * 复用场景：
 *  - 收藏页长按单条收藏卡片；
 *  - WebView / 稍后读收藏成功顶部轻提示点「归类」；
 *  - WebView 更多菜单「归类与标签」。
 *
 * 交互原则：点选分组、添加/移除标签均即刻落库生效，关闭即完成。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FavoriteOrganizeSheet(
    url: String,
    fallbackTitle: String,
    repo: FavoritesRepository,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    val favorite by remember(url) { repo.observeByUrl(url) }
        .collectAsStateWithLifecycle(initialValue = null)
    val groups by remember { repo.observeGroupsWithCount() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val activeTags by remember(url) { repo.observeTagsForUrl(url) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val allTagCounts by remember { repo.observeAllTagCounts() }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var newTagInput by rememberSaveable(url) { mutableStateOf("") }
    var showCreateGroupDialog by rememberSaveable(url) { mutableStateOf(false) }

    val recommendedTags = remember(allTagCounts, activeTags) {
        val activeLower = activeTags.map { it.lowercase() }.toSet()
        allTagCounts
            .filter { it.tag.lowercase() !in activeLower }
            .take(MAX_RECOMMENDED_TAGS)
    }

    val submitTag: () -> Unit = {
        val raw = newTagInput
        if (raw.isNotBlank()) {
            scope.launch {
                val added = repo.addTag(url, raw)
                if (added) {
                    haptics.tick()
                    newTagInput = ""
                } else {
                    val normalized = FavoritesRepository.normalizeTag(raw)
                    if (normalized.isNotEmpty()) {
                        UiToasts.show(context.getString(R.string.favorites_tag_exists))
                    }
                    newTagInput = ""
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        FavoriteGroupNameDialog(
            title = stringResource(R.string.favorites_group_create_title),
            initialName = "",
            confirmText = stringResource(R.string.favorites_group_create_confirm),
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { name ->
                scope.launch {
                    val created = repo.createGroup(name)
                    if (created != null) {
                        repo.setGroup(url, created.id)
                        haptics.tick()
                        showCreateGroupDialog = false
                    } else {
                        UiToasts.show(context.getString(R.string.favorites_group_duplicate))
                    }
                }
            }
        )
    }

    AppBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
        ) {
            // 顶部标题 + 完成
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.favorites_organize_title),
                    style = AppText.titleItem,
                    color = cs.onSurface
                )
                Text(
                    text = stringResource(R.string.favorites_organize_done),
                    style = AppText.body,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.primary,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = favorite?.title?.ifBlank { fallbackTitle } ?: fallbackTitle,
                style = AppText.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(12.dp))
            HairlineDivider()
            Spacer(Modifier.height(16.dp))

            // 分组区（单选）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.favorites_section_group),
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.favorites_single_select_hint),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))

            val currentGroupId = favorite?.groupId
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SheetGroupChip(
                    label = stringResource(R.string.favorites_group_ungrouped),
                    selected = currentGroupId == null,
                    onClick = {
                        haptics.tick()
                        scope.launch { repo.setGroup(url, null) }
                    }
                )
                groups.forEach { group ->
                    SheetGroupChip(
                        label = group.name,
                        selected = currentGroupId == group.id,
                        onClick = {
                            haptics.tick()
                            scope.launch { repo.setGroup(url, group.id) }
                        }
                    )
                }
                // + 新建分组
                Surface(
                    onClick = { showCreateGroupDialog = true },
                    shape = MaterialTheme.shapes.small,
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    tonalElevation = 0.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.favorites_group_new_short),
                            style = AppText.bodySmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // 标签区（多选 + 即时输入）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.favorites_section_tags),
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.favorites_multi_select_hint),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(10.dp))

            // 标签输入行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(functionalPageColor())
                        .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.small)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = newTagInput,
                        onValueChange = { if (it.length <= FavoritesRepository.MAX_NAME_LENGTH + 1) newTagInput = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = cs.onSurface,
                            fontSize = AppText.bodySmall.fontSize,
                            lineHeight = AppText.bodySmall.lineHeight
                        ),
                        cursorBrush = SolidColor(cs.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitTag() }),
                        decorationBox = { inner ->
                            if (newTagInput.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.favorites_tag_input_hint),
                                    style = AppText.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                            inner()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Surface(
                    onClick = submitTag,
                    enabled = newTagInput.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    color = if (newTagInput.isNotBlank()) cs.onSurface else cs.surfaceContainer,
                    contentColor = if (newTagInput.isNotBlank()) cs.surface else cs.onSurfaceVariant,
                    tonalElevation = 0.dp
                ) {
                    Box(
                        modifier = Modifier
                            .height(38.dp)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.favorites_tag_add),
                            style = AppText.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 已选标签
            if (activeTags.isEmpty()) {
                Text(
                    text = stringResource(R.string.favorites_tags_empty_hint),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activeTags.forEach { tag ->
                        Surface(
                            onClick = {
                                haptics.tick()
                                scope.launch { repo.removeTag(url, tag) }
                            },
                            shape = MaterialTheme.shapes.small,
                            color = cs.primary.copy(alpha = AppAlpha.badgeOverlay),
                            border = BorderStroke(1.dp, cs.primary.copy(alpha = AppAlpha.badgeOutline)),
                            tonalElevation = 0.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "#$tag",
                                    style = AppText.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary
                                )
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.favorites_tag_remove_cd),
                                    tint = cs.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 高频历史标签推荐
            if (recommendedTags.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = stringResource(R.string.favorites_tags_recommend_hint),
                    style = AppText.caption,
                    color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    recommendedTags.forEach { item ->
                        Surface(
                            onClick = {
                                haptics.tick()
                                scope.launch { repo.addTag(url, item.tag) }
                            },
                            shape = MaterialTheme.shapes.small,
                            color = functionalPageColor(),
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            tonalElevation = 0.dp
                        ) {
                            Text(
                                text = "+ #${item.tag}",
                                style = AppText.bodySmall,
                                color = cs.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetGroupChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        color = if (selected) cs.onSurface else functionalPageColor(),
        contentColor = if (selected) cs.surface else cs.onSurface,
        border = if (selected) null else BorderStroke(1.dp, cs.outlineVariant),
        tonalElevation = 0.dp
    ) {
        Text(
            text = label,
            style = AppText.bodySmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

/**
 * 新建 / 重命名分组共用弹窗。
 */
@Composable
fun FavoriteGroupNameDialog(
    title: String,
    initialName: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    var name by rememberSaveable(title, initialName) { mutableStateOf(initialName) }
    val trimmed = FavoritesRepository.normalizeGroupName(name)

    AppDialog(
        onDismissRequest = onDismiss,
        title = title,
        confirmText = confirmText,
        onConfirm = { if (trimmed.isNotEmpty()) onConfirm(trimmed) },
        confirmEnabled = trimmed.isNotEmpty(),
        dismissText = stringResource(R.string.common_cancel),
        onDismiss = onDismiss
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(MaterialTheme.shapes.small)
                .background(functionalPageColor())
                .border(1.dp, cs.outlineVariant, MaterialTheme.shapes.small)
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = name,
                onValueChange = { if (it.length <= FavoritesRepository.MAX_NAME_LENGTH) name = it },
                singleLine = true,
                textStyle = TextStyle(
                    color = cs.onSurface,
                    fontSize = AppText.body.fontSize,
                    lineHeight = AppText.body.lineHeight
                ),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = { if (trimmed.isNotEmpty()) onConfirm(trimmed) }
                ),
                decorationBox = { inner ->
                    if (name.isEmpty()) {
                        Text(
                            text = stringResource(R.string.favorites_group_name_hint),
                            style = AppText.body,
                            color = cs.onSurfaceVariant
                        )
                    }
                    inner()
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
