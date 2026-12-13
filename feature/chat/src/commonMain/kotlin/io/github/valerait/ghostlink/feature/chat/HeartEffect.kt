package io.github.valerait.ghostlink.feature.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

private const val PARTICLE_COUNT = 22

@Composable
internal fun HeartEmoji(
    burst: EmojiBurst?,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier.size(116.dp).semantics { contentDescription = "❤️" }.graphicsLayer {
            val zoom = heartPulseScale(burst?.progress ?: 0f)
            scaleX = zoom
            scaleY = zoom
        },
    ) {
        drawHeart(center, size.minDimension * 0.68f, heartColors.first())
    }
}

@Suppress("MagicNumber")
internal fun heartPulseScale(progress: Float): Float {
    val phase = (progress / 0.64f).coerceIn(0f, 1f)
    val beat = abs(sin(phase * 2 * PI)).toFloat()
    return 1f + 0.32f * beat * (1f - 0.5f * phase)
}

internal fun heartParticleDrawing(): DrawScope.(Offset, Float) -> Unit {
    val particles = heartParticles()
    return { origin, progress -> particles.forEach { drawHeartParticle(it, origin, progress) } }
}

private val heartColors =
    listOf(Color(0xFFEE274E), Color(0xFFFF5378), Color(0xFFE21659), Color(0xFFFF83A0))

private data class HeartParticle(
    val destination: Offset,
    val sizeDp: Float,
    val delay: Float,
    val rotation: Float,
    val color: Color,
)

@Suppress("MagicNumber")
private fun heartParticles(): List<HeartParticle> {
    val random = Random.Default
    val startAngle = random.nextDouble(2 * PI)
    return List(PARTICLE_COUNT) { index ->
        val angle = startAngle + 2 * PI * index / PARTICLE_COUNT
        val radius = 0.24f + random.nextFloat() * 0.21f
        HeartParticle(
            destination = Offset(0.5f + cos(angle).toFloat() * radius, 0.5f + sin(angle).toFloat() * radius),
            sizeDp = 9f + random.nextFloat() * 15f,
            delay = random.nextFloat() * 0.18f,
            rotation = random.nextFloat() * 110f - 55f,
            color = heartColors.random(random),
        )
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawHeartParticle(
    particle: HeartParticle,
    origin: Offset,
    progress: Float,
) {
    if (progress <= particle.delay || progress >= 1f) return
    val elapsed = (progress - particle.delay) / (1f - particle.delay)
    val travel = 1f - (1f - elapsed).pow(2)
    val destination = Offset(size.width * particle.destination.x, size.height * particle.destination.y)
    val arc = size.height * 0.28f * travel * (1f - travel)
    val position = origin + (destination - origin) * travel - Offset(0f, arc)
    val diameter = particle.sizeDp.dp.toPx() * (0.65f + 0.35f * travel)
    val fade = ((1f - elapsed) / 0.38f).coerceAtMost(1f)
    rotate(particle.rotation * travel, pivot = position) {
        drawHeart(position, diameter, particle.color.copy(alpha = fade))
    }
}

private val heartPath by lazy {
    Path().apply {
        moveTo(0f, 0.45f)
        cubicTo(-0.1f, 0.36f, -0.5f, 0.07f, -0.5f, -0.17f)
        cubicTo(-0.5f, -0.47f, -0.17f, -0.55f, 0f, -0.29f)
        cubicTo(0.17f, -0.55f, 0.5f, -0.47f, 0.5f, -0.17f)
        cubicTo(0.5f, 0.07f, 0.1f, 0.36f, 0f, 0.45f)
        close()
    }
}

internal fun DrawScope.drawHeart(
    position: Offset,
    diameter: Float,
    color: Color,
) {
    translate(position.x, position.y) {
        scale(diameter, diameter, pivot = Offset.Zero) { drawPath(heartPath, color) }
    }
}
