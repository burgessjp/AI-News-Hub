package com.peng.ainewshub.ui.webview

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.peng.ainewshub.R
import com.peng.ainewshub.ui.anim.Motion
import com.peng.ainewshub.ui.theme.AppAlpha
import com.peng.ainewshub.ui.theme.AppText
import org.json.JSONObject

/**
 * WebView 全屏图片灯箱 —— 普通网页与阅读模式通用。
 *
 * 工作流程:
 *  1. [injectImageLightboxScript]: 页面加载完成后注入幂等点击监听,仅拦截非链接包裹、
 *     尺寸 ≥48px 的正文大图,收集页面所有大图 URL 与 alt 经 [ImageLightboxBridge] 回传。
 *  2. [ImageLightboxOverlay]: 黑底全屏查看器,支持 HorizontalPager 左右切图、双指缩放、
 *     双击放大/还原、缩放态拖拽查看、保存图片与分享图片链接。
 */

internal data class LightboxImage(
    val url: String,
    val alt: String = ""
)

internal data class LightboxState(
    val images: List<LightboxImage>,
    val initialIndex: Int
)

internal const val IMAGE_LIGHTBOX_JS_NAME = "AndroidImageLightbox"

/** 解析 JS 回传的图集 JSON(`{index, images:[{url, alt}]}`),越界下标自动钳制,非法返回 null。 */
internal fun parseLightboxPayload(rawJson: String): LightboxState? {
    val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
    val arr = obj.optJSONArray("images") ?: return null
    val list = ArrayList<LightboxImage>(arr.length())
    for (i in 0 until arr.length()) {
        val item = arr.optJSONObject(i) ?: continue
        val url = item.optString("url").trim()
        if (url.isEmpty()) continue
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://") && !lower.startsWith("data:image/")) {
            continue
        }
        list += LightboxImage(url = url, alt = item.optString("alt").trim())
    }
    if (list.isEmpty()) return null
    val index = obj.optInt("index", 0).coerceIn(0, list.lastIndex)
    return LightboxState(images = list, initialIndex = index)
}

/**
 * 向当前页注入幂等的图片点击监听脚本。
 * 过滤规则:
 *  - 跳过 `<a>` 链接包裹的图片(不抢站内 Logo/广告/卡片跳转);
 *  - 跳过过小图标(渲染宽/高 < 48px 或原始宽/高 < 48px);
 *  - 仅收集 http(s) 与 data:image/ URL,并按 URL 去重。
 */
internal fun injectImageLightboxScript(webView: WebView) {
    val js = """
        (function(){
          if (window.__ainewshubLightboxBound) return;
          window.__ainewshubLightboxBound = true;
          function isCandidate(img) {
            if (!img || img.tagName !== 'IMG') return false;
            var src = img.currentSrc || img.src || '';
            if (!src) return false;
            var lower = src.toLowerCase();
            if (!(lower.indexOf('http://') === 0 || lower.indexOf('https://') === 0 || lower.indexOf('data:image/') === 0)) return false;
            var rect = img.getBoundingClientRect();
            if (rect.width < 48 || rect.height < 48) return false;
            if (img.naturalWidth > 0 && img.naturalWidth < 48) return false;
            if (img.naturalHeight > 0 && img.naturalHeight < 48) return false;
            return true;
          }
          document.addEventListener('click', function(e) {
            var target = e.target;
            if (!target || target.tagName !== 'IMG') return;
            if (target.closest && target.closest('a[href]')) return;
            if (!isCandidate(target)) return;
            var clickedSrc = target.currentSrc || target.src || '';
            var imgs = document.querySelectorAll('img');
            var list = [];
            var seen = {};
            var clickedIndex = -1;
            for (var i = 0; i < imgs.length; i++) {
              var im = imgs[i];
              if (im.closest && im.closest('a[href]')) continue;
              if (!isCandidate(im)) continue;
              var u = im.currentSrc || im.src || '';
              if (seen[u]) continue;
              seen[u] = true;
              if (u === clickedSrc) clickedIndex = list.length;
              list.push({ url: u, alt: (im.alt || '').trim() });
            }
            if (list.length === 0) return;
            if (clickedIndex < 0) clickedIndex = 0;
            e.preventDefault();
            e.stopPropagation();
            if (window.$IMAGE_LIGHTBOX_JS_NAME && window.$IMAGE_LIGHTBOX_JS_NAME.open) {
              window.$IMAGE_LIGHTBOX_JS_NAME.open(JSON.stringify({ index: clickedIndex, images: list }));
            }
          }, false);
        })();
    """.trimIndent()
    webView.post { webView.evaluateJavascript(js, null) }
}

