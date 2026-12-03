package com.peng.ainewshub.data.prefs

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.peng.ainewshub.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.util.Calendar
import java.util.TimeZone

/**
 * 内置 AI 模型:API ID + 估算单价(元/百万 token)。
 *
 * 价格为官方基础档(缓存未命中档),仅用于用量费用估算,UI 一律标注「估算」。
 * 支持峰谷分时定价的模型(如 DeepSeek `deepseek-flash`):
 * - [inputPricePerMillion]/[outputPricePerMillion] 为高峰档单价;
 * - [offPeakInputPricePerMillion]/[offPeakOutputPricePerMillion] 为低谷档单价。
 */
data class AiModel(
    val id: String,
    val inputPricePerMillion: Double,
    val outputPricePerMillion: Double,
    val offPeakInputPricePerMillion: Double? = null,
    val offPeakOutputPricePerMillion: Double? = null
) {
    val hasPeakOffPeakPricing: Boolean
        get() = offPeakInputPricePerMillion != null && offPeakOutputPricePerMillion != null

    /** 按峰谷拆分的 token 估算费用(元);无峰谷档时全量按基准单价算。 */
    fun estimateCost(
        promptTokens: Long,
        completionTokens: Long,
        offPeakPromptTokens: Long = 0L,
        offPeakCompletionTokens: Long = 0L
    ): Double {
        val offIn = offPeakInputPricePerMillion
        val offOut = offPeakOutputPricePerMillion
        if (offIn == null || offOut == null) {
            return promptTokens / 1e6 * inputPricePerMillion +
                completionTokens / 1e6 * outputPricePerMillion
        }
        val clampedOffIn = offPeakPromptTokens.coerceIn(0L, promptTokens)
        val clampedOffOut = offPeakCompletionTokens.coerceIn(0L, completionTokens)
        val peakIn = promptTokens - clampedOffIn
        val peakOut = completionTokens - clampedOffOut
        return clampedOffIn / 1e6 * offIn +
            clampedOffOut / 1e6 * offOut +
            peakIn / 1e6 * inputPricePerMillion +
            peakOut / 1e6 * outputPricePerMillion
    }
}

/**
 * 判断给定时戳是否处于 DeepSeek 低谷时段(北京时间)。
 *
 * 官方规则(https://api-docs.deepseek.com/zh-cn/quick_start/pricing/):
 * - 高峰时段:北京时间周一至周五 09:00-12:00、14:00-18:00(不含中国法定节假日);
 * - 低谷时段:其余全部时间(含工作日其他时段与整个周末),单价为高峰的一半。
 * 客户端不内置年度节假日表,法定节假日按近似估算处理。
 */
fun isDeepSeekOffPeak(nowMs: Long = System.currentTimeMillis()): Boolean {
    val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
        timeInMillis = nowMs
    }
    val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
    if (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) return true
    val hour = cal.get(Calendar.HOUR_OF_DAY)
    val isPeak = hour in 9..11 || hour in 14..17
    return !isPeak
}

/**
 * AI 服务商预设(当前仅内置 DeepSeek,后续如需扩展服务商可在此追加枚举项)。
 */
enum class AiProvider(@StringRes val labelRes: Int, val baseUrl: String, val models: List<AiModel>) {
    DEEPSEEK(
        R.string.provider_deepseek,
        "https://api.deepseek.com/v1",
        listOf(
            // 官方定价(2026-10 更新):高峰输入 2 元/输出 8 元,低谷输入 1 元/输出 4 元(每百万 token)
            AiModel(
                id = "deepseek-flash",
                inputPricePerMillion = 2.0,
                outputPricePerMillion = 8.0,
                offPeakInputPricePerMillion = 1.0,
                offPeakOutputPricePerMillion = 4.0
            )
        )
    )
}

/**
 * DeepSeek 推理深度(reasoning_effort)档位 —— 仅网页总结开启思考模式时生效。
 *
 * - DEFAULT: 不传 `reasoning_effort`,由服务端决定默认值;
 * - LOW / HIGH / MAX: DeepSeek 官方支持的推理强度档位。
 */
