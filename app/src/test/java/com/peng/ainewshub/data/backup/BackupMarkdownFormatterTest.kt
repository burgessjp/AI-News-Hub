package com.peng.ainewshub.data.backup

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * Markdown 导出渲染器纯 JVM 单测：
 *  - 钉住收藏按分组 + 未分组归类、标签 `#tag` 渲染；
 *  - 钉住 AI 总结输出 TL;DR / 要点 / 洞察，且刻意省略 `reasoningContent` 思考过程；
 *  - 钉住中英文双语骨架与标题方括号转义。
 */
class BackupMarkdownFormatterTest {

    @Test
    fun `中文 Markdown 导出包含分组标签与结构化总结且不包含思考过程`() {
        val doc = BackupDocument(
            exportedAt = 1_796_828_566_000L,
            favoriteGroups = listOf(
                BackupFavoriteGroup(id = "g1", name = "AI 工程", createdAt = 1_796_700_000_000L)
            ),
            favorites = listOf(
                BackupFavoriteItem(
                    url = "https://example.com/1",
                    title = "[Paper] Context Engineering",
                    host = "example.com",
                    source = "HuggingFace",
                    savedAt = 1_796_750_000_000L,
                    groupId = "g1",
                    tags = listOf("Agent", "Prompt")
                ),
                BackupFavoriteItem(
                    url = "https://example.com/2",
                    title = "Ungrouped Note",
                    host = "example.com",
                    source = null,
                    savedAt = 1_796_740_000_000L,
                    groupId = null,
                    tags = emptyList()
                )
            ),
            readLater = listOf(
                BackupReadLaterItem(
                    url = "https://example.com/rl",
                    title = "Read Me Later",
                    host = "example.com",
                    source = "HN",
                    addedAt = 1_796_800_000_000L
                )
            ),
            aiSummaries = listOf(
                BackupAiSummaryItem(
                    cleanUrl = "https://example.com/1",
                    lang = "zh",
                    url = "https://example.com/1",
                    title = "Context Engineering",
                    host = "example.com",
                    source = "HuggingFace",
                    tldr = "上下文编排决定智能体稳定性",
                    keyPoints = listOf("**隔离状态**：避免无关历史污染窗口"),
                    contextNotes = listOf("适合长链路自动化任务"),
                    reasoningContent = "SECRET_CHAIN_OF_THOUGHT_SHOULD_NOT_APPEAR",
                    generatedAt = 1_796_810_000_000L
                )
            )
        )

        val md = BackupMarkdownFormatter.format(doc, isEnglish = false, timeZone = TimeZone.getTimeZone("Asia/Shanghai"))

        assertTrue(md.contains("# AI HubReader 数据导出"))
        assertTrue(md.contains("## 收藏（2）"))
        assertTrue(md.contains("### AI 工程 (1)"))
        assertTrue(md.contains("[\\[Paper\\] Context Engineering](https://example.com/1)"))
        assertTrue(md.contains("#Agent #Prompt"))
        assertTrue(md.contains("### 未分组（1）"))
        assertTrue(md.contains("## 稍后读（1）"))
        assertTrue(md.contains("## AI 总结（1）"))
        assertTrue(md.contains("**核心结论**：上下文编排决定智能体稳定性"))
        assertTrue(md.contains("- **隔离状态**：避免无关历史污染窗口"))
        assertTrue(md.contains("- 适合长链路自动化任务"))
        assertFalse("Markdown 导出不应包含思考过程", md.contains("SECRET_CHAIN_OF_THOUGHT_SHOULD_NOT_APPEAR"))
    }

    @Test
    fun `英文 Markdown 导出使用英文章节标题且无分组时直接平铺收藏`() {
        val doc = BackupDocument(
            exportedAt = 1_796_828_566_000L,
            favorites = listOf(
                BackupFavoriteItem(
                    url = "https://example.com/a",
                    title = "Flat Bookmark",
                    host = "example.com",
                    source = null,
                    savedAt = 1_796_750_000_000L,
                    groupId = null,
                    tags = listOf("Kotlin")
                )
            )
        )

        val md = BackupMarkdownFormatter.format(doc, isEnglish = true, timeZone = TimeZone.getTimeZone("UTC"))

        assertTrue(md.contains("# AI HubReader Data Export"))
        assertTrue(md.contains("## Favorites (1)"))
        assertFalse(md.contains("### Ungrouped"))
        assertTrue(md.contains("- [Flat Bookmark](https://example.com/a)"))
        assertTrue(md.contains("#Kotlin"))
    }
}
