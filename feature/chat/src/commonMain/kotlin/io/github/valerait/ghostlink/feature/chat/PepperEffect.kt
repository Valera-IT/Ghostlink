package io.github.valerait.ghostlink.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlin.random.Random

private val pepper by lazy {
    Path().apply {
        moveTo(20f, 27f)
        cubicTo(28f, 17f, 48f, 23f, 53f, 42f)
        cubicTo(61f, 69f, 74f, 93f, 111f, 101f)
        cubicTo(118f, 102f, 118f, 106f, 111f, 109f)
        cubicTo(83f, 120f, 50f, 108f, 33f, 88f)
        cubicTo(17f, 69f, 11f, 40f, 20f, 27f)
        close()
    }
}

private val pepperGloss by lazy {
    Path().apply {
        moveTo(33f, 34f)
        cubicTo(41f, 33f, 46f, 46f, 50f, 58f)
        cubicTo(56f, 78f, 69f, 92f, 90f, 101f)
        cubicTo(69f, 101f, 50f, 88f, 40f, 72f)
        cubicTo(31f, 58f, 25f, 35f, 33f, 34f)
        close()
    }
}

private val pepperStem by lazy {
    Path().apply {
        moveTo(20f, 26f)
        cubicTo(13f, 19f, 12f, 8f, 19f, 5f)
        cubicTo(25f, 2f, 31f, 5f, 29f, 9f)
        cubicTo(27f, 12f, 21f, 9f, 22f, 16f)
        quadraticTo(23f, 21f, 28f, 22f)
        cubicTo(37f, 18f, 45f, 22f, 49f, 32f)
        cubicTo(41f, 28f, 40f, 36f, 36f, 39f)
        cubicTo(33f, 33f, 26f, 37f, 24f, 43f)
        quadraticTo(15f, 38f, 20f, 26f)
        close()
    }
}

@Suppress("MagicNumber")
internal fun DrawScope.drawPepperArtwork() {
    drawPath(pepper, Brush.linearGradient(listOf(Color(0xFFA70E25), Color(0xFFFF602B)), Offset(38f, 90f), Offset(78f, 56f)))
    drawPath(pepper, Color(0xFF790B1D), style = Stroke(2.5f))
    drawPath(
        pepperGloss,
        Brush.linearGradient(listOf(Color(0x00FFAA79), Color(0xBFFFBA91)), Offset(43f, 89f), Offset(66f, 53f)),
    )
    drawLine(Color(0xFFFFE6B9), Offset(42f, 48f), Offset(44f, 54f), strokeWidth = 1.5f, cap = StrokeCap.Round)
    drawCircle(Color(0xFFFFE6B9), radius = 0.9f, center = Offset(46f, 58f))
    drawPath(
        pepperStem,
        Brush.linearGradient(listOf(Color(0xFFB7E84F), Color(0xFF5D8C15)), Offset(20f, 14f), Offset(34f, 41f)),
    )
    drawPath(pepperStem, Color(0xFF405710), style = Stroke(2.2f))
}

private val flame by lazy {
    Path().apply {
        moveTo(0.06f, -0.75f)
        cubicTo(0.38f, -0.48f, 0.48f, -0.18f, 0.31f, 0.02f)
        quadraticTo(0.50f, -0.04f, 0.53f, -0.26f)
        cubicTo(0.83f, 0.21f, 0.51f, 0.64f, 0f, 0.62f)
        cubicTo(-0.49f, 0.61f, -0.71f, 0.23f, -0.48f, -0.18f)
        quadraticTo(-0.43f, 0.05f, -0.27f, 0.04f)
        cubicTo(-0.39f, -0.29f, 0.12f, -0.47f, 0.06f, -0.75f)
        close()
    }
}

private val flameGradient =
    Brush.verticalGradient(listOf(Color(0xFFFF5424), Color(0xFFFFA52A)), startY = -0.75f, endY = 0.62f)

private const val FLAMES_PER_BURST = 12

private data class FlyingFlame(
    val lane: Float,
    val rise: Float,
    val delay: Float,
    val widthDp: Float,
)

@Suppress("MagicNumber")
internal fun pepperFlameDrawing(): DrawScope.(Offset, Float) -> Unit {
    val random = Random.Default
    val flames =
        List(FLAMES_PER_BURST) { index ->
            FlyingFlame(
                lane = (index + random.nextFloat()) / FLAMES_PER_BURST,
                rise = random.nextFloat(),
                delay = random.nextFloat() * 0.14f,
                widthDp = 17f + random.nextFloat() * 19f,
            )
        }
    return { origin, progress ->
        val tip = origin + Offset(35.dp.toPx(), 30.dp.toPx())
        flames.forEach {
            drawFlameSmoke(it, tip, progress)
            drawFlyingFlame(it, tip, progress)
        }
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawFlameSmoke(
    particle: FlyingFlame,
    tip: Offset,
    progress: Float,
) {
    val flight = (progress - particle.delay) / 0.82f
    if (flight <= 0.12f || flight >= 1f) return
    val travel = flight * (2f - flight)
    val target = Offset(size.width * (0.05f + 0.90f * particle.lane), tip.y * (0.12f + 0.48f * particle.rise))
    val position = tip + (target - tip) * travel
    for (puff in 0..2) {
        val age = flight - 0.12f - puff * 0.10f
        if (age <= 0f) continue
        val center =
            position +
                Offset(
                    sin(age * 7f + particle.lane * 12f + puff) * 8.dp.toPx(),
                    -(0.3f + puff * 0.35f) * particle.widthDp.dp.toPx() - age * 24.dp.toPx(),
                )
        val radius = particle.widthDp.dp.toPx() * (0.20f + age * 0.35f)
        val opacity = minOf(age * 2f, (1f - flight) * 2f, 0.32f)
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFF9A9693).copy(alpha = opacity), Color.Transparent), center, radius),
            radius,
            center,
        )
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawFlyingFlame(
    particle: FlyingFlame,
    tip: Offset,
    progress: Float,
) {
    val flight = (progress - particle.delay) / 0.82f
    if (flight <= 0f || flight >= 1f) return
    val travel = flight * (2f - flight)
    val target = Offset(size.width * (0.05f + 0.90f * particle.lane), tip.y * (0.12f + 0.48f * particle.rise))
    val flicker = sin(flight * 22f + particle.lane * 8f)
    val position = tip + (target - tip) * travel + Offset(7.dp.toPx() * flicker * flight, 0f)
    val alpha = minOf(flight * 18f, (1f - flight) * 3f, 1f)
    val width = particle.widthDp.dp.toPx() * (0.45f + 0.55f * travel) * (1f - 0.45f * flight)
    translate(position.x, position.y) {
        rotate((particle.lane - 0.5f) * 54f + 8f * flicker, pivot = Offset.Zero) {
            scale(width, width * (1.28f + 0.19f * flicker), pivot = Offset.Zero) {
                drawPath(flame, flameGradient, alpha = alpha)
                translate(0f, 0.21f) {
                    scale(0.46f, 0.51f, pivot = Offset.Zero) {
                        drawPath(flame, Color(0xFFFFE57B).copy(alpha = alpha))
                    }
                }
            }
        }
    }
}
