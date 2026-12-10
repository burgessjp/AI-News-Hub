package com.peng.ainewshub.data.source

import com.peng.ainewshub.data.AppException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.nio.charset.StandardCharsets.UTF_8

/**
 * [ArchiveHttpClient] 取数骨架回归(MockWebServer + 真实归档 fixture)。
 *
 * fixture 取自数据仓库真实批次(repo/ 裁剪,见 app/src/test/resources/fixtures/),
 * 覆盖四组语义:
 *  1. index 寻址 → 快照拉取 → items 映射(fetchItemsList)
 *  2. 缓存与刷新:TTL 缓存复用 / force 的锁内去重窗口 / 窗口外真实重打
 *  3. 错误分野:HTTP 错误直接抛(不兜底)vs 传输层失败读盘兜底并置 offlineMode
 *  4. 根级独立文件:trends「成功才写」404 → null;history 三索引结构映射
 */
@RunWith(RobolectricTestRunner::class)
class ArchiveHttpClientTest {

    /** gitcode REST 路径前缀(与被测端点拼法一致,fixture 按去掉前缀后的仓库相对路径存放)。 */
    private val pathPrefix = "/api/v5/repos/peng1818/AI-News-Hub-Data/raw/"

    /** 按请求路径读取 fixture;支持逐用例覆写(错误码 / 内容替换)。 */
    private inner class FixtureDispatcher : Dispatcher() {

        /** 已命中的仓库相对路径记录(统计请求数用)。 */
        val hits = mutableListOf<String>()

        /** 覆写规则:相对路径 → 响应;命中即短路 fixture。 */
        val overrides = mutableMapOf<String, MockResponse>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            val rel = (request.path ?: "").substringAfter(pathPrefix).substringBefore("?")
            overrides[rel]?.let { return it }
            val stream = javaClass.classLoader?.getResourceAsStream("fixtures/$rel")
                ?: return MockResponse().setResponseCode(404)
            hits += rel
            return MockResponse().setResponseCode(200)
                .setBody(String(stream.readBytes(), UTF_8))
        }
    }

    /** 断网模拟:指向必然连接拒绝的本地端口,传输层失败即 IOException(与真实断网同语义)。 */
    private val deadBaseUrl = "http://127.0.1:1${pathPrefix.trimEnd('/')}"

    private lateinit var server: MockWebServer
    private lateinit var dispatcher: FixtureDispatcher

    @Before
    fun setUp() {
        server = MockWebServer()
        dispatcher = FixtureDispatcher()
        server.dispatcher = dispatcher
        server.start()
        // 磁盘缓存初始化到 Robolectric 应用(断网兜底与当日缓存用例依赖真实落盘),每用例前清空隔离
        ArchiveDiskCache.init(RuntimeEnvironment.getApplication())
        ArchiveDiskCache.clearForTest()
        ArchiveHttpClient.reconfigureForTest(server.url(pathPrefix.trimEnd('/')).toString())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun indexHits(): Int = dispatcher.hits.count { it == "index.json" }

    // ===== 1. 基本取数 =====

    @Test
    fun `fetchItemsList 经 index 寻址拉快照并映射条目`() = runBlocking {
        val (fetchedAt, titles) = ArchiveHttpClient.fetchItemsList("hackernews") { obj, _ ->
            obj.optString("title").takeIf { it.isNotBlank() }
        }
        assertEquals(5, titles.size) // fixture 裁剪为 5 条
        assertTrue(titles.first().isNotBlank())
        // fetched_at_ms 取快照字段(非当前时刻兜底)
        assertEquals(1_787_972_486_201L, fetchedAt)
        // 两次请求:index.json + 快照本体
        assertEquals(2, dispatcher.hits.size)
    }

    @Test
    fun `fetchLatestPaths 返回全量源指针`() = runBlocking {
        val paths = ArchiveHttpClient.fetchLatestPaths()
        assertEquals(8, paths.size) // fixture index 保留全部 8 源 latest 指针
        assertTrue(paths.getValue("hackernews").endsWith("-data.json"))
    }

    // ===== 2. 缓存与刷新语义 =====

    @Test
    fun `index 两分钟 TTL 内复用不重打网络`() = runBlocking {
        ArchiveHttpClient.fetchLatestSnapshot("hackernews")
        ArchiveHttpClient.fetchLatestSnapshot("hackernews")
        ArchiveHttpClient.fetchLatestSnapshot("github-trending") // 快照不同,index 仍复用
        assertEquals(1, indexHits())
        assertEquals(3, dispatcher.hits.size) // index 1 次 + 两个快照各 1 次
    }

    @Test
    fun `force 在锁内去重窗口内复用刚刷新的 index`() = runBlocking {
        ArchiveHttpClient.fetchLatestSnapshot("hackernews")
        // 紧接着 force:窗口 2s 内不重复打网络(8 源并发下拉只发 1 次 index)
        ArchiveHttpClient.fetchLatestSnapshot("hackernews", force = true)
        assertEquals(1, indexHits())
    }

    @Test
    fun `force 超过去重窗口后真实重打网络`() = runBlocking {
        ArchiveHttpClient.fetchLatestSnapshot("hackernews")
        Thread.sleep(2_100) // 越过 FORCE_FETCH_DEDUP_MS(2s)
        ArchiveHttpClient.fetchLatestSnapshot("hackernews", force = true)
        assertEquals(2, indexHits())
        assertFalse(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `fetchItemsList force 透传绕过 TTL 真实重打 index`() = runBlocking {
        ArchiveHttpClient.fetchItemsList("hackernews") { obj, _ ->
            obj.optString("title").takeIf { it.isNotBlank() }
        }
        Thread.sleep(2_100) // 越过 FORCE_FETCH_DEDUP_MS(2s),TTL 2 分钟内 force 也须重打
        ArchiveHttpClient.fetchItemsList("hackernews", force = true) { obj, _ ->
            obj.optString("title").takeIf { it.isNotBlank() }
        }
        // index 真打两次;快照路径不变命中路径缓存,仅 1 次快照请求
        assertEquals(2, indexHits())
        assertEquals(3, dispatcher.hits.size)
    }

    // ===== 3. 错误分野与兜底 =====

    @Test
    fun `HTTP 层错误直接抛 Network 不读盘兜底`() = runBlocking {
        dispatcher.overrides["index.json"] = MockResponse().setResponseCode(500)
        val error = runCatching { ArchiveHttpClient.fetchLatestSnapshot("hackernews") }.exceptionOrNull()
        assertTrue(error is AppException.Network)
        assertFalse(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `快照 items 为空抛 NoData`() = runBlocking {
        dispatcher.overrides["hackernews/2026-08-29/11-01-data.json"] = MockResponse().setResponseCode(200)
            .setBody("""{"fetched_at_ms":1,"items":[]}""")
        val error = runCatching { ArchiveHttpClient.fetchLatestSnapshot("hackernews") }.exceptionOrNull()
        assertTrue(error is AppException.NoData)
    }

    @Test
    fun `断网时读盘兜底返回旧数据并置 offlineMode`() = runBlocking {
        // 1) 网络成功一次 → index/快照 write-through 落盘(Robolectric cacheDir)
        ArchiveHttpClient.fetchLatestSnapshot("hackernews")
        // 2) 清内存缓存(等价进程重启后仅剩磁盘)并断网(连接拒绝 = IOException)
        ArchiveHttpClient.reconfigureForTest(deadBaseUrl)
        // 3) force 走网络失败 → 传输层 IOException → 读盘命中,返回旧快照
        val snapshot = ArchiveHttpClient.fetchLatestSnapshot("hackernews", force = true)
        assertEquals(5, snapshot.optJSONArray("items")!!.length())
        assertTrue(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `429 限流读盘兜底返回旧数据并置 offlineMode`() = runBlocking {
        // 1) 网络成功一次 → write-through 落盘;2) 服务端改回 429(匿名配额被
        // WAF 打满的真实形态)→ 限流与断网同档:读盘兜底,不整页 Error
        ArchiveHttpClient.fetchTodayBundle()
        dispatcher.overrides["today.json"] = MockResponse().setResponseCode(429)
        Thread.sleep(2_100) // 越过 force 锁内去重窗口,force 才会真打网络吃到 429
        val bundle = ArchiveHttpClient.fetchTodayBundle(force = true)
        assertNotNull(bundle)
        assertTrue(bundle!!.has("sources"))
        assertTrue(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `429 无盘上兜底抛 RateLimited`() = runBlocking {
        // 盘上无缓存(唯一 cacheKey,不受其它用例落盘影响)+ 429 → 如实抛
        // RateLimited(UI「访问受限」文案)
        dispatcher.overrides["unique-429-probe.json"] = MockResponse().setResponseCode(429)
        val error = runCatching {
            ArchiveFetcher.fetchJsonWithDiskFallback(
                "unique-429-probe.json",
                server.url(pathPrefix.trimEnd('/') + "/unique-429-probe.json").toString(),
                "读取探针失败"
            )
        }.exceptionOrNull()
        assertTrue(error is AppException.RateLimited)
        assertFalse(ArchiveHttpClient.offlineMode.value)
    }

    // ===== 4. 根级独立文件 =====

    @Test
    fun `trends 成功才写语义 404 返回 null 存在则返回内容`() = runBlocking {
        dispatcher.overrides["trends.json"] = MockResponse().setResponseCode(404)
        assertNull(ArchiveHttpClient.fetchLatestTrends())
        dispatcher.overrides.remove("trends.json")
        val trends = ArchiveHttpClient.fetchLatestTrends()
        assertNotNull(trends)
        assertTrue(trends!!.has("keywords"))
    }

    @Test
    fun `今日聚合包 成功才写语义 404 返回 null 存在则返回内容`() = runBlocking {
        dispatcher.overrides["today.json"] = MockResponse().setResponseCode(404)
        assertNull(ArchiveHttpClient.fetchTodayBundle())
        dispatcher.overrides.remove("today.json")
        val bundle = ArchiveHttpClient.fetchTodayBundle(force = true)
        assertNotNull(bundle)
        assertTrue(bundle!!.has("overview"))
        assertTrue(bundle.has("sources"))
        assertTrue(bundle.has("weekly"))
    }

    @Test
    fun `history 与 overview_history 结构映射`() = runBlocking {
        val history = ArchiveHttpClient.fetchHistory()
        assertEquals(setOf("hackernews", "github-trending"), history.keys) // fixture 裁剪为 2 源
        assertEquals(3, history.getValue("hackernews").size) // 每源 3 个日期

        val overview = ArchiveHttpClient.fetchOverviewHistory()
        assertEquals(3, overview.size)
        assertEquals("2026-08-29/11-01-data.json", overview.getValue("2026-08-29"))
    }

    @Test
    fun `每日合刊索引 404 返回空 map 且 fetchDailyBundle 返回 null`() = runBlocking {
        dispatcher.overrides["daily_history.json"] = MockResponse().setResponseCode(404)
        assertTrue(ArchiveHttpClient.fetchDailyHistory().isEmpty())
        assertNull(ArchiveHttpClient.fetchDailyBundle("2026-08-29"))
    }

    @Test
    fun `fetchDailyBundle 命中后按路径缓存复用不重复打网络`() = runBlocking {
        dispatcher.overrides["daily_history.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"2026-08-29":"2026-08-29/11-01-data.json"}""")
        dispatcher.overrides["daily/2026-08-29/11-01-data.json"] = MockResponse()
            .setResponseCode(200)
            .setBody(
                """{"schemaVersion":1,"date":"2026-08-29","generatedAt":100,"dataFetchedAt":100,""" +
                    """"overview":{"digest":"d","items":[{"title":"t","url":"https://a.com","source":"hackernews"}]},""" +
                    """"sources":{"hackernews":{"fetchedAtMs":100,"summary":[{"title":"s","desc":"d","url":"https://a.com"}]}}}"""
            )

        val before = server.requestCount
        val first = ArchiveHttpClient.fetchDailyBundle("2026-08-29")
        val second = ArchiveHttpClient.fetchDailyBundle("2026-08-29")
        assertNotNull(first)
        assertNotNull(second)
        assertEquals("2026-08-29", first!!.getString("date"))
        assertTrue(first.has("overview"))
        assertTrue(first.has("sources"))
        // daily_history.json 1 次 + daily/2026-08-29/11-01-data.json 1 次 = 共 2 次
        assertEquals(2, server.requestCount - before)
        // 不在索引中的日期直接返回 null 且不打新请求
        assertNull(ArchiveHttpClient.fetchDailyBundle("2026-08-01"))
        assertEquals(2, server.requestCount - before)
    }

    @Test
    fun `今日聚合包 按数据generatedAt判定当日缓存 凌晨旧数据不锁死 今日新批次冷启动0请求`() = runBlocking {
        val now = System.currentTimeMillis()
        val yesterday = now - 25L * 3600 * 1000

        // 1) 凌晨新批次尚未生成:远端返回的仍是昨日数据(generatedAt = 昨天)
        dispatcher.overrides["today.json"] = MockResponse().setResponseCode(200)
            .setBody("""{"schema":1,"generatedAt":$yesterday,"overview":{"digest":"old","items":[]}}""")
        val earlyMorning = ArchiveHttpClient.fetchTodayBundle()
        assertEquals("old", earlyMorning!!.getJSONObject("overview").getString("digest"))
        val afterEarly = server.requestCount

        // 2) 早上流水线产出今日新批次(generatedAt = 今天),用户再次冷启动:
        //    盘上旧数据虽然是今天凌晨落盘的,但 generatedAt 是昨天 → 自动重新打网拿到今日新数据
        dispatcher.overrides["today.json"] = MockResponse().setResponseCode(200)
            .setBody("""{"schema":1,"generatedAt":$now,"overview":{"digest":"fresh","items":[]}}""")
        ArchiveHttpClient.reconfigureForTest(server.url(pathPrefix.trimEnd('/')).toString())
        val morning = ArchiveHttpClient.fetchTodayBundle()
        assertEquals("fresh", morning!!.getJSONObject("overview").getString("digest"))
        assertEquals(afterEarly + 1, server.requestCount)

        // 3) 当日再次冷启动:盘上数据 generatedAt 已是今天 → 直接命中盘缓存,0 网络请求且非离线态
        ArchiveHttpClient.reconfigureForTest(server.url(pathPrefix.trimEnd('/')).toString())
        val secondToday = ArchiveHttpClient.fetchTodayBundle()
        assertEquals("fresh", secondToday!!.getJSONObject("overview").getString("digest"))
        assertEquals(afterEarly + 1, server.requestCount)
        assertFalse(ArchiveHttpClient.offlineMode.value)

        // 4) 命中当日盘缓存后立刻手动下拉刷新(force=true),无需等 2s 去重窗口,马上真实重打网络
        val refreshed = ArchiveHttpClient.fetchTodayBundle(force = true)
        assertNotNull(refreshed)
        assertEquals(afterEarly + 2, server.requestCount)
    }

    @Test
    fun `不可变归档本体跨冷启动直读磁盘缓存不打网络且不受7天过期限制`() = runBlocking {
        dispatcher.overrides["daily_history.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"2026-08-29":"2026-08-29/11-01-data.json"}""")
        dispatcher.overrides["daily/2026-08-29/11-01-data.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"schemaVersion":1,"date":"2026-08-29","overview":{"items":[{"title":"t","url":"https://a.com"}]}}""")

        // 1) 首次请求落盘
        assertNotNull(ArchiveHttpClient.fetchDailyBundle("2026-08-29"))
        val afterFirst = server.requestCount

        // 2) 模拟 30 天后冷启动(归档本体路径不可变,仍应 0 网络请求直接复用)
        ArchiveDiskCache.setLastModifiedForTest(
            "daily/2026-08-29/11-01-data.json",
            System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        )
        ArchiveHttpClient.reconfigureForTest(server.url(pathPrefix.trimEnd('/')).toString())
        // 直接按路径拉归档本体(如周刊/过刊/历史热词已看过的期次)
        val cached = ArchiveHttpClient.fetchSnapshot("daily", "2026-08-29/11-01-data.json", arrayField = null)
        assertEquals("2026-08-29", cached.getString("date"))
        assertEquals(afterFirst, server.requestCount)
        assertFalse(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `滚动索引与热词当日再次冷启动直读磁盘缓存不打网络`() = runBlocking {
        val now = System.currentTimeMillis()
        val today = ArchiveDiskCache.beijingDateString(now)
        dispatcher.overrides["trends.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"generatedAt":$now,"keywords":[{"term":"ai","display":"AI","total":10,"daysActive":2,"daily":[5,5],"trend":"flat","items":[]}]}""")
        dispatcher.overrides["daily_history.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"$today":"$today/08-00-data.json"}""")
        dispatcher.overrides["weekly_history.json"] = MockResponse()
            .setResponseCode(200)
            .setBody("""{"2026-08-24":"2026-08-24/08-00-data.json"}""")

        assertNotNull(ArchiveHttpClient.fetchLatestTrends())
        assertEquals(1, ArchiveHttpClient.fetchDailyHistory().size)
        assertEquals(1, ArchiveHttpClient.fetchWeeklyHistory().size)
        val afterFirst = server.requestCount

        // 清内存缓存模拟当日再次冷启动 → 均命中当日盘缓存,0 网络请求
        ArchiveHttpClient.reconfigureForTest(server.url(pathPrefix.trimEnd('/')).toString())
        assertNotNull(ArchiveHttpClient.fetchLatestTrends())
        assertEquals(1, ArchiveHttpClient.fetchDailyHistory().size)
        assertEquals(1, ArchiveHttpClient.fetchWeeklyHistory().size)
        assertEquals(afterFirst, server.requestCount)
        assertFalse(ArchiveHttpClient.offlineMode.value)
    }

    @Test
    fun `clearMemoryCaches 配合清理磁盘后同进程内立即重新请求网络`() = runBlocking {
        assertNotNull(ArchiveHttpClient.fetchTodayBundle())
        val afterFirst = server.requestCount

        ArchiveDiskCache.clearForTest()
        ArchiveHttpClient.clearMemoryCaches()

        assertNotNull(ArchiveHttpClient.fetchTodayBundle())
        assertEquals(afterFirst + 1, server.requestCount)
    }
}
