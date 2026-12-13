package io.github.valerait.ghostlink.feature.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val EMOJI_WOBBLE_MILLIS = 1_500
private const val DROPS_PER_WAVE = 10

@Composable
internal fun EggplantEmoji(
    taps: Int,
    modifier: Modifier = Modifier,
) = WobblingEmoji(
    glyph = EGGPLANT,
    trigger = taps.takeIf { it != 0 },
    modifier = modifier,
    direction = if (taps % 2 == 0) 1f else -1f,
    drawArtwork = { drawEggplantArtwork() },
)

@Composable
internal fun WobblingEmoji(
    glyph: String,
    trigger: Any?,
    modifier: Modifier = Modifier,
    direction: Float = -1f,
    drawArtwork: DrawScope.() -> Unit,
) {
    val rotation = remember { Animatable(0f) }
    val zoom = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger == null) {
            rotation.snapTo(0f)
            zoom.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            zoom.animateTo(
                1f,
                keyframes {
                    durationMillis = EMOJI_WOBBLE_MILLIS
                    (4f / 3f) at 90
                    (4f / 3f) at 200
                },
            )
        }
        rotation.animateTo(
            0f,
            keyframes {
                durationMillis = EMOJI_WOBBLE_MILLIS
                (direction * 15f) at 195
                (direction * -12f) at 450
                (direction * 7f) at 720
                (direction * -4f) at 1_005
            },
        )
    }
    Canvas(
        modifier.size(152.dp).semantics { contentDescription = glyph }.graphicsLayer {
            rotationZ = rotation.value
            scaleX = zoom.value
            scaleY = zoom.value
        },
    ) {
        scale(size.width / 152f, size.height / 152f, pivot = Offset.Zero) {
            translate(17f, 17f, drawArtwork)
        }
    }
}

internal class EggplantSplashState {
    private var nextWave = 0
    private var lastWave: TimeMark? = null
    private val activeWaves = mutableStateListOf<EggplantWave>()
    val waves: List<EggplantWave> get() = activeWaves

    fun addWave(origin: Offset? = null): Boolean {
        // Fast taps can keep the effect running without filling the screen with new drops on every tap.
        if (lastWave?.elapsedNow()?.let { it < 350.milliseconds } == true) return false
        lastWave = TimeSource.Monotonic.markNow()
        activeWaves.add(EggplantWave(nextWave++, origin))
        return true
    }

    fun finishWave(wave: EggplantWave) {
        activeWaves.remove(wave)
    }

    fun clear() {
        activeWaves.clear()
        lastWave = null
    }
}

internal data class EggplantWave(
    val id: Int,
    val origin: Offset?,
)

@Composable
internal fun EggplantSplash(
    state: EggplantSplashState,
    modifier: Modifier,
) {
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    Box(modifier.clipToBounds().onGloballyPositioned { overlayOrigin = it.positionInRoot() }) {
        state.waves.forEach { wave ->
            key(wave.id) {
                val elapsed = remember { Animatable(0f) }
                val drops = remember { spreadDrops(wave.id) }
                LaunchedEffect(Unit) {
                    val duration = drops.maxOf { it.timing.endMillis }
                    elapsed.animateTo(duration.toFloat(), tween(durationMillis = duration, easing = LinearEasing))
                    state.finishWave(wave)
                }
                Canvas(Modifier.matchParentSize()) {
                    val origin = wave.origin?.minus(overlayOrigin) ?: Offset(center.x, 0f)
                    drops.forEach { drawSpreadDrop(it, origin, elapsed.value) }
                }
            }
        }
    }
}

private data class SpreadDrop(
    val x: Float,
    val height: Float,
    val timing: EggplantDropTiming,
    val width: Float,
    val trail: Float,
)

@Suppress("MagicNumber")
private fun spreadDrops(wave: Int): List<SpreadDrop> {
    val random = Random(wave)
    return List(DROPS_PER_WAVE) { lane ->
        SpreadDrop(
            x = (lane + 0.25f + random.nextFloat() * 0.5f) / DROPS_PER_WAVE,
            height = random.nextFloat(),
            timing =
                EggplantDropTiming(
                    delayMillis = random.nextInt(0, 110),
                    flightMillis = random.nextInt(310, 540),
                    dripMillis = random.nextInt(3_450, 4_950),
                ),
            width = 12f + random.nextFloat() * 24f,
            trail = 55f + random.nextFloat() * 120f,
        )
    }
}

private val spreadEdge = Color(0xFFB8B385)
private val spreadBody = Color(0xFFF1ECC7)
private val spreadLight = Color(0xFFFFFBE8)
private val dropShape by lazy {
    Path().apply {
        moveTo(0f, -0.83f)
        cubicTo(0.26f, -0.88f, 0.14f, -0.25f, 0.38f, -0.15f)
        cubicTo(0.75f, 0.05f, 0.49f, 0.77f, 0.10f, 0.85f)
        cubicTo(-0.46f, 0.94f, -0.65f, 0.40f, -0.45f, -0.02f)
        cubicTo(-0.32f, -0.27f, -0.28f, -0.78f, 0f, -0.83f)
        close()
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawSpreadDrop(
    drop: SpreadDrop,
    origin: Offset,
    elapsedMillis: Float,
) {
    val timing = drop.timing
    if (elapsedMillis < timing.delayMillis || elapsedMillis >= timing.endMillis) return
    val flight = timing.flightProgress(elapsedMillis)
    val fall = timing.dripProgress(elapsedMillis)
    val width =
        drop.width.dp
            .toPx()
            .coerceAtMost(size.width * 0.11f)
    val landingBandEnd = (origin.y * 0.98f).coerceIn(size.height * 0.64f, size.height * 0.88f)
    val target = Offset(size.width * drop.x, size.height * 0.12f + drop.height * (landingBandEnd - size.height * 0.12f))
    val drift = (size.height + drop.trail.dp.toPx() + width - target.y) * fall * (0.4f + 0.6f * fall)
    val arc = size.height * 0.28f * flight * (1f - flight)
    val position = origin + (target - origin) * flight + Offset(0f, drift - arc)
    if (drift > 0f) drawSpreadTrail(position, width, minOf(drop.trail.dp.toPx(), drift))

    val squash = (1f - (elapsedMillis - timing.landingMillis) / 100f).coerceIn(0f, 1f)
    val splat = if (flight < 1f) 0f else squash
    val scaleInFlight = 0.48f + flight * 0.52f
    translate(position.x, position.y) {
        scale(width * scaleInFlight * (1f + splat * 0.36f), width * scaleInFlight * (1f - splat * 0.30f), pivot = Offset.Zero) {
            drawPath(dropShape, spreadEdge)
            scale(0.83f, 0.84f, pivot = Offset.Zero) { drawPath(dropShape, spreadBody) }
            drawOval(spreadLight, topLeft = Offset(-0.30f, 0.05f), size = Size(0.16f, 0.39f))
        }
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawSpreadTrail(
    position: Offset,
    width: Float,
    length: Float,
) {
    val (x, y) = position
    val trailTop = y - length
    val trail =
        Path().apply {
            moveTo(x - width * 0.22f, trailTop)
            quadraticTo(x - width * 0.35f, y - length / 2, x - width * 0.33f, y)
            lineTo(x + width * 0.37f, y)
            quadraticTo(x + width * 0.24f, y - length / 2, x + width * 0.24f, trailTop)
            close()
        }
    drawPath(
        trail,
        Brush.verticalGradient(listOf(Color.Transparent, spreadBody.copy(alpha = 0.25f)), startY = trailTop, endY = y),
    )
}
