package com.peng.ainewshub.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.peng.ainewshub.ui.anim.Motion

/**
 * App 实际明暗态([AiNewsHubTheme] 的 darkTheme 参数,用户 ThemeMode 解析结果,
 * 而非系统 uiMode)—— 旁路色板的深浅判断统一改读它,修复强制浅/深色模式下
 * `isSystemInDarkTheme()` 与界面错配的问题。
 */
val LocalAppDarkTheme = staticCompositionLocalOf { false }

/**
 * App 主题入口 —— 「纸墨日报」单一风格(Color.kt 亮/暗双 scheme)。
 *
 * 不做动态取色与多皮肤:编辑色板是固定品牌资产,壁纸派生色会破坏纸墨身份
 * (v1.4.0 随日刊化改版移除,决策记录见 CHANGELOG)。字体恒纸墨宋体
 * ([FontFamily.Serif],中文回退 Noto Serif CJK);字体族设置已删,不可切换。
 *
 * @param fontScale 字号整体缩放(设置页「字号」档位),同时作用于 [AppTextStyles]
 *        与 [AppTypography](MD3 typography)的 fontSize/lineHeight —— 只缩这两项,
 *        字重/字距不动,避免组件内部错位;此前 typography 不缩放,导致约 80 处
 *        `MaterialTheme.typography` 调用与 AppText 同屏字号层级倒挂。
 */
@Composable
fun AiNewsHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    fontScale: Float = 1f,
    content: @Composable () -> Unit
) {
    val targetColors = if (darkTheme) DarkColors else LightColors
    // 浅/深色切换做 300ms 柔和色彩过渡(常态 target 不变零动画开销),告别切换时的生硬闪变
    val colorScheme = animateColorScheme(targetColors)

    // 纸墨混排(标题/正文 Serif + 元信息/控件 SansSerif)+ lining 数字 + 字号缩放同源应用
    val typography = remember(fontScale) {
        AppTypography.withEditorialFontFamilies().withLiningNumerals().withFontScale(fontScale)
    }
    // 语义字号层:与 typography 同源,标题/正文走 Serif,短评/元信息走 SansSerif
    val appTextStyles = remember(fontScale) {
        AppTextStyles(fontScale = fontScale)
    }

    CompositionLocalProvider(
        LocalAppTextStyles provides appTextStyles,
        LocalAppDarkTheme provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = AppShapes,
            content = content
        )
    }
}

/**
 * 将一个 [Typography] 里每个 [TextStyle] 的 fontFeatureSettings 统一置为
 * lining numerals(`lnum`)。
 *
 * 纸墨宋体(Noto Serif CJK)的默认数字是 oldstyle(不等高:1/2 偏高、3/4 下沉),
 * 排名列与分数/时间等数字文本高低参差。`lnum` 把数字切回等高形态,只影响字形
 * 不影响排版 metric,对 CJK 文字无作用,可全局应用。
 */
private fun Typography.withLiningNumerals(): Typography = copy(
    displayLarge = displayLarge.withLnum(),
    displayMedium = displayMedium.withLnum(),
    displaySmall = displaySmall.withLnum(),
    headlineLarge = headlineLarge.withLnum(),
    headlineMedium = headlineMedium.withLnum(),
    headlineSmall = headlineSmall.withLnum(),
    titleLarge = titleLarge.withLnum(),
    titleMedium = titleMedium.withLnum(),
    titleSmall = titleSmall.withLnum(),
    bodyLarge = bodyLarge.withLnum(),
    bodyMedium = bodyMedium.withLnum(),
    bodySmall = bodySmall.withLnum(),
    labelLarge = labelLarge.withLnum(),
    labelMedium = labelMedium.withLnum(),
    labelSmall = labelSmall.withLnum()
)

private fun TextStyle.withLnum(): TextStyle =
    if (fontFeatureSettings == "lnum") this else copy(fontFeatureSettings = "lnum")

/**
 * 纸墨混排字体分配:展示/标题/正文与摘要短评([display*]/[headline*]/[title*]/[body*])
 * 统一用纸墨宋体([FontFamily.Serif])保持阅读书卷感;仅极小标签与元信息控件
 * ([labelLarge]/[labelMedium]/[labelSmall])用无衬线([FontFamily.SansSerif])提升屏显清晰度。
 */
private fun Typography.withEditorialFontFamilies(): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = FontFamily.Serif),
    displayMedium = displayMedium.copy(fontFamily = FontFamily.Serif),
    displaySmall = displaySmall.copy(fontFamily = FontFamily.Serif),
    headlineLarge = headlineLarge.copy(fontFamily = FontFamily.Serif),
    headlineMedium = headlineMedium.copy(fontFamily = FontFamily.Serif),
    headlineSmall = headlineSmall.copy(fontFamily = FontFamily.Serif),
    titleLarge = titleLarge.copy(fontFamily = FontFamily.Serif),
    titleMedium = titleMedium.copy(fontFamily = FontFamily.Serif),
    titleSmall = titleSmall.copy(fontFamily = FontFamily.Serif),
    bodyLarge = bodyLarge.copy(fontFamily = FontFamily.Serif),
    bodyMedium = bodyMedium.copy(fontFamily = FontFamily.Serif),
    bodySmall = bodySmall.copy(fontFamily = FontFamily.Serif),
    labelLarge = labelLarge.copy(fontFamily = FontFamily.SansSerif),
    labelMedium = labelMedium.copy(fontFamily = FontFamily.SansSerif),
    labelSmall = labelSmall.copy(fontFamily = FontFamily.SansSerif)
)

