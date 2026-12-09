package com.peng.ainewshub.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 备份 JSON 编解码纯 JVM 单测：
 *  - 钉住完整往返（含分组、标签、AI 总结结构化字段与 reasoningContent）；
 *  - 钉住可空字段不出现 `"null"` 字符串污染；
 *  - 钉住损坏 JSON、非本应用 JSON、更高 schemaVersion 的拒绝语义。
 */
class BackupJsonCodecTest {

    @Test
    fun `完整备份文档编码再解码逐字段保真`() {
        val original = BackupDocument(
            appVersion = "2.3.0",
            exportedAt = 1_796_828_566_000L,
            readLater = listOf(
                BackupReadLaterItem(
                    url = "https://example.com/rl-1",
                    title = "Agent Memory Survey",
                    host = "example.com",
                    source = "Hacker News",
                    addedAt = 1_796_800_000_000L
                ),
                BackupReadLaterItem(
                    url = "https://example.com/rl-2",
                    title = "No Source Entry",
                    host = "example.com",
                    source = null,
                    addedAt = 1_796_790_000_000L
                )
            ),
            favoriteGroups = listOf(
                BackupFavoriteGroup(id = "grp-uuid-1", name = "Agent 架构", createdAt = 1_796_700_000_000L)
            ),
            favorites = listOf(
                BackupFavoriteItem(
                    url = "https://example.com/fav-1",
                    title = "Compose Performance Deep Dive",
                    host = "example.com",
                    source = "GitHub Trending",
                    savedAt = 1_796_750_000_000L,
                    groupId = "grp-uuid-1",
                    tags = listOf("Compose", "性能")
                ),
                BackupFavoriteItem(
                    url = "https://example.com/fav-2",
                    title = "Ungrouped Bookmark",
                    host = "example.com",
                    source = null,
                    savedAt = 1_796_740_000_000L,
                    groupId = null,
                    tags = emptyList()
                )
            ),
            aiSummaries = listOf(
                BackupAiSummaryItem(
                    cleanUrl = "https://example.com/fav-1",
                    lang = "zh",
                    url = "https://example.com/fav-1?utm_source=hn",
                    title = "Compose Performance Deep Dive",
                    host = "example.com",
                    source = "GitHub Trending",
                    tldr = "一句话核心结论",
                    keyPoints = listOf("**稳定性**：避免不稳定参数触发重组", "**延迟读取**：状态读推迟到布局阶段"),
                    contextNotes = listOf("对大列表收益最显著"),
                    fallbackText = "",
                    reasoningContent = "思考过程：先分析重组根因再提炼要点",
                    model = "deepseek-flash",
                    thinkingEnabled = true,
                    reasoningEffort = "medium",
                    truncated = false,
                    generatedAt = 1_796_810_000_000L
                )
            )
        )

        val encoded = BackupJsonCodec.encode(original)
        val decoded = BackupJsonCodec.decode(encoded)

        assertEquals(original, decoded)
        assertNull(decoded.readLater[1].source)
        assertNull(decoded.favorites[1].groupId)
        assertEquals("思考过程：先分析重组根因再提炼要点", decoded.aiSummaries[0].reasoningContent)
    }

    @Test
    fun `非法 JSON 或非本应用标识或高版本 schema 均明确抛出对应异常`() {
        try {
            BackupJsonCodec.decode("{not-json")
            fail("Expected InvalidFormat")
        } catch (_: BackupException.InvalidFormat) {
            // expected
        }

        try {
            BackupJsonCodec.decode("""{"app":"com.other.app","schemaVersion":1}""")
            fail("Expected InvalidFormat")
        } catch (_: BackupException.InvalidFormat) {
            // expected
        }

        try {
            BackupJsonCodec.decode("""{"app":"com.peng.ainewshub","schemaVersion":99}""")
            fail("Expected UnsupportedSchemaVersion")
        } catch (e: BackupException.UnsupportedSchemaVersion) {
            assertEquals(99, e.version)
        }
    }

    @Test
    fun `JSON 显式 null 字段解码后保持 Kotlin null 不退化为字符串 null`() {
        val raw = """
            {
              "app": "com.peng.ainewshub",
              "schemaVersion": 1,
              "exportedAt": 1000,
              "readLater": [
                { "url": "https://a.com/1", "title": "T", "host": "a.com", "source": null, "addedAt": 100 }
              ],
              "favorites": {
                "groups": [],
                "items": [
                  { "url": "https://a.com/2", "title": "F", "host": "a.com", "source": null, "groupId": null, "savedAt": 200 }
                ]
              },
              "aiSummaries": []
            }
        """.trimIndent()

        val doc = BackupJsonCodec.decode(raw)
        assertNull(doc.readLater.first().source)
        assertNull(doc.favorites.first().source)
        assertNull(doc.favorites.first().groupId)
        assertTrue(doc.favorites.first().tags.isEmpty())
    }
}
