package com.peng.ainewshub.ui.webview

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.ActionMode
import android.view.ContextThemeWrapper
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.peng.ainewshub.R
import com.peng.ainewshub.data.prefs.FontScale
import org.json.JSONTokener
import kotlin.math.abs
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

private val VERSION_TOKEN_REGEX = Regex("Version/\\d+(\\.\\d+)*\\s+")

@Volatile
private var cachedSanitizedUserAgent: String? = null

internal fun sanitizedUserAgent(context: Context): String =
    cachedSanitizedUserAgent ?: WebSettings.getDefaultUserAgent(context)
        .replace("; wv", "")
        .replace(VERSION_TOKEN_REGEX, "")
        .also { cachedSanitizedUserAgent = it }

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
        // (如 Google 登录)会拒绝原生 WebView UA;进程内缓存避免每次新建重复 IPC
        userAgentString = sanitizedUserAgent(context)
    }
    applyDarkTheme(settings, darkTheme)
}

/**
 * 带划词「金句卡片 / 复制引用」菜单项的 WebView 子类。
 *
 * 通过包装系统 [ActionMode.Callback2] 注入两个高优先级菜单项,同时透传
 * `onGetContentRect` 与其余全部系统项(复制 / 全选 / 选中「译」),普通网页与
 * 阅读模式(含原位双语译文)均可直接划词生成金句卡片。
 */
internal class SelectionWebView(context: Context) : WebView(context) {

    var onAiExplainSelected: ((selected: String, context: String) -> Unit)? = null
    var onQuoteCardSelected: ((String) -> Unit)? = null
    var onCopyQuoteSelected: ((String) -> Unit)? = null

    /** 本页是否发生过用户主动垂直滑动（或主动点击恢复跳转），过滤加载期/布局重排触发的系统滚动。 */
    var hasUserScrolled: Boolean = false
        private set

    private var touchDownY: Float = 0f
    private var trackingVerticalDrag: Boolean = false
    private val touchSlop: Int = ViewConfiguration.get(context).scaledTouchSlop

    fun resetUserScrollFlag() {
        hasUserScrolled = false
        trackingVerticalDrag = false
    }

    fun markUserScrolled() {
        hasUserScrolled = true
    }