enum class AiReasoningEffort(val apiValue: String?, @StringRes val labelRes: Int) {
    DEFAULT(null, R.string.aiservice_effort_default),
    LOW("low", R.string.aiservice_effort_low),
    HIGH("high", R.string.aiservice_effort_high),
    MAX("max", R.string.aiservice_effort_max);

    fun effectiveFor(provider: AiProvider): AiReasoningEffort = this

    companion object {
        fun supportedFor(provider: AiProvider): List<AiReasoningEffort> = entries
    }
}

/**
 * AI 服务全局配置 —— 翻译与网页总结共用 DeepSeek 服务与 API Key,场景开关与思考参数独立配置。
 *
 * - [baseUrl]: 生产固定走 [AiProvider.DEEPSEEK.baseUrl],留作字段供单元测试指向 MockWebServer;
 * - [apiKey]: 用户自有、用户自负,存 App 私有目录,不进 APK、不进日志;
 * - [model]: 默认固定 `deepseek-flash`;
 * - [translateEnabled]: 翻译功能开关(翻译固定关闭思考以保证秒级响应);
 * - [summaryEnabled]: 网页总结开关(关闭时 WebView 顶栏不显示「总结」入口);
 * - [summaryThinkingEnabled]: 网页总结是否开启思考模式;
 * - [summaryReasoningEffort]: 网页总结思考深度(仅 [summaryThinkingEnabled]=true 时生效)。
 */
data class AiConfig(
    val provider: AiProvider = AiProvider.DEEPSEEK,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
    val translateEnabled: Boolean = false,
    val summaryEnabled: Boolean = false,
    val summaryThinkingEnabled: Boolean = false,
    val summaryReasoningEffort: AiReasoningEffort = AiReasoningEffort.DEFAULT
) {
    /** 实际生效的 baseUrl:未覆盖时用 DeepSeek 官方地址。 */
    val effectiveBaseUrl: String
        get() = baseUrl.ifBlank { provider.baseUrl }

    /** 网页总结实际使用的模型。 */
    val effectiveSummaryModel: String
        get() = model.ifBlank { DEFAULT_MODEL }

    /** API Key 就绪即可使用翻译与网页总结。 */
    val isReady: Boolean
        get() = effectiveBaseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    /** 网页总结是否就绪。 */
    val isSummaryReady: Boolean
        get() = effectiveBaseUrl.isNotBlank() && apiKey.isNotBlank() && effectiveSummaryModel.isNotBlank()

    /** 返回供总结链路使用的配置视图。 */
    fun forSummary(): AiConfig = copy(model = effectiveSummaryModel)

    companion object {
        const val DEFAULT_MODEL = "deepseek-flash"

        /** 历史已下线内置模型单价:仅用于回算老用量记录的估算费用。 */
        private val LEGACY_BUILTIN_PRICING: Map<String, Pair<Double, Double>> = mapOf(
            "deepseek-v4-flash" to (1.0 to 2.0),
            "deepseek-v4-pro" to (3.0 to 6.0),
            "glm-5.2" to (8.0 to 28.0),
            "glm-5-turbo" to (5.0 to 22.0),
            "glm-4.7" to (2.0 to 8.0)
        )

        /** 按 API ID 查当前内置模型定义(含峰谷单价);未命中返回 null。 */
        fun builtinModelOf(modelId: String): AiModel? =
            AiProvider.entries.asSequence()
                .flatMap { it.models.asSequence() }
                .firstOrNull { it.id == modelId }

        /** 全内置模型表按 API ID 查基准单价(兼容历史已下线模型);未命中返回 null。 */
        fun builtinPricingOf(modelId: String): Pair<Double, Double>? =
            builtinModelOf(modelId)?.let { it.inputPricePerMillion to it.outputPricePerMillion }
                ?: LEGACY_BUILTIN_PRICING[modelId]
    }
}

/** 顶层扩展,保证整个进程对 "ai_prefs" 只有一个 DataStore 实例(DataStore 必须单例)。 */
internal val Context.aiDataStore: DataStore<Preferences> by preferencesDataStore("ai_prefs")

