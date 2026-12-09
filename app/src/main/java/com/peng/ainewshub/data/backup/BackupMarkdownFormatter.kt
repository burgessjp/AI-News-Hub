package com.peng.ainewshub.data.backup

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 将 [BackupDocument] 渲染为适合导入 Obsidian / Notion 等外部笔记库的可读 Markdown。
 *
 * 约定：
 *  - 收藏优先按自定义分组归类，未分组归入独立小节（无自定义分组时直接平铺免冗余层级）；
 *  - AI 总结输出核心结论、核心要点与 AI 洞察，刻意省略 `reasoningContent` 思考过程保持笔记清爽；
 *  - 纯函数无 Android 依赖，支持注入 [timeZone] 便于 JVM 确定性单测。
 */
object BackupMarkdownFormatter {

    fun format(
        doc: BackupDocument,
        isEnglish: Boolean = false,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String = buildString {
        val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
            this.timeZone = timeZone
        }
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            this.timeZone = timeZone
        }

        appendLine(if (isEnglish) "# AI HubReader Data Export" else "# AI HubReader 数据导出")
        appendLine()
        val exportedAtText = if (doc.exportedAt > 0L) dateTimeFmt.format(Date(doc.exportedAt)) else "-"
        if (isEnglish) {
            appendLine("> Exported at: $exportedAtText")
            appendLine(
                "> Summary: Favorites ${doc.favorites.size} · Read Later ${doc.readLater.size} · AI Summaries ${doc.aiSummaries.size}"
            )
        } else {
            appendLine("> 导出时间：$exportedAtText")
            appendLine(
                "> 概览：收藏 ${doc.favorites.size} · 稍后读 ${doc.readLater.size} · AI 总结 ${doc.aiSummaries.size}"
            )
        }

        // 1. 收藏（按分组归类 + #标签）
        if (doc.favorites.isNotEmpty()) {
            appendLine()
            appendLine(if (isEnglish) "## Favorites (${doc.favorites.size})" else "## 收藏（${doc.favorites.size}）")
            appendLine()

            val groupNameById = doc.favoriteGroups.associate { it.id to it.name }
            val byGroupId = doc.favorites.groupBy { item ->
                item.groupId?.takeIf { it in groupNameById }
            }
            val orderedGroups = doc.favoriteGroups.filter { it.id in byGroupId }
            val ungrouped = byGroupId[null].orEmpty()

            if (orderedGroups.isEmpty()) {
                ungrouped.forEach { appendFavoriteLine(it, dateFmt) }
            } else {
                orderedGroups.forEachIndexed { idx, group ->
                    if (idx > 0) appendLine()
                    val items = byGroupId[group.id].orEmpty()
                    appendLine("### ${group.name} (${items.size})")
                    appendLine()
                    items.forEach { appendFavoriteLine(it, dateFmt) }
                }
                if (ungrouped.isNotEmpty()) {
                    appendLine()
                    val ungroupedTitle = if (isEnglish) {
                        "### Ungrouped (${ungrouped.size})"
                    } else {
                        "### 未分组（${ungrouped.size}）"
                    }
                    appendLine(ungroupedTitle)
                    appendLine()
                    ungrouped.forEach { appendFavoriteLine(it, dateFmt) }
                }
            }
        }

        // 2. 稍后读
        if (doc.readLater.isNotEmpty()) {
            appendLine()
            appendLine(if (isEnglish) "## Read Later (${doc.readLater.size})" else "## 稍后读（${doc.readLater.size}）")
            appendLine()
            doc.readLater.forEach { item ->
                val title = escapeLinkText(item.title.ifBlank { item.url })
                val meta = buildMetaParts(item.source, item.host, item.addedAt, dateFmt)
                append("- [$title](${item.url})")
                if (meta.isNotEmpty()) append(" · $meta")
                appendLine()
            }
        }

        // 3. AI 总结（不含 reasoningContent）
        if (doc.aiSummaries.isNotEmpty()) {
            appendLine()
            appendLine(
                if (isEnglish) "## AI Summaries (${doc.aiSummaries.size})" else "## AI 总结（${doc.aiSummaries.size}）"
            )
            doc.aiSummaries.forEach { summary ->
                appendLine()
                val title = summary.title.ifBlank { summary.url }
                appendLine("### $title")
                appendLine()
                val meta = buildList {
                    if (summary.url.isNotBlank()) add("[${summary.host.ifBlank { summary.url }}](${summary.url})")
                    summary.source?.takeIf { it.isNotBlank() }?.let(::add)
                    if (summary.generatedAt > 0L) add(dateFmt.format(Date(summary.generatedAt)))
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    appendLine("> $meta")
                    appendLine()
                }
                val isStructured = summary.tldr.isNotBlank() || summary.keyPoints.isNotEmpty()
                if (isStructured) {
                    if (summary.tldr.isNotBlank()) {
                        val label = if (isEnglish) "**TL;DR**: " else "**核心结论**："
                        appendLine("$label${summary.tldr}")
                        appendLine()
                    }
                    if (summary.keyPoints.isNotEmpty()) {
                        appendLine(if (isEnglish) "**Key Points**" else "**核心要点**")
                        summary.keyPoints.forEach { point -> appendLine("- $point") }
                        appendLine()
                    }
                    if (summary.contextNotes.isNotEmpty()) {
                        appendLine(if (isEnglish) "**AI Insights**" else "**AI 洞察**")
                        summary.contextNotes.forEach { note -> appendLine("- $note") }
                        appendLine()
                    }
                } else if (summary.fallbackText.isNotBlank()) {
                    appendLine(summary.fallbackText)
                    appendLine()
                }
            }
        }
    }.trimEnd() + "\n"

    private fun StringBuilder.appendFavoriteLine(item: BackupFavoriteItem, dateFmt: SimpleDateFormat) {
        val title = escapeLinkText(item.title.ifBlank { item.url })
        val meta = buildMetaParts(item.source, item.host, item.savedAt, dateFmt)
        append("- [$title](${item.url})")
        if (meta.isNotEmpty()) append(" · $meta")
        if (item.tags.isNotEmpty()) {
            append(" ")
            append(item.tags.joinToString(" ") { "#$it" })
        }
        appendLine()
    }

    private fun buildMetaParts(
        source: String?,
        host: String,
        timestamp: Long,
        dateFmt: SimpleDateFormat
    ): String = buildList {
        source?.takeIf { it.isNotBlank() }?.let(::add)
            ?: host.takeIf { it.isNotBlank() }?.let(::add)
        if (timestamp > 0L) add(dateFmt.format(Date(timestamp)))
    }.joinToString(" · ")

    private fun escapeLinkText(raw: String): String =
        raw.replace("[", "\\[").replace("]", "\\]").replace("\n", " ").trim()
}
