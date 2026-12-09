package io.github.valerait.ghostlink.feature.chat

import io.github.valerait.ghostlink.core.model.Message
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

internal const val EGGPLANT = "🍆"
private const val TAPS_TO_START = 3
private val maxTapGap = 400.milliseconds

internal fun Message.isStandaloneEggplant(): Boolean =
    !deleted && !protectedUnavailable && attachment == null && !attachmentExpired &&
        text.trim().removeSuffix("\uFE0F") == EGGPLANT

internal class EggplantTapSequence(
    private val clock: TimeSource = TimeSource.Monotonic,
) {
    private var lastTap: TimeMark? = null
    private var taps = 0

    fun registerTap(): Boolean {
        if (lastTap?.elapsedNow()?.let { it <= maxTapGap } != true) taps = 0
        lastTap = clock.markNow()
        taps = (taps + 1).coerceAtMost(TAPS_TO_START)
        return taps == TAPS_TO_START
    }
}
