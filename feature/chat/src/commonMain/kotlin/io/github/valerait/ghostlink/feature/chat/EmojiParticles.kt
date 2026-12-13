package io.github.valerait.ghostlink.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlin.random.Random

private val kissPink = Color(0xFFFF739C)
private val tearBlue = Color(0xFF38BDF8)
private val sparkColors = listOf(Color(0xFFFFDA66), Color(0xFFFFA62B), Color(0xFFFF6B21))
private val confettiColors =
    listOf(Color(0xFFF43F70), Color(0xFFFFC42C), Color(0xFF21CFA3), Color(0xFF3AB4FF), Color(0xFFA879FF))

private data class EmojiParticle(
    val spread: Float,
    val reach: Float,
    val sizeDp: Float,
    val delay: Float,
    val spin: Float,
    val color: Color,
)

@Suppress("MagicNumber")
internal fun emojiParticleDrawing(effect: LocalEmojiEffect): DrawScope.(Offset, Float) -> Unit {
    val (count, colors) =
        when (effect) {
            LocalEmojiEffect.LAUGH -> 24 to listOf(tearBlue)
            LocalEmojiEffect.FIRE -> 42 to sparkColors
            LocalEmojiEffect.PARTY -> 42 to confettiColors
            LocalEmojiEffect.KISS -> 22 to listOf(kissPink, Color(0xFFFF4578))
            else -> error("This effect uses its own drawing")
        }
    val random = Random.Default
    val particles =
        List(count) { index ->
            val spread = (index + random.nextFloat()) / count * 2f - 1f
            EmojiParticle(
                spread = spread,
                reach = 0.5f + random.nextFloat() * 0.5f,
                sizeDp = 5f + random.nextFloat() * 6f,
                delay = random.nextFloat() * 0.22f,
                spin = 180f + random.nextFloat() * 320f,
                color = colors.random(random),
            )
        }
    return { origin, progress ->
        particles.forEach { particle ->
            if (progress > particle.delay && progress < 1f) {
                val elapsed = (progress - particle.delay) / (1f - particle.delay)
                val travel = 1f - (1f - elapsed) * (1f - elapsed)
                val color = particle.color.copy(alpha = ((1f - elapsed) / 0.42f).coerceAtMost(1f))
                when (effect) {
                    LocalEmojiEffect.LAUGH -> drawTear(particle, origin, travel, elapsed, color)
                    LocalEmojiEffect.FIRE -> drawSpark(particle, origin, travel, color)
                    LocalEmojiEffect.PARTY -> drawConfetti(particle, origin, travel, elapsed, color)
                    LocalEmojiEffect.KISS -> drawKissHeart(particle, origin, travel, color)
                    else -> Unit
                }
            }
        }
    }
}

private val tearPath by lazy {
    Path().apply {
        moveTo(0f, -0.65f)
        cubicTo(0.17f, -0.41f, 0.42f, -0.07f, 0.42f, 0.2f)
        cubicTo(0.42f, 0.76f, -0.42f, 0.76f, -0.42f, 0.2f)
        cubicTo(-0.42f, -0.07f, -0.17f, -0.41f, 0f, -0.65f)
        close()
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawTear(
    particle: EmojiParticle,
    origin: Offset,
    travel: Float,
    elapsed: Float,
    color: Color,
) {
    val side = if (particle.spread < 0f) -1f else 1f
    val targetX = if (side < 0f) size.width * 0.03f else size.width * 0.97f
    val x = side * 19.dp.toPx() + (targetX - origin.x) * particle.reach * travel
    val y = -13.dp.toPx() + size.height * particle.reach * (0.40f * elapsed * elapsed - 0.23f * travel)
    val diameter = particle.sizeDp.dp.toPx() * 1.7f
    val position = origin + Offset(x, y)
    rotate(-side * 52f, pivot = position) {
        translate(position.x, position.y) {
            scale(diameter, diameter, pivot = Offset.Zero) { drawPath(tearPath, color) }
        }
        drawCircle(Color.White.copy(alpha = color.alpha * 0.75f), diameter * 0.10f, position)
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawSpark(
    particle: EmojiParticle,
    origin: Offset,
    travel: Float,
    color: Color,
) {
    val position =
        origin +
            Offset(
                (size.width * (0.5f + particle.spread * 0.49f) - origin.x) * particle.reach * travel,
                -size.height * 0.85f * particle.reach * travel,
            )
    val radius = particle.sizeDp.dp.toPx() * (0.8f - 0.35f * travel)
    drawCircle(
        brush = Brush.radialGradient(listOf(color.copy(alpha = color.alpha * 0.55f), Color.Transparent), position, radius * 2.5f),
        radius = radius * 2.5f,
        center = position,
    )
    drawCircle(color, radius, position)
}

@Suppress("MagicNumber")
private fun DrawScope.drawConfetti(
    particle: EmojiParticle,
    origin: Offset,
    travel: Float,
    elapsed: Float,
    color: Color,
) {
    val start = origin + Offset(20.dp.toPx(), -19.dp.toPx())
    val destination = Offset(size.width * (0.5f + 0.49f * particle.spread), size.height * (1f - 0.96f * particle.reach))
    val arc = size.height * 0.34f * travel * (1f - elapsed)
    val position = start + (destination - start) * travel + Offset(0f, size.height * 0.28f * elapsed * elapsed - arc)
    val width = particle.sizeDp.dp.toPx()
    val height = width * 0.58f
    rotate(particle.spin * elapsed, pivot = position) {
        drawRect(color, topLeft = position - Offset(width / 2f, height / 2f), size = Size(width, height))
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawKissHeart(
    particle: EmojiParticle,
    origin: Offset,
    travel: Float,
    color: Color,
) {
    val target = Offset(size.width * (0.5f + particle.spread * 0.47f), origin.y * (1f - 0.90f * particle.reach))
    drawHeart(origin + (target - origin) * travel, particle.sizeDp.dp.toPx() * 4.2f, color)
}
