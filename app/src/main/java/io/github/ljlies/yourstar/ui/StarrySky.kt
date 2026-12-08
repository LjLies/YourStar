// SPDX-FileCopyrightText: 2026 LjL
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.ljlies.yourstar.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private class SkyStar(val x: Float, val y: Float, val size: Float, val phase: Float, val colour: Int, val sparkle: Boolean)

/** The same sky every time: the stars don't jump around between screens. */
private val stars: List<SkyStar> = Random(1977).let { r ->
    List(110) {
        val sparkle = it < 7
        SkyStar(
            x = r.nextFloat(), y = r.nextFloat(),
            size = if (sparkle) 1.6f + r.nextFloat() * 1.6f else 0.6f + r.nextFloat() * r.nextFloat() * 1.6f,
            phase = r.nextFloat(), colour = r.nextInt(3), sparkle = sparkle,
        )
    }
}

/** A sky gradient with slowly twinkling stars, behind [content]. */
@Composable
fun StarrySky(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val sky = LocalSky.current
    val t by rememberInfiniteTransition(label = "twinkle").animateFloat(
        0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    val brush = remember(sky) { Brush.verticalGradient(listOf(sky.skyTop, sky.skyBottom)) }
    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(brush)
            // By day the stars are faint glints, mostly up high; at night they fill the sky
            val strength = if (sky.dark) 1f else 0.85f
            for (s in stars) {
                val y = if (sky.dark) s.y else s.y * s.y
                val twinkle = 0.55f + 0.45f * sin(2 * PI * (t + s.phase)).toFloat()
                val alpha = (strength * twinkle * if (sky.dark) 1f else (1f - y * 0.7f)).coerceIn(0f, 1f)
                val colour = sky.starDots[s.colour]
                val c = Offset(s.x * size.width, y * size.height)
                if (s.sparkle) sparkle(c, s.size * density, colour, alpha)
                else drawCircle(colour, radius = s.size * density, center = c, alpha = alpha)
            }
        }
        // Text drawn straight on the sky (not on a card) needs the sky's text colour
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) { content() }
    }
}

/** A four-pointed glint. */
private fun DrawScope.sparkle(c: Offset, r: Float, colour: Color, alpha: Float) {
    val w = r * 0.22f
    val p = Path().apply {
        moveTo(c.x, c.y - r * 2)
        quadraticTo(c.x + w, c.y - w, c.x + r * 2, c.y)
        quadraticTo(c.x + w, c.y + w, c.x, c.y + r * 2)
        quadraticTo(c.x - w, c.y + w, c.x - r * 2, c.y)
        quadraticTo(c.x - w, c.y - w, c.x, c.y - r * 2)
        close()
    }
    drawCircle(colour, radius = r * 1.4f, center = c, alpha = alpha * 0.18f)
    drawPath(p, colour, alpha = alpha)
}
