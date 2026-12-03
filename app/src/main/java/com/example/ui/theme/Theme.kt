package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class SupremeExtendedColors(
    val cyanAccent: Color,
    val tealPulse: Color,
    val amberCharge: Color,
    val coralDischarge: Color,
    val emeraldHealthy: Color,
    val violetNetwork: Color,
    val cardBorder: Color,
    val elevatedSurface: Color
)

val LocalSupremeColors = staticCompositionLocalOf {
    SupremeExtendedColors(
        cyanAccent = CyanElectric,
        tealPulse = TealPulse,
        amberCharge = AmberCharge,
        coralDischarge = CoralDischarge,
        emeraldHealthy = EmeraldHealthy,
        violetNetwork = VioletNetwork,
        cardBorder = NavyCardBorder,
        elevatedSurface = NavyElevated
    )
}

private val DarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = NavyVoid,
    primaryContainer = NavyElevated,
    onPrimaryContainer = CyanElectric,
    secondary = TealPulse,
    onSecondary = NavyVoid,
    secondaryContainer = Color(0xFF0E2F36),
    onSecondaryContainer = TealPulse,
    tertiary = BlueVolt,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF172554),
    onTertiaryContainer = Color(0xFFBFDBFE),
    background = NavyVoid,
    onBackground = TextPrimaryDark,
    surface = NavyDeep,
    onSurface = TextPrimaryDark,
    surfaceVariant = NavySurface,
    onSurfaceVariant = TextSecondaryDark,
    outline = NavyCardBorder,
    outlineVariant = Color(0xFF1A2A42),
    error = CoralDischarge,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F3FC),
    onPrimaryContainer = Color(0xFF003645),
    secondary = TealSecondaryLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF003D33),
    tertiary = BlueTertiaryLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDBEAFE),
    onTertiaryContainer = Color(0xFF1E3A8A),
    background = LightBackground,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = TextSecondaryLight,
    outline = LightBorder,
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White
)

val SupremeShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun SupremeOnTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extended = if (darkTheme) {
        SupremeExtendedColors(
            cyanAccent = CyanElectric,
            tealPulse = TealPulse,
            amberCharge = AmberCharge,
            coralDischarge = CoralDischarge,
            emeraldHealthy = EmeraldHealthy,
            violetNetwork = VioletNetwork,
            cardBorder = NavyCardBorder,
            elevatedSurface = NavyElevated
        )
    } else {
        SupremeExtendedColors(
            cyanAccent = CyanPrimaryLight,
            tealPulse = TealSecondaryLight,
            amberCharge = Color(0xFFD97706),
            coralDischarge = Color(0xFFDC2626),
            emeraldHealthy = Color(0xFF059669),
            violetNetwork = Color(0xFF7C3AED),
            cardBorder = LightBorder,
            elevatedSurface = LightSurfaceVariant
        )
    }

    CompositionLocalProvider(LocalSupremeColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SupremeTypography,
            shapes = SupremeShapes,
            content = content
        )
    }
}
