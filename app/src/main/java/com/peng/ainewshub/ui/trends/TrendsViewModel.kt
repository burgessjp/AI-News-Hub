package com.peng.ainewshub.ui.trends

import android.app.Application
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.peng.ainewshub.R
import com.peng.ainewshub.data.AppException
import com.peng.ainewshub.data.repo.TrendsDigest
import com.peng.ainewshub.data.repo.TrendsRepository
import com.peng.ainewshub.data.source.ArchiveHttpClient
import com.peng.ainewshub.ui.ensureMinRefreshSpin
import com.peng.ainewshub.ui.RefreshNotices
import com.peng.ainewshub.ui.i18n.localized
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 热词趋势 UI 状态。
 *
 * [NoData]:趋势尚未生成(归档 trends.json 缺失或无热词),语义是空态而非出错
 * —— write_trends 失败的批次会暂缺文件,下次批次自愈。
 * [Error]:网络/解析失败。
 */
sealed interface TrendsState {
    data object Loading : TrendsState
    data object NoData : TrendsState
    data class Error(val message: String) : TrendsState
    data class Success(val digest: TrendsDigest) : TrendsState
}

/**
 * 热词趋势 ViewModel —— 热词榜二级页。
 *
 * 趋势由流水线预生成(scripts/trend_keywords.py,统计为主 + 可选 AI 精修),
 * 本 VM 只读归档(对齐 OverviewViewModel 范式):
 *  - init 自动 [load](命中 trends.json 2 分钟缓存即秒回);
 *  - [refresh]:下拉刷新,绕过缓存强制重读(流水线刚推送立即可见)。
 *
 * 加载中保留旧内容(Success 不回落 Loading),只亮下拉刷新指示。
 */
class TrendsViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = TrendsRepository()

    private val _state = MutableStateFlow<TrendsState>(TrendsState.Loading)
    val state: StateFlow<TrendsState> = _state.asStateFlow()

    /** 读取进行中(下拉刷新指示 + 防重复)。 */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * 当前展开的词条(单展开,再点收起;null = 全收起)。上提到 VM:热词页进
     * 代表条目/本地搜索再返回后,展开态不回弹(页内 remember 会随换页销毁)。
     */
    private val _expandedTerm = MutableStateFlow<String?>(null)
    val expandedTerm: StateFlow<String?> = _expandedTerm.asStateFlow()

    /** 展开/收起词条(热词页调用)。 */
    fun setExpandedTerm(term: String?) {
        _expandedTerm.value = term
    }

    init {
        load()
    }

    /** 自动加载:读归档 trends.json(命中 2 分钟缓存秒回)。 */
    fun load() = run(false)

    /** 下拉刷新:绕过 trends.json 2 分钟缓存强制重读。 */
    fun refresh() = run(true)

    private fun run(force: Boolean) {
        if (_isRefreshing.value) return
        _isRefreshing.value = true
        // 已有内容时保留展示,后台重读;否则进 Loading
        if (_state.value !is TrendsState.Success) _state.value = TrendsState.Loading
        // 强刷前的批次指纹:Success 保留旧内容,天然提供「刷新前」参照
        val previousGeneratedAt = (_state.value as? TrendsState.Success)?.digest?.generatedAt
        viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            try {
                repo.loadTrends(force).fold(
                    onSuccess = {
                        // 强刷成功但批次指纹未变(且非离线兜底)→ 告知「已是最新批次」,
                        // 消除「刷新了却没变化 = App 坏了」的误解(归档一天只更数批)
                        if (force && previousGeneratedAt == it.generatedAt &&
                            !ArchiveHttpClient.offlineMode.value
                        ) {
                            RefreshNotices.notifyNoNewBatch(it.generatedAt)
                        }
                        _state.value = TrendsState.Success(it)
                    },
                    onFailure = { e ->
                        Log.w("UiError", "趋势加载失败: ${e.message ?: "(no message)"}", e)
                        val localized = getApplication<Application>().localized()
                        _state.value = when (e) {
                            is AppException.NoData -> TrendsState.NoData
                            is AppException.Network -> TrendsState.Error(localized.getString(R.string.error_network))
                            is AppException.ServerError -> TrendsState.Error(localized.getString(R.string.trends_error_parse))
                            is AppException.RateLimited -> TrendsState.Error(localized.getString(R.string.error_rate_limited))
                            else -> TrendsState.Error(localized.getString(R.string.trends_error_load_failed))
                        }
                    }
                )
            } finally {
                // finally 复位:非预期异常也不能让刷新态永久卡 true。
                // 复位前保证最小转一档:命中 force 去重窗口时刷新会瞬间完成,isRefreshing
                // 同帧 true→false 会让 PullToRefreshBox 指示器卡在展示态不收起
                ensureMinRefreshSpin(startedAt)
                _isRefreshing.value = false
            }
        }
    }
}
