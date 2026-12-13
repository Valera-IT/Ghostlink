package io.github.valerait.ghostlink.feature.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class EmojiReplayTimingTest {
    @Test
    fun preservesRemainingPauseAndCapsItAtThreeSeconds() {
        val first = Instant.fromEpochSeconds(100)
        assertEquals(2.seconds, emojiReplayDelay(first, first + 4.seconds, 2.seconds))
        assertEquals(3.seconds, emojiReplayDelay(first, first + 20.seconds, 2.seconds))
        assertEquals(0.seconds, emojiReplayDelay(first, first + 2.seconds, 4.seconds))
        assertEquals(0.seconds, emojiReplayDelay(first, first + 10.seconds, 11.seconds))
        assertEquals(0.seconds, emojiReplayDelay(null, first, 1.seconds))
    }
}
