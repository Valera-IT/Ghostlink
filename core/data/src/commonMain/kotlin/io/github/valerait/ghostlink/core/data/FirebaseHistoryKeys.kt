package io.github.valerait.ghostlink.core.data

import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Source
import io.github.valerait.ghostlink.core.crypto.HistoryRecovery
import io.github.valerait.ghostlink.core.crypto.HistoryRecoveryCode
import io.github.valerait.ghostlink.core.crypto.PeerSafetyCode
import io.github.valerait.ghostlink.core.domain.repository.HistoryKeys
import io.github.valerait.ghostlink.core.domain.repository.PeerVerification
import io.github.valerait.ghostlink.core.domain.repository.PeerVerificationStatus
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.UserId
import io.github.valerait.ghostlink.core.platform.SecureStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

internal class FirebaseHistoryKeys(
    private val db: FirebaseFirestore,
    private val secureStore: SecureStore,
) : HistoryKeys,
    PeerVerification {
    private val writes = Mutex()
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    private val changeEvents = MutableStateFlow(0L)
    internal val changes = changeEvents.asStateFlow()

    override suspend fun prepare(owner: UserId): String? =
        writes.withLock {
            firebaseCall {
                val remoteKey = identity(owner).get(Source.SERVER)
                val local = readLocal(owner)
                if (remoteKey.exists) {
                    val published = remoteKey.data<PublicIdentity>()
                    val backup = backup(owner).get(Source.SERVER).data<Backup>()
                    return@firebaseCall local?.takeIf { it.publicKey == published.publicKey && it.envelope == backup.envelope }?.code
                }

                val pending = local ?: newBackup(owner).also { storeLocal(owner, it) }
                db
                    .batch()
                    .set(identity(owner), PublicIdentity(pending.publicKey, 1))
                    .set(backup(owner), Backup(pending.envelope, 1))
                    .commit()
                pending.code
            }
        }

    override suspend fun restore(
        owner: UserId,
        code: String,
    ): Boolean =
        writes.withLock {
            val parsed = HistoryRecoveryCode.parse(code) ?: return@withLock false
            firebaseCall {
                val backup = backup(owner).get(Source.SERVER)
                val public = identity(owner).get(Source.SERVER)
                if (!backup.exists || !public.exists) return@firebaseCall false
                val envelope = backup.data<Backup>()
                val published = public.data<PublicIdentity>()
                if (envelope.version != 1 || published.version != 1) return@firebaseCall false
                val restored =
                    runCatching { HistoryRecovery.open(owner, base64.decode(envelope.envelope), parsed) }.getOrNull()
                        ?: return@firebaseCall false
                if (base64.encode(restored.publicKey) != published.publicKey) return@firebaseCall false
                storeLocal(owner, LocalBackup(published.publicKey, envelope.envelope, parsed.encode()))
                changeEvents.update { it + 1 }
                true
            }
        }

    override suspend fun inspect(
        owner: UserId,
        peer: UserId,
    ): PeerVerificationStatus = writes.withLock { firebaseCall { inspectPeer(owner, peer) } }

    override suspend fun confirm(
        owner: UserId,
        peer: UserId,
        displayedCode: String,
    ): PeerVerificationStatus =
        writes.withLock {
            firebaseCall {
                val current = inspectPeer(owner, peer)
                if (current !is PeerVerificationStatus.Code) return@firebaseCall current
                if (current.value != displayedCode) return@firebaseCall PeerVerificationStatus.KeyChanged
                val storageKey = pinKey(owner, peer)
                secureStore.write(storageKey, current.value.encodeToByteArray())
                check(secureStore.read(storageKey)?.decodeToString() == current.value) { "Peer verification was not saved" }
                changeEvents.update { it + 1 }
                current.copy(verified = true)
            }
        }

    override suspend fun enableProtectedText(
        owner: UserId,
        peer: UserId,
        chatId: ChatId,
    ) {
        check(chatId == ChatId.of(owner, peer)) { "Encrypted text requires a personal chat" }
        check(protectedText(owner, peer, chatId) != null) { "Peer key verification is required" }
        firebaseCall {
            db.collection("chats").document(chatId.value).updateFields {
                dev.gitlive.firebase.firestore
                    .FieldPath("secureTextReady", owner.value) to true
            }
        }
    }

    internal suspend fun protectedText(
        owner: UserId,
        peer: UserId,
        chatId: ChatId,
    ): ProtectedChatText? =
        writes.withLock {
            firebaseCall {
                verifiedCipher(owner, peer, chatId) { identity(peer).get(Source.SERVER) }
            }
        }

    // При чтении подходит и кэшированный публичный ключ: код безопасности сверяется с локальным пином.
    internal fun observeProtectedText(
        owner: UserId,
        peer: UserId,
        chatId: ChatId,
    ): Flow<ProtectedChatText?> =
        identity(peer)
            .snapshots
            .retryChatListener("history identity of $peer")
            .combine(changes) { published, _ ->
                runCatching { verifiedCipher(owner, peer, chatId) { published } }.getOrNull()
            }

    @Suppress("ReturnCount")
    private suspend fun verifiedCipher(
        owner: UserId,
        peer: UserId,
        chatId: ChatId,
        publishedIdentity: suspend () -> DocumentSnapshot,
    ): ProtectedChatText? {
        val local = readLocal(owner) ?: return null
        val pin = secureStore.read(pinKey(owner, peer))?.decodeToString() ?: return null
        val published = publishedIdentity()
        if (!published.exists) return null
        val peerKey = published.data<PublicIdentity>()
        if (peerKey.version != 1) return null
        val publicKey = base64.decode(peerKey.publicKey)
        if (PeerSafetyCode.compute(owner, base64.decode(local.publicKey), peer, publicKey) != pin) return null
        val code = checkNotNull(HistoryRecoveryCode.parse(local.code))
        val localIdentity = HistoryRecovery.open(owner, base64.decode(local.envelope), code)
        check(base64.encode(localIdentity.publicKey) == local.publicKey) { "Local history identity changed" }
        return ProtectedChatText(localIdentity, publicKey, owner, peer, chatId)
    }

    @Suppress("ReturnCount")
    private suspend fun inspectPeer(
        owner: UserId,
        peer: UserId,
    ): PeerVerificationStatus {
        val local = readLocal(owner) ?: return PeerVerificationStatus.LocalKeyRequired
        val pin = secureStore.read(pinKey(owner, peer))?.decodeToString()
        val own = identity(owner).get(Source.SERVER)
        if (!own.exists) return PeerVerificationStatus.LocalKeyRequired
        val currentOwn = own.data<PublicIdentity>()
        if (currentOwn.version != 1 || currentOwn.publicKey != local.publicKey) return PeerVerificationStatus.KeyChanged
        val published = identity(peer).get(Source.SERVER)
        if (!published.exists) {
            return if (pin == null) PeerVerificationStatus.PeerKeyMissing else PeerVerificationStatus.KeyChanged
        }
        val peerKey = published.data<PublicIdentity>()
        if (peerKey.version != 1) return PeerVerificationStatus.KeyChanged
        val code = PeerSafetyCode.compute(owner, base64.decode(local.publicKey), peer, base64.decode(peerKey.publicKey))
        return if (pin == null ||
            pin == code
        ) {
            PeerVerificationStatus.Code(code, verified = pin != null)
        } else {
            PeerVerificationStatus.KeyChanged
        }
    }

    private fun pinKey(
        owner: UserId,
        peer: UserId,
    ) = "history_pin.${base64.encode(owner.value.encodeToByteArray())}.${base64.encode(peer.value.encodeToByteArray())}"

    private fun newBackup(owner: UserId): LocalBackup {
        val identity = HistoryRecovery.createIdentity()
        val code = HistoryRecoveryCode.generate()
        return LocalBackup(base64.encode(identity.publicKey), base64.encode(HistoryRecovery.seal(owner, identity, code)), code.encode())
    }

    private fun identity(owner: UserId) = db.collection("historyIdentities").document(owner.value)

    private fun backup(owner: UserId) = db.collection("historyBackups").document(owner.value)

    private fun readLocal(owner: UserId): LocalBackup? =
        secureStore.read(historyStorageKey(owner.value))?.let { bytes ->
            try {
                runCatching { Json.decodeFromString<LocalBackup>(bytes.decodeToString()) }
                    .getOrElse { error("Malformed local history key record") }
            } finally {
                bytes.fill(0)
            }
        }

    private fun storeLocal(
        owner: UserId,
        local: LocalBackup,
    ) {
        val encoded = Json.encodeToString(local).encodeToByteArray()
        try {
            secureStore.write(historyStorageKey(owner.value), encoded)
        } finally {
            encoded.fill(0)
        }
        check(readLocal(owner) == local) { "History recovery key was not saved to secure storage" }
    }

    @Serializable
    private data class LocalBackup(
        val publicKey: String,
        val envelope: String,
        val code: String,
    ) {
        override fun toString(): String = "LocalBackup(redacted)"
    }

    @Serializable
    private class PublicIdentity(
        val publicKey: String,
        val version: Int,
    )

    @Serializable
    private class Backup(
        val envelope: String,
        val version: Int,
    )
}

internal fun historyStorageKey(uid: String) = "history_key.$uid"
