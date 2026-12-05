package com.peng.ainewshub

import android.app.Application
import com.peng.ainewshub.data.diagnostics.CrashMarker
import com.peng.ainewshub.data.diagnostics.DiagnosticsLog
import com.peng.ainewshub.data.repo.SearchIndexRepository
import com.peng.ainewshub.data.source.ArchiveDiskCache
import com.peng.ainewshub.ui.nav.AppShortcuts

/**
 * 应用入口 —— 初始化无 Activity 依赖的全局组件。
 *
 * 归档磁盘缓存与本地搜索索引在此初始化(而非 MainActivity):保证任何进程入口
 * 都能落盘兜底 / 回填索引(历史上桌面小组件更新是不经 MainActivity 的入口,
 * 小组件已移除,初始化位置保留)。
 *
 * 崩溃标记最先安装(越早装上漏捕获窗口越小);错误环形记录随后(漏斗
 * toUiError 在其之前触发时静默丢弃,可接受)。
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashMarker.install(this)
        DiagnosticsLog.init(this)
        ArchiveDiskCache.init(this)
        SearchIndexRepository.init(this)
        AppShortcuts.register(this)
    }
}
