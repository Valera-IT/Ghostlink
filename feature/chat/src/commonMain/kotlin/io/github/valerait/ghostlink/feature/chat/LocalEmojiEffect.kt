package io.github.valerait.ghostlink.feature.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import kotlin.math.PI
import kotlin.math.sin
import kotlin.time.Instant

@Suppress("MagicNumber") // Each value is the duration of a distinct animation in milliseconds.
internal enum class LocalEmojiEffect(
    val glyph: String,
    val durationMillis: Int,
) {
    HEART("❤", 1_300),
    LAUGH("😂", 1_000),
    FIRE("🔥", 1_200),
    PARTY("🎉", 1_500),
    ROLLING_LAUGH("🤣", 3_000),
    THUMBS_UP("👍", 1_250),
    CRY("😭", 3_000),
    FOLDED_HANDS("🙏", 3_400),
    KISS("😘", 1_400),
    PEPPER("🌶", 2_500),
    PEACH("🍑", 1_250),
}

internal fun Message.localEmojiEffect(now: Instant): LocalEmojiEffect? =
    if (isExpired(now)) null else LocalEmojiEffect.entries.firstOrNull { matchesStandaloneEmoji(it.glyph) }

internal class EmojiBurst(
    val messageId: MessageId,
    val effect: LocalEmojiEffect,
    val origin: Offset,
) {
    private val animation = Animatable(0f)
    val progress: Float get() = animation.value
    var completed by mutableStateOf(false)
        private set

    suspend fun play() {
        animation.animateTo(1f, tween(effect.durationMillis, easing = LinearEasing))
        completed = true
    }
}

@Composable
@Suppress("MagicNumber", "ReturnCount")
internal fun AnimatedEmoji(
    effect: LocalEmojiEffect,
    burst: EmojiBurst?,
    modifier: Modifier = Modifier,
) {
    when (effect) {
        LocalEmojiEffect.HEART -> return HeartEmoji(burst, modifier)
        LocalEmojiEffect.PEPPER -> return WobblingEmoji(effect.glyph, burst, modifier) { drawPepperArtwork() }
        LocalEmojiEffect.PEACH -> return PeachEmoji(effect.glyph, burst, modifier)
        else -> Unit
    }

    Box(modifier.size(116.dp), contentAlignment = Alignment.Center) {
        Text(
            text = effect.glyph,
            style = TextStyle(fontSize = 72.sp),
            softWrap = false,
            modifier =
                Modifier.graphicsLayer {
                    val progress = burst?.progress ?: 0f
                    when (effect) {
                        LocalEmojiEffect.HEART,
                        LocalEmojiEffect.PEPPER,
                        LocalEmojiEffect.PEACH,
                        -> {
                            return@graphicsLayer
                        }

                        LocalEmojiEffect.LAUGH -> {
                            val phase = (progress / 0.6f).coerceAtMost(1f)
                            val shake = oscillate(phase, cycles = 3) * (1f - phase)
                            rotationZ = 13f * shake
                            translationX = 5.dp.toPx() * shake
                        }

                        LocalEmojiEffect.FIRE -> {
                            val phase = (progress / 0.55f).coerceAtMost(1f)
                            val flare = sin(PI * phase).toFloat()
                            scaleX = 1f + 0.16f * flare
                            scaleY = 1f + 0.32f * flare
                            translationY = -8.dp.toPx() * flare
                        }

                        LocalEmojiEffect.ROLLING_LAUGH -> {
                            val phase = (progress / 0.72f).coerceAtMost(1f)
                            rotationZ = 28f * oscillate(phase, cycles = 2) * (1f - phase)
                            translationX = 14.dp.toPx() * oscillate(phase, cycles = 2) * (1f - phase)
                        }

                        LocalEmojiEffect.THUMBS_UP,
                        LocalEmojiEffect.FOLDED_HANDS,
                        LocalEmojiEffect.KISS,
                        -> {
                            val phase = (progress / 0.6f).coerceAtMost(1f)
                            val bounce = sin(PI * phase).toFloat()
                            scaleX = 1f + 0.16f * bounce
                            scaleY = scaleX
                            translationY = -12.dp.toPx() * bounce
                        }

                        LocalEmojiEffect.CRY -> {
                            val shake = oscillate(progress, cycles = 5) * (1f - progress)
                            rotationZ = 9f * shake
                            translationX = 5.dp.toPx() * shake
                        }

                        LocalEmojiEffect.PARTY -> {
                            val phase = (progress / 0.28f).coerceAtMost(1f)
                            val recoil = sin(PI * phase).toFloat()
                            rotationZ = -18f * recoil
                            translationX = -7.dp.toPx() * recoil
                            translationY = 8.dp.toPx() * recoil
                        }
                    }
                },
        )
    }
}

@Composable
internal fun EmojiBurstOverlay(
    burst: EmojiBurst,
    modifier: Modifier,
) {
    if (burst.effect == LocalEmojiEffect.PEACH) return
    var overlayOrigin by remember { mutableStateOf<Offset?>(null) }
    val textMeasurer = rememberTextMeasurer()
    val drawParticles =
        remember(burst, textMeasurer) {
            when (burst.effect) {
                LocalEmojiEffect.HEART -> heartParticleDrawing()
                LocalEmojiEffect.ROLLING_LAUGH -> rollingLaughDrawing(textMeasurer)
                LocalEmojiEffect.THUMBS_UP -> thumbsUpDrawing(textMeasurer)
                LocalEmojiEffect.CRY -> stormDrawing()
                LocalEmojiEffect.FOLDED_HANDS -> hummingbirdDrawing(textMeasurer)
                LocalEmojiEffect.PEPPER -> pepperFlameDrawing()
                else -> emojiParticleDrawing(burst.effect)
            }
        }
    Canvas(modifier.clipToBounds().onGloballyPositioned { overlayOrigin = it.positionInRoot() }) {
        val origin = burst.origin - (overlayOrigin ?: return@Canvas)
        drawParticles(origin, burst.progress)
    }
}

private fun oscillate(
    phase: Float,
    cycles: Int,
): Float = sin(2 * PI * cycles * phase).toFloat()
