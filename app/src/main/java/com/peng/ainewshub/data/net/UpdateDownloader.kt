package com.peng.ainewshub.data.net

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

/**
 * APK 应用内直装链路(与 [UpdateChecker] 配套):
 * 下载(OkHttp 流式写缓存目录 + 进度回调)→ [install] 拉起系统安装器。
 *
 * 取代此前「跳 Release 网页找 APK 资产链接」的流程,用户全程不出 App。
 *
 * 约束与取舍:
 *  - 必须从 [HttpClients.base] 派生并清零 callTimeout:base 的 30s 总超时是为
 *    普通接口设的,APK 数 MB 在慢网下轻松超过;connect/read 逐次超时保留即可
 *    (停滞 20s 仍会断,避免死等),且派生实例与 base 共享连接池;
 *  - 下载落 app 私有缓存(cacheDir/updates/):无任何存储权限问题,系统低存储时
 *    可自动回收;每次下载只清「非当前版本」的残留,不积压旧版本 APK;
 *  - 断点续传:当前版本的半截文件(.part)保留,重试经 Range 头续拉(移动网络下
 *    取消/断网/进程被杀不再从 0 重下几十 MB),详见 [downloadOnce];
 *  - 下载经 FileProvider(content://)交给系统安装器,Android 7+ 强制 file://
 *    禁止直发 FileUriExposedException;
 *  - Android 8+ 安装未知来源应用需用户在系统设置里授权本 App(运行时不可弹窗
 *    申请,只能跳设置页),见 [InstallState.NeedPermission]。
 */
object UpdateDownloader {

    /** APK 直链下载目标目录(cacheDir 下,FileProvider 经 cache-path 暴露;CacheManager 引用防漂移)。 */
    internal const val UPDATE_DIR = "updates"

    /** 下载专用 client:仅放宽 callTimeout,其余(连接池/UA 策略同 base)不变。 */
    private val downloadClient: OkHttpClient by lazy {
        HttpClients.base.newBuilder()
            .callTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
    }

    /** 当前进行中的下载(同一时刻只会有一个,弹窗按钮独占触发)。 */
    private val activeCall = AtomicReference<Call?>(null)

    /**
     * 取消进行中的下载:立即 abort 底层请求,解除阻塞中的 socket read。
     *
     * 调用方协程直接取消时(read 阻塞中,逐块 ensureActive 检查不到)线程最多
     * 悬到 read 超时 20s 后自然结束,无泄漏、对用户不可见 —— 故不做更花哨的联动。
     */
    fun cancel() {
        activeCall.get()?.cancel()
    }

    /** 安装发起结果。 */
    sealed interface InstallState {
        /** 已拉起系统安装器。 */
        data object Started : InstallState

        /** Android 8+ 未获「安装未知应用」授权,需先跳系统设置(见 [requestInstallPermission])。 */
        data object NeedPermission : InstallState

        /** 目标 APK 不存在(如 cacheDir 被系统低存储回收),需复位状态重下。 */
        data object FileMissing : InstallState

        /** 设备无可用系统安装器(极少数受限/定制环境)。 */
        data object Unavailable : InstallState
    }