/** 注入 WebView 的 JS 桥接对象,在主线程派发灯箱打开事件。 */
internal class ImageLightboxBridge(
    private val onOpen: (LightboxState) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun open(payloadJson: String?) {
        if (payloadJson.isNullOrBlank()) return
        val state = parseLightboxPayload(payloadJson) ?: return
        mainHandler.post { onOpen(state) }
    }
}

/**
 * 黑底全屏图片灯箱覆盖层(与视频全屏同语言,黑底不随 App 亮暗变化)。
 */
@Composable
internal fun ImageLightboxOverlay(
    state: LightboxState,
    refererUrl: String,
    onSaveImage: (String) -> Unit,
    onShareImage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = state.initialIndex,
        pageCount = { state.images.size }
    )
    var chromeVisible by remember { mutableStateOf(true) }
    var currentPageZoomed by remember { mutableStateOf(false) }

    val currentImage = state.images.getOrElse(pagerState.currentPage) { state.images.first() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        HorizontalPager(
            state = pagerState,
            // 仅未放大时允许 Pager 水平翻页,避免放大后拖拽查看与翻页冲突
            userScrollEnabled = !currentPageZoomed,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = state.images[page]
            ZoomableLightboxPage(
                imageUrl = item.url,
                refererUrl = refererUrl,
                isActivePage = page == pagerState.currentPage,
                onZoomChanged = { zoomed ->
                    if (page == pagerState.currentPage) currentPageZoomed = zoomed
                },
                onSingleTap = { chromeVisible = !chromeVisible }
            )
        }

        // 顶部栏:页码(多图时) + 关闭
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(Motion.SHORT)),
            exit = fadeOut(tween(Motion.SHORT)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = AppAlpha.barOverlay))
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (state.images.size > 1) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${state.images.size}",
                        style = AppText.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.webview_lightbox_close),
                    style = AppText.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // 底部栏:图片说明(如有) + 保存 / 分享
        AnimatedVisibility(
            visible = chromeVisible,
            enter = fadeIn(tween(Motion.SHORT)),
            exit = fadeOut(tween(Motion.SHORT)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = AppAlpha.barOverlay))
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                if (currentImage.alt.isNotBlank()) {
                    Text(
                        text = currentImage.alt,
                        style = AppText.caption,
                        color = Color.White.copy(alpha = AppAlpha.barOverlay),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.webview_action_save_image),
                        style = AppText.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clickable { onSaveImage(currentImage.url) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                    Text(
                        text = stringResource(R.string.common_share),
                        style = AppText.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier
                            .clickable { onShareImage(currentImage.url) }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomableLightboxPage(
    imageUrl: String,
    refererUrl: String,
    isActivePage: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    // 切走页面时复位缩放与位移
    LaunchedEffect(isActivePage) {
        if (!isActivePage) {
            scale = 1f
            offset = Offset.Zero
        } else {
            onZoomChanged(scale > 1.02f)
        }
    }

    fun clampOffset(raw: Offset, currentScale: Float): Offset {
        if (currentScale <= 1f || containerSize == IntSize.Zero) return Offset.Zero
        val maxX = containerSize.width * (currentScale - 1f) / 2f
        val maxY = containerSize.height * (currentScale - 1f) / 2f
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY)
        )
    }

    val request = remember(imageUrl, refererUrl) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .apply {
                if (refererUrl.startsWith("http://", ignoreCase = true) ||
                    refererUrl.startsWith("https://", ignoreCase = true)
                ) {
                    addHeader("Referer", refererUrl)
                }
            }
            .crossfade(true)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                            onZoomChanged(false)
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                            onZoomChanged(true)
                        }
                    }
                )
            }
            // 双指缩放 + 放大态单指拖拽(未放大时不消费单指水平滑动,让 HorizontalPager 接管翻页)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()
                        if (pointerCount >= 2 || scale > 1.02f) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4f)
                            val nextOffset = clampOffset(offset + panChange, nextScale)
                            scale = nextScale
                            offset = nextOffset
                            onZoomChanged(nextScale > 1.02f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            loading = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
            },
            error = {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.webview_lightbox_load_failed),
                        style = AppText.bodySmall,
                        color = Color.White.copy(alpha = AppAlpha.barOverlay)
                    )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                }
        )
    }
}
