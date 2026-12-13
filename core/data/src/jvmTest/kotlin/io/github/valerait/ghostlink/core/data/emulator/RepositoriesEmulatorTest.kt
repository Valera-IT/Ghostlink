package io.github.valerait.ghostlink.core.data.emulator

import dev.gitlive.firebase.firestore.Timestamp
import io.github.valerait.ghostlink.core.data.FirebaseChatRepository
import io.github.valerait.ghostlink.core.data.FirebaseHistoryKeys
import io.github.valerait.ghostlink.core.domain.repository.PeerVerificationStatus
import io.github.valerait.ghostlink.core.domain.usecase.LeaveGroupUseCase
import io.github.valerait.ghostlink.core.domain.usecase.LinkState
import io.github.valerait.ghostlink.core.firebase.ChatDto
import io.github.valerait.ghostlink.core.firebase.MessageDto
import io.github.valerait.ghostlink.core.firebase.MessageWrite
import io.github.valerait.ghostlink.core.model.AccountKey
import io.github.valerait.ghostlink.core.model.Device
import io.github.valerait.ghostlink.core.model.DeviceId
import io.github.valerait.ghostlink.core.model.DisappearingTimer
import io.github.valerait.ghostlink.core.model.GhostlinkError
import io.github.valerait.ghostlink.core.model.MessageStatus
import io.github.valerait.ghostlink.core.model.Platform
import io.github.valerait.ghostlink.core.model.ReplyTo
import io.github.valerait.ghostlink.core.model.User
import io.github.valerait.ghostlink.core.platform.SecureStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Репозитории core:data против Firebase Emulator с боевыми firestore.rules: каждая запись проходит правила,
 * каждое чтение приходит слушателем. Запуск — `./gradlew :core:data:jvmEmulatorTest` внутри `firebase emulators:exec`.
 */
class RepositoriesEmulatorTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun client() = EmulatorClient(scope)

    @AfterTest
    fun tearDown() = scope.cancel()

    @Test
    fun emojiInteractionsAreQueuedUntilRecipientAcknowledgesEachOne() =
        emulatorTest {
            val author = client()
            val reader = client()
            val authorId = author.auth.createAccount().id
            val readerId = reader.auth.createAccount().id
            val chat = author.chats.startChat(authorId, readerId)
            author.chats.sendMessage(chat, authorId, "🤣")
            val message =
                reader.chats
                    .observeMessages(chat)
                    .first { messages -> messages.any { !it.pending } }
                    .first { !it.pending }
            author.chats.sendEmojiInteraction(chat, message.id, authorId)
            author.chats.sendEmojiInteraction(chat, message.id, authorId)
            val inbox = reader.chats.observeEmojiInteractions(chat, readerId)
            val queued = inbox.first { it.size == 2 }
            assertTrue(queued.all { it.messageId == message.id && it.senderId == authorId })
            reader.chats.acknowledgeEmojiInteraction(readerId, queued.first().id)
            assertEquals(queued.last().id, inbox.first { it.size == 1 }.single().id)
            reader.chats.acknowledgeEmojiInteraction(readerId, queued.last().id)
            inbox.first { it.isEmpty() }
        }

    @Test
    fun reactionOnIncomingMessagePersistsForBothParticipants() =
        emulatorTest {
            val author = client()
            val reader = client()
            val authorId = author.auth.createAccount().id
            val readerId = reader.auth.createAccount().id
            val chat = author.chats.startChat(authorId, readerId)
            author.chats.sendMessage(chat, authorId, "Привет")
            val messages = reader.chats.observeMessages(chat)
            val message = messages.first { it.isNotEmpty() }.single()

            reader.chats.setReaction(chat, message.id, readerId, "🔥")
            val expected = mapOf(readerId.value to "🔥")
            val authorMessages = author.chats.observeMessages(chat)
            assertEquals(expected, authorMessages.first { it.singleOrNull()?.reactions == expected }.single().reactions)
            assertEquals(expected, messages.first { it.singleOrNull()?.reactions == expected }.single().reactions)

            reader.chats.setReaction(chat, message.id, readerId, null)
            authorMessages.first { it.singleOrNull()?.reactions?.isEmpty() == true }
        }

    @Test
    fun historyKeyCanBeRestoredOnAnotherDevice() =
        emulatorTest {
            val phone = client()
            val laptop = client()
            val owner = phone.auth.createAccount().id
            val original = FirebaseHistoryKeys(phone.db, MemoryHistoryStore())
            val code = assertNotNull(original.prepare(owner))
            assertEquals(code, original.prepare(owner))

            val accountKey = assertNotNull(phone.auth.accountKey.value)
            assertEquals(owner, laptop.auth.signInWithKey(accountKey).id)
            val recovered = FirebaseHistoryKeys(laptop.db, MemoryHistoryStore())
            assertNull(recovered.prepare(owner))
            assertFalse(recovered.restore(owner, "wrong code"))
            assertTrue(recovered.restore(owner, code))
            assertEquals(code, recovered.prepare(owner))
        }

    @Test
    fun peerKeyVerificationRequiresTheDisplayedCodeAndPersistsLocally() =
        emulatorTest {
            val alice = client()
            val bob = client()
            val aliceId = alice.auth.createAccount().id
            val bobId = bob.auth.createAccount().id
            val store = MemoryHistoryStore()
            val aliceKeys = FirebaseHistoryKeys(alice.db, store)
            val bobKeys = FirebaseHistoryKeys(bob.db, MemoryHistoryStore())
            assertEquals(PeerVerificationStatus.LocalKeyRequired, aliceKeys.inspect(aliceId, bobId))
            aliceKeys.prepare(aliceId)
            assertEquals(PeerVerificationStatus.PeerKeyMissing, aliceKeys.inspect(aliceId, bobId))
            bobKeys.prepare(bobId)
            val fromAlice = assertIs<PeerVerificationStatus.Code>(aliceKeys.inspect(aliceId, bobId))
            val fromBob = assertIs<PeerVerificationStatus.Code>(bobKeys.inspect(bobId, aliceId))
            assertEquals(fromAlice.value, fromBob.value)
            assertFalse(fromAlice.verified)
            assertEquals(PeerVerificationStatus.KeyChanged, aliceKeys.confirm(aliceId, bobId, "different code"))
            assertTrue(assertIs<PeerVerificationStatus.Code>(aliceKeys.confirm(aliceId, bobId, fromAlice.value)).verified)
            val reopened = FirebaseHistoryKeys(alice.db, store)
            assertTrue(assertIs<PeerVerificationStatus.Code>(reopened.inspect(aliceId, bobId)).verified)
            assertFalse(assertIs<PeerVerificationStatus.Code>(bobKeys.inspect(bobId, aliceId)).verified)
        }

    @Test
    @Suppress("LongMethod")
    fun protectsDirectMessageTextAndRepliesInFirestore() =
        emulatorTest {
            val alice = client()
            val bob = client()
            val aliceId = alice.auth.createAccount().id
            val bobId = bob.auth.createAccount().id
            val aliceKeys = FirebaseHistoryKeys(alice.db, MemoryHistoryStore())
            val bobKeys = FirebaseHistoryKeys(bob.db, MemoryHistoryStore())
            val aliceChats = FirebaseChatRepository(alice.db, scope, historyKeys = aliceKeys, currentUid = { aliceId.value })
            val bobChats = FirebaseChatRepository(bob.db, scope, historyKeys = bobKeys, currentUid = { bobId.value })
            val chat = aliceChats.startChat(aliceId, bobId)
            aliceChats.sendMessage(chat, aliceId, "Legacy text", null, null, null)
            val legacy = bobChats.observeMessages(chat).mapNotNull { list -> list.firstOrNull { it.text == "Legacy text" } }.first()
            aliceKeys.prepare(aliceId)
            bobKeys.prepare(bobId)
            val code = assertIs<PeerVerificationStatus.Code>(aliceKeys.inspect(aliceId, bobId)).value
            aliceKeys.confirm(aliceId, bobId, code)
            bobKeys.confirm(bobId, aliceId, code)
            aliceKeys.enableProtectedText(aliceId, bobId, chat)
            bobKeys.enableProtectedText(bobId, aliceId, chat)
            val listener = scope.launch { aliceChats.observeChat(chat).collect {} }
            bobChats.observeMessages(chat).first { list -> list.any { it.id == legacy.id && it.text == "Legacy text" && it.protected } }
            val migrated =
                alice.db
                    .collection("chats")
                    .document(chat.value)
                    .collection("messages")
                    .document(legacy.id.value)
                    .get()
                    .data<MessageDto>()
            assertEquals("", migrated.text)
            assertNotNull(migrated.ciphertext)
            listener.cancel()
            val text = "Protected message"
            aliceChats.sendMessage(chat, aliceId, text, replyTo = null, ttl = null, attachment = null)
            val original = bobChats.observeMessages(chat).mapNotNull { list -> list.firstOrNull { it.text == text } }.first()
            val chatRef = alice.db.collection("chats").document(chat.value)
            val message = chatRef.collection("messages").document(original.id.value)
            val stored = message.get().data<MessageDto>()
            assertEquals("", stored.text)
            assertNotNull(stored.ciphertext)
            assertEquals(
                "",
                chatRef
                    .get()
                    .data<ChatDto>()
                    .lastMessage
                    ?.text,
            )
            assertTrue(original.protected)

            val answer = "Protected answer"
            bobChats.sendMessage(chat, bobId, answer, ReplyTo(original.id, aliceId, text), ttl = null, attachment = null)
            val received = aliceChats.observeMessages(chat).mapNotNull { list -> list.firstOrNull { it.text == answer } }.first()
            assertEquals(text, received.replyTo?.preview)
            val rawReply =
                chatRef
                    .collection("messages")
                    .document(received.id.value)
                    .get()
                    .data<MessageDto>()
            assertNull(rawReply.replyTo)
            assertEquals("", rawReply.text)

            aliceChats.editMessage(chat, original.id, "Edited privately", isLatest = false)
            bobChats.observeMessages(chat).first { list -> list.any { it.text == "Edited privately" } }
            assertEquals("", message.get().data<MessageDto>().text)

            bob.db.disableNetwork()
            try {
                val reopenedChats = FirebaseChatRepository(bob.db, scope, historyKeys = bobKeys, currentUid = { bobId.value })
                withTimeout(TIMEOUT) {
                    reopenedChats.observeMessages(chat).first { list -> list.any { it.id == original.id && it.text == "Edited privately" } }
                }
            } finally {
                bob.db.enableNetwork()
            }
        }

    @Test
    fun newDeviceRestoresProtectedHistoryAndReceivesNewMessages() =
        emulatorTest {
            val phone = client()
            val friend = client()
            val laptop = client()
            val owner = phone.auth.createAccount().id
            val peer = friend.auth.createAccount().id
            val phoneKeys = FirebaseHistoryKeys(phone.db, MemoryHistoryStore())
            val friendKeys = FirebaseHistoryKeys(friend.db, MemoryHistoryStore())
            val phoneChats = FirebaseChatRepository(phone.db, scope, historyKeys = phoneKeys, currentUid = { owner.value })
            val friendChats = FirebaseChatRepository(friend.db, scope, historyKeys = friendKeys, currentUid = { peer.value })
            val chat = phoneChats.startChat(owner, peer)
            val recoveryCode = assertNotNull(phoneKeys.prepare(owner))
            friendKeys.prepare(peer)
            val safetyCode = assertIs<PeerVerificationStatus.Code>(phoneKeys.inspect(owner, peer)).value
            phoneKeys.confirm(owner, peer, safetyCode)
            friendKeys.confirm(peer, owner, safetyCode)
            phoneKeys.enableProtectedText(owner, peer, chat)
            friendKeys.enableProtectedText(peer, owner, chat)
            friendChats.sendMessage(chat, peer, "Before linking", null, null, null)
            phoneChats.observeMessages(chat).first { list -> list.any { it.text == "Before linking" } }

            laptop.auth.signInWithKey(assertNotNull(phone.auth.accountKey.value))
            val laptopKeys = FirebaseHistoryKeys(laptop.db, MemoryHistoryStore())
            val laptopChats = FirebaseChatRepository(laptop.db, scope, historyKeys = laptopKeys, currentUid = { owner.value })
            assertNull(laptopKeys.prepare(owner))
            assertTrue(laptopKeys.restore(owner, recoveryCode))
            assertFalse(assertIs<PeerVerificationStatus.Code>(laptopKeys.inspect(owner, peer)).verified)
            laptopKeys.confirm(owner, peer, safetyCode)
            laptopChats.observeMessages(chat).first { list -> list.any { it.text == "Before linking" } }
            friendChats.sendMessage(chat, peer, "After linking", null, null, null)
            laptopChats.observeMessages(chat).first { list -> list.any { it.text == "After linking" } }
        }

    @Test
    fun olderHistoryCanBeLoadedBeyondTheInitialWindow() =
        emulatorTest {
            val phone = client()
            val friend = client()
            val owner = phone.auth.createAccount().id
            val peer = friend.auth.createAccount().id
            val chats = FirebaseChatRepository(phone.db, scope)
            val chat = chats.startChat(owner, peer)
            val messages =
                phone.db
                    .collection("chats")
                    .document(chat.value)
                    .collection("messages")
            val batch = phone.db.batch()
            repeat(301) { index ->
                batch.set(messages.document("old-$index"), MessageWrite(owner.value, "Message $index", Timestamp.ServerTimestamp)) {
                    encodeDefaults = false
                }
            }
            batch.commit()
            val observed = MutableStateFlow(0)
            val listener = scope.launch { chats.observeMessages(chat).collect { observed.value = it.size } }
            observed.first { it == 300 }
            chats.observeHasOlderMessages(chat).first { it }
            chats.loadOlderMessages(chat)
            observed.first { it == 301 }
            chats.observeHasOlderMessages(chat).first { !it }
            listener.cancel()
        }

    private class MemoryHistoryStore : SecureStore {
        private val values = mutableMapOf<String, ByteArray>()

        override fun read(key: String): ByteArray? = values[key]?.copyOf()

        override fun write(
            key: String,
            value: ByteArray,
        ) {
            values[key] = value.copyOf()
        }

        override fun delete(key: String) {
            values.remove(key)
        }
    }

    @Test
    fun emptyHistoryRequiresServerConfirmation() =
        emulatorTest {
            val phone = client()
            val friend = client()
            val phoneId = phone.auth.createAccount().id
            val friendId = friend.auth.createAccount().id
            val chatId = phone.chats.startChat(phoneId, friendId)

            phone.db.disableNetwork()
            try {
                assertNull(withTimeoutOrNull(1.seconds) { phone.chats.observeMessages(chatId).first() })
            } finally {
                phone.db.enableNetwork()
            }

            assertEquals(emptyList(), withTimeout(TIMEOUT) { phone.chats.observeMessages(chatId).first() })
        }

    /** Вход на новом устройстве целиком через use case: заявка, подтверждение, payload в поле bytes, вход по ключу. */
    @Suppress("LongMethod") // сценарий целиком: каждый шаг опирается на предыдущий
    @Test
    fun newDeviceLinksToAccountAndChatsInRealTime() =
        emulatorTest {
            val phone = client()
            val friend = client()
            val laptop = client()
            val phoneId =
                phone.auth
                    .createAccount()
                    .id
                    .also { phone.users.saveProfile(it, "Phone") }
            val friendId =
                friend.auth
                    .createAccount()
                    .id
                    .also { friend.users.saveProfile(it, "Friend") }

            val states = MutableStateFlow<LinkState?>(null)
            val linking = scope.launch { laptop.requestLink("MacBook", Platform.MacOs).collect { states.value = it } }
            val code = withTimeout(TIMEOUT) { states.filterIsInstance<LinkState.ShowCode>().first().code }

            assertEquals("MacBook", phone.approveLink.load(code).deviceName)
            phone.approveLink(code)
            withTimeout(TIMEOUT) { linking.join() }
            assertEquals(LinkState.SigningIn, states.value)
            // Второй раз ту же заявку не подтвердить: в ней уже лежит payload или её уже удалили.
            assertFailsWith<GhostlinkError> { phone.approveLink.load(code) }
            assertEquals(
                phoneId,
                laptop.auth.account.value
                    ?.id,
            )
            assertEquals(phone.auth.accountKey.value, laptop.auth.accountKey.value)
            assertNull(phone.links.getLinkRequest(code.requestId), "заявка удаляется после входа")

            // Реестр устройств: телефон видит ноутбук слушателем.
            laptop.devices.registerDevice(phoneId, Device(DeviceId("laptop"), "MacBook", Platform.MacOs))
            val registered =
                withTimeout(TIMEOUT) {
                    phone.devices
                        .observeDevices(phoneId)
                        .map { list ->
                            list.find { it.id == DeviceId("laptop") }
                        }.filterNotNull()
                        .first()
                }
            assertEquals(Platform.MacOs, registered.platform)

            // Push-токен: регистрация без токена не стирает записанный раньше.
            laptop.devices.registerDevice(phoneId, Device(DeviceId("laptop"), "MacBook", Platform.MacOs, pushToken = "fcm-token"))
            laptop.devices.registerDevice(phoneId, Device(DeviceId("laptop"), "MacBook", Platform.MacOs))
            assertEquals(
                "fcm-token",
                laptop.devices
                    .observeDevice(phoneId, DeviceId("laptop"))
                    .filterNotNull()
                    .first()
                    .pushToken,
            )

            // Чат: друг пишет — ноутбук получает, и обратно; сообщения ждём уже с серверным временем.
            val chatId = friend.chats.startChat(friendId, phoneId)
            friend.chats.sendMessage(chatId, friendId, "Привет, ноутбук")
            val received =
                withTimeout(TIMEOUT) {
                    laptop.chats
                        .observeMessages(chatId)
                        .map { list ->
                            list.find { it.text == "Привет, ноутбук" && it.sentAt != null }
                        }.filterNotNull()
                        .first()
                }
            assertEquals(friendId, received.senderId)

            laptop.chats.sendMessage(chatId, phoneId, "Привет с JVM")
            val sent =
                withTimeout(TIMEOUT) {
                    friend.chats
                        .observeMessages(chatId)
                        .map { list ->
                            list.find { it.text == "Привет с JVM" && it.sentAt != null }
                        }.filterNotNull()
                        .first()
                }
            friend.chats.markRead(chatId, friendId)
            withTimeout(TIMEOUT) {
                phone.chats.observeChat(chatId).first { chat ->
                    chat != null &&
                        sent.status(chat.othersReadUpTo(phoneId)) == MessageStatus.READ
                }
            }
        }

    @Test
    fun errorsArriveAsGhostlinkErrors() =
        emulatorTest {
            val phone = client()
            phone.auth.createAccount()

            // Подтвердить заявку может только настоящий аккаунт: анонимный правила не пускают.
            val stranger = client()
            val laptop = client()
            val states = MutableStateFlow<LinkState?>(null)
            val linking = scope.launch { laptop.requestLink("MacBook", Platform.MacOs).collect { states.value = it } }
            val code = withTimeout(TIMEOUT) { states.filterIsInstance<LinkState.ShowCode>().first().code }
            stranger.auth.signInAnonymously()
            assertFailsWith<GhostlinkError.PermissionDenied> { stranger.links.approveLinkRequest(code.requestId, ByteArray(1)) }
            linking.cancel()

            // Чужой ключ не подходит. Смену ключа (rotateKey) здесь не проверить: в firebase-java-sdk
            // не реализован EmailAuthProvider.credential, см. ADR 0006.
            assertFailsWith<GhostlinkError.InvalidAccountKey> { client().auth.signInWithKey(AccountKey.generate()) }
            assertEquals(
                phone.auth.account.value
                    ?.id,
                client().auth.signInWithKey(phone.auth.accountKey.value!!).id,
            )
        }

    /** Группа, «печатает…», таймер и исчезающие сообщения. */
    @Suppress("LongMethod") // сценарий целиком: каждый шаг опирается на предыдущий
    @Test
    fun groupWithTypingAndDisappearingMessages() =
        emulatorTest {
            val admin = client()
            val anna = client()
            val boris = client()
            val adminId =
                admin.auth
                    .createAccount()
                    .id
                    .also { admin.users.saveProfile(it, "Admin") }
            val annaId =
                anna.auth
                    .createAccount()
                    .id
                    .also { anna.users.saveProfile(it, "Anna") }
            val borisId =
                boris.auth
                    .createAccount()
                    .id
                    .also { boris.users.saveProfile(it, "Boris") }

            val groupId = admin.chats.createGroup(adminId, "Друзья", listOf(annaId))
            withTimeout(TIMEOUT) { anna.chats.observeChat(groupId).first { it?.group?.name == "Друзья" } }

            admin.chats.renameGroup(groupId, "Друзья 2")
            admin.chats.addMembers(groupId, listOf(borisId))
            // Читать группу может только участник: Борис подписывается, когда сервер уже записал его в состав.
            withTimeout(TIMEOUT) { anna.chats.observeChat(groupId).first { it?.group?.name == "Друзья 2" && borisId in it.members } }
            withTimeout(TIMEOUT) { boris.chats.observeChat(groupId).first { it?.group?.name == "Друзья 2" } }

            anna.chats.setTyping(groupId, annaId, true)
            withTimeout(TIMEOUT) { admin.chats.observeChat(groupId).first { it?.typingOther(adminId)?.first == annaId } }

            anna.chats.setDisappearing(groupId, DisappearingTimer.entries.first())
            withTimeout(TIMEOUT) { admin.chats.observeChat(groupId).first { it?.disappearing == DisappearingTimer.entries.first() } }

            // Отправка снимает «печатает…» и несёт ttl в сообщении и превью.
            val ttl = DisappearingTimer.entries.first().duration
            anna.chats.sendMessage(groupId, annaId, "Исчезну", ttl = ttl)
            val message =
                withTimeout(TIMEOUT) {
                    boris.chats
                        .observeMessages(groupId)
                        .map { list ->
                            list.find { it.text == "Исчезну" && it.sentAt != null }
                        }.filterNotNull()
                        .first()
                }
            assertEquals(ttl, message.ttl)
            withTimeout(TIMEOUT) { admin.chats.observeChat(groupId).first { it?.typing?.isEmpty() == true && it.lastMessage?.ttl == ttl } }

            // Ответ с цитатой; replyTo и ttl пишутся, только когда заданы.
            boris.chats.sendMessage(groupId, borisId, "Ответ", ReplyTo.of(message))
            withTimeout(TIMEOUT) {
                admin.chats.observeMessages(groupId).first { list ->
                    list.any {
                        it.replyTo?.id == message.id &&
                            it.sentAt != null
                    }
                }
            }

            // Все прочитали — у автора три галочки.
            admin.chats.markRead(groupId, adminId)
            boris.chats.markRead(groupId, borisId)
            withTimeout(TIMEOUT) {
                anna.chats.observeChat(groupId).first { chat ->
                    chat != null && message.status(chat.othersReadUpTo(annaId), chat.allReadUpTo(annaId)) == MessageStatus.READ_ALL
                }
            }

            // Правка и удаление своего сообщения: превью в списке чатов следует за ними.
            val answer =
                boris.chats
                    .observeMessages(groupId)
                    .first()
                    .last()
            boris.chats.editMessage(groupId, answer.id, "Ответ!", isLatest = true)
            withTimeout(TIMEOUT) { anna.chats.observeChat(groupId).first { it?.lastMessage?.text == "Ответ!" } }
            boris.chats.deleteMessage(groupId, answer.id, isLatest = true, previous = message)
            withTimeout(TIMEOUT) { anna.chats.observeChat(groupId).first { it?.lastMessage?.text == "Исчезну" } }
            withTimeout(TIMEOUT) { anna.chats.observeMessages(groupId).first { list -> list.any { it.id == answer.id && it.deleted } } }
            anna.chats.deleteExpired(groupId, listOf(message.id))
            withTimeout(TIMEOUT) { boris.chats.observeMessages(groupId).first { list -> list.none { it.id == message.id } } }

            // Админ выходит — права переходят следующему участнику.
            LeaveGroupUseCase(admin.chats)(
                admin.chats
                    .observeChat(groupId)
                    .filterNotNull()
                    .first(),
                adminId,
            )
            withTimeout(TIMEOUT) {
                anna.chats.observeChat(groupId).first {
                    it != null && adminId !in it.members &&
                        it.group?.ownerId != adminId
                }
            }
        }

    /** Меню чата: закрепить, выключить уведомления, удалить и вернуть чат новым сообщением. */
    @Test
    fun pinMuteAndRemoveChat() =
        emulatorTest {
            val me = client()
            val friend = client()
            val meId =
                me.auth
                    .createAccount()
                    .id
                    .also { me.users.saveProfile(it, "Me") }
            val friendId =
                friend.auth
                    .createAccount()
                    .id
                    .also { friend.users.saveProfile(it, "Pal") }
            val chatId = me.chats.startChat(meId, friendId)

            me.chats.setPinned(meId, chatId, true)
            me.chats.setMuted(meId, chatId, true)
            withTimeout(TIMEOUT) { me.chats.observeChatPrefs(meId).first { it[chatId]?.let { p -> p.pinned && p.muted } == true } }
            assertEquals(
                mapOf(friendId to "Pal"),
                me.users
                    .observeUsers(listOf(friendId))
                    .first()
                    .mapValues { it.value.name },
            )

            friend.chats.sendMessage(chatId, friendId, "Старое")
            withTimeout(TIMEOUT) { me.chats.observeChat(chatId).first { it?.lastMessage?.sentAt != null } }

            me.chats.removeChat(meId, chatId)
            val removed =
                withTimeout(TIMEOUT) {
                    me.chats.observeChatPrefs(meId).map { it[chatId] }.first {
                        it != null && it.hidden &&
                            it.clearedAt != null
                    }
                }!!
            assertFalse(removed.pinned)
            assertFalse(
                removed.isVisible(
                    me.chats
                        .observeChat(chatId)
                        .filterNotNull()
                        .first(),
                ),
            )

            // Собеседник пишет снова — чат возвращается, старое сообщение остаётся скрытым.
            friend.chats.sendMessage(chatId, friendId, "Новое")
            withTimeout(TIMEOUT) {
                me.chats.observeChat(chatId).filterNotNull().first {
                    it.lastMessage?.let { m -> m.text == "Новое" && m.sentAt != null } ==
                        true &&
                        removed.isVisible(it)
                }
            }

            // Повторное добавление друга снимает hidden.
            me.chats.startChat(meId, friendId)
            withTimeout(TIMEOUT) { me.chats.observeChatPrefs(meId).first { it[chatId]?.hidden == false } }
        }

    /** Фото профиля: bytes в avatars/{uid} проходит правила, друг видит новую версию и скачивает именно её. */
    @Test
    fun profilePhotoReachesFriendAndCanBeRemoved() =
        emulatorTest {
            val me = client()
            val friend = client()
            val meId =
                me.auth
                    .createAccount()
                    .id
                    .also { me.users.saveProfile(it, "Me") }
            friend.auth.createAccount().also { friend.users.saveProfile(it.id, "Friend") }
            val jpeg = ByteArray(User.AVATAR_MAX_BYTES) { it.toByte() }

            me.users.setAvatar(meId, jpeg)
            val version =
                withTimeout(TIMEOUT) {
                    friend.users
                        .observeUser(meId)
                        .mapNotNull { it?.avatarVersion }
                        .first()
                }
            assertContentEquals(jpeg, friend.users.getAvatar(meId, version))
            assertNull(friend.users.getAvatar(meId, version - 1), "устаревшая версия не отдаётся")
            // Правила не пускают больше 64 КБ — клиент отказывает ещё до записи.
            assertFailsWith<IllegalArgumentException> { me.users.setAvatar(meId, ByteArray(User.AVATAR_MAX_BYTES + 1)) }

            me.users.removeAvatar(meId)
            withTimeout(TIMEOUT) { friend.users.observeUser(meId).first { it?.avatarVersion == null } }
            // У друга JPEG той версии остаётся в кэше, но без версии в профиле его больше не спросят; на сервере фото нет.
            val stranger = client().also { it.auth.createAccount() }
            assertNull(stranger.users.getAvatar(meId, version))
        }

    /**
     * Сценарий целиком под общим таймаутом: если запись или вход так и не дождутся сервера,
     * тест упадёт с местом зависания, а не повесит всю задачу до таймаута Gradle.
     */
    private fun emulatorTest(block: suspend CoroutineScope.() -> Unit) = runBlocking<Unit> { withTimeout(SCENARIO_TIMEOUT, block) }

    private companion object {
        val TIMEOUT = 15.seconds
        val SCENARIO_TIMEOUT = 60.seconds
    }
}
