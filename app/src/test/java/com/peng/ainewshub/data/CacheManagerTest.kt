package com.peng.ainewshub.data

import com.peng.ainewshub.data.net.UpdateDownloader
import com.peng.ainewshub.data.repo.TRANSLATION_CACHE_FILE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [CacheManager] 目录清理排除名单、大小统计与格式化回归。
 *
 * 钉住契约:
 *  - 未勾选翻译缓存、存在进行中更新包或 Coil 磁盘缓存目录时,对应文件/目录必须保留;
 *  - 可重建缓存目录(archives / reader_cache / exports / share_cards)被递归清除,
 *    但 cacheDir 根目录本身保留;
 *  - dirSize 与 formatSize 边界行为稳定。
 */
class CacheManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `clearCacheDirectory 保留排除名单项与根目录并删除其余缓存`() {
        val cacheDir = tempFolder.newFolder("cache")
        val translationFile = File(cacheDir, TRANSLATION_CACHE_FILE).apply { writeText("{\"k\":{\"text\":\"译文\"}}") }
        val updatesDir = File(cacheDir, UpdateDownloader.UPDATE_DIR).apply {
            mkdirs()
            File(this, "ainewshub-v1.0.apk.part").writeBytes(ByteArray(32))
        }
        val coilDir = File(cacheDir, "image_cache").apply {
            mkdirs()
            File(this, "journal").writeText("clean")
        }
        val archivesDir = File(cacheDir, "archives").apply {
            mkdirs()
            File(this, "today.json").writeText("{}")
        }
        val readerDir = File(cacheDir, "reader_cache").apply {
            mkdirs()
            File(this, "abc.json").writeText("{}")
        }
        val exportsDir = File(cacheDir, "exports").apply {
            mkdirs()
            File(this, "backup.json").writeText("{}")
        }

        CacheManager.clearCacheDirectory(
            cacheDir = cacheDir,
            excludeNames = setOf(TRANSLATION_CACHE_FILE, UpdateDownloader.UPDATE_DIR, "image_cache")
        )

        assertTrue(cacheDir.isDirectory)
        assertTrue(translationFile.isFile)
        assertTrue(File(updatesDir, "ainewshub-v1.0.apk.part").isFile)
        assertTrue(File(coilDir, "journal").isFile)
        assertFalse(archivesDir.exists())
        assertFalse(readerDir.exists())
        assertFalse(exportsDir.exists())
    }

    @Test
    fun `clearCacheDirectory 排除名单为空时清空全部子项并保留根目录`() {
        val cacheDir = tempFolder.newFolder("cache_all")
        val translationFile = File(cacheDir, TRANSLATION_CACHE_FILE).apply { writeText("{}") }
        val updatesDir = File(cacheDir, UpdateDownloader.UPDATE_DIR).apply {
            mkdirs()
            File(this, "old.apk").writeBytes(ByteArray(16))
        }

        CacheManager.clearCacheDirectory(cacheDir = cacheDir, excludeNames = emptySet())

        assertTrue(cacheDir.isDirectory)
        assertFalse(translationFile.exists())
        assertFalse(updatesDir.exists())
        assertEquals(0, cacheDir.listFiles()?.size ?: 0)
    }

    @Test
    fun `dirSize 递归统计全部文件大小且缺失目录返回 0`() {
        val missing = File(tempFolder.root, "not_exists")
        assertEquals(0L, CacheManager.dirSize(missing))

        val cacheDir = tempFolder.newFolder("size_test")
        File(cacheDir, "a.bin").writeBytes(ByteArray(100))
        val sub = File(cacheDir, "sub").apply { mkdirs() }
        File(sub, "b.bin").writeBytes(ByteArray(250))

        assertEquals(350L, CacheManager.dirSize(cacheDir))
    }

    @Test
    fun `formatSize 覆盖小于 1KB 与 KB 和 MB 边界`() {
        assertEquals("< 1 KB", CacheManager.formatSize(0L))
        assertEquals("< 1 KB", CacheManager.formatSize(1023L))
        assertEquals("1.0 KB", CacheManager.formatSize(1024L))
        assertEquals("1.5 KB", CacheManager.formatSize(1536L))
        assertEquals("1.0 MB", CacheManager.formatSize(1024L * 1024L))
    }
}
