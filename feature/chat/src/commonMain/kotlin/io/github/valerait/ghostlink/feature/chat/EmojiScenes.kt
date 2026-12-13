package io.github.valerait.ghostlink.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Suppress("MagicNumber")
internal fun rollingLaughDrawing(measurer: TextMeasurer): DrawScope.(Offset, Float) -> Unit {
    val labels = listOf("LOL", "HAH", "🤣")
    val colors = listOf(Color(0xFFFF5AA8), Color(0xFF50DFFF), Color(0xFFFFD759), Color(0xFF9CFF87))
    val particles =
        List(12) { index ->
            val label = labels[index % labels.size]
            measurer.measure(label, TextStyle(fontSize = if (label == "🤣") 36.sp else 24.sp, fontWeight = FontWeight.Black))
        }
    return { origin, progress ->
        val seconds = progress * 3f
        val floor = size.height - particles.maxOf { it.size.height } / 2f
        particles.forEachIndexed { index, particle ->
            val side = if (index % 2 == 0) -1f else 1f
            val radius = particle.size.width / 2f
            val width = (size.width - radius * 2f).coerceAtLeast(1f)
            val velocity = side * size.width * (0.38f + index * 0.027f)
            val phase = (origin.x - radius + velocity * seconds).mod(width * 2f)
            val x = radius + width - abs(width - phase)
            val flight = 0.38f + index * 0.035f
            val rise = floor * (0.20f + index % 4 * 0.07f)
            val launch = (seconds / flight).coerceAtMost(1f)
            val bounce = ((seconds - flight).coerceAtLeast(0f) * (1.8f + index % 3 * 0.35f)).mod(1f)
            val y =
                origin.y + (floor - origin.y) * launch -
                    4f * rise * (launch * (1f - launch) + bounce * (1f - bounce) * (1f - progress * 0.62f))
            val position = Offset(x, y.coerceAtLeast(particle.size.height / 2f))
            val opacity = ((1f - progress) * 12f).coerceAtMost(1f)
            rotate(side * 16f * sin(seconds * 9f), pivot = position) {
                drawGlyph(particle, position, colors[index % colors.size], opacity)
            }
        }
    }
}

@Suppress("MagicNumber")
internal fun thumbsUpDrawing(measurer: TextMeasurer): DrawScope.(Offset, Float) -> Unit {
    val skinTones = listOf("👍🏻", "👍🏼", "👍🏽", "👍🏾", "👍🏿")
    val thumbs = skinTones.map { measurer.measure(it, TextStyle(fontSize = 36.sp)) }
    return { origin, progress ->
        thumbs.forEachIndexed { index, thumb ->
            val flight = ((progress - index * 0.045f) / (1f - index * 0.045f)).coerceIn(0f, 1f)
            if (flight > 0f) {
                val travel = flight * (2f - flight)
                val opacity = ((1f - flight) * 4f).coerceAtMost(1f)
                val inset = thumb.size.width / 2f
                val targetY = size.height * (0.12f + index * 0.15f)
                val left = origin + (Offset(inset, targetY) - origin) * travel
                val right = origin + (Offset(size.width - inset, targetY) - origin) * travel
                scale(-1f, 1f, pivot = left) { drawGlyph(thumb, left, Color.White, opacity) }
                drawGlyph(thumbs[thumbs.lastIndex - index], right, Color.White, opacity)
            }
        }
    }
}

@Suppress("MagicNumber")
internal fun stormDrawing(): DrawScope.(Offset, Float) -> Unit =
    { _, progress ->
        val opacity = ((1f - progress) * 10f).coerceAtMost(1f)
        val water = size.height * 0.83f
        val cloudY = size.height * 0.18f
        val wave =
            Path().apply {
                moveTo(0f, water)
                for (index in 0..48) {
                    val x = size.width * index / 48f
                    val phase = 2f * PI.toFloat() * (index / 12f + progress * 3f)
                    lineTo(x, water + size.height * 0.017f * sin(phase))
                }
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
        drawPath(wave, Color(0xFF157DC6).copy(alpha = opacity * 0.65f))
        for (index in 0 until 54) {
            val x = size.width * (index + 0.5f) / 54f
            val fall = (progress * (4.2f + index % 3 * 0.4f) + index * 0.37f).mod(1f)
            val y = cloudY + (water - cloudY) * fall
            drawLine(
                Color(0xFF79D9FF).copy(alpha = opacity * 0.85f),
                Offset(x + size.width * 0.009f, y - size.height * 0.026f),
                Offset(x, y),
                strokeWidth = size.width * 0.005f,
                cap = StrokeCap.Round,
            )
        }
        for (index in 0 until 4) {
            val center = Offset(size.width * (0.14f + index * 0.24f), cloudY)
            val radius = size.width * 0.077f
            val color = Color(0xFF64768F).copy(alpha = opacity)
            drawOval(color, center - Offset(radius * 1.65f, radius * 0.35f), Size(radius * 3.3f, radius * 1.3f))
            drawCircle(color, radius * 0.82f, center - Offset(radius * 0.65f, radius * 0.28f))
            drawCircle(color, radius, center - Offset(0f, radius * 0.57f))
            drawCircle(color, radius * 0.68f, center + Offset(radius * 0.75f, -radius * 0.13f))
        }
    }

internal fun DrawScope.drawGlyph(
    glyph: TextLayoutResult,
    position: Offset,
    color: Color = Color.White,
    alpha: Float = 1f,
) {
    drawText(glyph, color = color, alpha = alpha, topLeft = position - Offset(glyph.size.width / 2f, glyph.size.height / 2f))
}
