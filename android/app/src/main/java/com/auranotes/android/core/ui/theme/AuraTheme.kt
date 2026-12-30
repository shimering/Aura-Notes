package com.auranotes.android.core.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val LocalAuraPalette = staticCompositionLocalOf { LightAuraPalette }
val LocalMenuOpacity = staticCompositionLocalOf { 0.25f }

object AuraMotion {
    fun <T> springStandard() = spring<T>(
        dampingRatio = 0.88f,
        stiffness = 460f
    )

    fun <T> springPop() = spring<T>(
        dampingRatio = 0.68f,
        stiffness = 520f
    )

    val quickSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMedium
    )
}

private val AuraLightColorScheme = lightColorScheme(
    primary = Color(0xFF5E32A8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE8FC),
    onPrimaryContainer = Color(0xFF422982),
    secondary = Color(0xFF7C3AED),
    onSecondary = Color.White,
    background = Color(0xFFEFEEE9),
    onBackground = Color(0xFF201B2E),
    surface = Color(0xFFFFFEFB),
    onSurface = Color(0xFF201B2E),
    surfaceVariant = Color(0xFFF4F4F3),
    onSurfaceVariant = Color(0xFF5D556E),
    outline = Color(0x1F382456),
    error = Color(0xFFB91C1C),
    errorContainer = Color(0xFFFFE4E6)
)

private val AuraDarkColorScheme = darkColorScheme(
    primary = Color(0xFFE1CCFF),
    onPrimary = Color(0xFF2E125E),
    primaryContainer = Color(0xFF3E2968),
    onPrimaryContainer = Color(0xFFF3EEF9),
    secondary = Color(0xFFA78BFA),
    onSecondary = Color(0xFF1C1033),
    background = Color(0xFF141319),
    onBackground = Color(0xFFF3EEF9),
    surface = Color(0xFF1C1C1F),
    onSurface = Color(0xFFF3EEF9),
    surfaceVariant = Color(0xFF26262B),
    onSurfaceVariant = Color(0xFFC2B7D0),
    outline = Color(0x29FFFFFF),
    error = Color(0xFFFCA5A5),
    errorContainer = Color(0x33EF4444)
)

private val AuraTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold
    )
)

@Composable
fun AuraNotesTheme(
    darkTheme: Boolean,
    menuOpacity: Float = 0.25f,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkAuraPalette else LightAuraPalette
    val colorScheme = if (darkTheme) AuraDarkColorScheme else AuraLightColorScheme

    CompositionLocalProvider(
        LocalAuraPalette provides palette,
        LocalMenuOpacity provides menuOpacity.coerceIn(0.10f, 1.0f)
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AuraTypography,
            content = content
        )
    }
}
