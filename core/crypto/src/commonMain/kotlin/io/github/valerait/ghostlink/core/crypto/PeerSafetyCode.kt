package io.github.valerait.ghostlink.core.crypto

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import io.github.valerait.ghostlink.core.model.UserId

@Suppress("MagicNumber")
object PeerSafetyCode {
    private val sha256 = CryptographyProvider.Default.get(SHA256)
    private val domain = "ghostlink-peer-safety-code-v1".encodeToByteArray()

    fun compute(
        first: UserId,
        firstKey: ByteArray,
        second: UserId,
        secondKey: ByteArray,
    ): String {
        require(first != second) { "Expected two distinct participants" }
        val left = participant(first, firstKey)
        val right = participant(second, secondKey)
        val ordered = if (first.value < second.value) left + right else right + left
        return sha256.hasher().hashBlocking(domain + ordered).toHexString()
    }

    private fun participant(
        id: UserId,
        key: ByteArray,
    ): ByteArray {
        LinkCrypto.decodePublicKey(key)
        val bytes = id.value.encodeToByteArray()
        require(bytes.size in 1..65535) { "Invalid participant identifier length" }
        return byteArrayOf((bytes.size ushr 8).toByte(), bytes.size.toByte()) + bytes + key
    }
}
