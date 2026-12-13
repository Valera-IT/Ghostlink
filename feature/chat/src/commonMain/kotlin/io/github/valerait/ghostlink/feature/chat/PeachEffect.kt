package io.github.valerait.ghostlink.feature.chat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

internal const val PEACH_IMPACT_PROGRESS = 0.20f
private const val PEACH_SETTLED_PROGRESS = 0.94f
private const val HAND_RELEASE_PROGRESS = 0.29f
private const val HAND_EXIT_PROGRESS = 0.56f

@Composable
internal fun PeachEmoji(
    glyph: String,
    burst: EmojiBurst?,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(152.dp).semantics { contentDescription = glyph }) {
        scale(size.width / 152f, size.height / 152f, pivot = Offset.Zero) {
            translate(16f, 16f) {
                val progress = burst?.progress ?: 0f
                val wobble = peachWobble(progress)
                rotate(12f * wobble, pivot = Offset(60f, 84f)) {
                    scale(1f + 0.20f * wobble, 1f - 0.24f * wobble, pivot = Offset(60f, 105f)) {
                        drawPeach()
                    }
                }
                if (burst != null) drawSlappingHand(progress)
            }
        }
    }
}

@Suppress("MagicNumber")
internal fun peachWobble(progress: Float): Float {
    if (progress <= PEACH_IMPACT_PROGRESS || progress >= PEACH_SETTLED_PROGRESS) return 0f
    val phase = (progress - PEACH_IMPACT_PROGRESS) / (PEACH_SETTLED_PROGRESS - PEACH_IMPACT_PROGRESS)
    val decay = 1f - phase
    return sin(phase * 7f * PI).toFloat() * decay * decay
}

private val peachSkin by lazy {
    Path().apply {
        moveTo(60f, 22f)
        cubicTo(77f, 13f, 102f, 22f, 111f, 40f)
        cubicTo(124f, 67f, 103f, 99f, 74f, 112f)
        cubicTo(66f, 116f, 57f, 118f, 50f, 114f)
        cubicTo(21f, 101f, 2f, 80f, 5f, 55f)
        cubicTo(7f, 29f, 35f, 14f, 60f, 22f)
        close()
    }
}

private val peachLeaves by lazy {
    Path().apply {
        moveTo(60f, 26f)
        cubicTo(43f, 7f, 24f, 7f, 10f, 20f)
        cubicTo(18f, 33f, 42f, 28f, 60f, 26f)
        cubicTo(77f, 7f, 102f, 13f, 110f, 29f)
        cubicTo(94f, 34f, 77f, 26f, 60f, 26f)
        close()
    }
}

private val peachRim by lazy {
    Path().apply {
        moveTo(12f, 64f)
        cubicTo(10f, 35f, 37f, 20f, 59f, 26f)
        cubicTo(83f, 18f, 106f, 32f, 108f, 53f)
        moveTo(59f, 26f)
        cubicTo(73f, 31f, 81f, 46f, 80f, 60f)
    }
}

private val palm by lazy {
    Path().apply {
        moveTo(99f, 83f)
        cubicTo(95f, 94f, 85f, 99f, 70f, 97f)
        lineTo(36f, 91f)
        cubicTo(30f, 90f, 30f, 83f, 37f, 83f)
        lineTo(58f, 85f)
        quadraticTo(63f, 85f, 60f, 82f)
        lineTo(27f, 75f)
        cubicTo(19f, 73f, 20f, 65f, 28f, 66f)
        lineTo(58f, 73f)
        quadraticTo(62f, 73f, 59f, 70f)
        lineTo(24f, 57f)
        cubicTo(16f, 54f, 19f, 47f, 26f, 49f)
        lineTo(61f, 62f)
        quadraticTo(66f, 63f, 63f, 60f)
        lineTo(34f, 44f)
        cubicTo(27f, 40f, 31f, 33f, 38f, 36f)
        lineTo(73f, 54f)
        cubicTo(80f, 57f, 82f, 57f, 81f, 49f)
        lineTo(78f, 35f)
        cubicTo(76f, 26f, 83f, 24f, 86f, 33f)
        cubicTo(90f, 46f, 91f, 53f, 96f, 60f)
        cubicTo(101f, 67f, 102f, 76f, 99f, 83f)
        close()
    }
}

@Suppress("MagicNumber")
private fun DrawScope.drawPeach() {
    drawPath(peachLeaves, Brush.verticalGradient(listOf(Color(0xFF176B2F), Color(0xFF89C638)), startY = 10f, endY = 32f))
    drawPath(peachLeaves, Color(0xFF225922), style = Stroke(1.7f))
    drawLine(Color(0xFF784021), Offset(60f, 23f), Offset(63f, 9f), strokeWidth = 5f, cap = StrokeCap.Round)
    drawLine(Color(0xFFBA7441), Offset(61f, 20f), Offset(64f, 10f), strokeWidth = 1.5f, cap = StrokeCap.Round)
    drawPath(
        peachSkin,
        Brush.radialGradient(
            listOf(Color(0xFFFFB377), Color(0xFFFF6B36), Color(0xFFF82622), Color(0xFFC81B2C)),
            center = Offset(71f, 34f),
            radius = 88f,
        ),
    )
    drawPath(peachSkin, Color(0xFFE44830), style = Stroke(2.2f))
    drawPath(
        peachRim,
        Brush.verticalGradient(listOf(Color(0xFFFFE6B9), Color(0x24FFB786)), startY = 25f, endY = 68f),
        style = Stroke(width = 2.8f, cap = StrokeCap.Round),
    )
}

@Suppress("MagicNumber")
private fun DrawScope.drawSlappingHand(progress: Float) {
    if (progress <= 0f || progress >= HAND_EXIT_PROGRESS) return
    val approach = (progress / PEACH_IMPACT_PROGRESS).coerceAtMost(1f)
    val release = ((progress - HAND_RELEASE_PROGRESS) / (HAND_EXIT_PROGRESS - HAND_RELEASE_PROGRESS)).coerceAtLeast(0f)
    val distance = 1f - approach * approach + release * (2f - release)
    val opacity = minOf(approach * 2.8f, 1f - release, 1f)
    translate(38f * distance, 24f * distance) {
        rotate(20f * distance, pivot = Offset(86f, 76f)) {
            drawPath(
                palm,
                Brush.linearGradient(
                    listOf(Color(0xFFFFE356).copy(alpha = opacity), Color(0xFFFFB925).copy(alpha = opacity)),
                    start = Offset(60f, 48f),
                    end = Offset(69f, 100f),
                ),
            )
            drawPath(palm, Color(0xFFF19A18).copy(alpha = opacity), style = Stroke(2.5f))
            drawLine(
                Color(0xFFFFF1A2).copy(alpha = opacity),
                Offset(93f, 67f),
                Offset(95f, 73f),
                strokeWidth = 2f,
                cap = StrokeCap.Round,
            )
        }
    }
    val flash = (progress - PEACH_IMPACT_PROGRESS) / 0.12f
    if (flash in 0f..1f) drawSlapMarks(flash)
}

@Suppress("MagicNumber")
private fun DrawScope.drawSlapMarks(flash: Float) {
    val color = Color(0xFFFFCC54).copy(alpha = 1f - flash)
    translate(-5f * flash, -4f * flash) {
        drawLine(color, Offset(17f, 42f), Offset(10f, 37f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(color, Offset(23f, 34f), Offset(19f, 26f), strokeWidth = 3f, cap = StrokeCap.Round)
        drawLine(color, Offset(31f, 31f), Offset(33f, 25f), strokeWidth = 3f, cap = StrokeCap.Round)
    }
}
