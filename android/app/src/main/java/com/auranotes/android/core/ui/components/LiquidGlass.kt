package com.auranotes.android.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auranotes.android.core.ui.theme.LocalAuraPalette
import com.auranotes.android.core.ui.theme.LocalMenuOpacity

/**
 * Aura Notes Liquid Glass surface container.
 * Uses user-configurable menu opacity with subtle specular sheen, crisp inner rim,
 * and soft ambient shadow. Falls back cleanly to a higher-opacity tinted surface
 * when [solid] is true or when rendering over SurfaceView on older Android APIs.
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(9999.dp),
    thick: Boolean = false,
    solid: Boolean = false,
    elevation: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalAuraPalette.current
    val opacity = LocalMenuOpacity.current

    // Note: Compose graphicsLayer RenderEffect blurs its own subtree rather than backdrop behind it,
    // so over a hardware SurfaceView we tune crisp translucent frosted fill + specular sheen + rim
    // for maximum legibility at 120Hz with zero readback jank.
    val baseFill = if (solid) {
        palette.surfaceSolid
    } else {
        val alphaBoost = if (thick) 0.56f else 0.42f
        val targetAlpha = (opacity + alphaBoost).coerceIn(0.42f, 0.96f)
        (if (thick) palette.glassThickTint else palette.glassTint).copy(alpha = targetAlpha)
    }

    val sheenBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (palette.isDark) 0.14f else 0.36f),
            Color.White.copy(alpha = if (palette.isDark) 0.02f else 0.04f),
            Color.White.copy(alpha = if (palette.isDark) 0.07f else 0.16f)
        )
    )

    val rimColor = if (solid) palette.uiLine else palette.glassRimBorder

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = shape,
                ambientColor = palette.glassShadow,
                spotColor = palette.glassShadow
            )
            .clip(shape)
            .background(baseFill)
            .background(sheenBrush)
            .border(width = 0.75.dp, color = rimColor, shape = shape),
        content = content
    )
}
