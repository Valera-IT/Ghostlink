package io.github.valerait.ghostlink.feature.chat

import io.github.valerait.ghostlink.core.model.Attachment
import io.github.valerait.ghostlink.core.model.MediaKey
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

class LocalEmojiEffectTest {
    @Test
    fun recognizesEachAvailableStandaloneEmoji() {
        val now = Instant.fromEpochSeconds(100)
        val message = Message(MessageId("m1"), UserId("u1"), "", sentAt = null)
        val photo = Attachment(MediaKey("photo"), MediaKey("thumb"), width = 10, height = 10, size = 50)
        val ttl = 1_000.milliseconds

        val supported =
            mapOf(
                "❤️" to LocalEmojiEffect.HEART,
                "😂" to LocalEmojiEffect.LAUGH,
                "🔥" to LocalEmojiEffect.FIRE,
                "🎉" to LocalEmojiEffect.PARTY,
                "🤣" to LocalEmojiEffect.ROLLING_LAUGH,
                "👍" to LocalEmojiEffect.THUMBS_UP,
                "😭" to LocalEmojiEffect.CRY,
                "🙏" to LocalEmojiEffect.FOLDED_HANDS,
                "😘" to LocalEmojiEffect.KISS,
                "🌶️" to LocalEmojiEffect.PEPPER,
                "🍑" to LocalEmojiEffect.PEACH,
            )
        for ((glyph, effect) in supported) {
            val emoji = message.copy(text = glyph)
            assertEquals(effect, emoji.localEmojiEffect(now))
            assertEquals(effect, emoji.copy(text = " ${effect.glyph} ").localEmojiEffect(now))
            assertEquals(effect, emoji.copy(text = "${effect.glyph}\uFE0F").localEmojiEffect(now))
            assertNull(emoji.copy(text = "$glyph$glyph").localEmojiEffect(now))
            assertNull(emoji.copy(text = "Спасибо $glyph").localEmojiEffect(now))
            assertNull(emoji.copy(attachment = photo).localEmojiEffect(now))
            assertNull(emoji.copy(attachmentExpired = true).localEmojiEffect(now))
            assertNull(emoji.copy(deletedAt = now).localEmojiEffect(now))
            assertNull(emoji.copy(protectedUnavailable = true).localEmojiEffect(now))
            assertNull(emoji.copy(sentAt = now - ttl, ttl = ttl).localEmojiEffect(now))
        }
        assertNull(message.copy(text = "💙").localEmojiEffect(now))
    }

    @Test
    fun eachBurstRequiresThreeQuickTaps() {
        val clock = TestTimeSource()
        val taps = RapidTapSequence(clock)

        assertFalse(taps.registerTap())
        clock += 401.milliseconds
        assertFalse(taps.registerTap())
        clock += 400.milliseconds
        assertFalse(taps.registerTap())
        clock += 100.milliseconds
        assertTrue(taps.registerTap())

        clock += 100.milliseconds
        assertFalse(taps.registerTap())
        clock += 100.milliseconds
        assertFalse(taps.registerTap())
        clock += 100.milliseconds
        assertTrue(taps.registerTap())
    }

    @Test
    fun heartBeatsTwiceAndReturnsToItsRestingSize() {
        assertEquals(1f, heartPulseScale(0f))
        assertTrue(heartPulseScale(0.16f) > 1f)
        assertEquals(1f, heartPulseScale(0.32f), absoluteTolerance = 0.001f)
        assertTrue(heartPulseScale(0.48f) > 1f)
        assertEquals(1f, heartPulseScale(0.64f), absoluteTolerance = 0.001f)
        assertEquals(1f, heartPulseScale(1f), absoluteTolerance = 0.001f)
    }

    @Test
    fun peachWobblesAfterImpactAndSettles() {
        assertEquals(0f, peachWobble(0f))
        assertEquals(0f, peachWobble(PEACH_IMPACT_PROGRESS))
        val squash = peachWobble(0.25f)
        assertTrue(squash > 0f)
        assertTrue(peachWobble(0.35f) < 0f)
        assertTrue(peachWobble(0.46f) in 0f..<squash)
        assertEquals(0f, peachWobble(1f))
    }
}
