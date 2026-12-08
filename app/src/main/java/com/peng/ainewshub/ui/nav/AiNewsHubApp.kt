package com.peng.ainewshub.ui.nav

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.peng.ainewshub.R
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiConfigStore
import com.peng.ainewshub.data.prefs.AiUsageStore
import com.peng.ainewshub.data.db.AppDatabase
import com.peng.ainewshub.data.repo.ArticleSnapshotRepository
import com.peng.ainewshub.data.repo.ArticleSummaryRepository
import com.peng.ainewshub.data.repo.BrowseHistoryRepository
import com.peng.ainewshub.data.repo.FavoritesRepository
import com.peng.ainewshub.data.repo.ReadLaterRepository
import com.peng.ainewshub.data.source.ArchiveHttpClient
import com.peng.ainewshub.ui.anim.LocalAnimatedVisibilityScope
import com.peng.ainewshub.ui.anim.LocalSharedTransitionScope
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.anim.pageTransition
import com.peng.ainewshub.ui.anim.predictivePopTransition
import com.peng.ainewshub.ui.components.FeedItemQuickActionSheet
import com.peng.ainewshub.ui.components.FeedQuickActionItem
import com.peng.ainewshub.ui.components.LocalFeedQuickAction
import com.peng.ainewshub.ui.components.NoticePillHost
import com.peng.ainewshub.ui.components.copyToClipboard
import com.peng.ainewshub.ui.components.rememberHaptics
import com.peng.ainewshub.ui.components.rememberNoticePillState
import com.peng.ainewshub.data.prefs.AppLanguage
import com.peng.ainewshub.ui.i18n.AppLocale
import com.peng.ainewshub.ui.RefreshNotices
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.theme.AiNewsHubTheme
import com.peng.ainewshub.ui.webview.OffscreenReaderExtractor
import com.peng.ainewshub.ui.webview.WebViewWarmup
import com.peng.ainewshub.ui.webview.cleanShareUrl
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.peng.ainewshub.data.prefs.FontScale
import com.peng.ainewshub.data.prefs.SettingsStore
import com.peng.ainewshub.data.prefs.ThemeMode

/** 浅色系统栏 scrim(与 AndroidX enableEdgeToEdge 默认值一致)。ARGB 32 位带符号整数。 */

/** 深色系统栏 scrim(与 AndroidX enableEdgeToEdge 默认值一致)。ARGB 32 位带符号整数。 */
private val DARK_SCRIM = 0x801B1B1B.toInt()

/** 「已是最新批次」轻提示自动消失时长:一眼即过的确认型信息,比原 Snackbar Short(4s)更短促。 */
private const val BATCH_NOTICE_DURATION_MS = 2_500L

/** 带动作的轻提示(撤销等)自动消失时长:给用户留出看清并点动作的反应时间。 */
private const val ACTION_NOTICE_DURATION_MS = 6_000L

/** 离线兜底提示自动消失时长:状态类信息需多留几秒读完整句,但仍短于原 Snackbar Long(10s)。 */
private const val OFFLINE_NOTICE_DURATION_MS = 5_000L

/** 离线提示的 tag:恢复在线时据此识别并提前淡出当前离线胶囊。 */
private const val OFFLINE_NOTICE_TAG = "offline"

