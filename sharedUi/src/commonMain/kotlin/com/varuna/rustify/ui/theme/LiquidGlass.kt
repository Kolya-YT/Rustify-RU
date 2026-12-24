package com.varuna.rustify.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Shared liquid-glass treatment for surfaces used by every Compose target.
 *
 * Compose Multiplatform does not expose a portable backdrop-vibrancy API on every target, so this
 * uses a translucent layered tint, a fine specular edge and a soft elevation instead of claiming
 * native OS blur where the platform cannot provide it.
 */
fun Modifier.liquidGlass(
    shape: Shape = RoundedCornerShape(20.dp)
): Modifier = this
    .shadow(elevation = 14.dp, shape = shape, clip = false)
    .clip(shape)
    .background(
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.13f),
                Color(0xFFB7D7FF).copy(alpha = 0.055f),
                Color(0xFF1DB954).copy(alpha = 0.035f),
                Color.White.copy(alpha = 0.045f)
            )
        ),
        shape
    )
    .border(
        width = 1.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.34f),
                Color.White.copy(alpha = 0.09f),
                Color(0xFFB8D7FF).copy(alpha = 0.19f),
                Color.White.copy(alpha = 0.16f)
            )
        ),
        shape = shape
    )
