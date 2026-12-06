package com.peng.ainewshub.data.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import com.peng.ainewshub.data.AppException
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiReasoningEffort

/** 单条 SSE `data:` 行的解析结果（流式增量 + 可选 usage）。 */
internal data class SseDelta(
    val content: String = "",
    val reasoning: String = "",
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val isDone: Boolean = false
)

/**
 * 解析一条 OpenAI / DeepSeek 兼容的 SSE 行。
 * 非 `data:` 行或无效 JSON 返回 null；`data: [DONE]` 返回 `SseDelta(isDone = true)`。
 */
internal fun parseSseDataLine(line: String): SseDelta? {
    val trimmed = line.trim()
    if (!trimmed.startsWith("data:")) return null
    val payload = trimmed.removePrefix("data:").trim()
    if (payload.isEmpty()) return null
    if (payload == "[DONE]") return SseDelta(isDone = true)
    val root = runCatching { JSONObject(payload) }.getOrNull() ?: return null
    val delta = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
    val content = delta?.optString("content")?.takeIf { it != "null" }.orEmpty()
    val reasoning = delta?.optString("reasoning_content")?.takeIf { it != "null" }.orEmpty()
    val usage = root.optJSONObject("usage")
    val promptTokens = if (usage != null && usage.has("prompt_tokens")) usage.optInt("prompt_tokens") else null
    val completionTokens = if (usage != null && usage.has("completion_tokens")) usage.optInt("completion_tokens") else null
    return SseDelta(
        content = content,
        reasoning = reasoning,
        promptTokens = promptTokens,
        completionTokens = completionTokens
    )
}

/**
 * OpenAI 兼容 chat 调用统一出口 —— App 内所有端侧 AI 功能(翻译、网页总结、划词解释等)
 * 都经此访问用户在「设置 → AI 服务」里配置的服务([AiConfig]),不各自实现 HTTP。
 *
 * URL 约定:[AiConfig.effectiveBaseUrl](含版本段,如 `https://api.deepseek.com/v1`)
 * 拼 `/chat/completions`;鉴权 `Authorization: Bearer <apiKey>`。
 *
 * 超时配置与 [NewsRepository] 一致;JSON 用内置 org.json。
 */
class AiChatClient {

    /**
     * 思考模式控制:
     * - [Disabled]: 注入 `thinking: {type: "disabled"}` + `temperature`,用于翻译与探针;
     * - [Enabled]: 注入 `thinking: {type: "enabled"}`,可选附带顶层 `reasoning_effort`,
     *   且省略 `temperature`(兼容 DeepSeek 与 OpenAI 推理模型参数约束)。
     */
    sealed interface ThinkingOption {
        data object Disabled : ThinkingOption
        data class Enabled(val effort: AiReasoningEffort = AiReasoningEffort.DEFAULT) : ThinkingOption
    }

    /** 一次调用的结果:正文 + 可选思维链 + token 用量(响应缺 usage 时两侧为 0,调用方跳过统计)。 */
    data class ChatResult(
        val content: String,
        val promptTokens: Int,
        val completionTokens: Int,
        val reasoningContent: String = ""
    )

    private val client = HttpClients.base

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    /**
     * 发起一次非流式 chat completions 请求。
     */
    suspend fun chat(
        config: AiConfig,
        system: String,
        user: String,
        temperature: Double = 0.3,
        longOutput: Boolean = false,
        thinking: ThinkingOption = ThinkingOption.Disabled
    ): Result<ChatResult> = runCatching { request(config, system, user, temperature, longOutput, thinking) }
        .onFailure { if (it is CancellationException) throw it }

    /**
     * 发起一次 SSE 流式 chat completions 请求，增量通过 [onDelta] 回调（IO 线程），
     * 完成后返回完整聚合的 [ChatResult]。取消协程会立刻取消底层 OkHttp Call。
     */
    suspend fun chatStream(
        config: AiConfig,
        system: String,
        user: String,
        temperature: Double = 0.3,
        longOutput: Boolean = true,
        thinking: ThinkingOption = ThinkingOption.Disabled,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): Result<ChatResult> = runCatching {
        requestStream(config, system, user, temperature, longOutput, thinking, onDelta)
    }.onFailure { if (it is CancellationException) throw it }