/**
 * App 顶层路由 —— 单根页 + 单栈导航。
 *
 * 模型(详见 [AppNavState]):
 *  - 唯一根页「今天」(报头左耳「周刊」、右耳「更多」;右下角浮动块 = 搜索 + 回顶)
 *  - pages: 一条二级页栈(栈空 = 处于根)
 *
 * 行为:
 *  - 进二级页:push 到栈(前进方向)
 *  - 返回:pop 栈顶;栈空时交系统默认退出 App
 *  - 二级页整屏替换根容器,结构上不含任何常驻导航件(2026-11-29 去底栏)
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun AiNewsHubApp(
    /** 「直达 AI 服务」(系统选中翻译「去设置」入口)。 */
    openAiServiceOnLaunch: Boolean = false,
    onAiServiceConsumed: () -> Unit = {},
    /** 桌面快捷方式直达目标页(稍后读 / 收藏 / AI 总结):非 null 时清空旧栈直达并消费。 */
    pendingShortcutPage: Page? = null,
    onShortcutPageConsumed: () -> Unit = {},
    /** 外部链接分享待确认请求(`ACTION_SEND` + `text/plain`):非 null 时弹确认框,操作或取消后清空。 */
    pendingSharedLink: SharedLink? = null,
    onPendingSharedLinkDismissed: () -> Unit = {},
    /** 窗口获焦计数：设置页开启「自动检测剪贴板链接」时触发前台检测。 */
    windowFocusTick: Int = 0
) {
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    // 偏好存储(进程级单例):显示偏好(主题/字体) + AI 服务配置,均基于 DataStore 持久化。
    val settingsStore = remember { SettingsStore(appContext) }
    val configStore = remember { AiConfigStore(appContext) }
    // AI 用量统计(与 AiConfigStore 同一 DataStore):设置页「用量与费用」区块数据源。
    val usageStore = remember { AiUsageStore(appContext) }

    // 浏览历史仓库(进程级单例):基于 Room,记录所有通过 openUrl 打开的网页。
    val browseHistoryRepo = remember {
        BrowseHistoryRepository(AppDatabase.get(appContext).browseHistoryDao())
    }
    // 阅读模式正文存档仓库(进程级单例):承载收藏与稍后读的防删正文快照,无引用时自动清理。
    val articleSnapshotRepo = remember {
        val db = AppDatabase.get(appContext)
        val extractor = OffscreenReaderExtractor(appContext)
        ArticleSnapshotRepository(
            snapshotDao = db.articleSnapshotDao(),
            favoriteDao = db.favoriteDao(),
            readLaterDao = db.readLaterDao(),
            extractor = extractor::extract,
            onTitleResolved = { u, extractedTitle ->
                val rl = db.readLaterDao().get(u)
                if (rl != null && (rl.title.isBlank() || rl.title == u)) {
                    db.readLaterDao().updateTitle(u, extractedTitle)
                }
                val fav = db.favoriteDao().get(u)
                if (fav != null && (fav.title.isBlank() || fav.title == u)) {
                    db.favoriteDao().updateTitle(u, extractedTitle)
                }
            },
            onVacuum = db::vacuum
        )
    }
    // 收藏仓库(进程级单例):同一 Room 库,WebView 顶栏星标读写。
    val favoritesRepo = remember {
        FavoritesRepository(AppDatabase.get(appContext).favoriteDao(), articleSnapshotRepo)
    }
    // 稍后读仓库(进程级单例):待读队列（外部分享链接 + WebView 更多菜单加入）。
    val readLaterRepo = remember {
        ReadLaterRepository(AppDatabase.get(appContext).readLaterDao(), articleSnapshotRepo)
    }
    // AI 总结仓库(进程级单例):持久化于 Room article_summaries 表。
    val articleSummaryRepo = remember {
        ArticleSummaryRepository(appContext, AppDatabase.get(appContext).articleSummaryDao())
    }

    // 主题模式 + 字号档位:订阅持久化 Flow。Flow 首帧前用默认值(System),
    // 读到持久化值后自动切换。设置页改值时写入 store,Flow 回推新值刷新。
    val displayPrefs by settingsStore.prefsFlow.collectAsStateWithLifecycle(
        initialValue = SettingsStore.DisplayPrefs()
    )
    val themeMode = displayPrefs.themeMode
    val fontScale = displayPrefs.fontScale
    // AI 服务全局配置:除设置页外,WebView 整页翻译也读取(开关/就绪态判定)
    val aiConfig by configStore.configFlow.collectAsStateWithLifecycle(
        initialValue = AiConfig()
    )
    val onSelectTheme: (ThemeMode) -> Unit = { scope.launch { settingsStore.updateTheme(it) } }
    val onSelectFontScale: (FontScale) -> Unit = { scope.launch { settingsStore.updateFontScale(it) } }
    // 应用内语言:持久化 + 重建 Activity 生效。
    // recreate 会销毁组合并取消 rememberCoroutineScope,故 select 包 NonCancellable ——
    // 否则 DataStore 写入大概率被中途取消,语言切换丢失
    val activity = LocalContext.current as? Activity
    val onSelectLanguage: (AppLanguage) -> Unit = { lang ->
        scope.launch {
            withContext(NonCancellable) {
                activity?.let { AppLocale.select(it, settingsStore, lang) }
            }
        }
    }

    // 缓存占用统计与清理:状态已下沉到 SettingsScreen —— 全 cacheDir 递归 walk 是
    // 重活,随冷启动白做(多数用户根本不进设置页),改为首次进入设置页时才计算。

    val darkTheme = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    // 系统栏(状态栏/导航栏)外观跟随 App 实际暗色态(用户 ThemeMode 或系统暗色),
    // 而非 enableEdgeToEdge() 默认依据的系统 uiMode —— 否则用户强制浅色 / 深色时,
    // scrim 色与图标明暗会与界面背景错配(深色 App 配深色状态栏图标)。key 驱动,
    // darkTheme 变化时重发。三点(实测 API 35 定制):
    //  - scrim 透明:状态栏区域直接透出内容底色,半透明 scrim 在 35+ 被忽略且
    //    叠加观感脏;
    //  - 显式 setDecorFitsSystemWindows(false):Activity.recreate()(应用内切语言)
    //    后窗口会回退非 edge-to-edge,状态栏露出底色白条;
    //  - 直写图标明暗:enableEdgeToEdge 的样式设置经其内部 insetsController 路径,
    //    在部分窗口状态下不落盘;直写一遍覆盖兜底。
    val systemBarsHost = LocalContext.current as ComponentActivity
    DisposableEffect(darkTheme) {
        WindowCompat.setDecorFitsSystemWindows(systemBarsHost.window, false)
        // API 35 强制 edge-to-edge 下 setDecorFitsSystemWindows 是空操作,但
        // Activity.recreate()(应用内切语言)后框架的内容 inset 应用器仍会把
        // 系统栏 padding 加回 android:id/content(机制:窗口 relaunch 复用期间
        // sDefaultContentInsetsApplier 生效)→ 内容退到状态栏之下,状态栏区域透出
        // windowBackground(按系统明暗解析,与 App 主题可错配,深色 App 配奶油底)。
        // 解法:decor 上设 legacy 布局标志 —— 该应用器开头就检查
        // SYSTEM_UI_LAYOUT_FLAGS,非零即不加 padding(deprecated 但 API 35 仍生效,
        // 正是强制 edge-to-edge 之前的老式全屏方案);再重派 insets 触发重算。
        @Suppress("DEPRECATION")
        systemBarsHost.window.decorView.systemUiVisibility =
            android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        systemBarsHost.window.decorView.requestApplyInsets()
        systemBarsHost.enableEdgeToEdge(
            statusBarStyle = if (darkTheme) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, DARK_SCRIM),
            navigationBarStyle = if (darkTheme) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, DARK_SCRIM)
        )
        WindowCompat.getInsetsController(systemBarsHost.window, systemBarsHost.window.decorView).apply {
            isAppearanceLightStatusBars = !darkTheme
            isAppearanceLightNavigationBars = !darkTheme
        }
        onDispose { }
    }

    // 后台预热 Chromium WebView 引擎:首屏空闲后异步启动,避免首次打开文章时
    // 同步初始化卡住推入转场;预热后低优清理孤儿存档并接续上次未抓完的 PENDING 任务。
    LaunchedEffect(Unit) {
        WebViewWarmup.scheduleOnIdle(appContext)
        delay(2_500L)
        articleSnapshotRepo.resumePendingCaptures()
    }

    // 导航状态机:页栈 + 转场方向,统一收编于 AppNavState(默认根页「今天」);
    // rememberSaveable 持久化,转屏/进程被杀后仍可恢复。
    // Web 页占位标题(common_loading):恢复导航栈时 Web 页缺 title 的兜底取词,随语言生效
    val webLoadingTitle = stringResource(R.string.common_loading)
    val nav = rememberAppNavState(webLoadingTitle)
    // 预测返回手势状态:收到首个手势事件后置 true,transitionSpec 切换为
    // predictivePopTransition(LinearEasing,动画进度与手指 1:1);
    // backSwipeEdge 记录手势起始边缘,决定退出页滑出方向。
    var seekMode by remember { mutableStateOf(false) }
    var backSwipeEdge by remember { mutableStateOf(BackEventCompat.EDGE_LEFT) }

    val isRoot: Boolean = nav.isRoot

    // 统一"打开内置 WebView"。
    //
    // 记录浏览历史:在此唯一入口拦截,全 App 覆盖。source 为来源标签
    // ("GitHub Trending"/"日报"/"AI HOT"…),由各调用点显式传入,可空。
    val openUrl: (String, String, String?) -> Unit = { url, title, source ->
        if (nav.push(Page.Web(url, title, source))) {
            scope.launch { browseHistoryRepo.record(url, title, source) }
        }
    }

    // 网页标题回写:WebView 加载完成后拿到真实标题,更新历史记录(而非占位"加载中…")。
    // 不更新 visitedAt,避免回写把条目顶到最前。同一 URL 已收藏/稍后读时同步更新标题。
    val onTitleResolved: (String, String) -> Unit = { url, resolvedTitle ->
        scope.launch {
            browseHistoryRepo.updateTitle(url, resolvedTitle)
            favoritesRepo.updateTitle(url, resolvedTitle)
            readLaterRepo.updateTitle(url, resolvedTitle)
        }
    }

    // 剪贴板链接检测（设置页显式开启，默认关闭）：窗口获焦后检测一次，
    // 同一 URL 仅提示一次（持久化到 DataStore，避免冷启动重复提示），已在稍后读队列中的链接自动跳过不打扰。
    val clipboardLinkDetect by settingsStore.clipboardLinkDetectFlow
        .collectAsStateWithLifecycle(initialValue = false)
    var lastDetectedClipboardUrl by remember { mutableStateOf<String?>(null) }
    var pendingClipboardLink by remember { mutableStateOf<SharedLink?>(null) }
    LaunchedEffect(windowFocusTick, clipboardLinkDetect) {
        if (!clipboardLinkDetect || windowFocusTick <= 0) return@LaunchedEffect
        if (pendingSharedLink != null || pendingClipboardLink != null) return@LaunchedEffect
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@LaunchedEffect
        val text = runCatching {
            cm.primaryClip?.getItemAt(0)?.coerceToText(appContext)?.toString()
        }.getOrNull()
        val link = extractSharedLink(text) ?: return@LaunchedEffect
        if (link.url == lastDetectedClipboardUrl) return@LaunchedEffect
        if (link.url == settingsStore.getLastClipboardUrl()) {
            lastDetectedClipboardUrl = link.url
            return@LaunchedEffect
        }
        lastDetectedClipboardUrl = link.url
        settingsStore.setLastClipboardUrl(link.url)
        if (readLaterRepo.contains(link.url)) {
            return@LaunchedEffect
        }
        pendingClipboardLink = link
    }

    // 外部入口要求直达 AI 服务页(系统选中翻译的「去设置」入口)
    LaunchedEffect(openAiServiceOnLaunch) {
        if (openAiServiceOnLaunch) {
            nav.push(Page.AiService, ignoreTransitionGuard = true)
            onAiServiceConsumed()
        }
    }

    // 桌面快捷方式直达目标页:清空既有二级页栈后直达，按一次返回即回到「今天」
    LaunchedEffect(pendingShortcutPage) {
        val target = pendingShortcutPage ?: return@LaunchedEffect
        nav.replaceWith(target)
        onShortcutPageConsumed()
    }

    // 全局轻提示顶部胶囊(「已是最新批次」/ 离线兜底的宿主,样式见 NoticePill):
    // 替代原 Material 默认 Snackbar —— 与项目的悬浮玻璃药丸家族同款视觉。
    val noticeState = rememberNoticePillState()

    // 离线兜底提示:归档取数落到盘上旧数据时弹一次(每次离线事件只提示一次,
    // 任一请求网络成功后状态复位,下次再离线会重新提示);恢复在线且前台仍是
    // 离线胶囊时提前淡出。不做常驻横幅 —— 会盖住各页顶栏的返回导航;数据新旧
    // 由列表页自带的「数据更新时间」头体现。
    val offlineMode by ArchiveHttpClient.offlineMode.collectAsStateWithLifecycle()
    val offlineBannerText = stringResource(R.string.offline_banner)
    LaunchedEffect(Unit) {
        snapshotFlow { offlineMode }.collect { offline ->
            if (offline) {
                noticeState.show(
                    offlineBannerText,
                    OFFLINE_NOTICE_DURATION_MS,
                    tag = OFFLINE_NOTICE_TAG
                )
            } else {
                noticeState.clearIfTag(OFFLINE_NOTICE_TAG)
            }
        }
    }

    // 「已是最新一期」轻提示:用户下拉强刷成功但批次指纹未变时,各页 ViewModel 经
    // RefreshNotices 发事件(归档每日定时更新,刷新大概率无新内容;完整播放刷新动画
    // 却纹丝不动会被误读为「App 坏了」,这里主动说清「这期的都看过了」)。
    // 与离线提示共用胶囊宿主;2 秒节流防多页连刷排队连弹。
    // 时间戳缺失(0)时退化为不带时间的短文案。
    val noNewBatchText = stringResource(R.string.refresh_no_new_batch)
    val noNewBatchPlain = stringResource(R.string.refresh_no_new_batch_plain)
    val noNewBatchTimeFmt = stringResource(R.string.date_fmt_month_day_time_dash)
    LaunchedEffect(Unit) {
        var lastShownAt = 0L
        RefreshNotices.noNewBatch.collect { dataAtMs ->
            val now = SystemClock.elapsedRealtime()
            if (now - lastShownAt >= 2_000L) {
                lastShownAt = now
                val message = if (dataAtMs > 0) {
                    val time = SimpleDateFormat(noNewBatchTimeFmt, Locale.getDefault()).format(Date(dataAtMs))
                    String.format(noNewBatchText, time)
                } else {
                    // 时间戳缺失:退化为不带时间的短文案
                    noNewBatchPlain
                }
                noticeState.show(message, BATCH_NOTICE_DURATION_MS)
            }
        }
    }

    // 全局轻提示(UiToasts):系统 Toast 的应用内替代。下载/复制/安装提示等
    // 任意调用点经单例通道发文字,这里统一弹顶部胶囊(与上面两条提示同宿主,
    // 同 [BATCH_NOTICE_DURATION_MS] 时长;文字已由调用方拼装完成)。
    // 带动作的提示(滑删「撤销」)留 6 秒反应时间,纯文字仍 2.5 秒。
    LaunchedEffect(Unit) {
        UiToasts.events.collect { event ->
            if (event.actionLabel != null && event.onAction != null) {
                noticeState.show(
                    event.text,
                    ACTION_NOTICE_DURATION_MS,
                    actionLabel = event.actionLabel,
                    onAction = event.onAction
                )
            } else {
                noticeState.show(event.text, BATCH_NOTICE_DURATION_MS)
            }
        }
    }

    // 当前屏幕:根页 或 二级页。用作转场的 currentState/targetState。
    val screen: Screen = nav.screen

    // 可寻址转场:普通导航 animateTo 补间;预测返回手势期间按进度 seekTo。
    val navTransitionState = remember { SeekableTransitionState(screen) }
    val navTransition = rememberTransition(navTransitionState, label = "nav")

    // 转场期拦截用户侧重复 push:首帧 push 后 nav.screen 立即领先 currentState,
    // 同步拦截同帧双击与 350ms 退出页误触;预测返回拖动手势期间同样拦截。
    nav.isTransitioningProvider = {
        navTransitionState.currentState != nav.screen ||
            navTransitionState.currentState != navTransitionState.targetState ||
            seekMode
    }

    // 非手势导航(push / pop / 切页 / 顶栏返回):screen 变化即补间到目标页。
    // 预测返回手势完成后的 pop 不会触发二次动画(此时 targetState 已是目标页)。
    LaunchedEffect(screen) {
        if (navTransitionState.currentState != screen &&
            navTransitionState.targetState != screen
        ) {
            navTransitionState.animateTo(screen)
        }
    }

    // 系统返回 + 预测返回手势(替换原根 BackHandler;本身是 OnBackPressedCallback。
    // WebView 内层 BackHandler 后组合、优先级更高,网页历史优先行为不变):
    // 手势进度实时 seek 到返回目标页;松手完成则播完剩余动画后 pop;中途取消则回弹。
    // 返回键触发时 progress 流零事件直接完成 → seekMode 保持 false,
    // 走 pageTransition 的 emphasized 返回动画(API < 34 同此路径)。
    PredictiveBackHandler(enabled = !isRoot) { progress ->
        val from = screen
        val to: Screen = if (nav.entries.size > 1) {
            val prev = nav.entries[nav.entries.lastIndex - 1]
            Screen.Secondary(prev.page, prev.id)
        } else {
            Screen.RootShell
        }
        nav.isNavigatingBack = true
        try {
            progress.collect { event ->
                // 首个手势事件到达才切 predictive 规格(LinearEasing 跟手);
                // 先于 seekTo 写入,保证 transition 创建时捕获新规格。
                seekMode = true
                backSwipeEdge = event.swipeEdge
                navTransitionState.seekTo(event.progress, to)
            }
            // 松手完成:以 EmphasizedDecel 惯性减速播完剩余行程,消除纯线性收尾的机械感
            navTransitionState.animateTo(
                targetState = to,
                animationSpec = tween(Motion.MEDIUM, easing = Motion.EmphasizedDecel)
            )
            nav.pop()
            seekMode = false
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 手势取消:先复位 seekMode(避免回弹期间新导航误用 predictive 规格),
            // 再以无过冲弹簧自然回弹到当前页(NonCancellable 保证回弹动画不被取消打断)
            seekMode = false
            withContext(NonCancellable) {
                navTransitionState.animateTo(
                    targetState = from,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Motion.SPRING_STIFFNESS
                    )
                )
            }
            throw e
        }
    }

    // 按栈条目 ID 隔离保存页内状态(rememberSaveable / LazyListState / PagerState 等):
    // AnimatedContent 换页会销毁离场组合,外包 SaveableStateHolder 后 push/pop 返回
    // 与进程重建均能恢复原滚动位置与筛选/期次状态;弹出且转场结束后清理已出栈条目状态。
    val saveableStateHolder = rememberSaveableStateHolder()
    val knownEntryIds = remember { mutableSetOf<Long>() }
    LaunchedEffect(nav.entries, navTransition.currentState, navTransition.targetState) {
        val alive = nav.entries.mapTo(mutableSetOf()) { it.id }
        knownEntryIds.addAll(alive)
        if (navTransition.currentState == navTransition.targetState) {
            val stale = knownEntryIds.filter { it !in alive }
            stale.forEach { id ->
                saveableStateHolder.removeState(id)
                knownEntryIds.remove(id)
            }
        }
    }

    // 二级页共用环境 + 显示偏好控制:构造一次分组下传 PageView,
    // 取代原先 40+ 个散参数的层层穿线。
    val pageEnv = PageEnv(
        settingsStore = settingsStore,
        configStore = configStore,
        usageStore = usageStore,
        aiConfig = aiConfig,
        browseHistoryRepo = browseHistoryRepo,
        favoritesRepo = favoritesRepo,
        readLaterRepo = readLaterRepo,
        articleSummaryRepo = articleSummaryRepo,
        articleSnapshotRepo = articleSnapshotRepo
    )
    val displayControls = DisplayControls(
        prefs = displayPrefs,
        onSelectTheme = onSelectTheme,
        onSelectFontScale = onSelectFontScale,
        onSelectLanguage = onSelectLanguage
    )

    AiNewsHubTheme(
        darkTheme = darkTheme,
        fontScale = fontScale.scale
    ) {
        // 外层 AnimatedContent 只区分根容器(RootShell = 今天页)与二级页,二级页整屏
        // 替换根容器(2026-11-29 去底栏:根容器内层的 tab 切换转场与页脚条底栏已退场);
        // 转场规格见 pageTransition()/predictivePopTransition()。
        Surface {
            val haptics = rememberHaptics()
            var quickActionItem by remember { mutableStateOf<FeedQuickActionItem?>(null) }
            val onFeedQuickAction: (String, String, String) -> Unit = { url, title, source ->
                if (url.isNotBlank()) {
                    haptics.confirm()
                    quickActionItem = FeedQuickActionItem(url = url, title = title, source = source)
                }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalSharedTransitionScope provides this,
                        LocalFeedQuickAction provides onFeedQuickAction
                    ) {
                        navTransition.AnimatedContent(
                            transitionSpec = {
                                // 转场策略由页面自身声明的 navStyle + 导航方向驱动,集中配置于
                                // pageTransition()/predictivePopTransition()。
                                // 加新页面时只需在该 Page 上标注 PageNavStyle,无需改这里。
                                // 预测返回手势期间(seekMode)切换为跟手的 predictive 规格。
                                if (seekMode) {
                                    predictivePopTransition(
                                        enter = targetState.navStyle,
                                        exit = initialState.navStyle,
                                        swipeEdge = backSwipeEdge
                                    )
                                } else {
                                    pageTransition(
                                        enter = targetState.navStyle,
                                        exit = initialState.navStyle,
                                        back = nav.isNavigatingBack
                                    )
                                }
                            },
                            contentAlignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize()
                        ) { s ->
                            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                                saveableStateHolder.SaveableStateProvider(s.stateKey) {
                                    when (s) {
                                        // 根容器 = 唯一根页「今天」;二级页结构上不含常驻导航件
                                        is Screen.RootShell -> TodayRoot(
                                            nav = nav,
                                            readLaterRepo = readLaterRepo,
                                            onOpenUrl = openUrl
                                        )
                                        is Screen.Secondary -> PageView(
                                            page = s.page,
                                            nav = nav,
                                            onOpenUrl = openUrl,
                                            onTitleResolved = onTitleResolved,
                                            env = pageEnv,
                                            display = displayControls,
                                            darkTheme = darkTheme,
                                            enterSettled = transition.currentState == EnterExitState.Visible
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 全局轻提示胶囊宿主:「已是最新批次」/ 离线兜底 / UiToasts 都从这里浮现，
                // 内部通过独立顶层无焦点窗口渲染，确保悬浮于页面与各类对话框/弹层之上。
                NoticePillHost(state = noticeState)
            }

            // 全局信息流条目长按轻量动作弹层（加入稍后读 / 复制链接），覆盖今天、过刊、周刊、搜索、热词与 8 源二级页
            quickActionItem?.let { item ->
                val savedMsg = stringResource(R.string.share_link_saved)
                val alreadySavedMsg = stringResource(R.string.share_link_already_saved)
                val copiedMsg = stringResource(R.string.feed_toast_link_copied)
                FeedItemQuickActionSheet(
                    title = item.title,
                    onDismiss = { quickActionItem = null },
                    onAddReadLater = {
                        quickActionItem = null
                        scope.launch {
                            val added = readLaterRepo.add(
                                item.url,
                                item.title,
                                item.source.ifBlank { null }
                            )
                            UiToasts.show(if (added) savedMsg else alreadySavedMsg)
                        }
                    },
                    onCopyLink = {
                        quickActionItem = null
                        copyToClipboard(appContext, cleanShareUrl(item.url))
                        UiToasts.show(copiedMsg)
                    }
                )
            }

            // 外部链接分享 / 剪贴板检测确认弹窗:挂在 AiNewsHubTheme 内以继承当前浅/深色主题。
            val activeLink = pendingSharedLink ?: pendingClipboardLink
            val isFromShare = pendingSharedLink != null
            activeLink?.let { link ->
                val savedMsg = stringResource(R.string.share_link_saved)
                val alreadySavedMsg = stringResource(R.string.share_link_already_saved)
                val externalSourceLabel = stringResource(R.string.read_later_source_external)
                val dismissActiveLink = {
                    if (isFromShare) onPendingSharedLinkDismissed()
                    else pendingClipboardLink = null
                }
                SharedLinkConfirmDialog(
                    link = link,
                    onOpen = {
                        dismissActiveLink()
                        openUrl(link.url, link.title, externalSourceLabel)
                    },
                    onSave = {
                        dismissActiveLink()
                        scope.launch {
                            val added = readLaterRepo.add(link.url, link.title, externalSourceLabel)
                            noticeState.show(
                                if (added) savedMsg else alreadySavedMsg,
                                BATCH_NOTICE_DURATION_MS
                            )
                        }
                    },
                    onDismiss = dismissActiveLink
                )
            }

            // 首次启动引导:一次性 BottomSheet,悬浮于任意页面 / 二级页之上。须挂在
            // AiNewsHubTheme 内 —— ModalBottomSheet 沿调用处 CompositionLocal 取主题色,
            // 放主题外深色模式会退化成默认浅色。
            // (冷启动新数据弹窗 NewDataPrompt 已随 v1.4.0 日刊化移除:每日通知 +
            //  首屏 Hero 已覆盖其职能,冷启动不再叠加第二张 sheet。)
            OnboardingHost(settingsStore = settingsStore)

            // 远程配置同步(app_config.json → 批次时刻表):无 UI,每次进程启动
            // 拉一次并应用到 PipelineSchedule,失败静默回退内置默认表
            AppConfigSyncHost()
        }
    }
}
