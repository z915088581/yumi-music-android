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
 * YUMI 2.0 视觉系统 ——「Afterglow / 余烬」。
 *
 * 不是通用的紫渐变 AI 风：以近黑暖炭为底，奶油纸白做正文，
 * 青柠黄（Citron）作为唯一高饱和重音，余烬橙只用于「正在播放」。
 * 标题使用高对比 Instrument Serif，界面文字使用 Manrope。
 */

val Ink = Color(0xFF0C0B0A)
val InkSoft = Color(0xFF141210)
val InkRaised = Color(0xFF1C1916)
val InkLift = Color(0xFF25211D)
val Cream = Color(0xFFF4EEE4)
val CreamDim = Color(0xFFAFA79B)
val CreamFaint = Color(0xFF6E675E)
val Citron = Color(0xFFDDF46A)
val CitronDeep = Color(0xFFB4CE3F)
val Ember = Color(0xFFFF7A55)
val Sage = Color(0xFF8FB9AE)
val Hairline = Color(0x1FFFFFFF)

val Paper = Color(0xFFF3EDE3)
val PaperRaised = Color(0xFFFFFBF3)
val PaperInk = Color(0xFF191612)
val PaperDim = Color(0xFF6E655B)
val Moss = Color(0xFF3E5B2A)

/** 设置里的主题色选项：默认森林绿，其余用于强调色换肤。 */
data class ThemeAccent(
    val id: String,
    val label: String,
    val color: Color,
    val ink: Color,
)

val themeAccents = listOf(
    ThemeAccent("moss", "森林绿", Moss, PaperRaised),
    ThemeAccent("ocean", "海盐蓝", Color(0xFF2E6E9E), Color.White),
    ThemeAccent("ember", "余烬橙", Color(0xFFB8562F), Color.White),
    ThemeAccent("plum", "葡萄紫", Color(0xFF6B4A93), Color.White),
    ThemeAccent("rose", "玫瑰红", Color(0xFFB04A64), Color.White),
    ThemeAccent("amber", "琥珀金", Color(0xFF936713), Color.White),
    ThemeAccent("teal", "松石青", Color(0xFF1F6F6B), Color.White),
)

fun themeAccentById(id: String?): ThemeAccent =
    themeAccents.firstOrNull { it.id == id } ?: themeAccents.first()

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
    primary = Citron,
    onPrimary = Color(0xFF15180A),
    primaryContainer = Color(0xFF3A431A),
    onPrimaryContainer = Citron,
    secondary = Ember,
    onSecondary = Color(0xFF2A0F07),
    tertiary = Sage,
    onTertiary = Color(0xFF0A1C18),
    background = Ink,
    onBackground = Cream,
    surface = InkSoft,
    onSurface = Cream,
    surfaceVariant = InkRaised,
    onSurfaceVariant = CreamDim,
    surfaceContainer = InkSoft,
    surfaceContainerHigh = InkRaised,
    surfaceContainerHighest = InkLift,
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1AFFFFFF),
    error = Color(0xFFFF8A80),
)

private val LightScheme = lightColorScheme(
    primary = Moss,
    onPrimary = PaperRaised,
    primaryContainer = Color(0xFFDCE7C4),
    onPrimaryContainer = Color(0xFF15200B),
    secondary = Color(0xFFB4441F),
    onSecondary = PaperRaised,
    tertiary = Color(0xFF2F5C4E),
    onTertiary = PaperRaised,
    background = Paper,
    onBackground = PaperInk,
    surface = PaperRaised,
    onSurface = PaperInk,
    surfaceVariant = Color(0xFFEAE3D7),
    onSurfaceVariant = PaperDim,
    surfaceContainer = PaperRaised,
    surfaceContainerHigh = Color(0xFFEFE8DC),
    surfaceContainerHighest = Color(0xFFE5DDD0),
    outline = Color(0x33191612),
    outlineVariant = Color(0x14191612),
    error = Color(0xFFB3261E),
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
        fontFamily = YumiDisplay,
        fontWeight = FontWeight.Normal,
        fontSize = 64.sp,
        lineHeight = 62.sp,
        letterSpacing = (-1.2).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = YumiDisplay,
        fontSize = 48.sp,
        lineHeight = 48.sp,
        letterSpacing = (-0.8).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = YumiDisplay,
        fontSize = 38.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = YumiDisplay,
        fontSize = 32.sp,
        lineHeight = 34.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = YumiDisplay,
        fontSize = 27.sp,
        lineHeight = 30.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = YumiDisplay,
        fontSize = 23.sp,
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
    accent: ThemeAccent? = null,
    content: @Composable () -> Unit,
) {
    val basePalette = if (glass) {
        // 毛玻璃主题：面板换成半透明白，正文色与强调色沿用 Afterglow，
        // 让「玻璃」只是材质变化，不是另一套配色。
        if (darkTheme) {
            YumiPalette(
                background = Ink,
                surface = Color(0x14FFFFFF),
                raised = Color(0x24FFFFFF),
                text = Cream,
                textDim = Color(0xC7AFA79B),
                textFaint = Color(0x8A8A8177),
                accent = Citron,
                accentInk = Color(0xFF15180A),
                ember = Ember,
                sage = Sage,
                hairline = Color(0x5CFFFFFF),
                isDark = true,
            )
        } else {
            YumiPalette(
                background = Paper,
                // 全软件通透：面板底色只留薄薄一层，由液体玻璃折射/模糊和环境光承担质感。
                surface = Color(0x2EFFFFFF),
                raised = Color(0x47FFFFFF),
                text = PaperInk,
                textDim = PaperDim,
                textFaint = Color(0xFF8C8175),
                accent = Moss,
                accentInk = PaperRaised,
                ember = Color(0xFFB4441F),
                sage = Color(0xFF2F5C4E),
                hairline = Color(0xB8FFFFFF),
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
            accentInk = Color(0xFF15180A),
            ember = Ember,
            sage = Sage,
            hairline = Hairline,
            isDark = true,
        )
    } else {
        YumiPalette(
            background = Paper,
            surface = PaperRaised,
            raised = Color(0xFFEFE8DC),
            text = PaperInk,
            textDim = PaperDim,
            textFaint = Color(0xFF9C9184),
            accent = Moss,
            accentInk = PaperRaised,
            ember = Color(0xFFB4441F),
            sage = Color(0xFF2F5C4E),
            hairline = Color(0x1F191612),
            isDark = false,
        )
    }

    val palette = if (accent != null) {
        basePalette.copy(accent = accent.color, accentInk = accent.ink)
    } else basePalette

    // 玻璃模式下 Material 组件也沿用透明色板，避免默认的实色白底把通透页面切成一块块实心板。
    val baseScheme = if (darkTheme) DarkScheme else LightScheme
    val scheme = if (glass) {
        baseScheme.copy(
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.raised,
            onSurfaceVariant = palette.textDim,
            surfaceContainer = palette.surface,
            surfaceContainerHigh = palette.raised,
            surfaceContainerHighest = palette.raised,
            outline = palette.textFaint.copy(alpha = 0.6f),
            outlineVariant = palette.hairline,
            surfaceTint = Color.Transparent,
        )
    } else baseScheme

    androidx.compose.runtime.CompositionLocalProvider(
        LocalYumiPalette provides palette,
        LocalGlassEnabled provides glass,
        LocalGlassStyle provides glassStyle,
    ) {
        MaterialTheme(
            colorScheme = scheme,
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
