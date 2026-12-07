package io.github.valerait.ghostlink.core.data

import dev.gitlive.firebase.firestore.Direction
import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldPath
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Source
import dev.gitlive.firebase.firestore.Timestamp
import io.github.valerait.ghostlink.core.domain.repository.ChatRepository
import io.github.valerait.ghostlink.core.firebase.ChatCreate
import io.github.valerait.ghostlink.core.firebase.ChatDto
import io.github.valerait.ghostlink.core.firebase.ChatPrefsDto
import io.github.valerait.ghostlink.core.firebase.Collections
import io.github.valerait.ghostlink.core.firebase.GroupCreate
import io.github.valerait.ghostlink.core.firebase.MessageDto
import io.github.valerait.ghostlink.core.firebase.MessageWrite
import io.github.valerait.ghostlink.core.model.Attachment
import io.github.valerait.ghostlink.core.model.Chat
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.ChatPrefs
import io.github.valerait.ghostlink.core.model.DisappearingTimer
import io.github.valerait.ghostlink.core.model.GhostlinkError
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.ReplyTo
import io.github.valerait.ghostlink.core.model.UserId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Instant

/** Схема документов — в core:firebase (Dtos.kt) и в firestore.rules. */
@Suppress("TooManyFunctions") // по функции на метод ChatRepository
class FirebaseChatRepository internal constructor(
    private val db: FirebaseFirestore,
    private val scope: CoroutineScope,
    private val push: MessagePush = MessagePush { _, _ -> },
    private val historyKeys: FirebaseHistoryKeys? = null,
    private val currentUid: () -> String? = { null },
) : ChatRepository {
    private val chats = db.collection(Collections.CHATS)
    private val migrationLock = Mutex()
    private val schedulingLock = Mutex()
    private val migratedChats = mutableSetOf<String>()
    private val scheduledChats = mutableSetOf<String>()
    private val messageLimits = mutableMapOf<ChatId, MutableStateFlow<Long>>()
    private val hasOlderMessages = mutableMapOf<ChatId, MutableStateFlow<Boolean>>()

    private fun messages(chatId: ChatId) = chats.document(chatId.value).collection(Collections.MESSAGES)

    private fun prefs(userId: UserId) = db.collection(Collections.USERS).document(userId.value).collection(Collections.CHAT_PREFS)

    private fun write(
        what: String,
        block: suspend () -> Unit,
    ) = scope.launchWrite(TAG, what, block)

    // Личные настройки пишутся слиянием: документа может ещё не быть.
    private fun updatePrefs(
        userId: UserId,
        chatId: ChatId,
        vararg fields: Pair<String, Any>,
    ) = write("Chat prefs update") { prefs(userId).document(chatId.value).set(mapOf(*fields), merge = true) }

    // Сортируем на клиенте, чтобы не требовать составной индекс members + updatedAt.
    override fun observeChats(userId: UserId): Flow<List<Chat>> =
        chats
            .where { "members" contains userId.value }
            .snapshots
            .map { qs -> qs.documents.mapNotNull { it.toChat() }.sortedByDescending { it.updatedAt ?: Instant.DISTANT_FUTURE } }
            .combine(historyKeys?.changes ?: flowOf(0L)) { result, _ -> result }
            .onEach { result ->
                if (currentUid() == userId.value) {
                    result.filter { it.protectedText }.forEach { chat ->
                        scheduleMigration(chat, userId)
                    }
                }
            }.logErrors("chats of $userId")

    // Ответ сервера Firestore кладёт в кэш, и слушатель observeChats сразу видит свежие чаты.
    override suspend fun refreshChats(userId: UserId) =
        firebaseCall {
            chats.where { "members" contains userId.value }.get(Source.SERVER)
            Unit
        }

    override fun observeChat(chatId: ChatId): Flow<Chat?> =
        chats
            .document(chatId.value)
            .snapshots
            .map { it.toChat() }
            .combine(historyKeys?.changes ?: flowOf(0L)) { chat, _ -> chat }
            .onEach { chat ->
                val owner = currentUid()?.let(::UserId)
                if (chat?.protectedText == true && owner != null && owner in chat.members) {
                    scheduleMigration(chat, owner)
                }
            }.retryChatListener("chats/$chatId")

    // Метаданные нужны для подтверждения как pending-сообщения, так и пустой истории.
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeMessages(chatId: ChatId): Flow<List<Message>> =
        messageLimits.getOrPut(chatId) { MutableStateFlow(MESSAGES_LIMIT) }.flatMapLatest { limit ->
            messages(chatId)
                .orderBy("sentAt", Direction.ASCENDING)
                .limitToLast(limit)
                .snapshots(includeMetadataChanges = true)
                .onEach { snapshot ->
                    if (!snapshot.metadata.isFromCache) {
                        hasOlderMessages.getOrPut(chatId) { MutableStateFlow(false) }.value = snapshot.documents.size.toLong() >= limit
                    }
                }
                // Пустой кэш не подтверждает, что история пуста. Оставляем последний результат до ответа сервера.
                .filter { !it.metadata.isFromCache || it.documents.isNotEmpty() }
                .combine(historyKeys?.changes ?: flowOf(0L)) { qs, _ -> decodeMessages(chatId, qs.documents) }
                .retryChatListener("messages of $chatId")
        }

    override fun loadOlderMessages(chatId: ChatId) {
        val limit = messageLimits.getOrPut(chatId) { MutableStateFlow(MESSAGES_LIMIT) }
        limit.value += MESSAGES_LIMIT
    }

    override fun observeHasOlderMessages(chatId: ChatId): Flow<Boolean> = hasOlderMessages.getOrPut(chatId) { MutableStateFlow(false) }

    override fun sendMessage(
        chatId: ChatId,
        senderId: UserId,
        text: String,
        replyTo: ReplyTo?,
        ttl: Duration?,
        attachment: Attachment?,
    ) {
        val chatRef = chats.document(chatId.value)
        val messageRef = messages(chatId).document
        val id = MessageId(messageRef.id)
        write("Send") {
            val chat = chatForWrite(chatId)
            val encrypted =
                chat?.takeIf { it.protectedText }?.let {
                    if (attachment != null) throw GhostlinkError.PermissionDenied()
                    protectedText(it, senderId).encrypt(id, ProtectedChatText.Content(text, replyTo?.toDto()))
                }
            val message =
                MessageWrite(
                    senderId.value,
                    if (encrypted == null) text else "",
                    Timestamp.ServerTimestamp,
                    if (encrypted == null) replyTo?.toDto() else null,
                    ttl?.inWholeSeconds,
                    attachment?.toDto(),
                    encrypted,
                )
            val last =
                lastMessageFields(
                    text.ifEmpty { attachment?.recordingPreview().orEmpty() },
                    senderId,
                    FieldValue.serverTimestamp,
                    ttl,
                    photo = attachment?.type == "photo",
                    protected = encrypted != null,
                )
            db
                .batch()
                .set(messageRef, message) { encodeDefaults = false }
                .updateFields(chatRef) {
                    "lastMessage" to last
                    "updatedAt" to FieldValue.serverTimestamp
                    FieldPath("typing", senderId.value) to FieldValue.delete
                }.commit()
            push.sent(chatId, id)
        }
    }

    override fun setReaction(
        chatId: ChatId,
        messageId: MessageId,
        userId: UserId,
        emoji: String?,
    ) = write("React") {
        messages(chatId).document(messageId.value).updateFields {
            FieldPath("reactions", userId.value) to (emoji ?: FieldValue.delete)
        }
    }

    override fun editMessage(
        chatId: ChatId,
        messageId: MessageId,
        text: String,
        isLatest: Boolean,
    ) = write("Edit") {
        val ref = messages(chatId).document(messageId.value)
        val chat = chatForWrite(chatId)
        val batch = db.batch()
        if (chat?.protectedText == true) {
            val existing = ref.get(Source.SERVER).data<MessageDto>(ESTIMATE)
            val payload = checkNotNull(existing.ciphertext) { "Legacy messages cannot be edited in a protected chat" }
            val sender = UserId(existing.senderId)
            val cipher = protectedText(chat, sender)
            val encrypted = cipher.encrypt(messageId, cipher.decrypt(messageId, sender, payload).copy(text = text))
            batch.updateFields(ref) {
                "ciphertext" to encrypted
                "editedAt" to FieldValue.serverTimestamp
            }
        } else {
            batch.updateFields(ref) {
                "text" to text
                "editedAt" to FieldValue.serverTimestamp
            }
            if (isLatest) batch.updateFields(chats.document(chatId.value)) { FieldPath("lastMessage", "text") to text }
        }
        batch.commit()
    }

    override fun deleteMessage(
        chatId: ChatId,
        messageId: MessageId,
        isLatest: Boolean,
        previous: Message?,
    ) = write("Delete") {
        // Сообщение не стирается целиком: остаётся отметка «Сообщение удалено».
        val batch =
            db.batch().updateFields(messages(chatId).document(messageId.value)) {
                "text" to FieldValue.delete
                "ciphertext" to FieldValue.delete
                "replyTo" to FieldValue.delete
                "editedAt" to FieldValue.delete
                "attachment" to FieldValue.delete
                "reactions" to FieldValue.delete
                "deletedAt" to FieldValue.serverTimestamp
            }
        if (isLatest) {
            val last: Any =
                previous?.takeUnless { chatForWrite(chatId)?.protectedText == true || it.protected }?.let {
                    lastMessageFields(
                        it.text.ifEmpty { it.attachment?.recordingPreview().orEmpty() },
                        it.senderId,
                        it.sentAt?.toTimestamp() ?: FieldValue.serverTimestamp,
                        it.ttl,
                        photo = it.attachment?.type == "photo",
                    )
                } ?: FieldValue.delete
            batch.updateFields(chats.document(chatId.value)) { "lastMessage" to last }
        }
        batch.commit()
    }

    override fun markRead(
        chatId: ChatId,
        userId: UserId,
    ) = write(
        "markRead",
    ) { chats.document(chatId.value).updateFields { FieldPath("lastRead", userId.value) to FieldValue.serverTimestamp } }

    override fun setTyping(
        chatId: ChatId,
        userId: UserId,
        typing: Boolean,
    ) = write("setTyping") {
        chats
            .document(chatId.value)
            .updateFields { FieldPath("typing", userId.value) to if (typing) FieldValue.serverTimestamp else FieldValue.delete }
    }

    override fun setDisappearing(
        chatId: ChatId,
        timer: DisappearingTimer?,
    ) = write("setDisappearing") {
        chats.document(chatId.value).updateFields { "ttl" to (timer?.duration?.inWholeSeconds ?: FieldValue.delete) }
    }

    override fun deleteExpired(
        chatId: ChatId,
        messageIds: List<MessageId>,
    ) {
        if (messageIds.isEmpty()) return
        // Оба участника могут стирать одно и то же одновременно — повторное удаление безвредно.
        messageIds.chunked(BATCH_LIMIT).forEach { ids ->
            write("deleteExpired") {
                val batch = db.batch()
                ids.forEach { batch.delete(messages(chatId).document(it.value)) }
                batch.commit()
            }
        }
    }

    override suspend fun createGroup(
        ownerId: UserId,
        name: String,
        memberIds: List<UserId>,
    ): ChatId =
        firebaseCall {
            val ref = chats.document
            val members = (memberIds + ownerId).map { it.value }.distinct().sorted()
            ref.set(GroupCreate(name = name, owner = ownerId.value, members = members, updatedAt = Timestamp.ServerTimestamp))
            ChatId(ref.id)
        }

    override fun renameGroup(
        chatId: ChatId,
        name: String,
    ) = write("renameGroup") { chats.document(chatId.value).updateFields { "name" to name } }

    @Suppress("SpreadOperator") // arrayUnion принимает только vararg; участников не больше 20.
    override fun addMembers(
        chatId: ChatId,
        userIds: List<UserId>,
    ) = write("addMembers") {
        chats.document(chatId.value).updateFields { "members" to FieldValue.arrayUnion(*userIds.map { it.value }.toTypedArray()) }
    }

    override fun removeMember(
        chatId: ChatId,
        userId: UserId,
        newOwnerId: UserId?,
    ) = write("removeMember") {
        chats.document(chatId.value).updateFields {
            "members" to FieldValue.arrayRemove(userId.value)
            if (newOwnerId != null) "owner" to newOwnerId.value
        }
    }

    override fun observeChatPrefs(userId: UserId): Flow<Map<ChatId, ChatPrefs>> =
        prefs(userId)
            .snapshots
            .map { qs -> qs.documents.associate { ChatId(it.id) to it.toChatPrefs() } }
            .retryChatListener("chatPrefs of $userId")

    override fun setPinned(
        userId: UserId,
        chatId: ChatId,
        pinned: Boolean,
    ) = updatePrefs(userId, chatId, "pinnedAt" to if (pinned) FieldValue.serverTimestamp else FieldValue.delete)

    override fun setMuted(
        userId: UserId,
        chatId: ChatId,
        muted: Boolean,
    ) = updatePrefs(userId, chatId, "muted" to muted)

    override fun removeChat(
        userId: UserId,
        chatId: ChatId,
    ) = updatePrefs(userId, chatId, "hidden" to true, "clearedAt" to FieldValue.serverTimestamp, "pinnedAt" to FieldValue.delete)

    override suspend fun startChat(
        userId: UserId,
        friendId: UserId,
    ): ChatId {
        require(userId != friendId) { "Cannot start a chat with yourself" }
        val id = ChatId.of(userId, friendId)
        firebaseCall {
            val ref = chats.document(id.value)
            if (!ref.get().exists) {
                ref.set(ChatCreate(listOf(userId.value, friendId.value).sorted(), Timestamp.ServerTimestamp))
            }
            val prefsRef = prefs(userId).document(id.value)
            val prefsDoc = prefsRef.get()
            if (prefsDoc.exists && prefsDoc.toChatPrefs().hidden) prefsRef.updateFields { "hidden" to false }
        }
        return id
    }

    private suspend fun chatForWrite(chatId: ChatId): Chat? =
        if (historyKeys == null) {
            null
        } else {
            checkNotNull(chats.document(chatId.value).get(Source.SERVER).toChat()) {
                "Chat is unavailable"
            }
        }

    private suspend fun protectedText(
        chat: Chat,
        owner: UserId,
    ): ProtectedChatText {
        if (currentUid() != owner.value) throw GhostlinkError.PermissionDenied()
        return historyKeys?.protectedText(owner, chat.partnerId(owner), chat.id) ?: throw GhostlinkError.PermissionDenied()
    }

    private suspend fun scheduleMigration(
        chat: Chat,
        owner: UserId,
    ) {
        val id = "${owner.value}:${chat.id.value}"
        if (!schedulingLock.withLock { scheduledChats.add(id) }) return
        write("Protect legacy messages") {
            try {
                migrateLegacyText(chat, owner)
            } finally {
                schedulingLock.withLock { scheduledChats.remove(id) }
            }
        }
    }

    // Each participant migrates only their own text, after verifying the peer's key on this device.
    private suspend fun migrateLegacyText(
        chat: Chat,
        owner: UserId,
    ) = migrationLock.withLock {
        val migrationId = "${owner.value}:${chat.id.value}"
        if (migrationId in migratedChats) return@withLock
        val cipher = historyKeys?.protectedText(owner, chat.partnerId(owner), chat.id) ?: return@withLock
        val chatRef = chats.document(chat.id.value)
        db.runTransaction {
            val latest = get(chatRef).toChat()
            if (latest?.protectedText == true && latest.lastMessage?.protected == false) {
                updateFields(chatRef) { "lastMessage" to FieldValue.delete }
            }
        }
        var cursor: DocumentSnapshot? = null
        do {
            val query = messages(chat.id).orderBy("sentAt", Direction.ASCENDING).limit(MIGRATION_PAGE_SIZE)
            val page = (cursor?.let { query.startAfter(it) } ?: query).get(Source.SERVER).documents
            for (snapshot in page) {
                val old = snapshot.data<MessageDto>(ESTIMATE)
                if (old.senderId != owner.value || old.ciphertext != null || old.attachment != null ||
                    old.deletedAt != null || old.text.isEmpty()
                ) {
                    continue
                }
                val ref = messages(chat.id).document(snapshot.id)
                db.runTransaction {
                    val current = get(ref)
                    if (current.exists) {
                        val data = current.data<MessageDto>(ESTIMATE)
                        if (data.senderId == owner.value && data.ciphertext == null && data.attachment == null &&
                            data.deletedAt == null && data.text.isNotEmpty()
                        ) {
                            val encrypted = cipher.encrypt(MessageId(snapshot.id), ProtectedChatText.Content(data.text, data.replyTo))
                            updateFields(ref) {
                                "text" to FieldValue.delete
                                "replyTo" to FieldValue.delete
                                "ciphertext" to encrypted
                            }
                        }
                    }
                }
            }
            cursor = page.lastOrNull().takeIf { page.size == MIGRATION_PAGE_SIZE }
        } while (cursor != null)
        migratedChats.add(migrationId)
    }

    private suspend fun decodeMessages(
        chatId: ChatId,
        snapshots: List<DocumentSnapshot>,
    ): List<Message> {
        val documents = snapshots.map { it to it.data<MessageDto>(ESTIMATE) }
        if (documents.none { it.second.ciphertext != null }) {
            return documents.map { (snapshot, dto) -> dto.toMessage(snapshot.id, pending = snapshot.metadata.hasPendingWrites) }
        }
        val cipher =
            try {
                val owner = currentUid()?.let(::UserId)
                val chat = chats.document(chatId.value).get().toChat()
                if (owner != null && chat?.protectedText == true) protectedText(chat, owner) else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        return documents.map { (snapshot, dto) ->
            val message = dto.toMessage(snapshot.id, pending = snapshot.metadata.hasPendingWrites)
            val ciphertext = dto.ciphertext
            val content =
                if (cipher == null || ciphertext == null) {
                    null
                } else {
                    runCatching { cipher.decrypt(message.id, message.senderId, ciphertext) }.getOrNull()
                }
            if (content == null) {
                message
            } else {
                message.copy(
                    text = content.text,
                    replyTo = content.reply?.let { ReplyTo(MessageId(it.id), UserId(it.senderId), it.preview, it.photo) },
                    protectedUnavailable = false,
                )
            }
        }
    }

    private companion object {
        const val TAG = "Chats"
        const val MESSAGES_LIMIT = 300L
        const val MIGRATION_PAGE_SIZE = 100
        const val BATCH_LIMIT = 500
    }
}

/** Превью чата в списке: lastMessage пишется словарём, чтобы sentAt мог быть серверным временем. */
private fun lastMessageFields(
    text: String,
    senderId: UserId,
    sentAt: Any,
    ttl: Duration?,
    photo: Boolean,
    protected: Boolean = false,
): Map<String, Any> =
    buildMap {
        if (protected) put("protected", true) else put("text", text)
        put("senderId", senderId.value)
        put("sentAt", sentAt)
        ttl?.let { put("ttl", it.inWholeSeconds) }
        if (photo) put("photo", true)
    }

private fun DocumentSnapshot.toChat(): Chat? = if (exists) data<ChatDto>(ESTIMATE).toChat(id) else null

private fun DocumentSnapshot.toChatPrefs(): ChatPrefs = data<ChatPrefsDto>(ESTIMATE).toChatPrefs()
