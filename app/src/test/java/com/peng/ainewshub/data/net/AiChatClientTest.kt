package com.peng.ainewshub.data.net

import com.peng.ainewshub.data.AppException
import com.peng.ainewshub.data.prefs.AiConfig
import com.peng.ainewshub.data.prefs.AiProvider
import com.peng.ainewshub.data.prefs.AiReasoningEffort
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [AiChatClient.chat] 成功路径与错误分类回归(纯 JVM + MockWebServer,对齐
 * UpdateDownloaderTest 惯例;URL 取自 [AiConfig.effectiveBaseUrl],把 baseUrl
 * 指向 MockWebServer 即可,无需注入改造)。
 *
 * 钉住「设置 → AI 服务 → 测试连接」依赖的契约:
 *  1. 200 + 合法 choices → 成功,正文/usage 解析正确(请求头鉴权、路径拼接);
 *  2. 401/403 → AppException.AiAuth(测试连接据此提示检查 Key);
 *  3. 500 / 空 content → AppException.AiService(不把服务端故障伪装成鉴权问题)。
 */
class AiChatClientTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun config() = AiConfig(
        provider = AiProvider.DEEPSEEK,
        baseUrl = server.url("/v1").toString(),
        apiKey = "sk-test",
        model = "deepseek-flash"
    )

    @Test
    fun `成功响应解析正文与用量且请求带鉴权头`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"message":{"content":"pong"}}],
                    "usage":{"prompt_tokens":5,"completion_tokens":2}}"""
            )
        )

        val result = AiChatClient().chat(config(), "You are a connectivity probe.", "ping", temperature = 0.0)

        assertTrue(result.isSuccess)
        result.onSuccess { r ->
            assertEquals("pong", r.content)
            assertEquals(5, r.promptTokens)
            assertEquals(2, r.completionTokens)
        }
        val recorded = server.takeRequest()
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-test", recorded.getHeader("Authorization"))
    }

    @Test
    fun `401 归因为鉴权失败`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))

        val result = AiChatClient().chat(config(), "s", "u")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is AppException.AiAuth)
    }

    @Test
    fun `500 与空 content 均归因为服务故障`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"message":{"content":"  "}}]}""")
        )

        val first = AiChatClient().chat(config(), "s", "u")
        assertTrue(first.exceptionOrNull() is AppException.AiService)

        val second = AiChatClient().chat(config(), "s", "u")
        assertTrue(second.exceptionOrNull() is AppException.AiService)
    }

    @Test
    fun `开启思考模式携带 thinking 与 reasoning_effort 且解析 reasoning_content`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"choices":[{"message":{"content":"结论","reasoning_content":"先分析再总结"}}],
                    "usage":{"prompt_tokens":100,"completion_tokens":50}}"""
            )
        )

        val result = AiChatClient().chat(
            config = config(),
            system = "sys",
            user = "usr",
            longOutput = true,
            thinking = AiChatClient.ThinkingOption.Enabled(AiReasoningEffort.HIGH)
        )

        assertTrue(result.isSuccess)
        val chat = result.getOrThrow()
        assertEquals("结论", chat.content)
        assertEquals("先分析再总结", chat.reasoningContent)

        val reqBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("enabled", reqBody.getJSONObject("thinking").getString("type"))
        assertEquals("high", reqBody.getString("reasoning_effort"))
        assertFalse(reqBody.has("temperature"))
    }

    @Test
    fun `思考模式 effort 为 DEFAULT 时不传 reasoning_effort`() = runBlocking {
        server.enqueue(
            MockResponse().setBody("""{"choices":[{"message":{"content":"ok"}}]}""")
        )

        AiChatClient().chat(
            config = config(),
            system = "s",
            user = "u",
            thinking = AiChatClient.ThinkingOption.Enabled(AiReasoningEffort.DEFAULT)
        )
        val firstBody = JSONObject(server.takeRequest().body.readUtf8())
        assertEquals("enabled", firstBody.getJSONObject("thinking").getString("type"))
        assertFalse(firstBody.has("reasoning_effort"))
    }

    @Test
    fun `parseSseDataLine 解析增量正文思考链用量与结束标记`() {
        assertEquals(null, parseSseDataLine(""))
        assertEquals(null, parseSseDataLine(": keep-alive"))
        assertEquals(null, parseSseDataLine("event: ping"))
        assertTrue(parseSseDataLine("data: [DONE]")?.isDone == true)

        val delta = parseSseDataLine(
            """data: {"choices":[{"delta":{"reasoning_content":"思路","content":"正文"}}],"usage":{"prompt_tokens":12,"completion_tokens":8}}"""
        )
        assertEquals("正文", delta?.content)
        assertEquals("思路", delta?.reasoning)
        assertEquals(12, delta?.promptTokens)
        assertEquals(8, delta?.completionTokens)
        assertFalse(delta?.isDone == true)
    }

    @Test
    fun `chatStream 流式聚合思维链正文与用量且携带 stream 参数`() = runBlocking {
        val sse = buildString {
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":"先看"}}]}""")
            appendLine()
            appendLine("""data: {"choices":[{"delta":{"reasoning_content":"标题"}}]}""")
            appendLine("""data: {"choices":[{"delta":{"content":"核心"}}]}""")
            appendLine("""data: {"choices":[{"delta":{"content":"结论"}}]}""")
            appendLine("""data: {"choices":[],"usage":{"prompt_tokens":80,"completion_tokens":30}}""")
            appendLine("data: [DONE]")
        }
        server.enqueue(
            MockResponse()
                .addHeader("Content-Type", "text/event-stream")
                .setBody(sse)
        )

        val receivedContent = StringBuilder()
        val receivedReasoning = StringBuilder()
        val result = AiChatClient().chatStream(
            config = config(),
            system = "sys",
            user = "usr",
            thinking = AiChatClient.ThinkingOption.Enabled(AiReasoningEffort.LOW)
        ) { c, r ->
            receivedContent.append(c)
            receivedReasoning.append(r)
        }

        assertTrue(result.isSuccess)
        val chat = result.getOrThrow()
        assertEquals("核心结论", chat.content)
        assertEquals("先看标题", chat.reasoningContent)
        assertEquals("核心结论", receivedContent.toString())
        assertEquals("先看标题", receivedReasoning.toString())
        assertEquals(80, chat.promptTokens)
        assertEquals(30, chat.completionTokens)

        val reqBody = JSONObject(server.takeRequest().body.readUtf8())
        assertTrue(reqBody.getBoolean("stream"))
        assertTrue(reqBody.getJSONObject("stream_options").getBoolean("include_usage"))
    }
}
