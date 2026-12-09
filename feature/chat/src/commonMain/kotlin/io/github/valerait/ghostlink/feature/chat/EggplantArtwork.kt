package io.github.valerait.ghostlink.feature.chat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

private val fruit by lazy {
    Path().apply {
        moveTo(17f, 34f)
        cubicTo(12f, 13f, 35f, 10f, 48f, 29f)
        cubicTo(64f, 51f, 83f, 60f, 100f, 72f)
        cubicTo(124f, 87f, 121f, 111f, 101f, 115f)
        cubicTo(76f, 122f, 28f, 81f, 17f, 34f)
        close()
    }
}

private val gloss by lazy {
    Path().apply {
        moveTo(31f, 24f)
        cubicTo(44f, 26f, 53f, 53f, 91f, 69f)
        cubicTo(106f, 76f, 117f, 88f, 109f, 98f)
        cubicTo(97f, 112f, 55f, 76f, 36f, 47f)
        cubicTo(30f, 37f, 26f, 23f, 31f, 24f)
        close()
    }
}

private val leaves by lazy {
    Path().apply {
        moveTo(15f, 22f)
        cubicTo(12f, 17f, 8f, 9f, 12f, 6f)
        cubicTo(16f, 3f, 20f, 10f, 22f, 13f)
        cubicTo(38f, 8f, 45f, 27f, 58f, 27f)
        cubicTo(54f, 32f, 47f, 33f, 42f, 30f)
        cubicTo(45f, 40f, 43f, 47f, 38f, 53f)
        cubicTo(33f, 42f, 24f, 44f, 20f, 39f)
        cubicTo(17f, 45f, 18f, 52f, 18f, 55f)
        cubicTo(10f, 50f, 8f, 32f, 15f, 22f)
        close()
    }
}

@Suppress("MagicNumber")
internal fun DrawScope.drawEggplantArtwork() {
    drawPath(fruit, Brush.linearGradient(listOf(Color(0xFF4C0A56), Color(0xFF9E29A1)), Offset(35f, 95f), Offset(91f, 44f)))
    drawPath(fruit, Color(0xFF350739), style = Stroke(2.5f))
    drawPath(gloss, Brush.linearGradient(listOf(Color(0x00FFFFFF), Color(0x75FFD0FF)), Offset(56f, 73f), Offset(81f, 56f)))
    drawLine(Color(0xFFFFE8FF), Offset(79f, 65f), Offset(83f, 67f), strokeWidth = 1.5f)
    drawCircle(Color(0xFFFFE8FF), radius = 0.9f, center = Offset(86f, 69f))
    drawPath(leaves, Brush.linearGradient(listOf(Color(0xFFB7E84F), Color(0xFF5D8C15)), Offset(20f, 14f), Offset(34f, 41f)))
    drawPath(leaves, Color(0xFF405710), style = Stroke(2.2f))
}
