package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class VendraExtendedColors(
    val success: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val cardBorder: Color,
)

private val LightExtendedColors = VendraExtendedColors(
    success = EmeraldSuccess,
    successContainer = EmeraldContainer,
    onSuccessContainer = EmeraldOnContainer,
    warning = AmberWarning,
    warningContainer = AmberContainer,
    onWarningContainer = AmberOnContainer,
    heroStart = Color(0xFF0F2B76),
    heroEnd = Color(0xFF1D4ED8),
    onHero = Color.White,
    onHeroMuted = Color(0xFFCBD5E1),
    cardBorder = Color(0xFFE2E8F0),
)

private val DarkExtendedColors = VendraExtendedColors(
    success = Color(0xFF34D399),
    successContainer = Color(0xFF064E3B),
    onSuccessContainer = Color(0xFFA7F3D0),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF78350F),
    onWarningContainer = Color(0xFFFDE68A),
    heroStart = Color(0xFF1E3A8A),
    heroEnd = Color(0xFF0F172A),
    onHero = Color(0xFFF8FAFC),
    onHeroMuted = Color(0xFF94A3B8),
    cardBorder = Color(0xFF283548),
)

val LocalVendraColors = staticCompositionLocalOf { LightExtendedColors }

private val VendraLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltOnContainer,
    secondary = ArcticInk,
    onSecondary = Color.White,
    secondaryContainer = ArcticSurfaceLow,
    onSecondaryContainer = ArcticInk,
    tertiary = IceBlueAccent,
    onTertiary = ArcticInk,
    background = ArcticBackground,
    onBackground = ArcticInk,
    surface = ArcticSurface,
    onSurface = ArcticInk,
    surfaceVariant = ArcticSurfaceLow,
    onSurfaceVariant = ArcticInkMuted,
    surfaceContainerLowest = ArcticSurface,
    surfaceContainerLow = ArcticSurfaceLow,
    surfaceContainer = ArcticSurfaceLow,
    surfaceContainerHigh = ArcticSurfaceHigh,
    outline = ArcticOutline,
    outlineVariant = ArcticOutlineVariant,
    error = CrimsonError,
    onError = Color.White,
    errorContainer = CrimsonContainer,
    onErrorContainer = CrimsonOnContainer,
)

private val VendraDarkColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color(0xFF0B1120),
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkInk,
    onSecondary = DarkBackground,
    secondaryContainer = DarkSurfaceLow,
    onSecondaryContainer = DarkInk,
    tertiary = IceBlueAccent,
    onTertiary = DarkBackground,
    background = DarkBackground,
    onBackground = DarkInk,
    surface = DarkSurface,
    onSurface = DarkInk,
    surfaceVariant = DarkSurfaceLow,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLowest = DarkSurface,
    surfaceContainerLow = DarkSurfaceLow,
    surfaceContainer = DarkSurfaceLow,
    surfaceContainerHigh = DarkSurfaceHigh,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2),
)

val VendraShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun VendraTheme(
    themeMode: String = "LIGHT",
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        "DARK" -> true
        "SYSTEM" -> isSystemInDarkTheme()
        else -> false
    }
    val colorScheme = if (darkTheme) VendraDarkColorScheme else VendraLightColorScheme
    val ext = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalVendraColors provides ext) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VendraTypography,
            shapes = VendraShapes,
            content = content,
        )
    }
}

object VendraThemeExtras {
    val colors: VendraExtendedColors
        @Composable get() = LocalVendraColors.current
}
