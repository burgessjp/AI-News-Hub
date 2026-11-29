package com.peng.ainewshub.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.view.ContextThemeWrapper
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.peng.ainewshub.R
import com.peng.ainewshub.data.prefs.FontScale
import kotlin.math.roundToInt

/**
 * WebView 实例配置 —— 设置项与深色主题的唯一装配点。
 *
 * 网页深色机制(API 33+,WebView M105+):Chromium 以 WebView 构造 context 主题的
 * `android:isLightTheme` 属性为明暗信号 —— false 时 `prefers-color-scheme` 求值为
 * dark(网页自带深色样式自动生效),配合允许算法深色后,无深色样式的网页由 WebView
 * 算法转深。App 主题(styles.xml AppTheme)恒 Light(明暗由 Compose 主题接管),
 * 信号天然恒浅,故构造 WebView 前须按 App 实际明暗包一层 [ContextThemeWrapper]
 * 叠加翻转 overlay。`setAlgorithmicDarkeningAllowed` 本身不携带明暗语义(仅允许
 * 与否);旧版 force-dark 系列对 targetSdk≥33 的 App 是 no-op,不可用。
 */

/** 按当前明暗返回 WebView 用的主题 overlay 资源(仅翻转 isLightTheme,见 styles.xml)。 */
internal fun webThemeOverlayRes(darkTheme: Boolean): Int =
    if (darkTheme) R.style.WebViewThemeOverlay_Dark else R.style.WebViewThemeOverlay

/**
 * WebView 深色信号 context:叠加上述 overlay 的包装 context。
 * 明暗切换时对同一包装调 [ContextThemeWrapper.setTheme] 换 overlay 即可 ——
 * Chromium 每次查询信号都现读主题(无缓存),下一次查询生效。
 */
internal fun Context.forWebView(darkTheme: Boolean): ContextThemeWrapper =
    ContextThemeWrapper(this, webThemeOverlayRes(darkTheme))

/** 应用网页深色模式:优先用网页自带的深色主题,无则算法深色(自动转深)。 */
internal fun applyDarkTheme(settings: WebSettings, darkTheme: Boolean) {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
        WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, darkTheme)
    }
}

@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.configureWebSettings(darkTheme: Boolean, fontScale: FontScale) {
    layoutParams = android.view.ViewGroup.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.ViewGroup.LayoutParams.MATCH_PARENT
    )
    settings.apply {
        javaScriptEnabled = true          // AI HOT 站内页是 Next.js,需要 JS
        domStorageEnabled = true
        loadWithOverviewMode = true
        useWideViewPort = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        cacheMode = WebSettings.LOAD_DEFAULT
        // 字号跟随「设置 → 字号档位」(100=标准)
        textZoom = (fontScale.scale * 100).roundToInt()
        // 安全加固:显式关闭文件/内容访问(默认 false,此处声明防后续误开)
        allowFileAccess = false          // 禁止 file:// 内容访问
        allowContentAccess = false       // 禁止 content:// 访问(本 App 无需)
        mediaPlaybackRequiresUserGesture = true  // 禁止页面自动播放音视频
        // UA 以系统 WebView 自带 UA 为基础(版本随 WebView 自动更新,不再硬编码老化),
        // 去掉 "; wv" 与 "Version/4.0" 标记伪装成移动版 Chrome —— 部分站点
        // (如 Google 登录)会拒绝原生 WebView UA
        userAgentString = WebSettings.getDefaultUserAgent(context)
            .replace("; wv", "")
            .replace(Regex("Version/\\d+(\\.\\d+)*\\s+"), "")
    }
    applyDarkTheme(settings, darkTheme)
}
