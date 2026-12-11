package com.peng.ainewshub.ui.webview

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ContextThemeWrapper
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.peng.ainewshub.ui.components.AppBottomSheet
import com.peng.ainewshub.ui.components.AppDialog
import androidx.compose.material.icons.automirrored.outlined.Label
import com.peng.ainewshub.ui.items.FavoriteOrganizeSheet
import com.peng.ainewshub.ui.components.AppDropdownMenu
import com.peng.ainewshub.ui.components.AppDropdownMenuItem
import com.peng.ainewshub.ui.components.HairlineDivider
import com.peng.ainewshub.ui.components.TopBarActionPill
import com.peng.ainewshub.ui.components.TopBarActionStyle
import com.peng.ainewshub.ui.components.TopBarBackButton
import com.peng.ainewshub.ui.components.TopBarIconButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONTokener
import kotlin.coroutines.resume
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.data.net.AiChatClient
import com.peng.ainewshub.data.net.WebTitleFilter
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiUsageStore
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.ArticleSummary
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.PartialArticleSummary
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.data.repo.ShortContentException
import com.peng.ainewshub.data.repo.TranslationRepository
import com.peng.ainewshub.data.repo.formatSummaryForCopy
import com.peng.ainewshub.data.repo.parseStreamingSummary
import com.peng.ainewshub.data.repo.stripHtmlToPlainText
import com.peng.ainewshub.ui.ErrorState
import com.peng.ainewshub.ui.LoadingState
import com.peng.ainewshub.ui.toUiError
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.components.AppTopBar
import com.peng.ainewshub.ui.components.AppTopBarDefaults
import com.peng.ainewshub.ui.components.copyToClipboard
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.components.shareText
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.peng.ainewshub.data.prefs.FontScale
import com.peng.ainewshub.data.prefs.SettingsStore
import kotlinx.coroutines.flow.flowOf

