package io.github.valerait.ghostlink.core.domain.repository

import io.github.valerait.ghostlink.core.model.UserId

interface HistoryKeys {
    /** Returns the code stored on this device, or null when the key must first be restored. */
    suspend fun prepare(owner: UserId): String?

    /** Returns false for an invalid code or a backup that cannot be authenticated. */
    suspend fun restore(
        owner: UserId,
        code: String,
    ): Boolean
}