    /**
     * 流式下载 APK 到私有缓存目录(中断可续传)。
     *
     * @param url Release 资产直链([UpdateChecker.UpdateInfo.downloadUrl])
     * @param version 版本号(用于落盘文件名)
     * @param onProgress 进度回调(已读字节含续传偏移,总字节;总字节未知时为 -1,
     *                   UI 走不确定进度)
     * @return 下载完成的 APK 文件
     * @throws Exception 网络/磁盘错误或调用方协程取消(取消时底层请求同步 abort,
     *                   已写部分保留为 .part 供下次续传)
     */
    suspend fun download(
        context: Context,
        url: String,
        version: String,
        onProgress: (Long, Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        downloadWithRangeRetry(context, url, version, onProgress)
    }

    /**
     * 416(半截越界)信号驱动的外层重试:删 .part 整包重下,仅一次。
     * 循环放独立函数(而非 withContext lambda 内)是因为 lambda 末尾的
     * `while(true)` 推不出表达式类型,声明返回类型的函数则允许非正常完结结尾。
     */
    private suspend fun downloadWithRangeRetry(
        context: Context,
        url: String,
        version: String,
        onProgress: (Long, Long) -> Unit
    ): File {
        var allowRangeRetry = true
        while (true) {
            try {
                return downloadOnce(context, url, version, onProgress, allowRangeRetry)
            } catch (_: RangeStaleException) {
                allowRangeRetry = false
            }
        }
    }

    /** 416(半截文件越界)内部信号:[downloadOnce] 删 .part 后抛出,仅 [download] 消费。 */
    private class RangeStaleException : java.io.IOException()

    /**
     * 单次下载尝试。写盘目标是 `.part` 临时文件,完整读满才 rename 成正式 APK ——
     * 任何中断(取消/断网/进程被杀)留下的 `.part` 都会在下次同版本下载时经
     * `Range: bytes=<len>-` 头续拉:
     *  - 206:追加写,总量优先取 Content-Range 尾段;
     *  - 200:服务器不支持 Range(或 CDN 直链换了),半截作废整包覆盖重写;
     *  - 416:半截已越界(上次写满未 rename 的边缘/文件损坏),删 `.part` 整包
     *    重下,仅重试一次(仍失败走 isSuccessful 抛错,不无限循环)。
     *
     * 仅由 [download] 在 IO 调度上调用。
     */
    private suspend fun downloadOnce(
        context: Context,
        url: String,
        version: String,
        onProgress: (Long, Long) -> Unit,
        allowRangeRetry: Boolean
    ): File {
        val dir = File(context.cacheDir, UPDATE_DIR).apply { mkdirs() }
        // 只清「非当前版本」残留(旧版整包/半截);当前版本 .part 保留作续传起点
        val baseName = "ainewshub-v$version"
        dir.listFiles()?.forEach { if (!it.name.startsWith(baseName)) it.delete() }
        val target = File(dir, "$baseName.apk")
        val part = File(dir, "$baseName.apk.part")
        val meta = File(dir, "$baseName.apk.part.meta")
        val offset = if (part.isFile) part.length() else 0L
        val savedValidator = if (offset > 0L && meta.isFile) {
            runCatching { meta.readText().trim() }.getOrNull()?.ifBlank { null }
        } else null

        val call = downloadClient.newCall(
            Request.Builder()
                .url(url)
                .header("User-Agent", HttpClients.DEFAULT_BROWSER_UA)
                .apply {
                    if (offset > 0L) {
                        header("Range", "bytes=$offset-")
                        // 携带上次响应的 ETag/Last-Modified:资产被替换时服务端回 200 整包重写,避免拼出坏包
                        if (savedValidator != null) header("If-Range", savedValidator)
                    }
                }
                .build()
        )
        activeCall.set(call)
        return try {
            call.execute().use { resp ->
                if (resp.code == 416 && offset > 0L && allowRangeRetry) {
                    part.delete()
                    meta.delete()
                    // 抛出经 use/finally 正常收尾(关响应、清挂)后由 download 重下
                    throw RangeStaleException()
                }
                check(resp.isSuccessful) { "HTTP ${resp.code}" }
                val append = resp.code == 206 && offset > 0L
                val validator = resp.header("ETag")?.trim()?.ifBlank { null }
                    ?: resp.header("Last-Modified")?.trim()?.ifBlank { null }
                // 200 = 服务器忽略 Range(或 If-Range 失配):半截作废,整包覆盖重写
                if (!append) {
                    if (part.exists()) part.delete()
                    if (validator != null) {
                        runCatching { meta.writeText(validator) }
                    } else if (meta.exists()) {
                        meta.delete()
                    }
                } else if (validator != null && !meta.exists()) {
                    runCatching { meta.writeText(validator) }
                }
                val bodyLen = resp.body?.contentLength() ?: -1L
                // 206 的 contentLength 只是剩余字节:总量优先取 Content-Range 尾段,
                // 取不到退 offset+剩余(仍未知则 -1,UI 走不确定进度)
                val total = if (append) {
                    contentRangeTotal(resp.header("Content-Range"))
                        ?: (if (bodyLen >= 0L) offset + bodyLen else -1L)
                } else bodyLen
                var read = if (append) offset else 0L
                resp.body?.byteStream()?.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            // 每写一块检查取消,让「取消下载」即时生效
                            coroutineContext.ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            read += n
                            onProgress(read, total)
                        }
                    }
                } ?: error("empty body")
                // 连接被干净地提前掐断(没抛 IO 却没读满):不让半截冒充整包进 Done 态
                if (total > 0L && read != total) error("incomplete body: $read/$total")
                if (target.exists()) target.delete()
                check(part.renameTo(target)) { "rename to ${target.name} failed" }
                meta.delete()
                target
            }
        } finally {
            // 仅清理属于本次请求的句柄,避免旧请求收尾时误清已被替换的新 activeCall
            activeCall.compareAndSet(call, null)
        }
    }

    /** 解析 `Content-Range: bytes start-end/total` 尾段的 total;缺失/畸形返回 null。 */
    private fun contentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        return header.substringAfter('/', "").trim().toLongOrNull()
    }

    /**
     * 拉起系统安装器安装已下载的 APK。
     *
     * Android 8+ 首次安装前需用户在系统设置授予本 App「安装未知应用」权限,
     * 未授予时返回 [InstallState.NeedPermission],调用方提示后经
     * [requestInstallPermission] 跳设置页;授权返回后再点安装即可。
     */
    fun install(context: Context, apk: File): InstallState {
        if (!apk.isFile) return InstallState.FileMissing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return InstallState.NeedPermission
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            InstallState.Started
        } catch (_: ActivityNotFoundException) {
            InstallState.Unavailable
        }
    }

    /** 跳系统「安装未知应用」设置页,让用户为本 App 开启安装权限。 */
    fun requestInstallPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val intent = Intent(
            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
