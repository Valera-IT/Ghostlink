package io.github.valerait.ghostlink.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

private val flowerPositions =
    listOf(
        Offset(0.72f, 0.73f),
        Offset(0.28f, 0.54f),
        Offset(0.73f, 0.29f),
        Offset(0.25f, 0.82f),
        Offset(0.51f, 0.40f),
    )

@Suppress("MagicNumber")
internal fun hummingbirdDrawing(measurer: TextMeasurer): DrawScope.(Offset, Float) -> Unit {
    val flowers = listOf("🌺", "🌼", "🌷", "🌸", "🌻").map { measurer.measure(it, TextStyle(fontSize = 35.sp)) }
    return { origin, progress ->
        val centers = flowerPositions.map { Offset(it.x * size.width, it.y * size.height) }
        val fade = ((1f - progress) * 8f).coerceAtMost(1f)
        flowers.forEachIndexed { index, flower ->
            val growth = ((progress - index * 0.035f) * 6f).coerceIn(0f, 1f)
            val center = centers[index]
            if (growth > 0f) {
                scale(growth, growth, pivot = center) { drawGlyph(flower, center, alpha = fade) }
            }
        }

        val reach = 28.dp.toPx()
        val sniffLeft = Offset(reach, 0f)
        val sniffRight = Offset(-reach, 0f)
        val first = centers[0] + if (origin.x > centers[0].x) sniffLeft else sniffRight
        val second = centers[1] + sniffLeft
        val third = centers[2] + sniffRight
        val exit = Offset(size.width + reach, -reach)
        val (position, direction) =
            when {
                progress < 0.23f -> approachFlower(origin, first, progress / 0.23f)
                progress < 0.47f -> approachFlower(first, second, (progress - 0.23f) / 0.24f)
                progress < 0.73f -> approachFlower(second, third, (progress - 0.47f) / 0.26f)
                else -> approachFlower(third, exit, (progress - 0.73f) / 0.27f)
            }
        val hover = Offset(0f, 2.dp.toPx() * sin(progress * 2f * PI.toFloat() * 11f))
        drawHummingbird(position + hover, direction, progress, fade)
    }
}

@Suppress("MagicNumber")
private fun approachFlower(
    from: Offset,
    to: Offset,
    phase: Float,
): Pair<Offset, Float> {
    val travel = (phase / 0.65f).coerceAtMost(1f)
    val eased = travel * travel * (3f - 2f * travel)
    val direction = if (to.x < from.x) -1f else 1f
    return (from + (to - from) * eased) to direction
}

@Suppress("MagicNumber")
private fun DrawScope.drawHummingbird(
    position: Offset,
    direction: Float,
    progress: Float,
    opacity: Float,
) {
    val unit = 21.dp.toPx()
    val teal = Color(0xFF32D5B2).copy(alpha = opacity)
    val green = Color(0xFF168E75).copy(alpha = opacity)
    val pink = Color(0xFFFF6B96).copy(alpha = opacity)
    val dark = Color(0xFF192B42).copy(alpha = opacity)
    val flap = sin(progress * 2f * PI.toFloat() * 37f)
    translate(position.x, position.y) {
        scale(unit * direction, unit, pivot = Offset.Zero) {
            drawLine(green, Offset(-0.2f, 0.13f), Offset(-0.85f, 0.51f), 0.15f, StrokeCap.Round)
            rotate(35f + flap * 52f, pivot = Offset.Zero) {
                drawOval(teal.copy(alpha = opacity * 0.8f), Offset(-0.19f, -0.93f), Size(0.40f, 1.03f))
            }
            rotate(-27f, pivot = Offset.Zero) {
                drawOval(green, Offset(-0.55f, -0.22f), Size(1f, 0.47f))
            }
            drawCircle(teal, 0.25f, Offset(0.36f, -0.12f))
            drawCircle(pink, 0.12f, Offset(0.44f, 0.035f))
            drawLine(dark, Offset(0.51f, -0.12f), Offset(0.98f, -0.17f), 0.06f, StrokeCap.Round)
            drawCircle(dark, 0.054f, Offset(0.45f, -0.20f))
        }
    }
}
