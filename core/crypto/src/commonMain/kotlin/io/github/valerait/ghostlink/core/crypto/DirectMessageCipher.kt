package io.github.valerait.ghostlink.core.crypto

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.UserId

/** Direct-chat envelope. The caller supplies a peer key that has already been authenticated. */
@Suppress("MagicNumber")
object DirectMessageCipher {
    enum class Part(
        internal val tag: Byte,
    ) {
        TEXT(1),
        REPLY_PREVIEW(2),
        ATTACHMENT(3),
        THUMBNAIL(4),
    }

    data class Context(
        val chatId: ChatId,
        val messageId: MessageId,
        val sender: UserId,
        val recipient: UserId,
        val part: Part,
    )

    private const val VERSION: Byte = 1
    private const val OVERHEAD = 1 + 12 + 16
    private val provider = CryptographyProvider.Default
    private val hkdf = provider.get(HKDF)
    private val aesGcm = provider.get(AES.GCM)
    private val domain = "ghostlink-direct-envelope-v1".encodeToByteArray()

    fun encrypt(
        identity: HistoryRecovery.Identity,
        recipientPublicKey: ByteArray,
        context: Context,
        plaintext: ByteArray,
    ): ByteArray =
        byteArrayOf(VERSION) +
            key(identity, recipientPublicKey, context.chatId)
                .cipher()
                .encryptBlocking(plaintext, associatedData = associatedData(context))

    fun decrypt(
        identity: HistoryRecovery.Identity,
        peerPublicKey: ByteArray,
        context: Context,
        ciphertext: ByteArray,
    ): ByteArray {
        require(ciphertext.size >= OVERHEAD && ciphertext[0] == VERSION) { "Unsupported direct message envelope" }
        return key(identity, peerPublicKey, context.chatId)
            .cipher()
            .decryptBlocking(ciphertext.copyOfRange(1, ciphertext.size), associatedData = associatedData(context))
    }

    private fun key(
        identity: HistoryRecovery.Identity,
        peer: ByteArray,
        chatId: ChatId,
    ): AES.GCM.Key {
        val shared =
            identity.privateKey
                .sharedSecretGenerator()
                .generateSharedSecretToByteArrayBlocking(LinkCrypto.decodePublicKey(peer))
        try {
            val derived =
                hkdf
                    .secretDerivation(SHA256, 256.bits, salt = null, info = domain + field(chatId.value))
                    .deriveSecretToByteArrayBlocking(shared)
            return try {
                aesGcm.keyDecoder().decodeFromByteArrayBlocking(AES.Key.Format.RAW, derived)
            } finally {
                derived.fill(0)
            }
        } finally {
            shared.fill(0)
        }
    }

    private fun associatedData(context: Context): ByteArray =
        domain + byteArrayOf(VERSION, context.part.tag) +
            field(context.chatId.value) + field(context.messageId.value) +
            field(context.sender.value) + field(context.recipient.value)

    private fun field(value: String): ByteArray {
        val bytes = value.encodeToByteArray()
        require(bytes.size in 1..65535) { "Invalid envelope identifier length" }
        return byteArrayOf((bytes.size ushr 8).toByte(), bytes.size.toByte()) + bytes
    }
}
