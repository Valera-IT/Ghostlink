package io.github.valerait.ghostlink.feature.chat

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** Preserve the time between starts, limiting the quiet interval after playback to three seconds. */
internal fun emojiReplayDelay(
    previous: Instant?,
    current: Instant?,
    elapsedSincePreviousStart: Duration,
): Duration {
    if (previous == null || current == null) return Duration.ZERO
    return (current - previous - elapsedSincePreviousStart).coerceIn(Duration.ZERO, 3.seconds)
}
