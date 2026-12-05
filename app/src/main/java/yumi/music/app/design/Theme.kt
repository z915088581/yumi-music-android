package yumi.music.app.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import yumi.music.R

/**
 * YUMI 视觉系统 —— 参考 BakaMusic 的 iOS 风格。
 *
 * 浅色为默认：系统灰底 + 纯白卡片 + iOS 蓝强调，大标题、无边框、弱阴影。
 * 深色保留同一套层级：纯黑底 + #1C1C1E 卡片 + 同一颗蓝。
 * 标题与正文统一使用 Manrope，字重对比代替衬线体。
 */

val Ink = Color(0xFF000000)
val InkSoft = Color(0xFF1C1C1E)
val InkRaised = Color(0xFF2C2C2E)
val InkLift = Color(0xFF3A3A3C)
val Cream = Color(0xFFFFFFFF)
val CreamDim = Color(0xFFAEAEB2)
val CreamFaint = Color(0xFF7C7C80)
val Citron = Color(0xFF0A84FF)
val CitronDeep = Color(0xFF0060DF)
val Ember = Color(0xFFFF453A)
val Sage = Color(0xFF34C759)
val Hairline = Color(0x1FFFFFFF)

val Paper = Color(0xFFF2F2F7)
val PaperRaised = Color(0xFFFFFFFF)
val PaperInk = Color(0xFF0A0A0A)
val PaperDim = Color(0xFF6C6C70)
val Moss = Color(0xFF0A84FF)

data class YumiPalette(
    val background: Color,
    val surface: Color,
    val raised: Color,
    val text: Color,
    val textDim: Color,
    val textFaint: Color,
    val accent: Color,
    val accentInk: Color,
    val ember: Color,
    val sage: Color,
    val hairline: Color,
    val isDark: Boolean,
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF0A84FF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF0A3D70),
    onPrimaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF0A84FF),
    onSecondary = Color.White,
    tertiary = Color(0xFF34C759),
    onTertiary = Color(0xFF04130A),
    background = Ink,
    onBackground = Color.White,
    surface = InkSoft,
    onSurface = Color.White,
    surfaceVariant = InkRaised,
    onSurfaceVariant = CreamDim,
    surfaceContainer = InkSoft,
    surfaceContainerHigh = InkRaised,
    surfaceContainerHighest = InkLift,
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1AFFFFFF),
    error = Color(0xFFFF453A),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0A84FF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E9FF),
    onPrimaryContainer = Color(0xFF00305C),
    secondary = Color(0xFF0A84FF),
    onSecondary = Color.White,
    tertiary = Color(0xFF34C759),
    onTertiary = Color.White,
    background = Paper,
    onBackground = PaperInk,
    surface = PaperRaised,
    onSurface = PaperInk,
    surfaceVariant = Color(0xFFE5E5EA),
    onSurfaceVariant = PaperDim,
    surfaceContainer = PaperRaised,
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFE5E5EA),
    outline = Color(0x1F000000),
    outlineVariant = Color(0x0F000000),
    error = Color(0xFFFF3B30),
)

val YumiDisplay = FontFamily(
    Font(R.font.instrument_serif, FontWeight.Normal),
    Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
)

val YumiText = FontFamily(
    Font(R.font.manrope, FontWeight.Normal),
    Font(R.font.manrope, FontWeight.Medium),
    Font(R.font.manrope, FontWeight.SemiBold),
    Font(R.font.manrope, FontWeight.Bold),
)

private val YumiTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 48.sp,
        letterSpacing = (-0.8).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.6).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.2).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 0.2.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = YumiText,
        fontWeight = FontWeight.Medium,
        fontSize = 9.5.sp,
        letterSpacing = 1.8.sp,
    ),
)

private val YumiShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(26.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(34.dp),
)

val LocalYumiPalette = staticCompositionLocalOf {
    YumiPalette(
        background = Ink,
        surface = InkSoft,
        raised = InkRaised,
        text = Cream,
        textDim = CreamDim,
        textFaint = CreamFaint,
        accent = Citron,
        accentInk = Color(0xFF15180A),
        ember = Ember,
        sage = Sage,
        hairline = Hairline,
        isDark = true,
    )
}

@Composable
fun YumiTheme(
    darkTheme: Boolean = true,
    glass: Boolean = false,
    glassStyle: GlassStyle = GlassStyle.Frosted,
    accent: Color? = null,
    content: @Composable () -> Unit,
) {
    val palette = if (glass) {
        // 毛玻璃主题：面板换成半透明白，正文色与强调色沿用 Afterglow，
        // 让「玻璃」只是材质变化，不是另一套配色。
        if (darkTheme) {
            YumiPalette(
                background = Ink,
                surface = Color(0xA62C2C2E),
                raised = Color(0xCC3A3A3C),
                text = Cream,
                textDim = CreamDim,
                textFaint = CreamFaint,
                accent = Citron,
                accentInk = Color.White,
                ember = Ember,
                sage = Sage,
                hairline = Color(0x33FFFFFF),
                isDark = true,
            )
        } else {
            YumiPalette(
                background = Paper,
                surface = Color(0xD9FFFFFF),
                raised = Color(0xF2FFFFFF),
                text = PaperInk,
                textDim = PaperDim,
                textFaint = Color(0xFF8E8E93),
                accent = Citron,
                accentInk = Color.White,
                ember = Color(0xFFFF3B30),
                sage = Color(0xFF34C759),
                hairline = Color(0x1F000000),
                isDark = false,
            )
        }
    } else if (darkTheme) {
        YumiPalette(
            background = Ink,
            surface = InkSoft,
            raised = InkRaised,
            text = Cream,
            textDim = CreamDim,
            textFaint = CreamFaint,
            accent = Citron,
            accentInk = Color.White,
            ember = Ember,
            sage = Sage,
            hairline = Hairline,
            isDark = true,
        )
    } else {
        YumiPalette(
            background = Paper,
            surface = PaperRaised,
            raised = Color(0xFFE5E5EA),
            text = PaperInk,
            textDim = PaperDim,
            textFaint = Color(0xFF8E8E93),
            accent = Citron,
            accentInk = Color.White,
            ember = Color(0xFFFF3B30),
            sage = Color(0xFF34C759),
            hairline = Color(0x14000000),
            isDark = false,
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalYumiPalette provides if (accent != null) palette.copy(accent = accent) else palette,
        LocalGlassEnabled provides glass,
        LocalGlassStyle provides glassStyle,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = YumiTypography,
            shapes = YumiShapes,
            content = content,
        )
    }
}

/** 便捷读取品牌色板。 */
val yumiColors: YumiPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalYumiPalette.current

@Composable
fun rememberDarkMode(): Boolean = isSystemInDarkTheme()
