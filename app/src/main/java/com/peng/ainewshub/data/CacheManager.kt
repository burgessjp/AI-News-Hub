package com.peng.ainewshub.data

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import com.peng.ainewshub.data.net.UpdateDownloadService
import com.peng.ainewshub.data.net.UpdateDownloadState
import com.peng.ainewshub.data.net.UpdateDownloader
import com.peng.ainewshub.data.prefs.SettingsStore
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.TRANSLATION_CACHE_FILE
import com.peng.ainewshub.data.repo.TranslationRepository
import com.peng.ainewshub.data.source.ArchiveHttpClient

/**
 * 缓存统一清理入口 —— 集中处理 App 所有「可安全清理」的本地数据。
 *
 * 默认清理范围(均为可恢复数据,不影响用户配置与核心资产):
 *  - WebView Cookie / Web Storage(随浏览累积的站点持久化数据与网页登录态)
 *  - Coil 图片缓存(磁盘 + 内存,经 Coil API 清理并保留目录本身防破坏 DiskLruCache journal)
 *  - 归档数据磁盘缓存 `cacheDir/archives/` 及内存缓存(断网兜底旧数据,清后下次联网重建)
 *  - 阅读模式正文临时缓存 `cacheDir/reader_cache/`、备份导出临时文件 `cacheDir/exports/`、
 *    分享卡片临时图 `cacheDir/share_cards/`、非活跃更新包 `cacheDir/updates/`
 *  - 搜索历史([SettingsStore.clearSearchHistory])
 *
 * 需调用方显式选择才清(有用户价值,误删代价高):
 *  - 翻译缓存 `hn_translations.json` 与进程内副本(译文由 AI 生成,重译要再花 token)
 *  - 浏览历史([BrowseHistoryRepository.clearAll])
 *
 * **不清**:收藏(含分组/标签)、稍后读、AI 总结历史、阅读模式永久正文存档、本地搜索索引、
 * 主题/字号/语言/源顺序等设置、AI 配置与 API key、token 用量统计、诊断日志(`filesDir`)、
 * 正在下载或待安装的应用内更新包(`cacheDir/updates/` 在 Downloading / Done 态保护性跳过)。
 *
 * 每个清理点均独立 runCatching 吞异常 —— 单点失败不阻断其余清理(各源互不依赖)。
 */
object CacheManager {

    /**
     * 计算 [context.cacheDir] 占用字节数。
     *
     * cacheDir 覆盖 Coil 图片缓存、归档离线缓存、阅读模式正文缓存、翻译缓存、临时导出等文件类缓存。
     * WebView 缓存不在此目录(AndroidX 内部路径),故该值为近似占用,符合常见 App 惯例。
     */
    suspend fun sizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        dirSize(context.cacheDir)
    }

    /**
     * 全量清理(在 IO 线程执行文件/DB/DataStore 操作,WebView 三件套切回主线程)。
     *
     * 主流程使用 [NonCancellable] 包裹,防止用户在设置页点确认后立刻返回导致清理中途被取消。
     *
     * @param browseHistoryRepository 浏览历史仓库(清空 browse_history 表)
     * @param settingsStore 设置存储(只清 search_history key,不动其它偏好)
     * @param includeTranslations 同时清翻译缓存(默认 false:译文是用户花 token 生成的,保护性保留)。
     *   为 true 时同步清空 [TranslationRepository] 进程内副本并取消延迟落盘,避免旧译文回写复活。
     * @param includeBrowseHistory 同时清空浏览历史(默认 false:保护性保留)
     */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun clear(
        context: Context,
        browseHistoryRepository: BrowseHistoryRepository,
        settingsStore: SettingsStore,
        includeTranslations: Boolean = false,
        includeBrowseHistory: Boolean = false
    ) {
        // WebView 的 Cookie / Web Storage 持久化数据必须在主线程清理。
        // (WebView 的 HTTP 缓存是 per-application 的内存/磁盘缓存,随浏览累积,
        //  下面的 cacheDir 清理会一并删掉其磁盘部分;WebStorage/Cookie 才是需要主动清的持久态。)
        withContext(Dispatchers.Main + NonCancellable) {
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().removeSessionCookies(null)
                CookieManager.getInstance().flush()
            }
            runCatching { WebStorage.getInstance().deleteAllData() }
        }

        withContext(Dispatchers.IO + NonCancellable) {
            val cacheDir = context.cacheDir
            val excludeNames = buildSet {
                if (!includeTranslations) add(TRANSLATION_CACHE_FILE)
                // 正在后台下载或刚下完待安装的 APK 不得被清理缓存误删
                val updateState = UpdateDownloadService.state.value
                if (updateState is UpdateDownloadState.Downloading || updateState is UpdateDownloadState.Done) {
                    add(UpdateDownloader.UPDATE_DIR)
                }
            }.toMutableSet()

            // Coil 两级缓存(默认全局 ImageLoader):通过其自身 API 清空内容并保留目录/journal,
            // 避免下方 deleteRecursively 删掉 image_cache 目录破坏同进程内 DiskLruCache 内部状态
            runCatching {
                val loader = Coil.imageLoader(context)
                val diskCache = loader.diskCache
                if (diskCache != null) {
                    diskCache.clear()
                    val diskDir = diskCache.directory.toFile()
                    if (diskDir.parentFile?.canonicalFile == cacheDir.canonicalFile) {
                        excludeNames.add(diskDir.name)
                    }
                }
                loader.memoryCache?.clear()
            }

            // 翻译缓存:勾选清理时先在锁内取消挂起 flushJob、清内存副本并删盘,防止回写复活
            if (includeTranslations) {
                runCatching { TranslationRepository.get(context).clearCache() }
            }

            // 清空 cacheDir 下除排除名单外的全部内容,保留 cacheDir 根目录本身
            runCatching { clearCacheDirectory(cacheDir, excludeNames) }

            // 同步清空归档内存缓存:避免磁盘已删但同进程内仍命中当日/不可变内存缓存
            runCatching { ArchiveHttpClient.clearMemoryCaches() }
            // 浏览历史(Room,默认保留,勾选才清)
            if (includeBrowseHistory) {
                runCatching { browseHistoryRepository.clearAll() }
            }
            // 搜索历史(DataStore,只 remove search_history key)
            runCatching { settingsStore.clearSearchHistory() }
        }
    }

    /**
     * 删除 [cacheDir] 下不在 [excludeNames] 中的所有直接子项(保留 [cacheDir] 目录本身)。
     * 单项失败不阻断其余子项清理。
     */
    internal fun clearCacheDirectory(cacheDir: File, excludeNames: Set<String>) {
        cacheDir.listFiles()?.forEach { f ->
            if (f.name in excludeNames) return@forEach
            runCatching { f.deleteRecursively() }
        }
    }

    /** 递归计算目录总字节数。 */
    internal fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /**
     * 字节数格式化为人类可读大小。
     *
     * - < 1 KB 显示「< 1 KB」(避免显示 0 KB 误导)
     * - < 1 MB 显示「X.X KB」
     * - ≥ 1 MB 显示「X.X MB」
     */
    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "< 1 KB"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        return String.format("%.1f MB", kb / 1024.0)
    }
}
