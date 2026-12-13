package io.github.valerait.ghostlink.feature.chat

import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

internal const val EGGPLANT = "🍆"
private val maxRemoteTapAge = 10.seconds

internal fun Message.isStandaloneEggplant(): Boolean = matchesStandaloneEmoji(EGGPLANT)

internal fun Sequence<Message>.latestRemoteEggplantTap(
    me: UserId,
    after: Instant,
    now: Instant,
): Instant? {
    val cutoff = maxOf(after, now - maxRemoteTapAge)
    return filter { it.eggplantTaps.isNotEmpty() && it.isStandaloneEggplant() && !it.isExpired(now) }
        .flatMap { it.eggplantTaps.asSequence() }
        .mapNotNull { (sender, time) -> time.takeIf { sender != me && it > cutoff } }
        .maxOrNull()
}
