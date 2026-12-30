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
data class FinanceSemanticColors(
    val inflow: Color,
    val inflowContainer: Color,
    val onInflowContainer: Color,
    val outflow: Color,
    val outflowContainer: Color,
    val onOutflowContainer: Color,
    val caution: Color,
    val cautionContainer: Color,
    val onCautionContainer: Color,
    val transfer: Color,
    val transferContainer: Color,
    val onTransferContainer: Color,
    val cardBorder: Color,
    val isDark: Boolean
)

private val LightSemantic = FinanceSemanticColors(
    inflow = EmeraldPrimaryLight,
    inflowContainer = EmeraldContainerLight,
    onInflowContainer = OnEmeraldContainerLight,
    outflow = CrimsonOutflowLight,
    outflowContainer = CrimsonContainerLight,
    onOutflowContainer = OnCrimsonContainerLight,
    caution = AmberCautionLight,
    cautionContainer = AmberContainerLight,
    onCautionContainer = OnAmberContainerLight,
    transfer = SlateTransferLight,
    transferContainer = SlateContainerLight,
    onTransferContainer = OnSlateContainerLight,
    cardBorder = LightOutlineVariant,
    isDark = false
)

private val DarkSemantic = FinanceSemanticColors(
    inflow = EmeraldPrimaryDark,
    inflowContainer = EmeraldContainerDark,
    onInflowContainer = OnEmeraldContainerDark,
    outflow = CrimsonOutflowDark,
    outflowContainer = CrimsonContainerDark,
    onOutflowContainer = OnCrimsonContainerDark,
    caution = AmberCautionDark,
    cautionContainer = AmberContainerDark,
    onCautionContainer = OnAmberContainerDark,
    transfer = SlateTransferDark,
    transferContainer = SlateContainerDark,
    onTransferContainer = OnSlateContainerDark,
    cardBorder = DarkOutlineVariant,
    isDark = true
)

val LocalFinanceColors = staticCompositionLocalOf { LightSemantic }

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = EmeraldContainerLight,
    onPrimaryContainer = OnEmeraldContainerLight,
    secondary = SlateTransferLight,
    onSecondary = Color.White,
    secondaryContainer = SlateContainerLight,
    onSecondaryContainer = OnSlateContainerLight,
    tertiary = AmberCautionLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberContainerLight,
    onTertiaryContainer = OnAmberContainerLight,
    error = CrimsonOutflowLight,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = OnCrimsonContainerLight,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant
)

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = Color(0xFF042114),
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = OnEmeraldContainerDark,
    secondary = SlateTransferDark,
    onSecondary = Color(0xFF062533),
    secondaryContainer = SlateContainerDark,
    onSecondaryContainer = OnSlateContainerDark,
    tertiary = AmberCautionDark,
    onTertiary = Color(0xFF281E00),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    error = CrimsonOutflowDark,
    onError = Color(0xFF3E0B0A),
    errorContainer = CrimsonContainerDark,
    onErrorContainer = OnCrimsonContainerDark,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

private val AboutMoneyShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun AboutMoneyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semantics = if (darkTheme) DarkSemantic else LightSemantic

    CompositionLocalProvider(LocalFinanceColors provides semantics) {
        MaterialTheme(
            colorScheme = scheme,
            typography = AboutMoneyTypography,
            shapes = AboutMoneyShapes,
            content = content
        )
    }
}