    /** 暴露 Chromium 真实垂直滚动指标（物理像素，已计入 viewport 与真实缩放比例）。 */
    fun verticalScrollRange(): Int = computeVerticalScrollRange()
    fun verticalScrollExtent(): Int = computeVerticalScrollExtent()
    fun verticalScrollOffset(): Int = computeVerticalScrollOffset()
    fun maxVerticalScroll(): Int = (computeVerticalScrollRange() - computeVerticalScrollExtent()).coerceAtLeast(0)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownY = event.y
                trackingVerticalDrag = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // 双指缩放不视为阅读滑动
                trackingVerticalDrag = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (trackingVerticalDrag && !hasUserScrolled &&
                    abs(event.y - touchDownY) >= touchSlop
                ) {
                    hasUserScrolled = true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                trackingVerticalDrag = false
            }
        }
        return super.onTouchEvent(event)
    }

    override fun startActionMode(callback: ActionMode.Callback?, type: Int): ActionMode? {
        if (callback == null) return super.startActionMode(null, type)
        return super.startActionMode(wrapCallback(callback), type)
    }

    override fun startActionMode(callback: ActionMode.Callback?): ActionMode? {
        if (callback == null) return super.startActionMode(null)
        return super.startActionMode(wrapCallback(callback))
    }

    private fun wrapCallback(delegate: ActionMode.Callback): ActionMode.Callback2 =
        object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                val created = delegate.onCreateActionMode(mode, menu)
                if (created) addSelectionItems(menu)
                return created
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
                val prepared = delegate.onPrepareActionMode(mode, menu)
                addSelectionItems(menu)
                return prepared
            }

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                when (item.itemId) {
                    MENU_ID_AI_EXPLAIN -> {
                        readCurrentSelectionWithContext { text, paragraph ->
                            mode.finish()
                            if (text != null) onAiExplainSelected?.invoke(text, paragraph)
                        }
                        return true
                    }
                    MENU_ID_QUOTE_CARD -> {
                        // 必须先异步读完选区再 finish ActionMode —— finish 会立刻清空
                        // Chromium 选区,若同步调用会导致 window.getSelection() 返回空串
                        readCurrentSelection { text ->
                            mode.finish()
                            if (text != null) onQuoteCardSelected?.invoke(text)
                        }
                        return true
                    }
                    MENU_ID_COPY_QUOTE -> {
                        readCurrentSelection { text ->
                            mode.finish()
                            if (text != null) onCopyQuoteSelected?.invoke(text)
                        }
                        return true
                    }
                }
                return delegate.onActionItemClicked(mode, item)
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                delegate.onDestroyActionMode(mode)
            }

            override fun onGetContentRect(mode: ActionMode?, view: View?, outRect: Rect?) {
                if (delegate is ActionMode.Callback2) {
                    delegate.onGetContentRect(mode, view, outRect)
                } else {
                    super.onGetContentRect(mode, view, outRect)
                }
            }
        }

    private fun addSelectionItems(menu: Menu) {
        if (menu.findItem(MENU_ID_AI_EXPLAIN) == null) {
            menu.add(
                Menu.NONE,
                MENU_ID_AI_EXPLAIN,
                0,
                context.getString(R.string.webview_selection_ai_explain)
            )
        }
        if (menu.findItem(MENU_ID_QUOTE_CARD) == null) {
            menu.add(
                Menu.NONE,
                MENU_ID_QUOTE_CARD,
                1,
                context.getString(R.string.webview_selection_quote_card)
            )
        }
        if (menu.findItem(MENU_ID_COPY_QUOTE) == null) {
            menu.add(
                Menu.NONE,
                MENU_ID_COPY_QUOTE,
                2,
                context.getString(R.string.webview_selection_copy_quote)
            )
        }
    }

    private fun readCurrentSelection(onReady: (String?) -> Unit) {
        evaluateJavascript(
            "(function(){var s=window.getSelection();return s?s.toString():'';})();"
        ) { raw ->
            val selected = raw
                ?.let { runCatching { JSONTokener(it).nextValue() as? String }.getOrNull() }
                ?.let { normalizeSelectionQuote(it) }
            onReady(selected)
        }
    }

    /** 读取选区文本及其所在块级元素的上下文（截断至 600 字符），供「AI 解释」结合语境作答。 */
    private fun readCurrentSelectionWithContext(onReady: (selected: String?, paragraph: String) -> Unit) {
        val js = """
            (function(){
              try {
                var s = window.getSelection();
                if (!s || s.rangeCount === 0) return JSON.stringify({text:'',ctx:''});
                var text = s.toString() || '';
                var node = s.getRangeAt(0).commonAncestorContainer;
                var el = node && node.nodeType === 1 ? node : (node ? node.parentElement : null);
                while (el && el.tagName && !/^(P|LI|BLOCKQUOTE|H1|H2|H3|H4|TD|DIV|ARTICLE)$/i.test(el.tagName)) {
                  el = el.parentElement;
                }
                var ctx = el ? (el.innerText || '') : '';
                if (ctx.length > 600) ctx = ctx.slice(0, 600);
                return JSON.stringify({text: text, ctx: ctx});
              } catch (e) { return JSON.stringify({text:'',ctx:''}); }
            })();
        """.trimIndent()
        evaluateJavascript(js) { raw ->
            val inner = raw?.let { runCatching { JSONTokener(it).nextValue() as? String }.getOrNull() }
            val obj = inner?.let { runCatching { org.json.JSONObject(it) }.getOrNull() }
            val selected = obj?.optString("text")?.let { normalizeSelectionQuote(it) }
            val ctx = obj?.optString("ctx").orEmpty().trim()
            onReady(selected, ctx)
        }
    }

    private companion object {
        const val MENU_ID_AI_EXPLAIN = 0x5A1E_0000
        const val MENU_ID_QUOTE_CARD = 0x5A1E_0001
        const val MENU_ID_COPY_QUOTE = 0x5A1E_0002
    }
}
