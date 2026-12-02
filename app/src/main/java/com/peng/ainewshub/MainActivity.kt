package com.peng.ainewshub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.peng.ainewshub.data.net.UpdateDownloadService
import com.peng.ainewshub.data.net.UpdateDownloadState
import com.peng.ainewshub.data.net.UpdateDownloader
import com.peng.ainewshub.ui.i18n.AppLocale
import com.peng.ainewshub.ui.nav.AiNewsHubApp
import com.peng.ainewshub.ui.nav.RootTarget
import com.peng.ainewshub.ui.UiToasts

class MainActivity : ComponentActivity() {

    companion object {
        /** Intent extra:为 true 时启动后自动进入「设置」页。 */
        const val EXTRA_OPEN_SETTINGS = "com.peng.ainewshub.extra.OPEN_SETTINGS"

        /** Intent extra:为 true 时启动后自动进入「AI 服务」页(系统选中翻译的「去设置」入口)。 */
        const val EXTRA_OPEN_AI_SERVICE = "com.peng.ainewshub.extra.OPEN_AI_SERVICE"

        /**
         * Intent extra:更新「下载完成,点击安装」通知的 contentIntent 直连本 Activity
         * (Android 12+ 禁止通知经 service/receiver trampoline 拉起 Activity),见
         * [installPendingUpdate]。
         */
        const val EXTRA_INSTALL_UPDATE = "com.peng.ainewshub.extra.INSTALL_UPDATE"
    }

    /** 外部深链目标(ainewshub:// scheme,解析见 [deepLink])。 */
    private sealed interface DeepLink {
        /** 直达内置 WebView(经 pendingOpenUrl 消费链)。 */
        data class Web(val url: String, val title: String, val source: String?) : DeepLink

        /** 直达根级位置:回「今天」根页,或进「更多」页(原「切到指定根 tab」)。 */
        data class Root(val target: RootTarget) : DeepLink

        /** 直达设置页(冷/热启动均可,经 openSettingsRequest 消费一次)。 */
        data object Settings : DeepLink

        /** 直达热词二级页(原热词 tab 的语义后继,经 openHotwordsRequest 消费一次)。 */
        data object Hotwords : DeepLink
    }

    /** 待消费的深链 WebView 请求(Compose 状态:onCreate/onNewIntent 写入,UI 层消费后经回调清空)。 */
    private var pendingOpenUrl by mutableStateOf<Triple<String, String, String?>?>(null)

    /** 待消费的深链根级位置请求(同上范式)。 */
    private var pendingRoot by mutableStateOf<RootTarget?>(null)

    /** 待消费的「直达设置」请求(冷启动 extras 与深链共用;消费后复位以支持热启动重复触发)。 */
    private var openSettingsRequest by mutableStateOf(false)

    /** 待消费的「直达 AI 服务」请求(系统选词翻译「去设置」入口)。 */
    private var openAiServiceRequest by mutableStateOf(false)

    /** 待消费的「直达热词页」请求(同 openSettings 范式)。 */
    private var openHotwordsRequest by mutableStateOf(false)

