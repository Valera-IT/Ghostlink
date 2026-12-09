package io.github.valerait.ghostlink.core.crypto

import dev.whyoleg.cryptography.BinarySize.Companion.bits
import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.EC
import dev.whyoleg.cryptography.algorithms.ECDH
import dev.whyoleg.cryptography.algorithms.HKDF
import dev.whyoleg.cryptography.algorithms.SHA256
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.io.encoding.Base64

/** The recovery code is generated independently of the Firebase password. */
class HistoryRecoveryCode private constructor(
    internal val secret: ByteArray,
) {
    fun encode(): String = PREFIX + encoding.encode(secret)

    override fun toString(): String = "HistoryRecoveryCode(redacted)"

    companion object {
        private const val PREFIX = "ghh1-"
        private const val SECRET_SIZE = 32
        private val encoding = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

        @Suppress("ReturnCount")
        fun parse(encoded: String): HistoryRecoveryCode? {
            val text = encoded.trim()
            if (!text.startsWith(PREFIX)) return null
            val body = text.removePrefix(PREFIX)
            val bytes = runCatching { encoding.decode(body) }.getOrNull() ?: return null
            if (bytes.size != SECRET_SIZE || encoding.encode(bytes) != body) return null
            return HistoryRecoveryCode(bytes)
        }

        fun generate(): HistoryRecoveryCode =
            HistoryRecoveryCode(
                CryptographyProvider.Default
                    .get(AES.GCM)
                    .keyGenerator(256.bits)
                    .generateKeyBlocking()
                    .encodeToByteArrayBlocking(AES.Key.Format.RAW),
            )
    }
}

/** The recovery backup contains the public key and an authenticated encryption of the private key. */
object HistoryRecovery {
    private const val VERSION: Byte = 1
    private const val PUBLIC_KEY_SIZE = 65
    private const val MIN_BACKUP_SIZE = 1 + PUBLIC_KEY_SIZE + 12 + 16 + 1
    private const val MAX_BACKUP_SIZE = 512
    private val provider = CryptographyProvider.Default
    private val ecdh = provider.get(ECDH)
    private val aesGcm = provider.get(AES.GCM)
    private val hkdf = provider.get(HKDF)
    private val context = "ghostlink-history-recovery-v1".encodeToByteArray()

    class Identity internal constructor(
        internal val privateKey: ECDH.PrivateKey,
        private val public: ECDH.PublicKey,
    ) {
        val publicKey: ByteArray get() = LinkCrypto.encodePublicKey(public)
    }

    fun createIdentity(): Identity {
        val pair = ecdh.keyPairGenerator(EC.Curve.P256).generateKeyBlocking()
        return Identity(pair.privateKey, pair.publicKey)
    }

    fun seal(
        owner: UserId,
        identity: Identity,
        code: HistoryRecoveryCode,
    ): ByteArray {
        val publicKey = identity.publicKey
        val privateKey = identity.privateKey.encodeToByteArrayBlocking(EC.PrivateKey.Format.DER)
        return try {
            byteArrayOf(VERSION) + publicKey + key(code).cipher().encryptBlocking(privateKey, associatedData = aad(owner, publicKey))
        } finally {
            privateKey.fill(0)
        }
    }

    fun open(
        owner: UserId,
        backup: ByteArray,
        code: HistoryRecoveryCode,
    ): Identity {
        require(backup.size in MIN_BACKUP_SIZE..MAX_BACKUP_SIZE && backup[0] == VERSION) { "Unsupported identity backup" }
        val encodedPublicKey = backup.copyOfRange(1, 1 + PUBLIC_KEY_SIZE)
        val plaintext =
            key(code).cipher().decryptBlocking(backup.copyOfRange(1 + PUBLIC_KEY_SIZE, backup.size), aad(owner, encodedPublicKey))
        return try {
            val privateKey = LinkCrypto.decodePrivateKey(plaintext)
            val publicKey = LinkCrypto.decodePublicKey(encodedPublicKey)
            val probe = ecdh.keyPairGenerator(EC.Curve.P256).generateKeyBlocking()
            val fromPrivate = privateKey.sharedSecretGenerator().generateSharedSecretToByteArrayBlocking(probe.publicKey)
            val fromPublic = probe.privateKey.sharedSecretGenerator().generateSharedSecretToByteArrayBlocking(publicKey)
            try {
                require(fromPrivate.contentEquals(fromPublic)) { "Identity backup contains mismatched keys" }
            } finally {
                fromPrivate.fill(0)
                fromPublic.fill(0)
            }
            Identity(privateKey, publicKey)
        } finally {
            plaintext.fill(0)
        }
    }

    private fun key(code: HistoryRecoveryCode): AES.GCM.Key {
        val derived =
            hkdf
                .secretDerivation(SHA256, 256.bits, salt = null, info = context)
                .deriveSecretToByteArrayBlocking(code.secret)
        return try {
            aesGcm.keyDecoder().decodeFromByteArrayBlocking(AES.Key.Format.RAW, derived)
        } finally {
            derived.fill(0)
        }
    }

    private fun aad(
        owner: UserId,
        publicKey: ByteArray,
    ): ByteArray = context + byteArrayOf(VERSION) + publicKey + owner.value.encodeToByteArray()
}
