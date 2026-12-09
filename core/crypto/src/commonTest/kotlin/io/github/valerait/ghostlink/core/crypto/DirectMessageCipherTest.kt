package io.github.valerait.ghostlink.core.crypto

import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFails

class DirectMessageCipherTest {
    private val alice = UserId("alice")
    private val bob = UserId("bob")
    private val context =
        DirectMessageCipher.Context(
            ChatId.of(alice, bob),
            MessageId("message"),
            alice,
            bob,
            DirectMessageCipher.Part.TEXT,
        )

    @Test
    fun recipientCanDecryptAfterRestoringIdentity() {
        val sender = HistoryRecovery.createIdentity()
        val recipient = HistoryRecovery.createIdentity()
        val plaintext = "Привет".encodeToByteArray()
        val encrypted = DirectMessageCipher.encrypt(sender, recipient.publicKey, context, plaintext)
        val code = HistoryRecoveryCode.generate()
        val restored = HistoryRecovery.open(bob, HistoryRecovery.seal(bob, recipient, code), code)
        assertContentEquals(plaintext, DirectMessageCipher.decrypt(restored, sender.publicKey, context, encrypted))
        assertContentEquals(plaintext, DirectMessageCipher.decrypt(sender, recipient.publicKey, context, encrypted))
    }

    @Test
    fun ciphertextCannotBeMovedAcrossMessagesOrParts() {
        val sender = HistoryRecovery.createIdentity()
        val recipient = HistoryRecovery.createIdentity()
        val encrypted = DirectMessageCipher.encrypt(sender, recipient.publicKey, context, ByteArray(0))
        assertFails {
            DirectMessageCipher.decrypt(recipient, sender.publicKey, context.copy(messageId = MessageId("other")), encrypted)
        }
        assertFails {
            DirectMessageCipher.decrypt(recipient, sender.publicKey, context.copy(part = DirectMessageCipher.Part.ATTACHMENT), encrypted)
        }
        assertFails {
            DirectMessageCipher.decrypt(recipient, HistoryRecovery.createIdentity().publicKey, context, encrypted)
        }
    }
}
