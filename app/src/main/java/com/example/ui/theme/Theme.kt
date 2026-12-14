package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val LightColorScheme = lightColorScheme(
    primary = NavyBlue,
    onPrimary = IndianWhite,
    primaryContainer = NavyContainer,
    onPrimaryContainer = OnNavyContainer,
    secondary = Saffron,
    onSecondary = TextBlack,
    secondaryContainer = SaffronContainer,
    onSecondaryContainer = OnSaffronContainer,
    tertiary = IndianGreen,
    onTertiary = IndianWhite,
    tertiaryContainer = IndianGreenContainer,
    onTertiaryContainer = OnIndianGreenContainer,
    background = LightBackground,
    onBackground = TextBlack,
    surface = SurfaceWhite,
    onSurface = TextBlack,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = TextMuted,
    outline = OutlineLight,
    error = StatusRed,
    onError = IndianWhite,
    errorContainer = StatusRedContainer,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColorScheme = darkColorScheme(
    primary = Saffron,
    onPrimary = TextBlack,
    primaryContainer = NavyBlueLight,
    onPrimaryContainer = IndianWhite,
    secondary = Color(0xFFFFB76B),
    onSecondary = TextBlack,
    secondaryContainer = Color(0xFF4A2800),
    onSecondaryContainer = SaffronContainer,
    tertiary = Color(0xFF4ADE80),
    onTertiary = TextBlack,
    tertiaryContainer = Color(0xFF0A4A04),
    onTertiaryContainer = IndianGreenContainer,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextMuted,
    outline = DarkOutline,
    error = Color(0xFFF87171),
    onError = TextBlack
)

val HighwayEyeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun HighwayEyeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = HighwayEyeTypography,
        shapes = HighwayEyeShapes,
        content = content
    )
}
