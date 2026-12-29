package com.lotto.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object LottoColors {
    val Primary = Color(0xFF2563EB)
    val PrimaryDark = Color(0xFF1D4ED8)
    val NavDark = Color(0xFF0F172A)
    val Success = Color(0xFF059669)
    val Warning = Color(0xFFD97706)
    val Danger = Color(0xFFDC2626)
    val SurfaceBg = Color(0xFFF8FAFC)
    val CardBg = Color(0xFFFFFFFF)
    val TabUnselected = Color(0xFFE2E8F0)
    val TextPrimary = Color(0xFF0F172A)
    val TextSecondary = Color(0xFF475569)
    val Border = Color(0xFFCBD5E1)
    val Formula1 = Color(0xFF2563EB)
    val Formula2 = Color(0xFF059669)
    val Formula3 = Color(0xFFD97706)
}

private val LightColors = lightColorScheme(
    primary = LottoColors.Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = LottoColors.Success,
    onSecondary = Color.White,
    tertiary = LottoColors.Warning,
    onTertiary = Color.White,
    background = LottoColors.SurfaceBg,
    onBackground = LottoColors.TextPrimary,
    surface = LottoColors.CardBg,
    onSurface = LottoColors.TextPrimary,
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = LottoColors.TextSecondary,
    error = LottoColors.Danger,
    onError = Color.White,
    outline = LottoColors.Border,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0F172A),
    secondary = Color(0xFF34D399),
    tertiary = Color(0xFFFBBF24),
    error = Color(0xFFF87171),
)

// Generous lineHeight prevents clipping Thai upper/lower vowels and tone marks
val LottoTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
)

val TabularNumStyle = TextStyle(
    fontFeatureSettings = "tnum",
)

@Composable
fun LottoTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = LottoTypography,
        content = content,
    )
}