/**
 * 内置 WebView 屏幕 — 不跳出 App。
 *
 * 显示原文 / AI HOT 阅读页,带:
 *  - 顶栏:返回 + 标题(随网页加载动态更新)+ 当前域名副标题 + 星标收藏
 *    (toggle 当前页,状态跟随站内导航后的真实 URL)+ 「更多」菜单
 *    (刷新 / 翻译本页 / 复制链接 / 在浏览器打开)
 *  - 底部工具栏:后退 / 前进 / 阅读模式 / 分享(高频导航一级操作,视频全屏时隐藏)。
 *    悬浮于 WebView 之上(网页布局高度固定,不占 bottomBar 槽),网页向下滚动时
 *    滑出隐藏以扩大阅读空间,向上滚动或打开新页时滑回
 *  - 顶部线性进度条(加载中;整页翻译时复用为翻译进度)
 *  - 主帧加载失败错误态([ErrorState] + 重试),不再是空白页
 *  - 站内导航(主帧 http(s) 交 WebView 原生处理;子框架不拦截;外部 scheme 唤起外部 App)
 *  - 阅读模式:注入 assets/readability.js 提取正文,套干净模板重排(见 ReaderMode.kt);
 *    阅读页内可用用户自配 AI 服务「翻译本页」——译文不改写原页,在底部弹层
 *    (ModalBottomSheet,半屏/全屏可拖拽)里与原文对照展示,逐段渐进刷新,可取消
 *  - 长按:图片(保存/复制地址,http/data/blob 均可)与链接(复制/浏览器打开)
 *  - 全屏视频(onShowCustomView 覆盖层,返回键先退全屏)
 *  - 网页发起的文件下载:HTTP(S) 走 DownloadManager;blob:/data: URL 解码后写文件
 *  - 网页深色模式(随 App 明暗:优先用网页自带的深色主题,无则算法深色,
 *    信号机制见 WebViewConfig.kt)
 *  - 字号跟随「设置 → 字号档位」(settings.textZoom)
 *
 * 拆分文件:下载链路(DownloadsHelper.kt)、系统交互(WebIntents.kt)、实例配置与
 * 划词菜单(WebViewConfig.kt)、工具栏与原位翻译条(WebBars.kt)、分享面板与杂志卡片
 * (ShareSheet.kt / ShareCardRenderer.kt / ShareFormats.kt / QrCodeEncoder.kt)。
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebViewScreen(
    url: String,
    // 默认空串:顶栏空白标题经 common_loading 资源兜底(调用方一律显式传 title)
    title: String = "",
    darkTheme: Boolean = false,
    fontScale: FontScale = FontScale.Standard,
    aiConfig: AiConfig = AiConfig(),
    favoritesRepo: FavoritesRepository,
    readLaterRepo: ReadLaterRepository? = null,
    articleSummaryRepo: ArticleSummaryRepository? = null,
    articleSnapshotRepo: ArticleSnapshotRepository? = null,
    // 浏览历史仓库:阅读进度(「继续上次阅读」)按 URL 落库读取(PageEnv 下传,
    // 与 favoritesRepo 同款方式)
    browseHistoryRepo: BrowseHistoryRepository,
    // 偏好存储:按域名自动进入阅读模式白名单(display_prefs)
    settingsStore: SettingsStore? = null,
    // 来源标签(如 "GitHub Trending"),随收藏落库;少数入口未标注时为 null
    source: String? = null,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onTitleResolved: (url: String, title: String) -> Unit = { _, _ -> },
    /**
     * 推入转场动画进行中时为 true:延后挂载 AndroidView(WebView),避免构造、配置与
     * loadUrl 抢占 350ms 入场动画主线程。转场落位后锁存挂载,退出/预测返回时不卸载。
     */
    deferWebViewMount: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 无 DI,Repository 就地构造(与项目惯例一致);翻译缓存/用量统计由仓库内部处理
    val translationRepo = remember { TranslationRepository.get(context) }
    val summaryRepo = remember(articleSummaryRepo) { articleSummaryRepo ?: ArticleSummaryRepository(context) }
    val explainChatClient = remember { AiChatClient() }
    val explainUsageStore = remember { AiUsageStore(context.applicationContext) }
    // 阅读模式正文磁盘缓存(cacheDir/reader_cache/):已读文章二次打开秒开,自动随缓存清理
    val readerCache = remember { ReaderArticleCache(context) }

    var pageTitle by remember { mutableStateOf(title) }
    // 当前页真实 URL(随导航更新,已剥阅读页哨兵),分享/复制/打开浏览器都用它
    var currentUrl by remember { mutableStateOf(url) }
    var progress by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    // 网页内部是否有可回退/前进历史:决定菜单可用态与系统返回键行为
    var webCanGoBack by remember { mutableStateOf(false) }
    var webCanGoForward by remember { mutableStateOf(false) }
    // 主帧加载失败描述(非空即显示错误态);子资源失败不记录(页面可能部分可用)
    var loadError by remember { mutableStateOf<String?>(null) }
    // 主帧加载失败时匹配到的本地阅读模式存档(非空则在错误页提供「打开本地存档」主按钮)
    var errorFallbackArticle by remember { mutableStateOf<ReaderArticle?>(null) }
    // 待下载任务:API<29 时等用户授予存储权限后再入队
    var pendingDownload by remember { mutableStateOf<DownloadParams?>(null) }
    // 「更多」菜单 / 长按目标 / AI 配置引导弹窗 / 分享面板(含划词金句)
    var menuExpanded by remember { mutableStateOf(false) }
    var longPressTarget by remember { mutableStateOf<LongPressTarget?>(null) }
    var showAiConfigDialog by remember { mutableStateOf(false) }
    var showShareSheet by remember { mutableStateOf(false) }
    var shareExcerpt by remember { mutableStateOf<String?>(null) }
    var shareSiteName by remember { mutableStateOf<String?>(null) }
    var shareQuote by remember { mutableStateOf<String?>(null) }
    var shareSummary by remember { mutableStateOf<ArticleSummary?>(null) }
    // AI 网页总结弹层状态与缓存命中标记(顶栏「总结」入口在 summaryEnabled 开启时显示)
    var showSummarySheet by remember { mutableStateOf(false) }
    var summaryState by remember { mutableStateOf<AiSummaryUiState?>(null) }
    var hasSummaryCache by remember { mutableStateOf(false) }
    // 划词 AI 解释弹层状态
    var explainTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var explainState by remember { mutableStateOf<AiExplainUiState?>(null) }
    val summaryLang = remember(context.resources.configuration) {
        val lang = context.resources.configuration.locales[0]?.language.orEmpty()
        if (lang.equals("en", ignoreCase = true)) "en" else "zh"
    }
    // 全屏视频:onShowCustomView 给的 View 非空即覆盖全屏;图片灯箱:点击正文大图非空即全屏看图
    var fullscreenView by remember { mutableStateOf<View?>(null) }
    var lightboxState by remember { mutableStateOf<LightboxState?>(null) }
    // 顶栏与底栏同步随网页滚动隐现:向下滚动双双隐藏进入沉浸阅读,向上滚动或回顶滑回。
    // 累积量为瞬态值(普通 var 即可),方向反转即清零防边缘抖动;阈值 24dp 防手指微颤误切。
    var chromeBarsVisible by remember { mutableStateOf(true) }
    var scrollAccum = 0
    val density = LocalDensity.current
    val barsScrollThreshold = with(density) { 24.dp.toPx() }
    val hideTopMinScrollPx = with(density) { 64.dp.roundToPx() }
    // 当前阅读滚动百分比(0-100):驱动沉浸阅读滚动时的短暂百分比角标
    var readingPercent by remember { mutableIntStateOf(0) }
    var scrollPulseTick by remember { mutableIntStateOf(0) }
    var showReadingBadge by remember { mutableStateOf(false) }
    // 阅读模式:readerActive 由 onPageStarted 按哨兵 URL 判定(见 ReaderMode.kt);
    // 原位双语翻译:译文直接注入阅读页 DOM 对应段落下方,保留图片/代码块/表格与链接
    var readerActive by remember { mutableStateOf(false) }
    var readerLoading by remember { mutableStateOf(false) }
    var translating by remember { mutableStateOf(false) }
    var translateProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var translateResults by remember { mutableStateOf<List<String?>?>(null) }
    var translateRemainingBlocks by remember { mutableIntStateOf(0) }
    var translateMode by remember { mutableStateOf(TranslateDisplayMode.Bilingual) }
    // 「翻译直达」待接续标记:非阅读模式下点翻译 → 先自动进阅读模式(原位译文依赖
    // 阅读模板的干净 DOM),阅读页 onPageFinished 后自动接续 startTranslate。
    // 提取失败/手动退出阅读时清除,避免下次进阅读模式被误触发。
    var pendingTranslate by remember { mutableStateOf(false) }


    // WebView 延迟挂载锁存:转场中暂不创建原生 WebView,落位后置 true 且不再回退
    var webViewMounted by remember { mutableStateOf(!deferWebViewMount) }
    LaunchedEffect(deferWebViewMount) {
        if (!deferWebViewMount && !webViewMounted) webViewMounted = true
    }

    // factory 创建的 WebView 引用,供 DisposableEffect 在离开屏幕时 destroy,避免内存泄漏。
    // 注意:必须用普通 Ref(非 mutableStateOf)捕获 —— 若用 State 作 DisposableEffect 的 key,
    // factory 里赋值会触发 key 变化 → dispose 循环 → WebView 被提前 destroy → 页面加载中断。
    // 这里 key 用 Unit,仅在离开 composition 时执行一次 onDispose。
    val webViewRef = remember { object { var web: SelectionWebView? = null } }
    // 视频全屏回调 / 翻译协程 / 自动阅读延迟协程 / readability.js 文本缓存,同样用 Ref 避免触发重组
    val fullscreenCallbackRef = remember { object { var cb: WebChromeClient.CustomViewCallback? = null } }
    val translateJobRef = remember { object { var job: Job? = null } }
    val summaryJobRef = remember { object { var job: Job? = null } }
    val explainJobRef = remember { object { var job: Job? = null } }
    val autoReaderJobRef = remember { object { var job: Job? = null; var running: Boolean = false } }
    val snapshotJobRef = remember { object { var job: Job? = null } }
    val resumeScrollJobRef = remember { object { var job: Job? = null } }
    val readabilityRef = remember { object { var js: String? = null } }
    val currentReaderArticleRef = remember { object { var url: String = ""; var article: ReaderArticle? = null } }
    val pendingInPageCaptureUrls = remember { mutableSetOf<String>() }
    val manualRefreshUrls = remember { mutableSetOf<String>() }
    // 本会话已自动处理或用户手动退出阅读模式的 URL 集合:防退回原页时死循环重进
    val autoReaderHandledUrls = remember { mutableSetOf<String>() }
    val autoReaderHosts by remember(settingsStore) {
        settingsStore?.autoReaderHostsFlow ?: flowOf(emptySet())
    }.collectAsStateWithLifecycle(initialValue = emptySet())
    val currentAutoReaderHosts by rememberUpdatedState(autoReaderHosts)
    // WebView 深色信号 context(见 WebViewConfig.forWebView):运行中明暗切换时
    // 经 setTheme 换 overlay,Chromium 现读主题、下次查询即跟随新明暗
    val themeContextRef = remember { object { var ctx: ContextThemeWrapper? = null } }

    // ===== 阅读进度(「继续上次阅读」) =====
    // 仅在用户主动垂直滑动(或点击恢复跳转)后才写 Ref(不发重组、不落库);
    // 落库统一在 flushReadingProgress()(onDispose / ON_PAUSE / 站内跳转前)。
    // url 记录进度归属,syncEntryUrl 标记是否属于入口文章(含重定向与阅读模式),
    // 避免重定向后只写新 URL 导致稍后读按原始 URL 查不到进度。
    val readingProgressRef = remember {
        object {
            var percent: Int = 0
            var maxPercent: Int = 0
            var url: String? = null
            var syncEntryUrl: Boolean = false
        }
    }
    // 标记用户是否已通过点击页内链接离开入口文章(重定向 / 切阅读模式不算离开)
    val entryUrl = url
    val entryNavRef = remember { object { var navigatedAway: Boolean = false } }
    var navigatedAway by remember { mutableStateOf(false) }
    // 自动恢复轻提示(非 null 即显示 chip,点击可一键回顶部);每个 URL×模式 每次会话只自动恢复一次
    var resumeProgress by remember { mutableStateOf<Int?>(null) }
    val resumeAppliedUrls = remember { mutableSetOf<String>() }

    /**
     * 进度落库并清空 Ref。仓库内部 fire-and-forget(独立作用域),页面销毁同帧写入
     * 也能完成。url 为空 = 本页未主动滑过,不动库(新文章保持 0%,已读文章保留旧进度)。
     */
    fun flushReadingProgress() {
        val u = readingProgressRef.url
        if (!u.isNullOrEmpty()) {
            val pct = readingProgressRef.percent
            browseHistoryRepo.saveProgress(u, pct)
            if (readingProgressRef.syncEntryUrl && entryUrl.isNotBlank() && u != entryUrl) {
                browseHistoryRepo.saveProgress(entryUrl, pct)
            }
        }
        readingProgressRef.percent = 0
        readingProgressRef.maxPercent = 0
        readingProgressRef.url = null
        readingProgressRef.syncEntryUrl = false
    }

    val readLaterInQueueRef = remember { object { var inQueue: Boolean = false; var url: String = "" } }

    DisposableEffect(Unit) {
        onDispose {
            translateJobRef.job?.cancel()
            summaryJobRef.job?.cancel()
            explainJobRef.job?.cancel()
            autoReaderJobRef.job?.cancel()
            snapshotJobRef.job?.cancel()
            resumeScrollJobRef.job?.cancel()
            if (pendingInPageCaptureUrls.isNotEmpty()) {
                pendingInPageCaptureUrls.forEach { pendingUrl ->
                    articleSnapshotRepo?.enqueueCaptureAsync(pendingUrl)
                }
                pendingInPageCaptureUrls.clear()
            }
            // 读完自动消化提示:若文章仍在稍后读队列且本次阅读到达 ≥ 90%,退回上页时弹出轻提示
            // 优先取队列命中的真实主键 URL（兼容短链 / 重定向 / 存量带追踪参数记录）
            val finishedUrl = readLaterInQueueRef.url.ifBlank {
                if (!entryNavRef.navigatedAway && entryUrl.isNotBlank()) {
                    entryUrl
                } else {
                    readingProgressRef.url.orEmpty()
                }
            }
            val finishedMaxPct = readingProgressRef.maxPercent
            val shouldPromptRemove = readLaterRepo != null &&
                readLaterInQueueRef.inQueue &&
                finishedMaxPct >= 90 &&
                finishedUrl.isNotBlank()
            // 离开页面:进度落库要在 destroy 前读(scrollY 随 destroy 失效)
            flushReadingProgress()
            if (shouldPromptRemove && readLaterRepo != null) {
                UiToasts.show(
                    context.getString(R.string.read_later_finished_prompt),
                    context.getString(R.string.read_later_finished_action_remove)
                ) {
                    readLaterRepo.removeAsync(finishedUrl)
                }
            }
            webViewRef.web?.let { web ->
                web.removeJavascriptInterface("AndroidBlobSaver")
                web.removeJavascriptInterface(IMAGE_LIGHTBOX_JS_NAME)
                (web.parent as? android.view.ViewGroup)?.removeView(web)
                web.destroy()
            }
        }
    }

    // WebView 随宿主生命周期暂停/恢复:App 切后台时停掉该页 JS 定时器/动画/音视频的
    // 处理,避免后台白耗 CPU/电量(新闻站大量埋点脚本尤其明显);回前台恢复。
    // 用 per-WebView 的 onPause/onResume,不用全局 pauseTimers —— 后者作用域跨实例,
    // 若在暂停态销毁又新开 WebView,新实例可能继承暂停态。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // 切后台先落进度再暂停:进程被杀时 onDispose 不一定执行,这里是兜底
                Lifecycle.Event.ON_PAUSE -> {
                    flushReadingProgress()
                    webViewRef.web?.onPause()
                }
                Lifecycle.Event.ON_RESUME -> webViewRef.web?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 系统返回键/手势:网页有内部历史时先退历史(WebView 内的站内跳转不应一键退出
    // 整页);无历史时不拦截,交给外层(MainActivity)pop 整页。内层 handler 优先于外层。
    // 预测返回手势:进度实时把 WebView 缩小到 0.9(与页面级 predictive pop 同语言),
    // 松手完成回退后回弹;中途取消原路回弹。
    val webBackScale = remember { Animatable(1f) }
    PredictiveBackHandler(enabled = webCanGoBack && fullscreenView == null) { progress ->
        try {
            progress.collect { event ->
                webBackScale.snapTo(1f - 0.1f * event.progress)
            }
            webViewRef.web?.goBack()
            webBackScale.animateTo(1f, spring(stiffness = Motion.SPRING_STIFFNESS))
        } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(NonCancellable) {
                webBackScale.animateTo(1f, spring(stiffness = Motion.SPRING_STIFFNESS))
            }
            throw e
        }
    }
    // 视频全屏或图片灯箱打开时,返回键优先关闭全屏覆层
    androidx.activity.compose.BackHandler(enabled = fullscreenView != null) {
        webViewRef.web?.webChromeClient?.onHideCustomView()
    }
    androidx.activity.compose.BackHandler(enabled = lightboxState != null) {
        lightboxState = null
    }

    // 存储权限请求(API<29 下载需要)。授权回调里把暂存的任务入队 DownloadManager。
    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val params = pendingDownload
        pendingDownload = null
        if (granted && params != null) {
            enqueueDownload(context, params)
        } else {
            UiToasts.show(context.getString(R.string.webview_toast_permission_denied))
        }
    }

    fun toast(msg: String) = UiToasts.show(msg)

    /** 复制到剪贴板并提示。 */
    fun copyText(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("url", text))
        toast(context.getString(R.string.webview_toast_copied))
    }

    /** 用系统浏览器打开。 */
    fun openInBrowser(target: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(target))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
            )
        } catch (e: Exception) {
            toast(context.getString(R.string.webview_toast_no_browser))
        }
    }

    /** 错误态重试:URL 已提交过用 reload;首次就失败(URL 未提交)重新 loadUrl。 */
    fun retryLoad() {
        val web = webViewRef.web ?: return
        loadError = null
        if (web.url.isNullOrBlank()) web.loadUrl(url) else web.reload()
    }

    /** 将提取或缓存命中的正文套模板渲染到 WebView。 */
    suspend fun loadReaderArticle(web: WebView, targetUrl: String, article: ReaderArticle) {
        currentReaderArticleRef.url = targetUrl
        currentReaderArticleRef.article = article
        translateResults = null
        translateMode = TranslateDisplayMode.Bilingual
        val html = withContext(Dispatchers.Default) { buildReaderHtml(article) }
        web.loadDataWithBaseURL(
            targetUrl + READER_SENTINEL,
            html,
            "text/html", "utf-8", null
        )
    }

    /** 进程内只读一次 assets/readability.js。 */
    suspend fun loadReadabilityJs(): String =
        readabilityRef.js ?: withContext(Dispatchers.IO) {
            context.assets.open("readability.js").bufferedReader().use { it.readText() }
        }.also { readabilityRef.js = it }

    /** 统一读取本地正文:优先 Room 永久存档(收藏/稍后读),回退 14 天磁盘缓存。 */
    suspend fun findLocalReaderArticle(targetUrl: String): ReaderArticle? =
        articleSnapshotRepo?.getReadyArticle(targetUrl) ?: readerCache.get(targetUrl)

    /** 将提取出的正文同步写入永久存档(若当前页属于收藏/稍后读;含重定向前的入口 URL)。 */
    suspend fun persistSnapshotIfReferenced(
        targetUrl: String,
        article: ReaderArticle,
        overwrite: Boolean = true
    ): Boolean = withContext(NonCancellable) {
        val repo = articleSnapshotRepo ?: return@withContext false
        val savedTarget = repo.saveReady(targetUrl, article, overwrite = overwrite)
        val savedEntry = if (!entryNavRef.navigatedAway &&
            entryUrl.isNotBlank() &&
            cleanShareUrl(entryUrl) != cleanShareUrl(targetUrl)
        ) {
            repo.saveReady(entryUrl, article, overwrite = overwrite)
        } else {
            false
        }
        savedTarget || savedEntry
    }

    /**
     * 在当前页静默提取阅读模式正文并存入永久存档(不切换当前浏览视图、无 UI 遮罩):
     * 供页内点收藏/加入稍后读,以及点开历史旧收藏/旧稍后读时按需补存调用。
     */
    suspend fun capturePageSnapshotSilently(targetUrl: String, overwrite: Boolean = true): Boolean {
        if (articleSnapshotRepo == null || targetUrl.isBlank()) return false
        if (readerActive &&
            currentReaderArticleRef.article != null &&
            cleanShareUrl(currentReaderArticleRef.url) == cleanShareUrl(targetUrl)
        ) {
            return persistSnapshotIfReferenced(targetUrl, currentReaderArticleRef.article!!, overwrite)
        }
        if (!overwrite) {
            val diskCached = readerCache.get(targetUrl)
            if (diskCached != null) {
                return persistSnapshotIfReferenced(targetUrl, diskCached, overwrite = false)
            }
        }
        val web = webViewRef.web ?: return false
        if (loading || loadError != null || currentUrl != targetUrl) return false
        val lib = runCatching { loadReadabilityJs() }.getOrNull() ?: return false
        val article = extractReaderArticle(web, lib) ?: return false
        if (currentUrl != targetUrl) return false
        withContext(NonCancellable) { readerCache.put(targetUrl, article) }
        return persistSnapshotIfReferenced(targetUrl, article, overwrite = overwrite)
    }

    // 主帧加载报错时检索本地是否已有阅读存档,驱动错误页「打开本地存档」主按钮
    LaunchedEffect(loadError, currentUrl, url) {
        if (loadError == null) {
            errorFallbackArticle = null
        } else {
            val primaryTarget = currentUrl.ifBlank { url }
            errorFallbackArticle = findLocalReaderArticle(primaryTarget)
                ?: if (url.isNotBlank() && url != primaryTarget) findLocalReaderArticle(url) else null
        }
    }

    /**
     * 进入阅读模式:优先读本地存档与磁盘正文缓存(秒开/断网可读);未命中则注入 Readability 提取并写回。
     * @param silent 自动触发时传 true —— 不显示全屏加载遮罩,提取失败静默留在原页不弹 Toast。
     */
    fun enterReaderMode(silent: Boolean = false) {
        val web = webViewRef.web ?: return
        if (readerLoading || autoReaderJobRef.running) return
        val targetUrl = currentUrl
        scope.launch {
            if (silent) {
                autoReaderJobRef.running = true
            } else {
                readerLoading = true
            }
            try {
                // 优先命中本地存档或正文缓存,跳过 Readability 注入
                val cached = findLocalReaderArticle(targetUrl)
                if (cached != null) {
                    if (silent && (readerActive || currentUrl != targetUrl)) return@launch
                    persistSnapshotIfReferenced(targetUrl, cached, overwrite = false)
                    loadReaderArticle(web, targetUrl, cached)
                    return@launch
                }
                val lib = loadReadabilityJs()
                val article = extractReaderArticle(web, lib)
                if (article == null) {
                    if (!silent) {
                        toast(context.getString(R.string.webview_toast_reader_extract_failed))
                    }
                    pendingTranslate = false
                    return@launch
                }
                // 自动触发期间若用户已跳去其他页面或已在阅读模式,放弃覆盖
                if (silent && (readerActive || currentUrl != targetUrl)) return@launch
                // 写回正文缓存与收藏/稍后读永久存档(IO 线程)
                readerCache.put(targetUrl, article)
                persistSnapshotIfReferenced(targetUrl, article, overwrite = true)
                loadReaderArticle(web, targetUrl, article)
            } finally {
                if (silent) {
                    autoReaderJobRef.running = false
                } else {
                    readerLoading = false
                }
            }
        }
    }

    // 命中「按域名自动阅读」且本地已有存档/正文缓存时,不等原网页网络完成即瞬开缓存正文
    LaunchedEffect(url, autoReaderHosts, webViewMounted) {
        if (!webViewMounted || readerActive || url.isBlank() || url in autoReaderHandledUrls) return@LaunchedEffect
        val host = normalizeReaderHost(url) ?: return@LaunchedEffect
        if (host !in autoReaderHosts) return@LaunchedEffect
        val cached = findLocalReaderArticle(url) ?: return@LaunchedEffect
        val web = webViewRef.web ?: return@LaunchedEffect
        if (!readerActive && currentUrl == url && url !in autoReaderHandledUrls) {
            autoReaderHandledUrls += url
            web.stopLoading()
            persistSnapshotIfReferenced(url, cached, overwrite = false)
            loadReaderArticle(web, url, cached)
        }
    }

    /** 退出阅读模式:阅读页是历史栈顶,goBack 直接回原页(还保留滚动位置)。 */
    fun exitReaderMode() {
        val web = webViewRef.web ?: return
        translateJobRef.job?.cancel()
        autoReaderJobRef.job?.cancel()
        pendingTranslate = false
        // 记录本次会话手动退出,防止回到原页后 onPageFinished 再次自动触发阅读模式
        if (currentUrl.isNotBlank()) autoReaderHandledUrls += currentUrl
        if (web.canGoBack()) web.goBack() else web.loadUrl(currentUrl)
    }

    /** 切换原位译文显示模式(双语 / 仅译文 / 原文)并立即同步到阅读页 DOM。 */
    fun switchTranslateMode(newMode: TranslateDisplayMode) {
        translateMode = newMode
        webViewRef.web?.let { setTranslationDisplayMode(it, newMode) }
    }

    /**
     * 切换 URL 或语言时同步缓存高亮状态,并取消旧页尚未完成的总结任务。
     */
    LaunchedEffect(currentUrl, aiConfig.summaryEnabled, summaryLang) {
        summaryJobRef.job?.cancel()
        summaryState = null
        hasSummaryCache = if (aiConfig.summaryEnabled && currentUrl.isNotBlank()) {
            summaryRepo.hasCached(currentUrl, summaryLang)
        } else {
            false
        }
    }

    /**
     * 静默提取当前页正文纯文本供 AI 总结使用(不切入阅读模式、不改写页面 DOM):
     * 1. 优先命中 [ReaderArticleCache](零 JS 开销);
     * 2. 阅读模式下直接读当前 DOM 文本;
     * 3. 普通页静默运行 Readability(成功顺手回写缓存),失败则兜底取 body.innerText。
     */
    suspend fun extractTextForSummary(targetUrl: String): String? {
        val cached = findLocalReaderArticle(targetUrl)
        if (cached != null) {
            return withContext(Dispatchers.Default) { stripHtmlToPlainText(cached.contentHtml) }
        }
        val web = webViewRef.web ?: return null
        if (readerActive) {
            return extractPagePlainText(web)
        }
        val lib = loadReadabilityJs()
        val article = extractReaderArticle(web, lib)
        if (article != null) {
            readerCache.put(targetUrl, article)
            persistSnapshotIfReferenced(targetUrl, article, overwrite = false)
            return withContext(Dispatchers.Default) { stripHtmlToPlainText(article.contentHtml) }
        }
        return extractPagePlainText(web)
    }

    /** 打开网页 AI 总结弹层:未配 AI 引导去设置;优先命中缓存,未命中或强制刷新时发起请求。 */
    fun openSummary(forceRefresh: Boolean = false) {
        if (!aiConfig.isSummaryReady) {
            showAiConfigDialog = true
            return
        }
        showSummarySheet = true
        if (!forceRefresh && summaryState is AiSummaryUiState.Success) return
        if (!forceRefresh && summaryState is AiSummaryUiState.Loading) return

        val targetUrl = currentUrl
        val targetTitle = pageTitle
        summaryJobRef.job?.cancel()
        summaryJobRef.job = scope.launch {
            if (!forceRefresh) {
                val cached = summaryRepo.getCached(targetUrl, summaryLang)
                if (cached != null) {
                    summaryState = AiSummaryUiState.Success(cached)
                    hasSummaryCache = true
                    return@launch
                }
            }
            val startedAtMs = System.currentTimeMillis()
            val summaryModel = aiConfig.effectiveSummaryModel
            val thinkingEnabled = aiConfig.summaryThinkingEnabled
            val reasoningEffort = if (thinkingEnabled) {
                aiConfig.summaryReasoningEffort.effectiveFor(aiConfig.provider).apiValue
            } else {
                null
            }
            summaryState = AiSummaryUiState.Loading(
                model = summaryModel,
                thinkingEnabled = thinkingEnabled,
                reasoningEffort = reasoningEffort,
                startedAtMs = startedAtMs
            )
            val text = extractTextForSummary(targetUrl)
            if (text.isNullOrBlank()) {
                summaryState = AiSummaryUiState.Error(
                    message = context.getString(R.string.webview_summary_extract_failed),
                    canRetry = true
                )
                return@launch
            }
            var lastUiPushMs = 0L
            var thinkingDurationMs: Long? = null
            var hadReasoning = false
            var hadVisibleContent = false
            var lastPushedReasoning = ""
            var lastPushedPartial = PartialArticleSummary()
            val result = summaryRepo.summarize(
                url = targetUrl,
                title = targetTitle,
                rawContent = text,
                lang = summaryLang,
                config = aiConfig,
                source = source,
                forceRefresh = forceRefresh,
                onStreamProgress = { reasoning, content ->
                    val now = System.currentTimeMillis()
                    val partial = if (content.isNotEmpty()) {
                        parseStreamingSummary(content)
                    } else {
                        PartialArticleSummary()
                    }
                    if (thinkingDurationMs == null && partial.hasVisibleContent && reasoning.isNotEmpty()) {
                        thinkingDurationMs = (now - startedAtMs).coerceAtLeast(100L)
                    }
                    val firstReasoning = !hadReasoning && reasoning.isNotEmpty()
                    val firstVisibleContent = !hadVisibleContent && partial.hasVisibleContent
                    val changed = reasoning != lastPushedReasoning || partial != lastPushedPartial
                    if (changed && (firstReasoning || firstVisibleContent || now - lastUiPushMs >= 110L)) {
                        lastUiPushMs = now
                        if (reasoning.isNotEmpty()) hadReasoning = true
                        if (partial.hasVisibleContent) hadVisibleContent = true
                        lastPushedReasoning = reasoning
                        lastPushedPartial = partial
                        val frozenThinkingMs = thinkingDurationMs
                        scope.launch {
                            val currentLoading = summaryState as? AiSummaryUiState.Loading
                            if (currentUrl == targetUrl && currentLoading?.startedAtMs == startedAtMs) {
                                summaryState = AiSummaryUiState.Loading(
                                    model = summaryModel,
                                    thinkingEnabled = thinkingEnabled,
                                    reasoningEffort = reasoningEffort,
                                    startedAtMs = startedAtMs,
                                    thinkingDurationMs = frozenThinkingMs,
                                    streamingReasoning = reasoning,
                                    partial = partial
                                )
                            }
                        }
                    }
                }
            )
            if (currentUrl != targetUrl) return@launch
            result
                .onSuccess { summary ->
                    summaryState = AiSummaryUiState.Success(summary)
                    hasSummaryCache = true
                }
                .onFailure { e ->
                    summaryState = if (e is ShortContentException) {
                        AiSummaryUiState.Error(
                            message = context.getString(R.string.webview_summary_too_short),
                            canRetry = false
                        )
                    } else {
                        AiSummaryUiState.Error(
                            message = e.toUiError(context).message,
                            canRetry = true
                        )
                    }
                }
        }
    }

    /** 启动或续译阅读页原位双语翻译；[continueRemaining]=true 时复用已有译文从截断点续译。 */
    fun runTranslate(continueRemaining: Boolean) {
        if (!aiConfig.isReady) {
            showAiConfigDialog = true
            return
        }
        if (translating) return
        val web = webViewRef.web ?: return
        translateJobRef.job = scope.launch {
            translating = true
            translateProgress = null
            if (!continueRemaining) {
                translateMode = TranslateDisplayMode.Bilingual
                translateRemainingBlocks = 0
            }
            try {
                val texts = extractBlockTexts(web)
                if (texts.isNullOrEmpty() || texts.all { it.isBlank() }) {
                    toast(context.getString(R.string.webview_toast_nothing_to_translate))
                    return@launch
                }
                val existing = if (continueRemaining) translateResults else null
                if (!continueRemaining) {
                    translateResults = List(texts.size) { null }
                }
                val runResult = translateReaderBlocksChunk(
                    repo = translationRepo,
                    config = aiConfig,
                    texts = texts,
                    existingResults = existing
                ) { partial, done, total ->
                    translateResults = partial
                    translateProgress = done to total
                    applyInlineTranslations(web, partial, translateMode)
                }
                if (runResult.results.none { it != null }) {
                    translateResults = null
                    translateRemainingBlocks = 0
                    toast(context.getString(R.string.translate_failed))
                } else {
                    translateResults = runResult.results
                    translateRemainingBlocks = runResult.remainingCount
                    applyInlineTranslations(web, runResult.results, translateMode)
                }
            } finally {
                translating = false
                translateProgress = null
            }
        }
    }

    /**
     * 原位双语翻译:抽块 → 逐批翻译 → 每批结果直接注入阅读页 DOM 对应段落下方,
     * 完整保留图片/代码块/表格与超链接。已有译文时循环切换双语/译文/原文三态。
     */
    fun startTranslate() {
        if (!aiConfig.isReady) {
            showAiConfigDialog = true
            return
        }
        if (translating) return
        val hasResult = translateResults?.any { it != null } == true
        if (hasResult) {
            switchTranslateMode(translateMode.next())
            return
        }
        runTranslate(continueRemaining = false)
    }

    /** 划词 AI 解释:流式调用 DeepSeek 结合当前段落解释选中术语/句子。 */
    fun startAiExplain(selected: String, paragraphContext: String) {
        if (!aiConfig.isReady) {
            showAiConfigDialog = true
            return
        }
        explainTarget = selected to paragraphContext
        explainState = AiExplainUiState.Streaming("")
        explainJobRef.job?.cancel()
        explainJobRef.job = scope.launch {
            val isEnglish = summaryLang == "en"
            val (sysPrompt, userPrompt) = buildExplainPrompts(
                selectedText = selected,
                paragraphContext = paragraphContext,
                pageTitle = pageTitle,
                isEnglish = isEnglish
            )
            val acc = StringBuilder()
            var lastPushMs = 0L
            val result = explainChatClient.chatStream(
                config = aiConfig,
                system = sysPrompt,
                user = userPrompt,
                temperature = 0.3,
                longOutput = false,
                thinking = AiChatClient.ThinkingOption.Disabled
            ) { contentDelta, _ ->
                if (contentDelta.isNotEmpty()) {
                    acc.append(contentDelta)
                    val now = System.currentTimeMillis()
                    if (now - lastPushMs >= 60L) {
                        lastPushMs = now
                        val snapshot = acc.toString()
                        scope.launch {
                            if (explainState is AiExplainUiState.Streaming) {
                                explainState = AiExplainUiState.Streaming(snapshot)
                            }
                        }
                    }
                }
            }
            result
                .onSuccess { chat ->
                    explainUsageStore.record(
                        model = aiConfig.model,
                        promptTokens = chat.promptTokens,
                        completionTokens = chat.completionTokens
                    )
                    explainState = AiExplainUiState.Success(chat.content)
                }
                .onFailure { e ->
                    explainState = AiExplainUiState.Error(e.toUiError(context).message)
                }
        }
    }

    /** 长按图片的「保存图片」:按 URL 形态分流到既有下载链路。 */
    fun savePressedImage(imageUrl: String) {
        when {
            imageUrl.startsWith("http", ignoreCase = true) -> handleDownload(
                context,
                DownloadParams(imageUrl, webViewRef.web?.settings?.userAgentString, null, null),
                storagePermissionLauncher
            ) { pendingDownload = it }
            imageUrl.startsWith("data:", ignoreCase = true) ->
                scope.launch { saveDataUrl(context, imageUrl) }
            imageUrl.startsWith("blob:", ignoreCase = true) ->
                webViewRef.web?.let { downloadBlob(it, context, imageUrl, null, null) }
                    ?: toast(context.getString(R.string.webview_toast_save_image_failed))
            else -> toast(context.getString(R.string.webview_toast_save_image_unsupported))
        }
    }

    // 顶栏域名副标题:让用户始终知道自己在哪个站
    val pageHost = remember(currentUrl) {
        runCatching { Uri.parse(currentUrl).host }.getOrNull().orEmpty()
    }

    // 星标收藏状态:跟随当前真实 URL(站内导航后 currentUrl 变化,星标随之切换)
    val favoriteEntity by remember(currentUrl) { favoritesRepo.observeByUrl(currentUrl) }
        .collectAsStateWithLifecycle(initialValue = null)
    val isFavorited = favoriteEntity != null
    var showFavoriteOrganizeSheet by remember { mutableStateOf(false) }
    // 稍后读状态:跟随当前 URL 并在未离开入口文章时兼容重定向前的 entryUrl 与追踪参数清洗
    val readLaterEntity by remember(currentUrl, entryUrl, navigatedAway, readLaterRepo) {
        val fallbackEntry = if (!navigatedAway) entryUrl else null
        readLaterRepo?.observeMatch(currentUrl, fallbackEntry) ?: kotlinx.coroutines.flow.flowOf(null)
    }.collectAsStateWithLifecycle(initialValue = null)
    val inReadLater = readLaterEntity != null
    readLaterInQueueRef.inQueue = inReadLater
    readLaterInQueueRef.url = readLaterEntity?.url.orEmpty()
    val haptics = rememberHaptics()
    val hasInlineTranslation = translateResults?.any { it != null } == true

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶栏固定占位(视频全屏时隐藏):避免遮挡网页顶部导航栏与标题,且 WebView 尺寸恒定不引发滚动抖动;
            // zIndex(1f) 确保顶栏在绘制阶段晚于下方 AndroidView(WebView),防止 WebView 首次 attach 硬件层盖住顶栏。
            if (fullscreenView == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .zIndex(1f)
                ) {
                    AppTopBar(
                    title = pageTitle.ifBlank { stringResource(R.string.common_loading) },
                    subtitle = pageHost.ifBlank { null },
                    titleFontSize = AppTopBarDefaults.secondaryTitleFontSize,
                    applyTopInset = true,
                    navigationIcon = { TopBarBackButton(onClick = onBack) },
                    actions = {
                        if (aiConfig.summaryEnabled) {
                            TopBarActionPill(
                                text = stringResource(R.string.webview_action_summary),
                                onClick = { openSummary(forceRefresh = false) },
                                style = if (hasSummaryCache) {
                                    TopBarActionStyle.PrimaryFilled
                                } else {
                                    TopBarActionStyle.Primary
                                },
                                modifier = Modifier.padding(end = 2.dp)
                            )
                        }
                        Box {
                            TopBarIconButton(
                                onClick = { menuExpanded = true },
                                icon = Icons.Outlined.MoreHoriz,
                                contentDescription = stringResource(R.string.tab_more)
                            )
                            AppDropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                if (webCanGoForward) {
                                    AppDropdownMenuItem(
                                        text = stringResource(R.string.webview_bar_forward),
                                        icon = Icons.AutoMirrored.Outlined.ArrowForward,
                                        onClick = {
                                            menuExpanded = false
                                            webViewRef.web?.goForward()
                                        }
                                    )
                                }
                                if (!readerActive) {
                                    AppDropdownMenuItem(
                                        text = stringResource(R.string.common_refresh),
                                        icon = Icons.Outlined.Refresh,
                                        onClick = {
                                            menuExpanded = false
                                            if (currentUrl.isNotBlank()) {
                                                manualRefreshUrls += currentUrl
                                            }
                                            scope.launch { readerCache.remove(currentUrl) }
                                            webViewRef.web?.reload()
                                        }
                                    )
                                }
                                if (webCanGoForward || !readerActive) {
                                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                                }
                                if (isFavorited) {
                                    AppDropdownMenuItem(
                                        text = stringResource(R.string.favorites_organize_title),
                                        icon = Icons.AutoMirrored.Outlined.Label,
                                        onClick = {
                                            menuExpanded = false
                                            showFavoriteOrganizeSheet = true
                                        }
                                    )
                                }
                                if (readLaterRepo != null) {
                                    AppDropdownMenuItem(
                                        text = stringResource(
                                            if (inReadLater) R.string.webview_menu_read_later_remove
                                            else R.string.webview_menu_read_later_add
                                        ),
                                        icon = Icons.Outlined.Schedule,
                                        highlighted = inReadLater,
                                        trailing = if (inReadLater) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            menuExpanded = false
                                            val targetUrl = currentUrl
                                            val matchedQueueUrl = readLaterEntity?.url
                                            scope.launch {
                                                val added = readLaterRepo.toggle(
                                                    url = targetUrl,
                                                    title = pageTitle.ifBlank { targetUrl },
                                                    source = source,
                                                    matchedUrl = matchedQueueUrl
                                                )
                                                toast(
                                                    context.getString(
                                                        if (added) R.string.webview_toast_read_later_added
                                                        else R.string.webview_toast_read_later_removed
                                                    )
                                                )
                                                if (added) {
                                                    pendingInPageCaptureUrls += targetUrl
                                                    if (!loading) {
                                                        val saved = capturePageSnapshotSilently(targetUrl, overwrite = false)
                                                        if (saved) pendingInPageCaptureUrls.remove(targetUrl)
                                                    }
                                                } else {
                                                    pendingInPageCaptureUrls.remove(targetUrl)
                                                }
                                            }
                                        }
                                    )
                                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                                }
                                val autoReaderHost = normalizeReaderHost(currentUrl)
                                if (settingsStore != null && autoReaderHost != null) {
                                    val autoEnabled = autoReaderHost in autoReaderHosts
                                    AppDropdownMenuItem(
                                        text = stringResource(
                                            if (autoEnabled) R.string.webview_menu_auto_reader_on
                                            else R.string.webview_menu_auto_reader_off
                                        ),
                                        icon = Icons.Outlined.AutoStories,
                                        highlighted = autoEnabled,
                                        trailing = if (autoEnabled) {
                                            {
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            menuExpanded = false
                                            scope.launch {
                                                val nowEnabled = settingsStore.toggleAutoReaderHost(autoReaderHost)
                                                toast(
                                                    context.getString(
                                                        if (nowEnabled) R.string.webview_toast_auto_reader_enabled
                                                        else R.string.webview_toast_auto_reader_disabled,
                                                        autoReaderHost
                                                    )
                                                )
                                                if (nowEnabled && !readerActive) {
                                                    enterReaderMode()
                                                }
                                            }
                                        }
                                    )
                                    HairlineDivider(startIndent = 14.dp, endIndent = 14.dp)
                                }
                                AppDropdownMenuItem(
                                    text = stringResource(R.string.webview_menu_copy_link),
                                    icon = Icons.Outlined.ContentCopy,
                                    onClick = {
                                        menuExpanded = false
                                        copyText(cleanShareUrl(currentUrl))
                                    }
                                )
                                AppDropdownMenuItem(
                                    text = stringResource(R.string.webview_menu_open_browser),
                                    icon = Icons.Outlined.OpenInBrowser,
                                    onClick = {
                                        menuExpanded = false
                                        openInBrowser(cleanShareUrl(currentUrl))
                                    }
                                )
                            }
                        }
                    }
                )
                }
            }

            // 内容层:从顶栏下缘铺到屏幕物理底缘,尺寸恒定;clipToBounds 限制 WebView/缩放不越界到顶栏
            val webSurfaceArgb = MaterialTheme.colorScheme.surface.toArgb()
            // 记录已应用到 WebView 的外观配置,避免加载进度/滚动重组时反复触发 update IPC
            val appliedVisualRef = remember {
                object {
                    var surfaceArgb: Int = webSurfaceArgb
                    var dark: Boolean = darkTheme
                    var scale: FontScale = fontScale
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
            ) {
                if (webViewMounted) {
                AndroidView(
                factory = { ctx ->
                    SelectionWebView(ctx.forWebView(darkTheme).also { themeContextRef.ctx = it }).apply {
                        webViewRef.web = this
                        setBackgroundColor(webSurfaceArgb)
                        configureWebSettings(darkTheme, fontScale)
                        appliedVisualRef.surfaceArgb = webSurfaceArgb
                        appliedVisualRef.dark = darkTheme
                        appliedVisualRef.scale = fontScale
                        onAiExplainSelected = { selected, paragraph ->
                            startAiExplain(selected, paragraph)
                        }
                        onQuoteCardSelected = { quote ->
                            shareQuote = quote
                            shareExcerpt = null
                            shareSiteName = null
                            showShareSheet = true
                            if (source.isNullOrBlank() || isExternalLinkSource(source)) {
                                webViewRef.web?.let { web ->
                                    scope.launch {
                                        shareSiteName = extractPageShareMeta(web).siteName
                                    }
                                }
                            }
                        }
                        onCopyQuoteSelected = { quote ->
                            copyToClipboard(context, formatQuoteText(quote, pageTitle, currentUrl))
                        }
                        // 滚动同步隐现顶栏与底栏:向下滚过顶栏高度后收起进入沉浸阅读,向上滚动或回顶滑回
                        setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
                            val dy = scrollY - oldScrollY
                            if (dy != 0) {
                                if ((scrollAccum > 0) != (dy > 0)) scrollAccum = 0
                                scrollAccum += dy
                                if (scrollY <= 8 && !chromeBarsVisible) {
                                    chromeBarsVisible = true
                                    scrollAccum = 0
                                } else if (scrollAccum > barsScrollThreshold &&
                                    scrollY > hideTopMinScrollPx &&
                                    chromeBarsVisible
                                ) {
                                    chromeBarsVisible = false
                                    scrollAccum = 0
                                } else if (scrollAccum < -barsScrollThreshold && !chromeBarsVisible) {
                                    chromeBarsVisible = true
                                    scrollAccum = 0
                                }
                            }
                            // 阅读进度(普通页与阅读模式均记录):仅在用户主动滑动后才记录与落库,
                            // 过滤加载期/布局重排/锚点复位触发的系统滚动
                            if (hasUserScrolled && currentUrl.isNotBlank()) {
                                if (resumeProgress != null) resumeProgress = null
                                val pct = computeReadingPercent(
                                    scrollOffset = verticalScrollOffset(),
                                    scrollRange = verticalScrollRange(),
                                    scrollExtent = verticalScrollExtent()
                                )
                                if (pct != readingPercent) {
                                    readingPercent = pct
                                    if (pct > 0) scrollPulseTick++
                                }
                                readingProgressRef.percent = pct
                                if (pct > readingProgressRef.maxPercent) readingProgressRef.maxPercent = pct
                                readingProgressRef.url = currentUrl
                                readingProgressRef.syncEntryUrl = !entryNavRef.navigatedAway
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                if (!request.isForMainFrame) return false
                                val uri = request.url
                                when (uri.scheme?.lowercase()) {
                                    "http", "https" -> {
                                        if (request.hasGesture()) {
                                            entryNavRef.navigatedAway = true
                                            navigatedAway = true
                                        }
                                        return false
                                    }
                                    "about", "data" -> return false
                                    "blob", "javascript" -> return true
                                }
                                handleExternalUri(view.context, uri)
                                return true
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                                loadError = null
                                autoReaderJobRef.job?.cancel()
                                snapshotJobRef.job?.cancel()
                                resumeScrollJobRef.job?.cancel()
                                // 新页面起始:顶/底栏复位为可见,阅读进度归零
                                chromeBarsVisible = true
                                readingPercent = 0
                                showReadingBadge = false
                                // 离开当前页(站内跳转/进出阅读模式):旧页进度先落库再清空,
                                // 防止归到新 URL 头上;重置用户滑动标记,恢复提示同时隐藏
                                flushReadingProgress()
                                (view as? SelectionWebView)?.resetUserScrollFlag()
                                resumeProgress = null
                                val isReader = url?.endsWith(READER_SENTINEL) == true
                                if (!isReader) {
                                    // 离开阅读页(点链接/回退/退出):清理翻译状态
                                    translateJobRef.job?.cancel()
                                    translating = false
                                    translateProgress = null
                                    translateResults = null
                                    translateRemainingBlocks = 0
                                    translateMode = TranslateDisplayMode.Bilingual
                                }
                                readerActive = isReader
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                // 阅读页 URL 带哨兵,剥掉后再用于分享/复制/历史
                                val finishedUrl = url?.removeSuffix(READER_SENTINEL)
                                val resolvedUrl = finishedUrl ?: currentUrl
                                currentUrl = resolvedUrl
                                loading = false
                                // 「翻译直达」接续:阅读页 DOM 就绪后自动开始原位翻译
                                if (readerActive && pendingTranslate) {
                                    pendingTranslate = false
                                    startTranslate()
                                }
                                webCanGoBack = view.canGoBack()
                                webCanGoForward = view.canGoForward()
                                // 注入图片灯箱点击监听(普通网页与阅读模式均生效,幂等防重绑)
                                injectImageLightboxScript(view)
                                // 回写真实标题到浏览历史/收藏/稍后读(过滤 URL 与占位标题,避免覆写已存好的标题)
                                if (resolvedUrl == entryUrl) entryNavRef.navigatedAway = false
                                val resolvedTitle = view.title?.trim()
                                if (loadError == null && WebTitleFilter.isUsableWebTitle(resolvedTitle, resolvedUrl)) {
                                    pageTitle = resolvedTitle!!
                                    onTitleResolved(resolvedUrl, resolvedTitle)
                                }
                                // 按域名自动进入阅读模式:每个 URL 本会话只自动尝试一次,静默降级不打扰
                                var willAutoEnterReader = false
                                if (!readerActive &&
                                    resolvedUrl.isNotBlank() &&
                                    resolvedUrl !in autoReaderHandledUrls
                                ) {
                                    val normalizedHost = normalizeReaderHost(resolvedUrl)
                                    if (normalizedHost != null && normalizedHost in currentAutoReaderHosts) {
                                        willAutoEnterReader = true
                                        autoReaderHandledUrls += resolvedUrl
                                        autoReaderJobRef.job?.cancel()
                                        autoReaderJobRef.job = scope.launch {
                                            delay(AUTO_READER_DELAY_MS)
                                            if (!readerActive && !loading && currentUrl == resolvedUrl) {
                                                enterReaderMode(silent = true)
                                            }
                                        }
                                    }
                                }
                                // 存量旧收藏 / 旧稍后读点开阅读时按需静默补存(以及加载中点收藏/手动刷新后的补提)
                                if (!readerActive && loadError == null && resolvedUrl.isNotBlank() && articleSnapshotRepo != null) {
                                    val hadPendingClick = pendingInPageCaptureUrls.remove(resolvedUrl) ||
                                        (!entryNavRef.navigatedAway && pendingInPageCaptureUrls.remove(entryUrl))
                                    val wasManualRefresh = manualRefreshUrls.remove(resolvedUrl)
                                    snapshotJobRef.job?.cancel()
                                    snapshotJobRef.job = scope.launch {
                                        val checkEntryToo = !entryNavRef.navigatedAway &&
                                            entryUrl.isNotBlank() &&
                                            cleanShareUrl(entryUrl) != cleanShareUrl(resolvedUrl)
                                        val needCapture = hadPendingClick ||
                                            articleSnapshotRepo.needsOnDemandCapture(resolvedUrl, forceRefresh = wasManualRefresh) ||
                                            (checkEntryToo && articleSnapshotRepo.needsOnDemandCapture(entryUrl, forceRefresh = wasManualRefresh))
                                        if (!needCapture) return@launch
                                        delay(ON_DEMAND_SNAPSHOT_DELAY_MS)
                                        if (!readerActive && !loading && loadError == null && currentUrl == resolvedUrl) {
                                            capturePageSnapshotSilently(
                                                targetUrl = resolvedUrl,
                                                overwrite = wasManualRefresh || hadPendingClick
                                            )
                                        }
                                    }
                                }
                                // 自动恢复上次阅读位置(兼容重定向回查入口 URL):
                                // 若即将自动切入阅读模式,则跳过原页、等阅读页就绪后再恢复;
                                // 若用户已先手动滑动,绝不抢夺滚动位置;自动滚动不标记 hasUserScrolled,
                                // 避免仅浏览一眼就退出时覆写原进度。
                                val resumeKey = "$resolvedUrl#$readerActive"
                                if (!willAutoEnterReader &&
                                    resolvedUrl.isNotBlank() &&
                                    resumeKey !in resumeAppliedUrls
                                ) {
                                    resumeScrollJobRef.job?.cancel()
                                    resumeScrollJobRef.job = scope.launch {
                                        val saved = browseHistoryRepo.progressOf(resolvedUrl).let { direct ->
                                            if (direct > 0 || entryNavRef.navigatedAway || resolvedUrl == entryUrl) direct
                                            else browseHistoryRepo.progressOf(entryUrl)
                                        }
                                        if (saved !in RESUME_PROGRESS_MIN..RESUME_PROGRESS_MAX) return@launch
                                        // 部分页面在 onPageFinished 首帧尚未排版完,最多轻等 3 帧
                                        repeat(RESUME_SCROLL_RETRY_COUNT) { attempt ->
                                            if (attempt > 0) delay(RESUME_SCROLL_RETRY_DELAY_MS)
                                            val web = webViewRef.web ?: return@launch
                                            if (web.hasUserScrolled || currentUrl != resolvedUrl) return@launch
                                            val maxScroll = web.maxVerticalScroll()
                                            if (maxScroll > 0) {
                                                resumeAppliedUrls += resumeKey
                                                web.scrollTo(0, computeResumeScrollY(saved, maxScroll))
                                                readingPercent = saved
                                                resumeProgress = saved
                                                return@launch
                                            }
                                        }
                                    }
                                }
                            }

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                    // 站内跳转/回退都会更新历史栈,同步「可回退/前进」状态
                                    webCanGoBack = view.canGoBack()
                                    webCanGoForward = view.canGoForward()
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    // 只报主帧错误:图片/接口等子资源失败不打扰
                                    if (request.isForMainFrame) {
                                        loadError = "(${error.errorCode}) ${error.description}"
                                        loading = false
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    errorResponse: WebResourceResponse
                                ) {
                                    // 主帧 HTTP 错误(404/500 等)同样进错误态
                                    if (request.isForMainFrame) {
                                        loadError = context.getString(R.string.webview_error_http, errorResponse.statusCode)
                                        loading = false
                                    }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                    loading = newProgress < 100
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    val targetUrl = view?.url?.removeSuffix(READER_SENTINEL) ?: currentUrl
                                    val candidate = title?.trim()
                                    if (loadError == null && WebTitleFilter.isUsableWebTitle(candidate, targetUrl)) {
                                        pageTitle = candidate!!
                                        // 部分站点在 onPageFinished 之前/之后才设标题,
                                        // 这里也回写一次,保证历史标题最终是真实标题
                                        onTitleResolved(targetUrl, candidate)
                                    }
                                }

                                // HTML5 视频全屏:把全屏 View 交给 Compose 覆盖层渲染
                                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                                    fullscreenCallbackRef.cb?.let { runCatching { it.onCustomViewHidden() } }
                                    fullscreenCallbackRef.cb = callback
                                    fullscreenView = view
                                }

                                override fun onHideCustomView() {
                                    fullscreenView = null
                                    fullscreenCallbackRef.cb?.let { runCatching { it.onCustomViewHidden() } }
                                    fullscreenCallbackRef.cb = null
                                }
                            }
                            // 长按:图片/链接弹操作菜单;文本保持系统默认(长按选择)
                            setOnLongClickListener {
                                val hit = hitTestResult
                                val extra = hit.extra
                                when {
                                    extra.isNullOrBlank() -> false
                                    hit.type == WebView.HitTestResult.IMAGE_TYPE ||
                                        hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                                        longPressTarget = LongPressTarget.Image(extra)
                                        true
                                    }
                                    hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                                        longPressTarget = LongPressTarget.Link(extra)
                                        true
                                    }
                                    else -> false
                                }
                            }
                            // 网页发起的下载处理。
                            //  - blob: URL:DownloadManager 不认 —— 注入 JS 把 blob 读成 base64,
                            //    经 BlobSaver 接口回传后解码写入文件(网页用 JS 合成图片"保存"时即此路径)。
                            //  - http(s):走 DownloadManager。
                            //  - data:(base64):canvas 导出图片的常见形态,解码后同 blob 写文件。
                            //  - 其它:直接提示无法下载,不再崩溃。
                            addJavascriptInterface(
                                BlobSaver(context) { name, mime, data ->
                                    scope.launch { saveBlob(context, name, mime, data) }
                                },
                                "AndroidBlobSaver"
                            )
                            addJavascriptInterface(
                                ImageLightboxBridge { state -> lightboxState = state },
                                IMAGE_LIGHTBOX_JS_NAME
                            )
                            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimetype, _ ->
                                when {
                                    downloadUrl.startsWith("blob:", ignoreCase = true) ->
                                        downloadBlob(this, context, downloadUrl, contentDisposition, mimetype)

                                    downloadUrl.startsWith("http", ignoreCase = true) -> {
                                        val params = DownloadParams(
                                            url = downloadUrl,
                                            userAgent = userAgent,
                                            contentDisposition = contentDisposition,
                                            mimetype = mimetype
                                        )
                                        handleDownload(context, params, storagePermissionLauncher) {
                                            pendingDownload = it
                                        }
                                    }

                                    downloadUrl.startsWith("data:", ignoreCase = true) ->
                                        scope.launch { saveDataUrl(context, downloadUrl) }

                                    else -> {
                                        UiToasts.show(context.getString(R.string.webview_toast_download_unsupported))
                                    }
                                }
                            }
                            loadUrl(url)
                        }
                    },
                    update = { web ->
                        // 运行时切换主题/字号档位:仅在值真正变化时生效,避免每次进度/滚动重组重复 IPC
                        if (appliedVisualRef.surfaceArgb != webSurfaceArgb) {
                            web.setBackgroundColor(webSurfaceArgb)
                            appliedVisualRef.surfaceArgb = webSurfaceArgb
                        }
                        if (appliedVisualRef.dark != darkTheme) {
                            themeContextRef.ctx?.setTheme(webThemeOverlayRes(darkTheme))
                            applyDarkTheme(web.settings, darkTheme)
                            appliedVisualRef.dark = darkTheme
                        }
                        if (appliedVisualRef.scale != fontScale) {
                            web.settings.textZoom = (fontScale.scale * 100).roundToInt()
                            appliedVisualRef.scale = fontScale
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        // 预测返回手势的跟手缩放(值只在 draw 阶段读取)
                        .graphicsLayer {
                            scaleX = webBackScale.value
                            scaleY = webBackScale.value
                        }
                )
                }

                // 主帧加载失败:错误态覆盖(挡住 WebView 自带的错误页);若本地已有阅读模式存档,主按钮改为「打开本地存档」
                loadError?.let { err ->
                    val savedCopy = errorFallbackArticle
                    if (savedCopy != null) {
                        ErrorState(
                            message = "$err\n${stringResource(R.string.webview_error_saved_copy_hint)}",
                            onRetry = { retryLoad() },
                            title = stringResource(R.string.webview_error_title),
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                            primaryActionLabel = stringResource(R.string.webview_action_open_saved_copy),
                            onPrimaryAction = {
                                val web = webViewRef.web
                                if (web != null) {
                                    val target = currentUrl.ifBlank { url }
                                    loadError = null
                                    scope.launch { loadReaderArticle(web, target, savedCopy) }
                                }
                            },
                            secondaryActionLabel = stringResource(R.string.common_retry),
                            onSecondaryAction = { retryLoad() },
                            tertiaryActionLabel = stringResource(R.string.webview_menu_open_browser),
                            onTertiaryAction = { openInBrowser(cleanShareUrl(currentUrl.ifBlank { url })) }
                        )
                    } else {
                        ErrorState(
                            message = err,
                            onRetry = { retryLoad() },
                            title = stringResource(R.string.webview_error_title),
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                            secondaryActionLabel = stringResource(R.string.webview_menu_open_browser),
                            onSecondaryAction = { openInBrowser(cleanShareUrl(currentUrl)) }
                        )
                    }
                }

                // 正在提取正文(Readability 注入通常 <1s):半透明遮罩居中 loading,防穿透误触
                if (readerLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = com.peng.ainewshub.ui.theme.AppAlpha.barOverlay))
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                    ) {
                        LoadingState()
                    }
                }
                // 顶部进度细线(仅页面加载与整页翻译):悬浮在内容区最上缘,不占垂直高度
                if (fullscreenView == null) {
                    val trProgressFraction = translateProgress
                        ?.takeIf { it.second > 0 }
                        ?.let { it.first.toFloat() / it.second }
                    val barVisible = loading || translating
                    val barFraction = if (loading) {
                        progress / 100f
                    } else {
                        trProgressFraction ?: 0.12f
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                    ) {
                        TopProgressBar(
                            visible = barVisible,
                            progress = { barFraction.coerceIn(0f, 1f) }
                        )
                    }
                }
                // 沉浸阅读百分比角标:仅在顶/底栏收起且用户滚动期间短暂浮现,停滚后淡出
                LaunchedEffect(scrollPulseTick) {
                    if (scrollPulseTick <= 0) return@LaunchedEffect
                    showReadingBadge = true
                    delay(READING_BADGE_DISMISS_MS)
                    showReadingBadge = false
                }
                if (fullscreenView == null) {
                    val readingBadgeVisible = showReadingBadge &&
                        !loading &&
                        !chromeBarsVisible &&
                        readingPercent > 0 &&
                        resumeProgress == null
                    ReadingProgressBadge(
                        visible = readingBadgeVisible,
                        percent = readingPercent,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 12.dp, end = 14.dp)
                    )
                }
            }
        }

        // 自动恢复轻提示:3.5 秒无操作或用户手动滑动即自动消失;视频全屏时隐藏
        LaunchedEffect(resumeProgress) {
            if (resumeProgress != null) {
                delay(RESUME_HINT_DISMISS_MS)
                resumeProgress = null
            }
        }
        if (fullscreenView == null) {
            AnimatedVisibility(
                visible = resumeProgress != null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // 消费导航栏 inset 后再抬高 64dp 避开悬浮底栏(兼容三键导航)
                    .navigationBarsPadding()
                    .padding(bottom = 64.dp),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        // inverse 系在浅色/深色网页内容上都足够醒目,不依赖主题
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .clickable {
                            val web = webViewRef.web
                            resumeProgress = null
                            if (web != null) {
                                web.markUserScrolled()
                                web.scrollTo(0, 0)
                                readingPercent = 0
                                if (currentUrl.isNotBlank()) {
                                    readingProgressRef.percent = 0
                                    readingProgressRef.url = currentUrl
                                    readingProgressRef.syncEntryUrl = !entryNavRef.navigatedAway
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.webview_resume_reading, resumeProgress ?: 0),
                        style = AppText.bodySmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface
                    )
                    Text(
                        text = stringResource(R.string.webview_resume_back_to_top),
                        style = AppText.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.inversePrimary
                    )
                }
            }
        }

        // 原位双语悬浮控制条:翻译中常驻,完成后随工具栏显隐(不遮挡正文阅读)
        if (fullscreenView == null) {
            val showInlineBar = readerActive &&
                (translating || (hasInlineTranslation && chromeBarsVisible)) &&
                resumeProgress == null
            AnimatedVisibility(
                visible = showInlineBar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (chromeBarsVisible) 60.dp else 16.dp),
                enter = fadeIn(tween(Motion.SHORT)),
                exit = fadeOut(tween(Motion.SHORT))
            ) {
                InlineTranslateBar(
                    translating = translating,
                    progress = translateProgress,
                    mode = translateMode,
                    hasTranslatedContent = hasInlineTranslation,
                    remainingBlocks = translateRemainingBlocks,
                    onContinueTranslate = if (translateRemainingBlocks > 0) {
                        { runTranslate(continueRemaining = true) }
                    } else null,
                    onSelectMode = { switchTranslateMode(it) },
                    onCopyTranslated = {
                        val text = joinTranslatedText(translateResults)
                        if (text.isNotEmpty()) {
                            copyToClipboard(context, text)
                        }
                    },
                    onCancel = { translateJobRef.job?.cancel() }
                )
            }
        }

        // 底部工具栏:悬浮在 WebView 之上(网页布局高度固定,栏隐现不触发网页重排)。
        // 精简为 5 项高频操作:后退 / 阅读模式 / 翻译三态 / 收藏 / 分享。
        if (fullscreenView == null) {
            AnimatedVisibility(
                visible = chromeBarsVisible,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(initialOffsetY = { it }),
                exit = slideOutVertically(targetOffsetY = { it })
            ) {
                WebBottomBar(
                    canGoBack = webCanGoBack,
                    readerActive = readerActive,
                    readerLoading = readerLoading,
                    translateEnabled = aiConfig.translateEnabled,
                    translating = translating,
                    hasInlineTranslation = hasInlineTranslation,
                    translateMode = translateMode,
                    isFavorited = isFavorited,
                    onBack = { webViewRef.web?.goBack() },
                    onToggleReader = { if (readerActive) exitReaderMode() else enterReaderMode() },
                    // 翻译直达:先校验 AI 配置就绪,再按需进阅读模式接续原位翻译;已有译文则循环切三态
                    onTranslate = {
                        if (!aiConfig.isReady) {
                            showAiConfigDialog = true
                        } else if (!readerActive) {
                            pendingTranslate = true
                            enterReaderMode()
                        } else {
                            startTranslate()
                        }
                    },
                    onToggleFavorite = {
                        haptics.tick()
                        val targetUrl = currentUrl
                        scope.launch {
                            val favorited = favoritesRepo.toggle(targetUrl, pageTitle, source)
                            if (favorited) {
                                UiToasts.show(
                                    context.getString(R.string.webview_toast_favorited),
                                    context.getString(R.string.favorites_organize_action)
                                ) {
                                    showFavoriteOrganizeSheet = true
                                }
                                pendingInPageCaptureUrls += targetUrl
                                if (!loading) {
                                    val saved = capturePageSnapshotSilently(targetUrl, overwrite = false)
                                    if (saved) pendingInPageCaptureUrls.remove(targetUrl)
                                }
                            } else {
                                pendingInPageCaptureUrls.remove(targetUrl)
                                toast(context.getString(R.string.webview_toast_unfavorited))
                            }
                        }
                    },
                    onShare = {
                        shareQuote = null
                        shareExcerpt = null
                        shareSiteName = null
                        showShareSheet = true
                        webViewRef.web?.let { web ->
                            scope.launch {
                                val meta = extractPageShareMeta(web)
                                shareExcerpt = meta.excerpt
                                shareSiteName = meta.siteName
                            }
                        }
                    }
                )
            }
        }

        // 图片灯箱全屏覆盖层:点击正文大图呼出,支持双指缩放、左右切图、保存与分享
        lightboxState?.let { state ->
            ImageLightboxOverlay(
                state = state,
                refererUrl = currentUrl,
                onSaveImage = { imgUrl -> savePressedImage(imgUrl) },
                onShareImage = { imgUrl -> shareText(context, pageTitle, imgUrl) },
                onDismiss = { lightboxState = null }
            )
        }

        // HTML5 视频全屏覆盖层:盖住顶栏与 WebView,黑底(视频功能色,与主题无关)
        fullscreenView?.let { fv ->
            AndroidView(
                factory = { fv },
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            )
        }
    }

    // 长按图片/链接的动作弹层:底部弹层(ModalBottomSheet)就地操作,
    // 替代原居中 AlertDialog —— 拇指可达,且与全 App 弹层语言一致;
    // 动作在分享/复制/浏览器打开之外,图片另有保存与复制图片地址
    longPressTarget?.let { target ->
        AppBottomSheet(
            onDismissRequest = { longPressTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 20.dp)
            ) {
                Text(
                    text = stringResource(
                        if (target is LongPressTarget.Image) R.string.webview_dialog_image
                        else R.string.webview_dialog_link
                    ),
                    style = AppText.titleSection
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = target.url,
                    style = AppText.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (target is LongPressTarget.Image) {
                    SheetAction(stringResource(R.string.webview_action_save_image)) {
                        longPressTarget = null
                        savePressedImage(target.url)
                    }
                    SheetAction(stringResource(R.string.webview_action_copy_image_url)) {
                        longPressTarget = null
                        copyText(target.url)
                    }
                } else {
                    SheetAction(stringResource(R.string.webview_menu_copy_link)) {
                        longPressTarget = null
                        copyText(target.url)
                    }
                    SheetAction(stringResource(R.string.webview_menu_open_browser)) {
                        longPressTarget = null
                        openInBrowser(target.url)
                    }
                }
                // 分享:图片分享地址(下载图片本体不在本动作范围),链接直接分享 URL
                SheetAction(stringResource(R.string.common_share)) {
                    longPressTarget = null
                    shareText(context, target.url, target.url)
                }
            }
        }
    }

    // 分享底部弹层:文章卡片 / 划词金句卡片 / AI 总结卡片预览与导出
    if (showShareSheet) {
        ShareSheet(
            title = pageTitle,
            url = currentUrl,
            source = source,
            siteName = shareSiteName,
            excerpt = shareExcerpt,
            initialDarkCard = darkTheme,
            onDismiss = {
                showShareSheet = false
                shareQuote = null
                shareSummary = null
                shareSiteName = null
            },
            quote = shareQuote,
            summary = shareSummary
        )
    }

    // AI 网页总结底部弹层
    val activeSummaryState = summaryState
    if (showSummarySheet && activeSummaryState != null) {
        AiSummarySheet(
            title = pageTitle,
            host = pageHost,
            state = activeSummaryState,
            onDismiss = { showSummarySheet = false },
            onRegenerate = { openSummary(forceRefresh = true) },
            onCopy = { summary ->
                val text = formatSummaryForCopy(
                    title = pageTitle,
                    url = currentUrl,
                    summary = summary,
                    isEnglish = summaryLang == "en"
                )
                if (text.isNotEmpty()) {
                    copyText(text)
                }
            },
            onShareCard = { summary ->
                showSummarySheet = false
                shareQuote = null
                shareExcerpt = null
                shareSiteName = null
                shareSummary = summary
                showShareSheet = true
                if (source.isNullOrBlank() || isExternalLinkSource(source)) {
                    webViewRef.web?.let { web ->
                        scope.launch {
                            shareSiteName = extractPageShareMeta(web).siteName
                        }
                    }
                }
            },
            onCancelLoading = {
                summaryJobRef.job?.cancel()
                summaryState = null
                showSummarySheet = false
            }
        )
    }

    // 划词 AI 解释底部弹层
    val activeExplainTarget = explainTarget
    val activeExplainState = explainState
    if (activeExplainTarget != null && activeExplainState != null) {
        AiExplainSheet(
            selectedText = activeExplainTarget.first,
            state = activeExplainState,
            onDismiss = {
                explainJobRef.job?.cancel()
                explainTarget = null
                explainState = null
            },
            onRetry = { startAiExplain(activeExplainTarget.first, activeExplainTarget.second) },
            onCopy = { text ->
                copyToClipboard(context, text)
                toast(context.getString(R.string.webview_explain_copied))
            },
            onCancel = {
                explainJobRef.job?.cancel()
                explainTarget = null
                explainState = null
            }
        )
    }

    // 翻译/总结需要可用的 AI 服务配置:未配置时引导去设置页
    if (showAiConfigDialog) {
        AppDialog(
            onDismissRequest = { showAiConfigDialog = false },
            title = stringResource(R.string.webview_ai_config_title),
            confirmText = stringResource(R.string.common_go_settings),
            onConfirm = {
                showAiConfigDialog = false
                onOpenSettings()
            },
            dismissText = stringResource(R.string.common_cancel),
            onDismiss = { showAiConfigDialog = false }
        ) {
            Text(
                text = stringResource(R.string.webview_ai_config_message),
                style = AppText.body,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showFavoriteOrganizeSheet) {
        FavoriteOrganizeSheet(
            url = currentUrl,
            fallbackTitle = pageTitle.ifBlank { currentUrl },
            repo = favoritesRepo,
            onDismiss = { showFavoriteOrganizeSheet = false }
        )
    }
}

/** 长按弹层动作行:通栏文字按钮(左对齐),与诊断弹层按钮同语言。 */
@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = AppText.body,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/** 长按命中目标。url 为图片地址(IMAGE/SRC_IMAGE_ANCHOR)或链接地址(SRC_ANCHOR)。 */
private sealed interface LongPressTarget {
    val url: String

    data class Image(override val url: String) : LongPressTarget
    data class Link(override val url: String) : LongPressTarget
}

/** 兜底从当前 WebView DOM 读取纯文本(用于阅读模式或 Readability 提取失败的非文章页)。 */
private suspend fun extractPagePlainText(web: WebView): String? =
    suspendCancellableCoroutine { cont ->
        val js = "(function(){var a=document.querySelector('article');" +
            "return (a&&a.innerText&&a.innerText.trim().length>=150)?a.innerText:(document.body?document.body.innerText:'');})();"
        web.evaluateJavascript(js) { raw ->
            if (!cont.isActive) return@evaluateJavascript
            val decoded = if (raw.isNullOrBlank() || raw == "null") {
                null
            } else {
                runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
            }
            cont.resume(decoded?.trim()?.takeIf { it.isNotEmpty() })
        }
    }

// ===== 阅读进度(「继续上次阅读」)常量与纯计算 =====
// 到达底端阈值:≥ 98% 统一归为 100%,避免滑到底部因 1–2px 误差卡在 98%/99%
internal const val READING_COMPLETE_THRESHOLD = 98
// 提示区间:太浅不值得恢复(<8),读完了不提示(>92)
private const val RESUME_PROGRESS_MIN = 8
private const val RESUME_PROGRESS_MAX = 92
// 自动恢复轻提示自动消失时长(毫秒)
private const val RESUME_HINT_DISMISS_MS = 3_500L
private const val READING_BADGE_DISMISS_MS = 1_200L
// onPageFinished 首帧尚未排版完时的轻等重试次数与间隔
private const val RESUME_SCROLL_RETRY_COUNT = 3
private const val RESUME_SCROLL_RETRY_DELAY_MS = 150L
// 按域名自动进入阅读模式前的短暂等待(给 SPA/动态博客留出首屏挂载窗口)
private const val AUTO_READER_DELAY_MS = 300L
// 已收藏/稍后读文章点开按需补存阅读存档前的静默延迟(晚于 AUTO_READER_DELAY_MS,避免抢首帧与重复提取)
private const val ON_DEMAND_SNAPSHOT_DELAY_MS = 600L

/**
 * 滚动位置 → 0–100 精确百分比。
 *
 * 基于 Chromium 真实垂直滚动指标(已计入 viewport 与真实缩放):
 *  - 不可滚动或位于顶部返回 0;
 *  - 四舍五入减少整数截断误差;
 *  - 到达底端(≥ [READING_COMPLETE_THRESHOLD])归为 100。
 */
internal fun computeReadingPercent(
    scrollOffset: Int,
    scrollRange: Int,
    scrollExtent: Int
): Int {
    val maxScroll = scrollRange - scrollExtent
    if (maxScroll <= 0 || scrollOffset <= 0) return 0
    if (scrollOffset >= maxScroll) return 100
    val pct = (scrollOffset.toFloat() * 100f / maxScroll).roundToInt().coerceIn(0, 100)
    return if (pct >= READING_COMPLETE_THRESHOLD) 100 else pct
}

/** 恢复阅读进度时的目标 scrollY(与 [computeReadingPercent] 共用同一 maxScroll 口径)。 */
internal fun computeResumeScrollY(percent: Int, maxScroll: Int): Int {
    if (maxScroll <= 0 || percent <= 0) return 0
    return (percent.coerceIn(0, 100) * maxScroll / 100f).roundToInt().coerceIn(0, maxScroll)
}
