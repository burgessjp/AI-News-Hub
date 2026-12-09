package com.peng.ainewshub.data.backup

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 备份文件落盘与系统分享辅助：
 *  - SAF `CreateDocument` 写入用户指定 Uri（零存储权限）；
 *  - 临时文件写 `cacheDir/exports/` 经 `FileProvider` 拉起系统分享面板（随 `CacheManager.clear` 一并清理）。
 */
object BackupFileHelper {

    private const val EXPORTS_DIR = "exports"
    private const val MAX_CACHED_EXPORTS = 5

    /** 生成带时间戳的默认导出文件名。 */
    fun defaultFileName(format: BackupFormat, nowMillis: Long = System.currentTimeMillis()): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMillis))
        return when (format) {
            BackupFormat.JSON -> "ainewshub-backup-$stamp.json"
            BackupFormat.MARKDOWN -> "ainewshub-export-$stamp.md"
        }
    }

    /** 对应 SAF CreateDocument / 系统分享的 MIME 类型。 */
    fun mimeTypeOf(format: BackupFormat): String = when (format) {
        BackupFormat.JSON -> "application/json"
        BackupFormat.MARKDOWN -> "text/markdown"
    }

    /** 将 UTF-8 文本写入 SAF 授权的 [uri]。 */
    suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val out = context.contentResolver.openOutputStream(uri, "wt")
                    ?: error("Cannot open output stream for uri: $uri")
                out.use { stream ->
                    stream.write(content.toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
            }
        }

    /** 将文本写入 `cacheDir/exports/` 临时文件并通过系统分享面板发出。 */
    suspend fun shareTextFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
        chooserTitle: String
    ): Result<Unit> {
        val fileResult = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, EXPORTS_DIR).apply { mkdirs() }
                pruneOldExports(dir)
                val target = File(dir, fileName)
                target.writeText(content, Charsets.UTF_8)
                target
            }
        }
        val file = fileResult.getOrElse { return Result.failure(it) }
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, fileName)
                clipData = ClipData.newRawUri(fileName, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    /** 仅保留最近几个临时导出文件，防止反复分享堆积缓存。 */
    private fun pruneOldExports(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        if (files.size < MAX_CACHED_EXPORTS) return
        files.sortedByDescending { it.lastModified() }
            .drop(MAX_CACHED_EXPORTS - 1)
            .forEach { runCatching { it.delete() } }
    }
}
