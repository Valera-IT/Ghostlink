package io.github.valerait.ghostlink.core.data

import io.github.valerait.ghostlink.core.crypto.DirectMessageCipher
import io.github.valerait.ghostlink.core.crypto.HistoryRecovery
import io.github.valerait.ghostlink.core.firebase.ReplyToDto
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.UserId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

internal class ProtectedChatText(
    private val identity: HistoryRecovery.Identity,
    private val publicKey: ByteArray,
    private val me: UserId,
    private val peer: UserId,
    private val chatId: ChatId,
) {
    private val encoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    fun encrypt(
        id: MessageId,
        content: Content,
    ): String =
        encoding.encode(
            DirectMessageCipher.encrypt(identity, publicKey, context(id, me), Json.encodeToString(content).encodeToByteArray()),
        )

    fun decrypt(
        id: MessageId,
        sender: UserId,
        ciphertext: String,
    ): Content =
        Json.decodeFromString(
            DirectMessageCipher.decrypt(identity, publicKey, context(id, sender), encoding.decode(ciphertext)).decodeToString(),
        )

    private fun context(
        id: MessageId,
        sender: UserId,
    ): DirectMessageCipher.Context {
        require(sender == me || sender == peer) { "Sender is not part of the protected chat" }
        val recipient = if (sender == me) peer else me
        return DirectMessageCipher.Context(chatId, id, sender, recipient, DirectMessageCipher.Part.TEXT)
    }

    @Serializable
    data class Content(
        val text: String,
        val reply: ReplyToDto? = null,
    )
}
