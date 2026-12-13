package io.github.valerait.ghostlink.feature.chat

import io.github.valerait.ghostlink.core.model.Message
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val TAPS_TO_START = 3
private val maxTapGap = 400.milliseconds

internal fun Message.matchesStandaloneEmoji(emoji: String): Boolean =
    !deleted && !protectedUnavailable && attachment == null && !attachmentExpired &&
        text.trim().removeSuffix("\uFE0F") == emoji

internal class RapidTapSequence(
    private val clock: TimeSource = TimeSource.Monotonic,
    private val repeatWhileTapping: Boolean = false,
) {
    private var lastTap: TimeMark? = null
    private var taps = 0

    fun registerTap(): Boolean {
        if (lastTap?.elapsedNow()?.let { it <= maxTapGap } != true) taps = 0
        lastTap = clock.markNow()
        taps = (taps + 1).coerceAtMost(TAPS_TO_START)
        val triggered = taps == TAPS_TO_START
        if (triggered && !repeatWhileTapping) taps = 0
        return triggered
    }
}
