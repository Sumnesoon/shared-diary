package com.ShareDiary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 日系简约复古・暖纸设计令牌：一套结构、两套配色（昼纸 / 夜纸）。
 *
 * 与网页最终视觉一致：纯色纸底、平直细框、单一复古棕主色、宋体/明朝体。
 * 功能模块不再分配彩虹色，统一收敛到主色 / 赭色 / 次级墨色。
 * 颜色统一由 [LocalPalette] 提供，组件里不写死色值。
 */
data class PaletteColors(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val surfaceHover: Color,
    val border: Color,
    val borderSoft: Color,
    val text: Color,
    val textMuted: Color,
    val textFaint: Color,
    val primary: Color,
    val primarySoft: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val success: Color,
    val successSoft: Color,
    // 六色字色
    val inkOchre: Color,
    val inkCrimson: Color,
    val inkSlate: Color,
    val inkPine: Color,
    val inkIndigo: Color,
    val inkPlum: Color,
    // 功能模块色
    val moduleWrite: Color,
    val moduleAnnotate: Color,
    val moduleComment: Color,
    val moduleMember: Color,
    val moduleHistory: Color,
    val moduleExport: Color,
    val moduleReminder: Color,
    val moduleTutorial: Color,
    val scrim: Color,
    // 篇头横幅：纸面微渐变（不再用高饱和撞色）
    val heroStart: Color,
    val heroEnd: Color,
    val onHero: Color,
    // 纸投影的暖色环境光
    val shadowAmbient: Color,
    val shadowSpot: Color
)

val LightPalette = PaletteColors(
    isDark = false,
    bg = Color(0xFFF8F3E9),
    surface = Color(0xFFFCF8EF),
    surface2 = Color(0xFFEFE5D4),
    surfaceHover = Color(0xFFE8DDC9),
    border = Color(0xFFD8CEC2),
    borderSoft = Color(0xFFE3D8C5),
    text = Color(0xFF49382D),
    textMuted = Color(0xFF766B59),
    textFaint = Color(0xFFA89A84),
    primary = Color(0xFF7A5A3E),
    primarySoft = Color(0xFFE9DECF),
    onPrimary = Color(0xFFFBF8F0),
    accent = Color(0xFF92704D),
    accentSoft = Color(0xFFEADCC7),
    danger = Color(0xFFA34B43),
    dangerSoft = Color(0xFFEFD9D0),
    success = Color(0xFF809B60),
    successSoft = Color(0xFFE3E6D5),
    inkOchre = Color(0xFF80603F),
    inkCrimson = Color(0xFF984F40),
    inkSlate = Color(0xFF4B5E64),
    inkPine = Color(0xFF5F7350),
    inkIndigo = Color(0xFF4D627D),
    inkPlum = Color(0xFF6F5B6E),
    moduleWrite = Color(0xFF7A5A3E),
    moduleAnnotate = Color(0xFF92704D),
    moduleComment = Color(0xFF92704D),
    moduleMember = Color(0xFF92704D),
    moduleHistory = Color(0xFF766B59),
    moduleExport = Color(0xFF766B59),
    moduleReminder = Color(0xFF92704D),
    moduleTutorial = Color(0xFF766B59),
    scrim = Color(0xB3201C16),
    heroStart = Color(0xFFFCF8EF),
    heroEnd = Color(0xFFEFE5D4),
    onHero = Color(0xFF49382D),
    shadowAmbient = Color(0x2E7A6A52),
    shadowSpot = Color(0x1E7A6A52)
)

