package com.turbo.download.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.turbo.download.domain.model.AppThemeMode

// Brand Navy & Blue Tokens
val TurboNavyPrimary = Color(0xFF073B78)
val TurboBlueSecondary = Color(0xFF075B91)
val TurboElectricCyan = Color(0xFF0EA5E9)
val TurboSkyAccent = Color(0xFF38BDF8)

// Status Semantic Colors
val StatusEmerald = Color(0xFF10B981)
val StatusAmber = Color(0xFFF59E0B)
val StatusCrimson = Color(0xFFEF4444)

@Immutable
data class TurboExtendedColors(
    val heroStart: Color,
    val heroEnd: Color,
    val heroAccent: Color,
    val cardBorder: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val danger: Color,
    val dangerContainer: Color,
    val info: Color,
    val infoContainer: Color
)

private val LightExtendedColors = TurboExtendedColors(
    heroStart = TurboNavyPrimary,
    heroEnd = TurboBlueSecondary,
    heroAccent = TurboSkyAccent,
    cardBorder = Color(0xFFDCE5F0),
    success = Color(0xFF047857),
    successContainer = Color(0xFFD1FAE5),
    warning = Color(0xFFB45309),
    warningContainer = Color(0xFFFEF3C7),
    danger = Color(0xFFB91C1C),
    dangerContainer = Color(0xFFFEE2E2),
    info = Color(0xFF0369A1),
    infoContainer = Color(0xFFE0F2FE)
)

private val DarkExtendedColors = TurboExtendedColors(
    heroStart = TurboNavyPrimary,
    heroEnd = TurboBlueSecondary,
    heroAccent = TurboSkyAccent,
    cardBorder = Color(0xFF1C3554),
    success = Color(0xFF34D399),
    successContainer = Color(0xFF064E3B),
    warning = Color(0xFFFBBF24),
    warningContainer = Color(0xFF78350F),
    danger = Color(0xFFF87171),
    dangerContainer = Color(0xFF7F1D1D),
    info = Color(0xFF38BDF8),
    infoContainer = Color(0xFF0B3B61)
)

val LocalTurboColors = staticCompositionLocalOf { LightExtendedColors }

private val LightColorScheme = lightColorScheme(
    primary = TurboNavyPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FA),
    onPrimaryContainer = Color(0xFF04224A),
    secondary = TurboBlueSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2ECFA),
    onSecondaryContainer = Color(0xFF042E4C),
    tertiary = TurboElectricCyan,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0F2FE),
    onTertiaryContainer = Color(0xFF073B78),
    background = Color(0xFFF3F6FA),
    onBackground = Color(0xFF0D1B2A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0D1B2A),
    surfaceVariant = Color(0xFFE8EFF7),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFDCE5F0),
    error = Color(0xFFDC2626),
    onError = Color.White
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = TurboNavyPrimary,
    onPrimaryContainer = Color(0xFFEAF3FF),
    secondary = Color(0xFF38BDF8),
    onSecondary = Color(0xFF041D33),
    secondaryContainer = TurboBlueSecondary,
    onSecondaryContainer = Color(0xFFE0F4FF),
    tertiary = TurboSkyAccent,
    onTertiary = Color(0xFF042033),
    background = Color(0xFF061121),
    onBackground = Color(0xFFF4F8FC),
    surface = Color(0xFF0B1A30),
    onSurface = Color(0xFFF4F8FC),
    surfaceVariant = Color(0xFF122642),
    onSurfaceVariant = Color(0xFF9FB4CC),
    outline = Color(0xFF28466B),
    outlineVariant = Color(0xFF19304E),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A)
)

val DisplaySansFont = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val MonoMetricsFont = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

val TurboTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    titleSmall = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = DisplaySansFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = MonoMetricsFont,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = MonoMetricsFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

val TurboShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TurboDownloadTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }

    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme
    val extendedColors = if (useDark) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalTurboColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TurboTypography,
            shapes = TurboShapes,
            content = content
        )
    }
}
