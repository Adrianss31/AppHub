package io.github.adrianss31.apphub.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.adrianss31.apphub.R

@Immutable
data class HubPalette(
    val paper: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val ink: Color,
    val ink2: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val isDark: Boolean,
)

val LightHubPalette = HubPalette(
    paper = Color(0xFFF7F5EF),
    surface = Color(0xFFEFECE4),
    surfaceHigh = Color(0xFFE6E2D8),
    ink = Color(0xFF141513),
    ink2 = Color(0xFF2C2E2A),
    muted = Color(0xFF62645D),
    line = Color(0xFFDCD8CE),
    accent = Color(0xFF0F766E),
    onAccent = Color(0xFFF7F5EF),
    accentSoft = Color(0xFFDFF0EC),
    warning = Color(0xFFB45309),
    warningSoft = Color(0xFFF8EBD6),
    danger = Color(0xFFB93827),
    dangerSoft = Color(0xFFF9E3DF),
    isDark = false,
)

val DarkHubPalette = HubPalette(
    paper = Color(0xFF111210),
    surface = Color(0xFF191B18),
    surfaceHigh = Color(0xFF232622),
    ink = Color(0xFFF2EFE9),
    ink2 = Color(0xFFD5D2CA),
    muted = Color(0xFF95938B),
    line = Color(0xFF292C27),
    accent = Color(0xFF2DD4BF),
    onAccent = Color(0xFF0A1F1D),
    accentSoft = Color(0xFF132C28),
    warning = Color(0xFFF59E0B),
    warningSoft = Color(0xFF2D2312),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF311917),
    isDark = true,
)

val LocalHubColors = staticCompositionLocalOf { LightHubPalette }

val DisplayFont = FontFamily(
    Font(R.font.bricolage_display_bold, FontWeight.Bold),
)

val BodyFont = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
)

val MonoFont = FontFamily(
    Font(R.font.geist_mono_regular, FontWeight.Normal),
    Font(R.font.geist_mono_medium, FontWeight.Medium),
)

object HubType {
    val screenTitle = TextStyle(
        fontFamily = DisplayFont,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp,
    )
    val sectionTitle = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    )
    val rowTitle = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 21.sp,
    )
    val body = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    )
    val caption = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
    val label = TextStyle(
        fontFamily = BodyFont,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
    val mono = TextStyle(
        fontFamily = MonoFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
    val monoMedium = TextStyle(
        fontFamily = MonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = "tnum",
    )
}

object HubTheme {
    val colors: HubPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalHubColors.current
}

private fun materialScheme(p: HubPalette) = if (p.isDark) {
    darkColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accentSoft,
        onPrimaryContainer = p.ink,
        secondary = p.ink,
        onSecondary = p.paper,
        secondaryContainer = p.surfaceHigh,
        onSecondaryContainer = p.ink,
        tertiary = p.warning,
        onTertiary = p.paper,
        tertiaryContainer = p.warningSoft,
        onTertiaryContainer = p.ink,
        background = p.paper,
        onBackground = p.ink,
        surface = p.paper,
        onSurface = p.ink,
        surfaceVariant = p.surface,
        onSurfaceVariant = p.muted,
        surfaceContainerLowest = p.paper,
        surfaceContainerLow = p.surface,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surfaceHigh,
        surfaceContainerHighest = p.surfaceHigh,
        outline = p.line,
        outlineVariant = p.line,
        error = p.danger,
        onError = p.paper,
        errorContainer = p.dangerSoft,
        onErrorContainer = p.ink,
        surfaceTint = Color.Transparent,
    )
} else {
    lightColorScheme(
        primary = p.accent,
        onPrimary = p.onAccent,
        primaryContainer = p.accentSoft,
        onPrimaryContainer = p.ink,
        secondary = p.ink,
        onSecondary = p.paper,
        secondaryContainer = p.surfaceHigh,
        onSecondaryContainer = p.ink,
        tertiary = p.warning,
        onTertiary = p.paper,
        tertiaryContainer = p.warningSoft,
        onTertiaryContainer = p.ink,
        background = p.paper,
        onBackground = p.ink,
        surface = p.paper,
        onSurface = p.ink,
        surfaceVariant = p.surface,
        onSurfaceVariant = p.muted,
        surfaceContainerLowest = p.paper,
        surfaceContainerLow = p.surface,
        surfaceContainer = p.surface,
        surfaceContainerHigh = p.surfaceHigh,
        surfaceContainerHighest = p.surfaceHigh,
        outline = p.line,
        outlineVariant = p.line,
        error = p.danger,
        onError = p.paper,
        errorContainer = p.dangerSoft,
        onErrorContainer = p.ink,
        surfaceTint = Color.Transparent,
    )
}

private val HubMaterialTypography = Typography(
    headlineSmall = HubType.screenTitle,
    titleLarge = HubType.sectionTitle,
    titleMedium = HubType.rowTitle,
    bodyLarge = HubType.body,
    bodyMedium = HubType.body,
    bodySmall = HubType.caption,
    labelLarge = HubType.label,
    labelMedium = HubType.label,
    labelSmall = HubType.mono,
)

@Composable
fun AppHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkHubPalette else LightHubPalette
    CompositionLocalProvider(LocalHubColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme(palette),
            typography = HubMaterialTypography,
            content = content,
        )
    }
}
