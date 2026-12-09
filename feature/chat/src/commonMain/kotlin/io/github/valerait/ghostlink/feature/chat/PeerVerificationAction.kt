package io.github.valerait.ghostlink.feature.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.valerait.ghostlink.core.domain.repository.PeerVerification
import io.github.valerait.ghostlink.core.domain.repository.PeerVerificationStatus
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.UserId
import io.github.valerait.ghostlink.core.ui.resources.Res
import io.github.valerait.ghostlink.core.ui.resources.action_cancel
import io.github.valerait.ghostlink.core.ui.resources.action_done
import io.github.valerait.ghostlink.core.ui.resources.chat_protected_active
import io.github.valerait.ghostlink.core.ui.resources.chat_protected_enable
import io.github.valerait.ghostlink.core.ui.resources.chat_protected_pending
import io.github.valerait.ghostlink.core.ui.resources.chat_protected_scope
import io.github.valerait.ghostlink.core.ui.resources.error_generic
import io.github.valerait.ghostlink.core.ui.resources.peer_key_changed
import io.github.valerait.ghostlink.core.ui.resources.peer_key_compare
import io.github.valerait.ghostlink.core.ui.resources.peer_key_confirm
import io.github.valerait.ghostlink.core.ui.resources.peer_key_local_required
import io.github.valerait.ghostlink.core.ui.resources.peer_key_missing
import io.github.valerait.ghostlink.core.ui.resources.peer_key_title
import io.github.valerait.ghostlink.core.ui.resources.peer_key_verified
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.getKoin

@Suppress("CyclomaticComplexMethod")
@Composable
internal fun PeerVerificationAction(
    owner: UserId,
    peer: UserId,
    chatId: ChatId,
    protectedText: Boolean,
    requested: Boolean,
) {
    val koin = getKoin()
    val repository = remember(koin) { koin.getOrNull<PeerVerification>() } ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(owner, peer) { mutableStateOf(false) }
    var status by remember(owner, peer) { mutableStateOf<PeerVerificationStatus?>(null) }
    var failed by remember(owner, peer) { mutableStateOf(false) }

    fun runCheck(check: suspend () -> PeerVerificationStatus) {
        busy = true
        scope.launch {
            try {
                status = check()
                failed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = null
                failed = true
            } finally {
                busy = false
            }
        }
    }

    IconButton(onClick = { runCheck { repository.inspect(owner, peer) } }, enabled = !busy) {
        Icon(Icons.Outlined.Fingerprint, contentDescription = stringResource(Res.string.peer_key_title))
    }

    val current = status
    if (current == null && !failed) return
    val confirmable = current is PeerVerificationStatus.Code && !current.verified
    val canEnable = current is PeerVerificationStatus.Code && current.verified && !protectedText && !requested
    val dismiss = {
        if (!busy) {
            status = null
            failed = false
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.peer_key_title)) },
        text = {
            val description =
                when (current) {
                    is PeerVerificationStatus.Code -> if (current.verified) Res.string.peer_key_verified else Res.string.peer_key_compare
                    PeerVerificationStatus.LocalKeyRequired -> Res.string.peer_key_local_required
                    PeerVerificationStatus.PeerKeyMissing -> Res.string.peer_key_missing
                    PeerVerificationStatus.KeyChanged -> Res.string.peer_key_changed
                    null -> Res.string.error_generic
                }
            Column {
                Text(stringResource(description))
                if (current is PeerVerificationStatus.Code) {
                    Spacer(Modifier.height(12.dp))
                    if (current.verified) {
                        Text(
                            stringResource(
                                when {
                                    protectedText -> Res.string.chat_protected_active
                                    requested -> Res.string.chat_protected_pending
                                    else -> Res.string.chat_protected_scope
                                },
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    SelectionContainer {
                        Text(
                            current.value
                                .chunked(4)
                                .chunked(4)
                                .joinToString("\n") { it.joinToString(" ") },
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (confirmable) {
                TextButton(onClick = { runCheck { repository.confirm(owner, peer, current.value) } }, enabled = !busy) {
                    Text(stringResource(Res.string.peer_key_confirm))
                }
            } else if (canEnable) {
                TextButton(
                    onClick = {
                        runCheck {
                            repository.enableProtectedText(owner, peer, chatId)
                            current
                        }
                    },
                    enabled = !busy,
                ) { Text(stringResource(Res.string.chat_protected_enable)) }
            } else {
                TextButton(onClick = dismiss, enabled = !busy) { Text(stringResource(Res.string.action_done)) }
            }
        },
        dismissButton = {
            if (confirmable || canEnable) {
                TextButton(onClick = dismiss, enabled = !busy) { Text(stringResource(Res.string.action_cancel)) }
            }
        },
    )
}