/** 旧版翻译配置(DataStore "translation_prefs"),仅用于一次性迁移读取。 */
private val Context.legacyTranslationDataStore: DataStore<Preferences> by preferencesDataStore("translation_prefs")

/**
 * AI 服务配置持久化。基于 DataStore Preferences("ai_prefs")。
 *
 * 当前仅支持 DeepSeek (`deepseek-flash`),旧的自定义地址/单价/模型键留盘不迁移。
 */
class AiConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val dataStore = appContext.aiDataStore

    val configFlow: Flow<AiConfig> = flow {
        migrateLegacyIfNeeded()
        emitAll(
            dataStore.data.map { prefs ->
                AiConfig(
                    provider = AiProvider.DEEPSEEK,
                    baseUrl = "",
                    apiKey = prefs[KEY_API_KEY] ?: "",
                    model = AiConfig.DEFAULT_MODEL,
                    translateEnabled = prefs[KEY_TRANSLATE_ENABLED] ?: false,
                    summaryEnabled = prefs[KEY_SUMMARY_ENABLED] ?: false,
                    summaryThinkingEnabled = prefs[KEY_SUMMARY_THINKING_ENABLED] ?: false,
                    summaryReasoningEffort = prefs[KEY_SUMMARY_REASONING_EFFORT]?.let { name ->
                        AiReasoningEffort.entries.firstOrNull { it.name == name }
                    } ?: AiReasoningEffort.DEFAULT
                )
            }
        )
    }

    suspend fun update(config: AiConfig) {
        dataStore.edit { prefs ->
            prefs[KEY_PROVIDER] = AiProvider.DEEPSEEK.name
            prefs[KEY_API_KEY] = config.apiKey.trim()
            prefs[KEY_MODEL] = AiConfig.DEFAULT_MODEL
            prefs[KEY_TRANSLATE_ENABLED] = config.translateEnabled
            prefs[KEY_SUMMARY_ENABLED] = config.summaryEnabled
            prefs[KEY_SUMMARY_THINKING_ENABLED] = config.summaryThinkingEnabled
            prefs[KEY_SUMMARY_REASONING_EFFORT] = config.summaryReasoningEffort.name
        }
    }

    /** 旧翻译配置一次性迁移:仅带入 API Key 与翻译开关。 */
    private suspend fun migrateLegacyIfNeeded() {
        if (dataStore.data.first()[KEY_MIGRATED] == true) return
        val legacy = appContext.legacyTranslationDataStore.data.first()
        val legacyKey = legacy[LEGACY_KEY_API_KEY].orEmpty()
        val legacyEnabled = legacy[LEGACY_KEY_ENABLED] ?: false
        dataStore.edit { prefs ->
            prefs[KEY_MIGRATED] = true
            if (legacyKey.isNotBlank()) {
                prefs[KEY_PROVIDER] = AiProvider.DEEPSEEK.name
                prefs[KEY_API_KEY] = legacyKey
                prefs[KEY_MODEL] = AiConfig.DEFAULT_MODEL
                prefs[KEY_TRANSLATE_ENABLED] = legacyEnabled
            }
        }
    }

    private companion object {
        val KEY_PROVIDER = stringPreferencesKey("provider")
        val KEY_API_KEY = stringPreferencesKey("api_key")
        val KEY_MODEL = stringPreferencesKey("model")
        val KEY_TRANSLATE_ENABLED = booleanPreferencesKey("translate_enabled")
        val KEY_SUMMARY_ENABLED = booleanPreferencesKey("summary_enabled")
        val KEY_SUMMARY_THINKING_ENABLED = booleanPreferencesKey("summary_thinking_enabled")
        val KEY_SUMMARY_REASONING_EFFORT = stringPreferencesKey("summary_reasoning_effort")
        val KEY_MIGRATED = booleanPreferencesKey("migrated")

        // 旧 translation_prefs 的 key(仅迁移读取)
        val LEGACY_KEY_ENABLED = booleanPreferencesKey("enabled")
        val LEGACY_KEY_API_KEY = stringPreferencesKey("api_key")
    }
}