    private fun buildRequestBody(
        config: AiConfig,
        system: String,
        user: String,
        temperature: Double,
        thinking: ThinkingOption,
        stream: Boolean
    ): JSONObject = JSONObject().apply {
        put("model", config.model)
        if (stream) {
            put("stream", true)
            put("stream_options", JSONObject().apply { put("include_usage", true) })
        }
        when (thinking) {
            ThinkingOption.Disabled -> {
                put("temperature", temperature)
                put("thinking", JSONObject().apply { put("type", "disabled") })
            }
            is ThinkingOption.Enabled -> {
                put("thinking", JSONObject().apply { put("type", "enabled") })
                val effort = thinking.effort.effectiveFor(config.provider).apiValue
                if (effort != null) {
                    put("reasoning_effort", effort)
                }
            }
        }
        put("messages", JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", system)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", user)
            })
        })
    }

    private fun buildRequest(config: AiConfig, body: JSONObject, stream: Boolean): Request =
        Request.Builder()
            .url("${config.effectiveBaseUrl.trimEnd('/')}/chat/completions")
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .apply { if (stream) header("Accept", "text/event-stream") }
            .post(body.toString().toRequestBody(jsonMedia))
            .build()

    private suspend fun request(
        config: AiConfig,
        system: String,
        user: String,
        temperature: Double,
        longOutput: Boolean,
        thinking: ThinkingOption
    ): ChatResult = withContext(Dispatchers.IO) {
        val body = buildRequestBody(config, system, user, temperature, thinking, stream = false)
        val req = buildRequest(config, body, stream = false)
        val callClient = if (longOutput || thinking is ThinkingOption.Enabled) HttpClients.longRead else client
        callClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                if (resp.code == 401 || resp.code == 403) throw AppException.AiAuth()
                throw AppException.AiService()
            }
            val root = JSONObject(resp.body?.string().orEmpty())
            val message = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            val content = message?.optString("content")?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: throw AppException.AiService()
            val reasoning = message.optString("reasoning_content").trim()
            val usage = root.optJSONObject("usage")
            ChatResult(
                content = content,
                promptTokens = usage?.optInt("prompt_tokens") ?: 0,
                completionTokens = usage?.optInt("completion_tokens") ?: 0,
                reasoningContent = reasoning
            )
        }
    }

    private suspend fun requestStream(
        config: AiConfig,
        system: String,
        user: String,
        temperature: Double,
        longOutput: Boolean,
        thinking: ThinkingOption,
        onDelta: (contentDelta: String, reasoningDelta: String) -> Unit
    ): ChatResult = withContext(Dispatchers.IO) {
        val body = buildRequestBody(config, system, user, temperature, thinking, stream = true)
        val req = buildRequest(config, body, stream = true)
        val callClient = if (longOutput || thinking is ThinkingOption.Enabled) HttpClients.longRead else client
        val call = callClient.newCall(req)
        val completionHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    if (resp.code == 401 || resp.code == 403) throw AppException.AiAuth()
                    throw AppException.AiService()
                }
                val source = resp.body?.source() ?: throw AppException.AiService()
                val contentBuf = StringBuilder()
                val reasoningBuf = StringBuilder()
                var promptTokens = 0
                var completionTokens = 0

                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    val parsed = parseSseDataLine(line) ?: continue
                    if (parsed.isDone) break
                    if (parsed.promptTokens != null) promptTokens = parsed.promptTokens
                    if (parsed.completionTokens != null) completionTokens = parsed.completionTokens
                    if (parsed.content.isNotEmpty() || parsed.reasoning.isNotEmpty()) {
                        if (parsed.content.isNotEmpty()) contentBuf.append(parsed.content)
                        if (parsed.reasoning.isNotEmpty()) reasoningBuf.append(parsed.reasoning)
                        onDelta(parsed.content, parsed.reasoning)
                    }
                }

                val finalContent = contentBuf.toString().trim()
                if (finalContent.isBlank()) throw AppException.AiService()
                ChatResult(
                    content = finalContent,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    reasoningContent = reasoningBuf.toString().trim()
                )
            }
        } finally {
            completionHandle.dispose()
        }
    }
}
