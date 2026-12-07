package io.github.valerait.ghostlink.core.crypto

import io.github.valerait.ghostlink.core.model.UserId
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFails
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class HistoryRecoveryTest {
    private val owner = UserId("alice")

    @Test
    fun restoresIdentityWithSeparateRecoveryCode() {
        val identity = HistoryRecovery.createIdentity()
        val code = HistoryRecoveryCode.generate()
        val parsed = assertNotNull(HistoryRecoveryCode.parse(code.encode()))
        val restored = HistoryRecovery.open(owner, HistoryRecovery.seal(owner, identity, code), parsed)
        assertContentEquals(identity.publicKey, restored.publicKey)
    }

    @Test
    fun rejectsWrongAccountWrongCodeOrTamperedBackup() {
        val code = HistoryRecoveryCode.generate()
        val backup = HistoryRecovery.seal(owner, HistoryRecovery.createIdentity(), code)
        assertFails { HistoryRecovery.open(UserId("bob"), backup, code) }
        assertFails { HistoryRecovery.open(owner, backup, HistoryRecoveryCode.generate()) }
        val tampered = backup.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        assertFails { HistoryRecovery.open(owner, tampered, code) }
        assertNull(HistoryRecoveryCode.parse("old-login-code"))
    }
}