    /** 应用内语言(设置页「语言」):非「跟随系统」时按用户选择包裹配置。 */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动带深链(ainewshub:// uri):仅在全新启动时消费,
        // 避免旋转重建后重复 push
        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
                openSettingsRequest = true
            }
            if (intent.getBooleanExtra(EXTRA_OPEN_AI_SERVICE, false)) {
                openAiServiceRequest = true
            }
            applyDeepLinks(intent)
            installPendingUpdate(intent)
        }
        setContent {
            AiNewsHubApp(
                openSettingsOnLaunch = openSettingsRequest,
                onSettingsConsumed = { openSettingsRequest = false },
                openAiServiceOnLaunch = openAiServiceRequest,
                onAiServiceConsumed = { openAiServiceRequest = false },
                pendingOpenUrl = pendingOpenUrl,
                onPendingUrlConsumed = { pendingOpenUrl = null },
                pendingRoot = pendingRoot,
                onPendingRootConsumed = { pendingRoot = null },
                openHotwordsOnLaunch = openHotwordsRequest,
                onHotwordsConsumed = { openHotwordsRequest = false }
            )
        }
    }

    /** 热启动(singleTask,Activity 已在栈内):外部深链经此直达。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_AI_SERVICE, false)) {
            openAiServiceRequest = true
        }
        applyDeepLinks(intent)
        installPendingUpdate(intent)
    }

    /**
     * 消费「更新下载完成,点击安装」通知([EXTRA_INSTALL_UPDATE],contentIntent 直连
     * 本 Activity):拉起系统安装器安装后台下载好的 APK。与关于页弹窗内点「安装」
     * 同一通路 —— 需「安装未知应用」授权时 Toast 提示并跳系统设置。
     *
     * APK 落 cacheDir 可能已被系统低存储回收:文件不在即复位下载状态并提示重下,
     * 不带着失效路径去拉安装器。
     */
    private fun installPendingUpdate(intent: Intent) {
        if (!intent.getBooleanExtra(EXTRA_INSTALL_UPDATE, false)) return
        val apk = (UpdateDownloadService.state.value as? UpdateDownloadState.Done)?.apk
        if (apk == null || !apk.exists()) {
            UpdateDownloadService.invalidateDone()
            UiToasts.show(getString(R.string.about_update_download_invalidated))
            return
        }
        when (UpdateDownloader.install(this, apk)) {
            UpdateDownloader.InstallState.NeedPermission -> {
                UiToasts.show(getString(R.string.about_update_install_hint))
                UpdateDownloader.requestInstallPermission(this)
            }
            UpdateDownloader.InstallState.Started -> Unit
        }
    }

    /**
     * 从 intent 提取深链请求并写入待消费状态(ainewshub:// uri)。
     * 映射到一组状态(pendingOpenUrl / pendingRoot / openSettingsRequest),
     * UI 层(AiNewsHubApp)统一消费。
     */
    private fun applyDeepLinks(intent: Intent) {
        when (val d = intent.deepLink()) {
            is DeepLink.Web -> pendingOpenUrl = Triple(d.url, d.title, d.source)
            is DeepLink.Root -> pendingRoot = d.target
            DeepLink.Settings -> openSettingsRequest = true
            DeepLink.Hotwords -> openHotwordsRequest = true
            null -> Unit
        }
    }

    /**
     * 解析 ainewshub:// 深链(非本 scheme 或路由不认识返回 null):
     *  - ainewshub://web?url=<encoded>&title=<encoded>&source=<encoded> → 内置 WebView
     *    (url 仅接受 http/https,防 file:// 等本地 scheme 注入)
     *  - ainewshub://tab/<today|more> → 回今天根页(more 再进更多页);热词已成二级页:
     *    hotwords(含旧名 trends)直达热词页;旧版名 overview/summary/follows
     *    映射今天(旧版多 tab 深链名;均永久兼容,不 404)
     *  - ainewshub://settings → 设置页
     */
    private fun Intent.deepLink(): DeepLink? {
        val data = data ?: return null
        if (!data.scheme.equals("ainewshub", ignoreCase = true)) return null
        return when (data.host?.lowercase()) {
            "web" -> {
                val url = data.getQueryParameter("url")?.trim()
                    ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
                    ?: return null
                DeepLink.Web(
                    url = url,
                    title = data.getQueryParameter("title").orEmpty(),
                    source = data.getQueryParameter("source")
                )
            }
            "settings" -> DeepLink.Settings
            "tab" -> when (val name = data.lastPathSegment?.lowercase()) {
                // 热词已成二级页:两级旧名都直达热词页(原 tab 级语义后继)
                "hotwords", "trends" -> DeepLink.Hotwords
                else -> rootTargetOf(name)?.let { DeepLink.Root(it) }
            }
            else -> null
        }
    }

    /**
     * 深链 tab 名 → [RootTarget];未知名称返回 null(视为无深链)。
     * `more` 原为切到「更多」根 tab,现为回到「今天」后进「更多」页。
     */
    private fun rootTargetOf(name: String?): RootTarget? = when (name) {
        "today" -> RootTarget.Today
        "more" -> RootTarget.More
        // 旧版多 tab 深链名的永久兼容映射(外部短链/书签可能仍用旧名),
        // 语义后继统一为「今天」
        "overview", "summary", "follows" -> RootTarget.Today
        else -> null
    }
}
