package io.github.valerait.ghostlink.core.data

import dev.gitlive.firebase.auth.EmailAuthProvider
import dev.gitlive.firebase.auth.FirebaseAuth
import dev.gitlive.firebase.auth.FirebaseAuthInvalidCredentialsException
import dev.gitlive.firebase.auth.FirebaseAuthInvalidUserException
import dev.gitlive.firebase.auth.FirebaseUser
import dev.gitlive.firebase.firestore.BaseTimestamp
import dev.gitlive.firebase.firestore.FirebaseFirestore
import dev.gitlive.firebase.firestore.Source
import dev.gitlive.firebase.firestore.Timestamp
import io.github.valerait.ghostlink.core.domain.repository.AuthRepository
import io.github.valerait.ghostlink.core.model.Account
import io.github.valerait.ghostlink.core.model.AccountKey
import io.github.valerait.ghostlink.core.model.GhostlinkError
import io.github.valerait.ghostlink.core.model.UserId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.io.encoding.Base64

/**
 * Аккаунт — это Firebase Email/Password со служебной почтой и случайным паролем (см. [AccountKey]).
 * Так один аккаунт может войти на нескольких устройствах без сервера и без настоящей почты.
 */
class FirebaseAuthRepository(
    private val auth: FirebaseAuth,
    private val keys: AccountKeyStore,
    private val db: FirebaseFirestore,
    scope: CoroutineScope,
    private val exchangeDeviceToken: (suspend (String) -> String?)? = null,
) : AuthRepository {
    private val _account = MutableStateFlow(auth.currentUser?.toAccount())
    override val account: StateFlow<Account?> = _account.asStateFlow()

    private val _accountKey = MutableStateFlow(auth.currentUser?.let { keys.get(it.uid) })
    override val accountKey: StateFlow<AccountKey?> = _accountKey.asStateFlow()

    // ensureAccountKey зовут и реестр устройств, и экраны — ключ должен выдаваться один раз.
    private val keyMutex = Mutex()
    private val authTransition = Mutex()

    init {
        scope.launch { auth.authStateChanged.collect { authTransition.withLock { refresh(auth.currentUser) } } }
    }

    override suspend fun createAccount(): Account =
        firebaseCall {
            val key = AccountKey.generate()
            val user = checkNotNull(auth.createUserWithEmailAndPassword(key.email, key.password).user)
            keys.put(user.uid, key)
            signedIn(user)
        }

    @Suppress("TooGenericExceptionCaught")
    override suspend fun signInWithKey(key: AccountKey): Account =
        authTransition.withLock {
            firebaseCall {
                // Временный анонимный аккаунт нового устройства больше не нужен.
                auth.currentUser?.takeIf { it.isAnonymous }?.let { temp ->
                    runCatching { temp.delete() }
                }
                val user =
                    try {
                        checkNotNull(auth.signInWithEmailAndPassword(key.email, key.password).user)
                    } catch (e: FirebaseAuthInvalidCredentialsException) {
                        throw GhostlinkError.InvalidAccountKey(e)
                    } catch (e: FirebaseAuthInvalidUserException) {
                        throw GhostlinkError.InvalidAccountKey(e)
                    }
                val deviceUser =
                    try {
                        openDeviceSession(user)
                    } catch (e: Exception) {
                        auth.signOut()
                        throw e
                    }
                keys.put(deviceUser.uid, key)
                signedIn(deviceUser)
            }
        }

    @Suppress("ReturnCount")
    private suspend fun openDeviceSession(user: FirebaseUser): FirebaseUser {
        val exchange = exchangeDeviceToken ?: return user
        val policy = db.collection("deviceSessionPolicies").document(user.uid).get(Source.SERVER)
        if (!policy.exists) return user
        val token = checkNotNull(user.getIdToken(false))
        val customToken = checkNotNull(exchange(token)) { "Device session policy changed during sign-in" }
        return checkNotNull(auth.signInWithCustomToken(customToken).user)
    }

    override suspend fun signInAnonymously(): Account = firebaseCall { signedIn(checkNotNull(auth.signInAnonymously().user)) }

    override suspend fun ensureAccountKey(): AccountKey =
        keyMutex.withLock {
            val user = requireUser()
            keys.get(user.uid)?.let { return it }

            val serviceEmail = user.email?.takeIf(AccountKey::isServiceEmail)
            val key =
                firebaseCall {
                    if (serviceEmail == null) {
                        // Анонимный аккаунт из старой версии: добавляем пароль, uid не меняется.
                        AccountKey.generate().also { user.linkWithCredential(EmailAuthProvider.credential(it.email, it.password)) }
                    } else {
                        // Пароль у аккаунта есть, но ключ на этом устройстве потерян (например, сброшен Keystore).
                        // Задаём новый: остальные устройства выйдут, зато ключ снова под контролем.
                        // Если вход был давно, Firebase попросит свежий вход и выбросит ошибку.
                        checkNotNull(AccountKey.forEmail(serviceEmail)).also { user.updatePassword(it.password) }
                    }
                }
            keys.put(user.uid, key)
            refresh(user)
            key
        }

    override suspend fun rotateKey(): AccountKey =
        keyMutex.withLock {
            val user = requireUser()
            val current = checkNotNull(keys.get(user.uid)) { "No account key on this device" }
            val next = current.rotated()
            firebaseCall {
                // Смена пароля требует недавнего входа; ключ у нас есть, так что входим им же.
                user.reauthenticate(EmailAuthProvider.credential(current.email, current.password))
                user.updatePassword(next.password)
            }
            keys.put(user.uid, next)
            _accountKey.value = next
            invalidatePriorSessions(user, next)
            next
        }

    private suspend fun invalidatePriorSessions(
        user: FirebaseUser,
        key: AccountKey,
    ) {
        val cutoff = db.collection("sessionCutoffs").document(user.uid)
        // Sign in with the new password in a later auth_time second than the password change.
        delay(SESSION_CUTOFF_DELAY_MS)
        authTransition.withLock {
            firebaseCall {
                val passwordUser = checkNotNull(auth.signInWithEmailAndPassword(key.email, key.password).user)
                awaitAuthPropagation()
                val token = checkNotNull(passwordUser.getIdToken(true))
                val payload = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(token.split('.')[1])
                val authTime =
                    Json
                        .parseToJsonElement(payload.decodeToString())
                        .jsonObject
                        .getValue("auth_time")
                        .jsonPrimitive.long
                cutoff.set(SessionCutoff(Timestamp.ServerTimestamp, authTime))
                signedIn(openDeviceSession(passwordUser))
            }
        }
    }

    override suspend fun signOut() {
        keys.clear()
        firebaseCall { auth.signOut() }
        awaitAuthPropagation()
        refresh(null)
    }

    private fun requireUser(): FirebaseUser = checkNotNull(auth.currentUser) { "Not signed in" }

    private suspend fun signedIn(user: FirebaseUser): Account {
        awaitAuthPropagation()
        return checkNotNull(refresh(user))
    }

    private fun refresh(user: FirebaseUser?): Account? {
        _account.value = user?.toAccount()
        _accountKey.value = user?.let { keys.get(it.uid) }
        return _account.value
    }
}

private fun FirebaseUser.toAccount() =
    Account(
        id = UserId(uid),
        isAnonymous = isAnonymous,
    )

@Serializable
private class SessionCutoff(
    val revokedAt: BaseTimestamp,
    val minAuthTime: Long,
)

private const val SESSION_CUTOFF_DELAY_MS = 1_200L
