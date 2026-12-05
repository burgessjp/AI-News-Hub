package com.peng.ainewshub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.peng.ainewshub.data.net.UpdateDownloadService
import com.peng.ainewshub.data.net.UpdateDownloadState
import com.peng.ainewshub.data.net.UpdateDownloader
import com.peng.ainewshub.ui.UiToasts
import com.peng.ainewshub.ui.i18n.AppLocale
import com.peng.ainewshub.ui.nav.AiNewsHubApp
import com.peng.ainewshub.ui.nav.AppShortcuts
import com.peng.ainewshub.ui.nav.Page
import com.peng.ainewshub.ui.nav.SharedLink
import com.peng.ainewshub.ui.nav.extractSharedLink

class MainActivity : ComponentActivity() {

    companion object {
        /** Intent extra:为 true 时启动后自动进入「AI 服务」页(系统选中翻译的「去设置」入口)。 */
        const val EXTRA_OPEN_AI_SERVICE = "com.peng.ainewshub.extra.OPEN_AI_SERVICE"

        /**
         * Intent extra:更新「下载完成,点击安装」通知的 contentIntent 直连本 Activity
         * (Android 12+ 禁止通知经 service/receiver trampoline 拉起 Activity),见
         * [installPendingUpdate]。
         */
        const val EXTRA_INSTALL_UPDATE = "com.peng.ainewshub.extra.INSTALL_UPDATE"
    }

    /** 待确认的外部链接分享请求(Compose 状态:onCreate/onNewIntent 写入,弹窗确认/取消后清空)。 */
    private var pendingSharedLink by mutableStateOf<SharedLink?>(null)

    /** 待消费的「直达 AI 服务」请求(系统选词翻译「去设置」入口)。 */
    private var openAiServiceRequest by mutableStateOf(false)

    /** 待消费的桌面快捷方式目标页(长按图标直达稍后读 / 收藏 / AI 总结)。 */
    private var pendingShortcutPage by mutableStateOf<Page?>(null)

    /** 窗口获得焦点计数：用于驱动可选的「回到前台检测剪贴板链接」（Android 10+ 须窗口获焦后才可读剪贴板）。 */
    private var windowFocusTick by mutableIntStateOf(0)

    /** 应用内语言(设置页「语言」):非「跟随系统」时按用户选择包裹配置。 */
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动外部入口:仅在全新启动时消费,避免旋转重建后重复触发
        if (savedInstanceState == null) {
            if (intent.getBooleanExtra(EXTRA_OPEN_AI_SERVICE, false)) {
                openAiServiceRequest = true
            }
            applyShortcutTarget(intent)
            applySharedLink(intent)
            installPendingUpdate(intent)
        }
        setContent {
            AiNewsHubApp(
                openAiServiceOnLaunch = openAiServiceRequest,
                onAiServiceConsumed = { openAiServiceRequest = false },
                pendingShortcutPage = pendingShortcutPage,
                onShortcutPageConsumed = { pendingShortcutPage = null },
                pendingSharedLink = pendingSharedLink,
                onPendingSharedLinkDismissed = { pendingSharedLink = null },
                windowFocusTick = windowFocusTick
            )
        }
    }

    /** 窗口获焦时递增计数，供启用了「剪贴板链接检测」的用户在前台触发检测。 */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            windowFocusTick++
        }
    }

    /** 热启动(singleTask,Activity 已在栈内):外部入口经此直达。 */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_AI_SERVICE, false)) {
            openAiServiceRequest = true
        }
        applyShortcutTarget(intent)
        applySharedLink(intent)
        installPendingUpdate(intent)
    }

    /** 解析桌面快捷方式 Intent，写入待消费目标页。 */
    private fun applyShortcutTarget(intent: Intent) {
        AppShortcuts.extractTargetPage(intent)?.let { pendingShortcutPage = it }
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
        if (apk == null) {
            UpdateDownloadService.invalidateDone()
            UiToasts.show(getString(R.string.about_update_download_invalidated))
            return
        }
        when (UpdateDownloader.install(this, apk)) {
            UpdateDownloader.InstallState.NeedPermission -> {
                UiToasts.show(getString(R.string.about_update_install_hint))
                UpdateDownloader.requestInstallPermission(this)
            }
            UpdateDownloader.InstallState.FileMissing -> {
                UpdateDownloadService.invalidateDone()
                UiToasts.show(getString(R.string.about_update_download_invalidated))
            }
            UpdateDownloader.InstallState.Unavailable -> {
                UiToasts.show(getString(R.string.about_update_install_unavailable))
            }
            UpdateDownloader.InstallState.Started -> Unit
        }
    }

    /**
     * 处理系统分享面板发来的 `ACTION_SEND` (`text/plain`):
     * 提取首个合法 http(s) 链接后交给 UI 层弹确认框;提取不到时轻提示并留在当前页。
     */
    private fun applySharedLink(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        val link = extractSharedLink(
            text = intent.getStringExtra(Intent.EXTRA_TEXT),
            subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        )
        if (link != null) {
            pendingSharedLink = link
        } else {
            UiToasts.show(getString(R.string.share_link_not_found))
        }
    }
}
