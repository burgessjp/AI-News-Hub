package com.peng.ainewshub.data.net

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import java.util.concurrent.TimeUnit

/**
 * [UpdateDownloadService] 状态机与并发回归(Robolectric + MockWebServer)。
 *
 * 钉住前台下载服务的两条关键并发契约:
 *  1. 取消下载后状态置 Idle 且通知栏不残留 ongoing 进度通知;
 *  2. 旧下载未结束时切换到新版本,旧任务收尾不误杀新任务,新版本可完整落盘到 Done。
 */
@RunWith(RobolectricTestRunner::class)
class UpdateDownloadServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var context: Context

    @Before
    fun setUp() {
        UpdateDownloadService.resetForTest()
        server = MockWebServer()
        server.start()
        context = RuntimeEnvironment.getApplication()
    }

    @After
    fun tearDown() {
        UpdateDownloader.cancel()
        UpdateDownloadService.resetForTest()
        server.shutdown()
    }

    @Test
    fun `取消下载后状态置 Idle 且不残留通知`() {
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(4000) { 'x'.code.toByte() }))
                .throttleBody(1, 5, TimeUnit.MILLISECONDS)
        )

        val controller = Robolectric.buildService(UpdateDownloadService::class.java).create()
        val service = controller.get()

        service.onStartCommand(
            Intent(context, UpdateDownloadService::class.java)
                .setAction("com.peng.ainewshub.update.DOWNLOAD")
                .putExtra("url", server.url("/slow.apk").toString())
                .putExtra("version", "2.1.0"),
            0, 1
        )
        // 等 IO 线程跑起并产出至少一次进度
        Thread.sleep(300)

        service.onStartCommand(
            Intent(context, UpdateDownloadService::class.java)
                .setAction("com.peng.ainewshub.update.CANCEL"),
            0, 2
        )
        // 留出取消后 IO 线程收尾窗口,验证无晚到回调把通知贴回
        Thread.sleep(300)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(UpdateDownloadState.Idle, UpdateDownloadService.state.value)
        val nm = context.getSystemService(NotificationManager::class.java)
        val activeNotifications = Shadows.shadowOf(nm).allNotifications
        assertTrue("取消后不应残留进度通知,实际 ${activeNotifications.size} 条", activeNotifications.isEmpty())
        controller.destroy()
    }

    @Test
    fun `旧下载未完成时切换到新版本不被误杀且能正常完成`() {
        // 第一个响应慢速流,第二个响应为新版本完整包
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(ByteArray(4000) { 'a'.code.toByte() }))
                .throttleBody(1, 5, TimeUnit.MILLISECONDS)
        )
        val newPayload = "b".repeat(128 * 1024)
        server.enqueue(MockResponse().setBody(newPayload))

        val controller = Robolectric.buildService(UpdateDownloadService::class.java).create()
        val service = controller.get()

        service.onStartCommand(
            Intent(context, UpdateDownloadService::class.java)
                .setAction("com.peng.ainewshub.update.DOWNLOAD")
                .putExtra("url", server.url("/old.apk").toString())
                .putExtra("version", "2.1.0"),
            0, 1
        )
        Thread.sleep(200)

        // 切换到新版本下载
        service.onStartCommand(
            Intent(context, UpdateDownloadService::class.java)
                .setAction("com.peng.ainewshub.update.DOWNLOAD")
                .putExtra("url", server.url("/new.apk").toString())
                .putExtra("version", "2.2.0"),
            0, 2
        )

        val deadline = System.currentTimeMillis() + 5_000
        while (UpdateDownloadService.state.value !is UpdateDownloadState.Done &&
            System.currentTimeMillis() < deadline
        ) {
            // 驱动 Robolectric 主线程 Looper,让 withContext(IO) 切回 Main 的 continuation 执行
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val state = UpdateDownloadService.state.value
        assertTrue("新版本应进入 Done 态,实际 $state", state is UpdateDownloadState.Done)
        val done = state as UpdateDownloadState.Done
        assertEquals("2.2.0", done.version)
        assertEquals(newPayload, done.apk.readText())
        controller.destroy()
    }
}