val DarkPalette = PaletteColors(
    isDark = true,
    bg = Color(0xFF12110F),
    surface = Color(0xFF1B1916),
    surface2 = Color(0xFF211E1A),
    surfaceHover = Color(0xFF2A261F),
    border = Color(0xFF332E27),
    borderSoft = Color(0xFF28241F),
    text = Color(0xFFE8DFD0),
    textMuted = Color(0xFFACA18E),
    textFaint = Color(0xFF746B5D),
    primary = Color(0xFFC39A70),
    primarySoft = Color(0xFF463A2F),
    onPrimary = Color(0xFF14100C),
    accent = Color(0xFFC7AC86),
    accentSoft = Color(0xFF332B21),
    danger = Color(0xFFC97B6B),
    dangerSoft = Color(0xFF33211D),
    success = Color(0xFFA0B28B),
    successSoft = Color(0xFF1F2A22),
    inkOchre = Color(0xFFC8A277),
    inkCrimson = Color(0xFFC97B6B),
    inkSlate = Color(0xFF9EB1B8),
    inkPine = Color(0xFFA0B28B),
    inkIndigo = Color(0xFF98ACC8),
    inkPlum = Color(0xFFB5A1B8),
    moduleWrite = Color(0xFFC39A70),
    moduleAnnotate = Color(0xFFC7AC86),
    moduleComment = Color(0xFFC7AC86),
    moduleMember = Color(0xFFC7AC86),
    moduleHistory = Color(0xFFACA18E),
    moduleExport = Color(0xFFACA18E),
    moduleReminder = Color(0xFFC7AC86),
    moduleTutorial = Color(0xFFACA18E),
    scrim = Color(0xB30B0B0A),
    heroStart = Color(0xFF1B1916),
    heroEnd = Color(0xFF211E1A),
    onHero = Color(0xFFE8DFD0),
    shadowAmbient = Color(0x33000000),
    shadowSpot = Color(0x26000000)
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/**
 * 旧代码兼容层：`Palette.Bg` 这类写法保持不变，但读取的是当前主题的颜色。
 * 只能在 @Composable 里用；非 Composable 的工具函数请显式接收 [PaletteColors] 参数。
 */
object Palette {
    val Offline = Color(0xFFA9A49C)
    val Toolbar = Color(0xFF796657)
    val ToolbarInk = Color(0xFFFFF8EB)
    val Bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
    val Surface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
    val Surface2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface2
    val SurfaceHover: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surfaceHover
    val Border: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.border
    val BorderSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.borderSoft
    val Text: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text
    val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textMuted
    val TextFaint: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.textFaint
    val Primary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.primary
    val PrimarySoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.primarySoft
    val OnPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onPrimary
    val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
    val AccentSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accentSoft
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.danger
    val DangerSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.dangerSoft
    val Success: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.success
    val SuccessSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.successSoft
    val InkOchre: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkOchre
    val InkCrimson: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkCrimson
    val InkSlate: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkSlate
    val InkPine: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkPine
    val InkIndigo: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkIndigo
    val InkPlum: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkPlum

    val ModuleWrite: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleWrite
    val ModuleAnnotate: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleAnnotate
    val ModuleComment: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleComment
    val ModuleMember: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleMember
    val ModuleHistory: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleHistory
    val ModuleExport: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleExport
    val ModuleReminder: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleReminder
    val ModuleTutorial: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.moduleTutorial
    val Scrim: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.scrim
    val HeroStart: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.heroStart
    val HeroEnd: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.heroEnd
    val OnHero: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.onHero
    val ShadowAmbient: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.shadowAmbient
    val ShadowSpot: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.shadowSpot
}

internal fun PaletteColors.toColorScheme() = if (isDark) {
    darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primarySoft,
        onPrimaryContainer = primary,
        secondary = accent,
        onSecondary = Color(0xFF1A120E),
        secondaryContainer = accentSoft,
        onSecondaryContainer = accent,
        tertiary = moduleComment,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surface2,
        onSurfaceVariant = textMuted,
        outline = border,
        outlineVariant = borderSoft,
        error = danger,
        onError = Color(0xFF1A0F0E),
        errorContainer = dangerSoft,
        onErrorContainer = danger
    )
} else {
    lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primarySoft,
        onPrimaryContainer = primary,
        secondary = accent,
        onSecondary = Color(0xFFFBF9F3),
        secondaryContainer = accentSoft,
        onSecondaryContainer = inkOchre,
        tertiary = moduleComment,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surface2,
        onSurfaceVariant = textMuted,
        outline = border,
        outlineVariant = borderSoft,
        error = danger,
        onError = Color(0xFFFBF9F3),
        errorContainer = dangerSoft,
        onErrorContainer = danger
    )
}

/** 数字防抖：日期 / 字数 / 统计统一 tabular figures。 */
private const val TNUM = "tnum"

private val lightTypography = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 15.5.sp, lineHeight = 26.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = TNUM),
    labelLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = TNUM),
    labelMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = TNUM),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = TNUM)
)

/** 暗色补偿：系统字体下字重降一档（600→500、500→400、400→300），夜纸笔画更细。 */
private val darkTypography = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium),
    titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 15.5.sp, lineHeight = 26.sp, fontWeight = FontWeight.Light),
    bodyMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 23.sp, fontWeight = FontWeight.Light),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.5.sp, lineHeight = 19.sp, fontWeight = FontWeight.Light, fontFeatureSettings = TNUM),
    labelLarge = TextStyle(fontFamily = FontFamily.Serif, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = TNUM),
    labelMedium = TextStyle(fontFamily = FontFamily.Serif, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Light, fontFeatureSettings = TNUM),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.Light, fontFeatureSettings = TNUM)
)

/**
 * 全局主题。darkTheme 由用户设置（跟随系统 / 浅色 / 深色）决定。
 */
@Composable
fun SharedDiaryTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            typography = if (darkTheme) darkTypography else lightTypography,
            content = content
        )
    }
}

/** 尺寸与间距：全部固定 dp，不随视口连续变化，避免「整页缩放」的观感。 */
object Dimens {
    val Space4 = 4
    val Space8 = 8
    val Space12 = 12
    val Space16 = 16
    val Space24 = 24
    val Space32 = 32

    /** 触摸目标下限，与网页版 btn-icon 44px 对齐 */
    val TouchTarget = 48
    val TopBarHeight = 56
    val ButtonHeight = 48

    /** 与网页 --radius-xs / --radius-sm / --radius 对齐 */
    val RadiusSmall = 8
    val RadiusCard = 14
    val RadiusLarge = 18
}
internal fun PaletteColors.forSettings(): PaletteColors =
    if (isDark) this else {
        val gray = Color(0xFF62656A)
        copy(bg = Color(0xFFEAEAEA), surface = Color.White, surface2 = Color(0xFFF5F5F6),
            text = Color(0xFF353535), textMuted = gray, textFaint = Color(0xFF77797C),
            primary = gray, primarySoft = Color(0xFFE9E9EB), accent = gray,
            moduleReminder = gray, moduleWrite = gray, moduleTutorial = gray, moduleHistory = gray,
            border = Color(0xFFE1E1E3), borderSoft = Color(0xFFE8E8E8),
            shadowAmbient = Color.Black.copy(alpha = 0.10f), shadowSpot = Color.Black.copy(alpha = 0.08f))
    }
