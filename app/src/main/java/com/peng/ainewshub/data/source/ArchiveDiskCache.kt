package com.peng.ainewshub.data.source

import android.content.Context
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 归档数据磁盘缓存 —— 断网/冷启动兜底([ArchiveHttpClient] 网络失败时回退读取盘上旧数据)。
 *
 * 设计要点:
 *  - 目录 cacheDir/archives/:自动纳入 CacheManager 的占用统计与「清理缓存」,
 *    「清缓存即清离线数据」语义自然,无需新增设置项;被清理后下次写入按需重建。
 *  - 文件名由缓存键 sanitize 而来('/' → '_',目录扁平可读,便于排查);
 *    键形如 "index.json" / "<source>/<日期>/<时间>-data.json",均为固定字符集,无穿越风险。
 *  - 总量护栏 [MAX_BYTES]:写入后超限按 lastModified 从最旧开始淘汰。单条快照数百 KB,
 *    64MB 足以容纳 8 源近期快照 + 全部根级索引文件;淘汰最旧即等价于淘汰过时日期。
 *  - 时效护栏 [MAX_AGE_MS]:读取时超过 7 天未更新的条目视为过期、不兜底(走错误态)
 *    —— 断网多日后旧数据不再冒充可用;代价是离线能力(含离线翻历史摘要/总览)
 *    一并失效。文件本体保留,仍受 [MAX_BYTES] 淘汰与「清理缓存」管辖。
 *  - 线程模型:读写为普通阻塞 IO,调用方([ArchiveHttpClient])已在 Dispatchers.IO 上;
 *    init 仅建目录引用(懒建目录本身),主线程调用也轻量。
 *  - 所有失败静默:落盘是尽力而为,盘上数据缺失只是少了兜底,不影响主流程。
 */
object ArchiveDiskCache {

    /** 缓存根目录名(位于 cacheDir 下)。 */
    private const val DIR_NAME = "archives"

    /** 总量护栏:超出后从最旧开始淘汰。 */
    private const val MAX_BYTES = 64L * 1024 * 1024

    /** 时效护栏:读取时超过此年龄的条目视为过期(数据 2 批/天,7 天已足够离线出行用)。 */
    private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** 北京时区(流水线日期与索引键统一口径)。 */
    private val BEIJING_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    @Volatile
    private var dir: File? = null

    /** 初始化缓存目录(Application.onCreate 调用,幂等)。 */
    fun init(context: Context) {
        if (dir != null) return
        synchronized(this) {
            if (dir == null) {
                dir = File(context.applicationContext.cacheDir, DIR_NAME)
            }
        }
    }

    /**
     * 读缓存;未初始化/文件不存在/读取失败/超过 [MAX_AGE_MS] 一律返回 null
     * (调用方按无兜底处理)。时钟被回拨导致 lastModified 落在未来时视为未过期(安全默认)。
     */
    fun read(key: String): String? = runCatching {
        fileOf(key).takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() <= MAX_AGE_MS }
            ?.readText()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 读路径不可变归档缓存(过刊 daily/、往期周刊 weekly/、历史热词 trends/、各源快照):
     * 路径本身含日期+时间指纹、内容永不变化,只要文件存在且非空即可直接复用(不受 7 天
     * [MAX_AGE_MS] 限制,由 64MB [MAX_BYTES] 最旧淘汰与「清理缓存」托底)。
     */
    fun readImmutable(key: String): String? = runCatching {
        fileOf(key).takeIf { it.isFile }?.readText()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 读缓存文件正文与 lastModified(不按时间过滤,交由上层按数据内容新鲜度或写入日判定)。
     */
    fun readWithLastModified(key: String): Pair<String, Long>? = runCatching {
        val f = fileOf(key).takeIf { it.isFile } ?: return@runCatching null
        val text = f.readText().takeIf { it.isNotBlank() } ?: return@runCatching null
        text to f.lastModified()
    }.getOrNull()

    /** 判断两个毫秒时间戳是否处于同一本地自然日。 */
    internal fun isSameDay(tsA: Long, tsB: Long): Boolean {
        if (tsA <= 0L || tsB <= 0L) return false
        val zone = ZoneId.systemDefault()
        return Instant.ofEpochMilli(tsA).atZone(zone).toLocalDate() ==
            Instant.ofEpochMilli(tsB).atZone(zone).toLocalDate()
    }

    /** 判断两个毫秒时间戳是否处于同一北京自然日(对齐流水线日期口径)。 */
    internal fun isSameBeijingDay(tsA: Long, tsB: Long): Boolean {
        if (tsA <= 0L || tsB <= 0L) return false
        return Instant.ofEpochMilli(tsA).atZone(BEIJING_ZONE).toLocalDate() ==
            Instant.ofEpochMilli(tsB).atZone(BEIJING_ZONE).toLocalDate()
    }

    /** 将毫秒时间戳格式化为北京日期串 `YYYY-MM-DD`。 */
    internal fun beijingDateString(tsMs: Long): String =
        Instant.ofEpochMilli(tsMs).atZone(BEIJING_ZONE).toLocalDate().format(DATE_FMT)

    /** 单测专用:清空磁盘缓存目录(跨用例隔离)。生产代码不得调用。 */
    internal fun clearForTest() {
        runCatching {
            dir?.listFiles()?.forEach { it.delete() }
        }
    }

    /** 单测专用:修改缓存文件的 lastModified(模拟跨天)。生产代码不得调用。 */
    internal fun setLastModifiedForTest(key: String, timeMs: Long) {
        runCatching { fileOf(key).setLastModified(timeMs) }
    }

    /** 写缓存(write-through);失败静默。 */
    fun write(key: String, text: String) {
        runCatching {
            val d = dir ?: return
            d.mkdirs()
            fileOf(key).writeText(text)
            evictIfOverLimit(d)
        }
    }

    /** 键 → 文件:路径分隔符替换为 '_',保持扁平。未初始化时抛错,由调用方 runCatching 吞掉。 */
    private fun fileOf(key: String): File {
        val d = dir ?: error("ArchiveDiskCache 未初始化")
        return File(d, key.replace('/', '_'))
    }

    /** 超量淘汰:按 lastModified 升序(最旧先删)直至回到限额内。 */
    private fun evictIfOverLimit(d: File) {
        val files = d.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= MAX_BYTES) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }
}
