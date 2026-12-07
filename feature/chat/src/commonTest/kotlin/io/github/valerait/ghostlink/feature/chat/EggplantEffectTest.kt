package io.github.valerait.ghostlink.feature.chat

import io.github.valerait.ghostlink.core.model.Attachment
import io.github.valerait.ghostlink.core.model.MediaKey
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlin.time.TestTimeSource

class EggplantEffectTest {
    @Test
    fun eachDropHoldsAtItsLandingPointForOneSecondBeforeDripping() {
        val drop = EggplantDropTiming(delayMillis = 80, flightMillis = 400, dripMillis = 1_400)

        assertEquals(0f, drop.flightProgress(80f))
        assertEquals(0.5f, drop.flightProgress(280f))
        assertEquals(1f, drop.flightProgress(480f))
        assertEquals(1f, drop.flightProgress(1_480f))
        assertEquals(0f, drop.dripProgress(480f))
        assertEquals(0f, drop.dripProgress(1_480f))
        assertEquals(0.5f, drop.dripProgress(2_180f))
        assertEquals(1f, drop.dripProgress(2_880f))
    }

    @Test
    fun onlyAStandaloneEggplantGetsTheEffect() {
        val message = Message(MessageId("m1"), UserId("u1"), "🍆", sentAt = null)
        val photo = Attachment(MediaKey("photo"), MediaKey("thumb"), width = 10, height = 10, size = 50)

        assertTrue(message.isStandaloneEggplant())
        assertTrue(message.copy(text = " 🍆\uFE0F ").isStandaloneEggplant())
        assertFalse(message.copy(text = "🍆🍆").isStandaloneEggplant())
        assertFalse(message.copy(text = "Ужин 🍆").isStandaloneEggplant())
        assertFalse(message.copy(attachment = photo).isStandaloneEggplant())
        assertFalse(message.copy(attachmentExpired = true).isStandaloneEggplant())
        assertFalse(message.copy(deletedAt = Instant.fromEpochSeconds(0)).isStandaloneEggplant())
        assertFalse(message.copy(protectedUnavailable = true).isStandaloneEggplant())
    }

    @Test
    fun threeQuickTapsStartTheEffectAndMoreQuickTapsContinueIt() {
        val clock = TestTimeSource()
        val taps = EggplantTapSequence(clock)

        assertFalse(taps.registerTap())
        clock += 110.milliseconds
        assertFalse(taps.registerTap())
        clock += 90.milliseconds
        assertTrue(taps.registerTap())
        clock += 180.milliseconds
        assertTrue(taps.registerTap())

        clock += 600.milliseconds
        assertFalse(taps.registerTap())
        clock += 100.milliseconds
        assertFalse(taps.registerTap())
        clock += 100.milliseconds
        assertTrue(taps.registerTap())
    }
}
