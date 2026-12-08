package com.peng.ainewshub.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 进程内离屏 WebView 阅读模式提取器 —— 供外部入口（系统分享 / 剪贴板 / 信息流长按）加入稍后读后，
 * 在后台静默抽取与前台阅读模式完全同源的 [ReaderArticle]。
 *
 * 资源与安全护栏：
 *  - 全局 [mutex] 串行，同一时刻最多存在 1 个离屏 WebView，消费完立即 `destroy()` 零常驻内存；
 *  - 禁加载图片（`loadsImagesAutomatically = false` + `blockNetworkImage = true`）与自动音视频，省流省内存；
 *  - 拦截一切非 `http(s)` scheme，绝不在后台唤起第三方 App；
 *  - 单篇 [EXTRACT_TIMEOUT_MS] 硬超时，任何异常或取消均在 `NonCancellable` 主线程块中彻底销毁实例。
 */
class OffscreenReaderExtractor(context: Context) {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var cachedReadabilityJs: String? = null

    private suspend fun loadReadabilityJs(): String =
        cachedReadabilityJs ?: withContext(Dispatchers.IO) {
            appContext.assets.open("readability.js").bufferedReader().use { it.readText() }
        }.also { cachedReadabilityJs = it }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String): ReaderArticle? = mutex.withLock {
        if (url.isBlank()) return@withLock null
        val readabilityJs = runCatching { loadReadabilityJs() }.getOrNull() ?: return@withLock null

        var offscreenWebView: WebView? = null
        try {
            withTimeoutOrNull(EXTRACT_TIMEOUT_MS) {
                val web = withContext(Dispatchers.Main) {
                    WebView(appContext).apply {
                        offscreenWebView = this
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            loadsImagesAutomatically = false
                            blockNetworkImage = true
                            mediaPlaybackRequiresUserGesture = true
                            allowFileAccess = false
                            allowContentAccess = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = sanitizedUserAgent(appContext)
                        }
                        // 赋予常规移动端虚拟视口尺寸，避免响应式页面因宽高为 0 跳过正文 DOM 挂载
                        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
                        val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
                        measure(wSpec, hSpec)
                        layout(0, 0, 1080, 1920)
                    }
                }

                val loaded = awaitPageLoaded(web, url)
                if (!loaded) return@withTimeoutOrNull null

                // 轻等客户端渲染（Next.js / SPA）完成首轮 DOM 水合
                delay(CSR_SETTLE_DELAY_MS)
                val firstTry = extractReaderArticle(web, readabilityJs)
                if (firstTry != null) return@withTimeoutOrNull firstTry

                // 慢速 SPA 二次兜底抽取
                delay(CSR_RETRY_DELAY_MS)
                extractReaderArticle(web, readabilityJs)
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                offscreenWebView?.let { web ->
                    runCatching {
                        web.stopLoading()
                        web.webViewClient = WebViewClient()
                        web.destroy()
                    }
                }
                offscreenWebView = null
            }
        }
    }

    private suspend fun awaitPageLoaded(webView: WebView, targetUrl: String): Boolean =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val done = AtomicBoolean(false)
                fun finish(ok: Boolean) {
                    if (done.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(ok)
                    }
                }

                webView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest
                    ): Boolean {
                        if (!request.isForMainFrame) return false
                        val scheme = request.url?.scheme?.lowercase()
                        // 仅允许标准 http(s) 重定向，阻断一切外部 App scheme 唤起
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (url == "about:blank") return
                        // 禁图模式下部分页面 onPageFinished 时 progress 可能低于 100，直接放行交由后续水合延迟与抽取兜底
                        finish(true)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError
                    ) {
                        if (request.isForMainFrame) {
                            finish(false)
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView,
                        request: WebResourceRequest,
                        errorResponse: WebResourceResponse
                    ) {
                        if (request.isForMainFrame && errorResponse.statusCode >= 400) {
                            finish(false)
                        }
                    }
                }

                cont.invokeOnCancellation {
                    Handler(Looper.getMainLooper()).post { runCatching { webView.stopLoading() } }
                }

                runCatching { webView.loadUrl(targetUrl) }
                    .onFailure { finish(false) }
            }
        }

    private companion object {
        const val EXTRACT_TIMEOUT_MS = 15_000L
        const val CSR_SETTLE_DELAY_MS = 750L
        const val CSR_RETRY_DELAY_MS = 1_000L
    }
}
