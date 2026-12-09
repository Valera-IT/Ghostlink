package io.github.valerait.ghostlink.core.crypto

import io.github.valerait.ghostlink.core.model.UserId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class PeerSafetyCodeTest {
    @Test
    fun bothParticipantsSeeSameCodeButKeyOrIdentifierChangesIt() {
        val alice = UserId("alice")
        val bob = UserId("bob")
        val aliceKey = HistoryRecovery.createIdentity().publicKey
        val bobKey = HistoryRecovery.createIdentity().publicKey
        val code = PeerSafetyCode.compute(alice, aliceKey, bob, bobKey)
        assertEquals(64, code.length)
        assertEquals(code, PeerSafetyCode.compute(bob, bobKey, alice, aliceKey))
        assertNotEquals(code, PeerSafetyCode.compute(alice, aliceKey, bob, HistoryRecovery.createIdentity().publicKey))
        assertNotEquals(code, PeerSafetyCode.compute(alice, aliceKey, UserId("carol"), bobKey))
        assertFailsWith<IllegalArgumentException> { PeerSafetyCode.compute(alice, aliceKey, bob, ByteArray(65)) }
    }
}
