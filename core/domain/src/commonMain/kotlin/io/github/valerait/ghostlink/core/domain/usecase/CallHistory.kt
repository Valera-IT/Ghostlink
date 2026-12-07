package io.github.valerait.ghostlink.core.domain.usecase

import io.github.valerait.ghostlink.core.domain.repository.ChatRepository
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.UserId
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Records the outcome through the same path as other chat messages. */
@Suppress("MagicNumber", "LongParameterList") // Seconds per minute and timeout for reading the chat.
suspend fun recordCallHistory(
    chats: ChatRepository,
    chatId: ChatId,
    sender: UserId,
    startedAt: String,
    durationSeconds: Long,
    status: String,
) {
    val chat = withTimeoutOrNull(5_000) { chats.observeChat(chatId).filterNotNull().first() } ?: return
    val seconds = (durationSeconds % 60).toString().padStart(2, '0')
    val duration = "${durationSeconds / 60}:$seconds"
    val summary = "Аудиозвонок · $startedAt\nСтатус: $status\nДлительность: $duration"
    SendMessageUseCase(chats)(chatId, sender, summary, timer = chat.disappearing)
}
