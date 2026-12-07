package io.github.valerait.ghostlink.core.domain.repository

import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.UserId

interface PeerVerification {
    suspend fun enableProtectedText(
        owner: UserId,
        peer: UserId,
        chatId: ChatId,
    )

    suspend fun inspect(
        owner: UserId,
        peer: UserId,
    ): PeerVerificationStatus

    /** Confirms the exact code displayed before the user compared it with the peer. */
    suspend fun confirm(
        owner: UserId,
        peer: UserId,
        displayedCode: String,
    ): PeerVerificationStatus
}

sealed interface PeerVerificationStatus {
    data object LocalKeyRequired : PeerVerificationStatus

    data object PeerKeyMissing : PeerVerificationStatus

    data object KeyChanged : PeerVerificationStatus

    data class Code(
        val value: String,
        val verified: Boolean,
    ) : PeerVerificationStatus
}
