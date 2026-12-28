package com.jk.nomark.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val BrandIndigo = Color(0xFF5457F5)
val BrandViolet = Color(0xFF8B5CF6)
val DouyinInk = Color(0xFF111827)
val XhsRed = Color(0xFFFF2442)
val SuccessGreen = Color(0xFF0B8F6A)
val SuccessGreenContainer = Color(0xFFDDF5EA)
val SuccessOnContainer = Color(0xFF0B4735)

private val LightColors = lightColorScheme(
    primary = BrandIndigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E2FF),
    onPrimaryContainer = Color(0xFF1B1A55),
    secondary = Color(0xFF0E8F7E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3F3EC),
    onSecondaryContainer = Color(0xFF003730),
    tertiary = Color(0xFFE05298),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE0EE),
    onTertiaryContainer = Color(0xFF4A0C2D),
    background = Color(0xFFF7F7FC),
    onBackground = Color(0xFF17172B),
    surface = Color.White,
    onSurface = Color(0xFF17172B),
    surfaceVariant = Color(0xFFF0F0F8),
    onSurfaceVariant = Color(0xFF666679),
    outline = Color(0xFFB9B9CC),
    outlineVariant = Color(0xFFE5E5EF),
    error = Color(0xFFD92D20),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E1),
    onErrorContainer = Color(0xFF7A1A14),
    surfaceTint = BrandIndigo,
    inverseSurface = Color(0xFF2B2B40),
    inverseOnSurface = Color(0xFFF4F4FA),
    scrim = Color.Black
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3B4FF),
    onPrimary = Color(0xFF1D1C63),
    primaryContainer = Color(0xFF353583),
    onPrimaryContainer = Color(0xFFE3E2FF),
    secondary = Color(0xFF7EDDCB),
    onSecondary = Color(0xFF003730),
    secondaryContainer = Color(0xFF0B5146),
    onSecondaryContainer = Color(0xFFD3F3EC),
    tertiary = Color(0xFFFFB1D2),
    onTertiary = Color(0xFF5B1237),
    tertiaryContainer = Color(0xFF7A2850),
    onTertiaryContainer = Color(0xFFFFE0EE),
    background = Color(0xFF0E0F1A),
    onBackground = Color(0xFFECECFF),
    surface = Color(0xFF18192A),
    onSurface = Color(0xFFECECFF),
    surfaceVariant = Color(0xFF24253A),
    onSurfaceVariant = Color(0xFFB5B5CA),
    outline = Color(0xFF57586D),
    outlineVariant = Color(0xFF2F3046),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceTint = Color(0xFFB3B4FF),
    inverseSurface = Color(0xFFECECFF),
    inverseOnSurface = Color(0xFF2B2B40),
    scrim = Color.Black
)

private val base = Typography()
private val JkTypography = base.copy(
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold)
)

@Composable
fun JkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = JkTypography,
        content = content
    )
}
