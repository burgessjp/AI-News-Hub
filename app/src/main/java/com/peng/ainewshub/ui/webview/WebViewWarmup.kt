package com.peng.ainewshub.ui.webview

import android.content.Context
import android.os.Looper
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewStartUpConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Chromium WebView 引擎异步预热。
 *
 * 首次构造 [android.webkit.WebView] 时，系统需要加载 WebView provider APK、
 * 初始化 Chromium native 库与浏览器进程，在主线程上常耗时数百毫秒，直接卡住
 * 第一次打开文章页的 350ms 推入转场。
 *
 * 这里在首屏空闲后通过 [WebViewCompat.startUpWebView] 触发异步初始化（重活落到
 * [Dispatchers.IO] 线程池），既不拖慢 App 冷启动首帧，又能把首次进 Web 页的
 * 引擎初始化开销前置消化。每进程只触发一次；异常静默吞掉（WebView 组件异常或
 * 禁用时不影响主流程，真正打开 Web 页再走正常兜底）。
 */
internal object WebViewWarmup {

    private val scheduled = AtomicBoolean(false)

    fun scheduleOnIdle(context: Context) {
        if (!scheduled.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        Looper.getMainLooper().queue.addIdleHandler {
            runCatching {
                val config = WebViewStartUpConfig.Builder(Dispatchers.IO.asExecutor()).build()
                WebViewCompat.startUpWebView(appContext, config) { }
            }
            false
        }
    }
}