/**
 * 将一个 [Typography] 里每个 [TextStyle] 的 fontSize/lineHeight 乘以 [scale]。
 *
 * 设置页「字号」档位的 MD3 typography 侧实现,与 [AppTextStyles] 的缩放规则一致:
 * 只缩 fontSize/lineHeight,字重/字距不动。scale = 1(默认档)时原样返回,不产生
 * 新 Typography 实例。
 */
private fun Typography.withFontScale(scale: Float): Typography = copy(
    displayLarge = displayLarge.scaled(scale),
    displayMedium = displayMedium.scaled(scale),
    displaySmall = displaySmall.scaled(scale),
    headlineLarge = headlineLarge.scaled(scale),
    headlineMedium = headlineMedium.scaled(scale),
    headlineSmall = headlineSmall.scaled(scale),
    titleLarge = titleLarge.scaled(scale),
    titleMedium = titleMedium.scaled(scale),
    titleSmall = titleSmall.scaled(scale),
    bodyLarge = bodyLarge.scaled(scale),
    bodyMedium = bodyMedium.scaled(scale),
    bodySmall = bodySmall.scaled(scale),
    labelLarge = labelLarge.scaled(scale),
    labelMedium = labelMedium.scaled(scale),
    labelSmall = labelSmall.scaled(scale)
)

/** fontSize/lineHeight 按 [scale] 缩放;scale = 1 时返回自身(默认档零开销)。 */
private fun TextStyle.scaled(scale: Float): TextStyle =
    if (scale == 1f) this else copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)

@Composable
private fun Color.animateThemeColor(): Color =
    animateColorAsState(
        targetValue = this,
        animationSpec = tween(durationMillis = Motion.MEDIUM, easing = Motion.EmphasizedDecel),
        label = "theme_color"
    ).value

/** 对 [ColorScheme] 的语义色槽做 300ms 柔和过渡,避免浅/深色切换瞬时闪变。 */
@Composable
private fun animateColorScheme(target: ColorScheme): ColorScheme = target.copy(
    primary = target.primary.animateThemeColor(),
    onPrimary = target.onPrimary.animateThemeColor(),
    primaryContainer = target.primaryContainer.animateThemeColor(),
    onPrimaryContainer = target.onPrimaryContainer.animateThemeColor(),
    secondary = target.secondary.animateThemeColor(),
    onSecondary = target.onSecondary.animateThemeColor(),
    secondaryContainer = target.secondaryContainer.animateThemeColor(),
    onSecondaryContainer = target.onSecondaryContainer.animateThemeColor(),
    tertiary = target.tertiary.animateThemeColor(),
    onTertiary = target.onTertiary.animateThemeColor(),
    tertiaryContainer = target.tertiaryContainer.animateThemeColor(),
    onTertiaryContainer = target.onTertiaryContainer.animateThemeColor(),
    error = target.error.animateThemeColor(),
    onError = target.onError.animateThemeColor(),
    errorContainer = target.errorContainer.animateThemeColor(),
    onErrorContainer = target.onErrorContainer.animateThemeColor(),
    background = target.background.animateThemeColor(),
    onBackground = target.onBackground.animateThemeColor(),
    surface = target.surface.animateThemeColor(),
    onSurface = target.onSurface.animateThemeColor(),
    surfaceVariant = target.surfaceVariant.animateThemeColor(),
    onSurfaceVariant = target.onSurfaceVariant.animateThemeColor(),
    outline = target.outline.animateThemeColor(),
    outlineVariant = target.outlineVariant.animateThemeColor(),
    surfaceDim = target.surfaceDim.animateThemeColor(),
    surfaceBright = target.surfaceBright.animateThemeColor(),
    surfaceContainerLowest = target.surfaceContainerLowest.animateThemeColor(),
    surfaceContainerLow = target.surfaceContainerLow.animateThemeColor(),
    surfaceContainer = target.surfaceContainer.animateThemeColor(),
    surfaceContainerHigh = target.surfaceContainerHigh.animateThemeColor(),
    surfaceContainerHighest = target.surfaceContainerHighest.animateThemeColor(),
    inverseSurface = target.inverseSurface.animateThemeColor(),
    inverseOnSurface = target.inverseOnSurface.animateThemeColor(),
    inversePrimary = target.inversePrimary.animateThemeColor()
)
