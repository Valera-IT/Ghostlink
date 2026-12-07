package io.github.valerait.ghostlink.core.data

import dev.gitlive.firebase.firestore.DocumentSnapshot
import dev.gitlive.firebase.firestore.FieldValue
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Source
import dev.gitlive.firebase.firestore.Timestamp
import io.github.valerait.ghostlink.core.domain.repository.UserRepository
import io.github.valerait.ghostlink.core.firebase.Collections
import io.github.valerait.ghostlink.core.firebase.PresenceDto
import io.github.valerait.ghostlink.core.firebase.PresenceGrant
import io.github.valerait.ghostlink.core.firebase.PresenceWrite
import io.github.valerait.ghostlink.core.firebase.ProfileWrite
import io.github.valerait.ghostlink.core.firebase.UserDto
import io.github.valerait.ghostlink.core.firebase.avatarData
import io.github.valerait.ghostlink.core.firebase.setAvatar
import io.github.valerait.ghostlink.core.firebase.setAvatarVersion
import io.github.valerait.ghostlink.core.model.User
import io.github.valerait.ghostlink.core.model.UserId
import io.github.valerait.ghostlink.core.platform.logWarning
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

class FirebaseUserRepository(
    db: FirebaseFirestore,
    private val scope: CoroutineScope,
    private val currentUid: () -> String?,
    private val clock: Clock = Clock.System,
) : UserRepository {
    private val users = db.collection(Collections.USERS)
    private val presence = db.collection(Collections.PRESENCE)
    private val avatars = db.collection(Collections.AVATARS)

    override fun observeUser(id: UserId): Flow<User?> =
        users
            .document(id.value)
            .snapshots
            .map { it.toUser() }
            .logErrors("users/$id")

    override fun observeUsers(ids: List<UserId>): Flow<Map<UserId, User>> {
        if (ids.isEmpty()) return flowOf(emptyMap())
        val observed =
            ids.distinct().map { id ->
                combine(observeUser(id), observePresence(id)) { user, status ->
                    user?.copy(online = status?.online == true, lastSeen = status?.lastSeen?.instant)
                }
            }
        return combine(observed) { profiles ->
            profiles.filterNotNull().associateBy { it.id }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observePresence(id: UserId): Flow<PresenceDto?> {
        val viewer = currentUid() ?: return flowOf(null)
        val ref = presence.document(id.value)
        return ref
            .collection("viewers")
            .document(viewer)
            .snapshots
            .map { it.exists }
            .distinctUntilChanged()
            .flatMapLatest { granted ->
                if (granted) ref.snapshots.map { if (it.exists) it.data<PresenceDto>(ESTIMATE) else null } else flowOf(null)
            }.catch { emit(null) }
    }

    override fun sharePresence(
        id: UserId,
        viewer: UserId,
    ) {
        scope.launchWrite("Presence", "Share presence") {
            presence
                .document(id.value)
                .collection("viewers")
                .document(viewer.value)
                .set(PresenceGrant())
        }
    }

    override suspend fun getUser(id: UserId): User? = firebaseCall { users.document(id.value).get().toUser() }

    override suspend fun saveProfile(
        id: UserId,
        name: String,
    ) = firebaseCall {
        users.document(id.value).set(ProfileWrite(name), merge = true)
    }

    override fun setOnline(
        id: UserId,
        online: Boolean,
    ) {
        scope.launchWrite("Presence", "Presence update") {
            presence.document(id.value).set(PresenceWrite(online, Timestamp.ServerTimestamp))
        }
    }

    override suspend fun getAvatar(
        id: UserId,
        version: Long,
    ): ByteArray? {
        val ref = avatars.document(id.value)
        // Кэш Firestore на диске и есть кэш фото: с сервера качаем, только если там другая версия.
        val cached =
            try {
                ref.get(Source.CACHE)
            } catch (_: Exception) {
                null
            }
        val snapshot = cached?.takeIf { it.exists && it.version() == version } ?: firebaseCall { ref.get(Source.SERVER) }
        return if (snapshot.exists && snapshot.version() == version) snapshot.avatarData() else null
    }

    override suspend fun setAvatar(
        id: UserId,
        jpeg: ByteArray,
    ) {
        require(jpeg.isNotEmpty() && jpeg.size <= User.AVATAR_MAX_BYTES) { "Avatar is ${jpeg.size} bytes" }
        val version = clock.now().toEpochMilliseconds()
        // Сначала фото, потом версия в профиле: увидевший новую версию уже может его скачать.
        firebaseCall {
            avatars.document(id.value).setAvatar(jpeg, version)
            users.document(id.value).setAvatarVersion(version)
        }
    }

    override suspend fun removeAvatar(id: UserId) =
        firebaseCall {
            users.document(id.value).updateFields { "avatarVersion" to FieldValue.delete }
            avatars.document(id.value).delete()
        }
}

private fun DocumentSnapshot.version(): Long? =
    runCatching { get<Long?>("version") }
        .onFailure { logWarning("Avatars", "Bad avatar version in ${reference.path}", it) }
        .getOrNull()

private fun DocumentSnapshot.toUser(): User? = if (exists) data<UserDto>(ESTIMATE).toUser(id) else null
