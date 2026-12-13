package io.github.valerait.ghostlink.feature.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.valerait.ghostlink.core.designsystem.LocalChatStyle
import io.github.valerait.ghostlink.core.domain.usecase.OutgoingPhoto
import io.github.valerait.ghostlink.core.domain.usecase.PhotoDraft
import io.github.valerait.ghostlink.core.model.Attachment
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.MessageStatus
import io.github.valerait.ghostlink.core.model.ReplyTo
import io.github.valerait.ghostlink.core.model.UserId
import io.github.valerait.ghostlink.core.platform.rememberCopyToClipboard
import io.github.valerait.ghostlink.core.ui.dayLabel
import io.github.valerait.ghostlink.core.ui.formatTime
import io.github.valerait.ghostlink.core.ui.rememberNow
import io.github.valerait.ghostlink.core.ui.resources.Res
import io.github.valerait.ghostlink.core.ui.resources.action_back
import io.github.valerait.ghostlink.core.ui.resources.action_save
import io.github.valerait.ghostlink.core.ui.resources.action_send
import io.github.valerait.ghostlink.core.ui.resources.chat_actions
import io.github.valerait.ghostlink.core.ui.resources.chat_deleted
import io.github.valerait.ghostlink.core.ui.resources.chat_edit_cancel
import io.github.valerait.ghostlink.core.ui.resources.chat_edited
import io.github.valerait.ghostlink.core.ui.resources.chat_editing
import io.github.valerait.ghostlink.core.ui.resources.chat_eggplant_play
import io.github.valerait.ghostlink.core.ui.resources.chat_emoji_play
import io.github.valerait.ghostlink.core.ui.resources.chat_empty
import io.github.valerait.ghostlink.core.ui.resources.chat_input_hint
import io.github.valerait.ghostlink.core.ui.resources.chat_load_older
import io.github.valerait.ghostlink.core.ui.resources.chat_photo
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_discard
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_failed
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_not_sent
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_open
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_remove
import io.github.valerait.ghostlink.core.ui.resources.chat_photo_retry
import io.github.valerait.ghostlink.core.ui.resources.chat_reaction_failed
import io.github.valerait.ghostlink.core.ui.resources.chat_record_failed
import io.github.valerait.ghostlink.core.ui.resources.chat_reply_cancel
import io.github.valerait.ghostlink.core.ui.resources.chat_reply_original_unavailable
import io.github.valerait.ghostlink.core.ui.resources.chat_reply_you
import io.github.valerait.ghostlink.core.ui.resources.chat_waiting_for_history
import io.github.valerait.ghostlink.core.ui.resources.status_read
import io.github.valerait.ghostlink.core.ui.resources.status_read_all
import io.github.valerait.ghostlink.core.ui.resources.status_sending
import io.github.valerait.ghostlink.core.ui.resources.status_sent
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Clock
import kotlin.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("CyclomaticComplexMethod", "ComplexCondition", "LoopWithTooManyJumpStatements") // Coordinates chat interactions.
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onGroupInfo: () -> Unit,
    viewModel: ChatViewModel = koinViewModel(),
    onCall: ((String, String, String) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by rememberNow()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val reactionFailed = stringResource(Res.string.chat_reaction_failed)
    LaunchedEffect(viewModel, reactionFailed) {
        viewModel.reactionErrors.collect { snackbar.showSnackbar(reactionFailed) }
    }
    var highlightedId by remember { mutableStateOf<MessageId?>(null) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    val eggplantSplash = remember(state.chatId) { EggplantSplashState() }
    val emojiInteractions by viewModel.emojiInteractions.collectAsStateWithLifecycle()
    var chatVisible by remember(state.chatId) { mutableStateOf(false) }
    var listOrigin by remember(state.chatId) { mutableStateOf(Offset.Zero) }
    var listWidth by remember(state.chatId) { mutableIntStateOf(0) }
    var lastEggplantTap by remember(state.chatId) { mutableStateOf<Instant?>(null) }
    var emojiBurst by remember(state.chatId) { mutableStateOf<EmojiBurst?>(null) }
    val requestedEmojiBurst = emojiBurst
    val activeEmojiBurst =
        requestedEmojiBurst?.takeIf { burst ->
            state.rows.any { row ->
                row is ChatRow.Msg && row.item.message.id == burst.messageId && row.item.message.localEmojiEffect(now) == burst.effect
            }
        }
    LaunchedEffect(requestedEmojiBurst, activeEmojiBurst) {
        activeEmojiBurst?.play()
        if (emojiBurst === requestedEmojiBurst) emojiBurst = null
    }
    val recordingFailed = stringResource(io.github.valerait.ghostlink.core.ui.resources.Res.string.chat_record_failed)
    val photoFailed = stringResource(Res.string.chat_photo_failed)
    val pickPhoto =
        rememberPhotoPicker(
            onPicked = { viewModel.onAction(ChatAction.AttachPhoto(it)) },
            onFailed = { scope.launch { snackbar.showSnackbar(photoFailed) } },
        )

    val nameOf: (UserId?) -> String = { state.names[it].orEmpty() }
    val you = stringResource(Res.string.chat_reply_you)
    val originalUnavailable = stringResource(Res.string.chat_reply_original_unavailable)

    // Нажатие на цитату — прокрутка к исходному сообщению и короткая подсветка.
    val showOriginal: (MessageId) -> Unit = { id ->
        val index = state.rows.indexOfFirst { it.key == id.value }
        scope.launch {
            if (index < 0) {
                snackbar.showSnackbar(originalUnavailable)
            } else {
                listState.animateScrollToItem(index)
                highlightedId = id
                delay(1_500)
                highlightedId = null
            }
        }
    }

    // Протяжка ленты пальцем вниз прячет клавиатуру, как в Telegram.
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val hideKeyboardOnDrag =
        remember(keyboard, focusManager) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && available.y > 0f) {
                        keyboard?.hide()
                        focusManager.clearFocus()
                    }
                    return Offset.Zero
                }
            }
        }

    LifecycleResumeEffect(state.chatId) {
        chatVisible = true
        lastEggplantTap = Clock.System.now()
        viewModel.onAction(ChatAction.VisibilityChanged(true))
        onPauseOrDispose {
            chatVisible = false
            lastEggplantTap = null
            eggplantSplash.clear()
            emojiBurst = null
            viewModel.onAction(ChatAction.VisibilityChanged(false))
        }
    }

    LaunchedEffect(state.rows, lastEggplantTap) {
        val after = lastEggplantTap ?: return@LaunchedEffect
        val tap =
            state.rows
                .asSequence()
                .filterIsInstance<ChatRow.Msg>()
                .map { it.item.message }
                .latestRemoteEggplantTap(viewModel.me, after, Clock.System.now())
        if (tap != null) {
            lastEggplantTap = tap
            eggplantSplash.addWave()
        }
    }

    // Acknowledge only after playback. Leaving the chat cancels playback and leaves the event in the inbox.
    LaunchedEffect(state.chatId, chatVisible) {
        if (!chatVisible) return@LaunchedEffect
        var previousEventTime: Instant? = null
        var previousPlaybackStart: kotlin.time.TimeMark? = null
        while (true) {
            val event = snapshotFlow { emojiInteractions.firstOrNull() }.filterNotNull().first()
            snapshotFlow { state.loading }.first { !it }
            var index = state.rows.indexOfFirst { it.key == event.messageId.value }
            while (index < 0 && state.canLoadOlder) {
                val previousSize = state.rows.size
                viewModel.loadOlderMessages()
                snapshotFlow { state.rows.size to state.canLoadOlder }.first { it.first > previousSize || !it.second }
                index = state.rows.indexOfFirst { it.key == event.messageId.value }
            }
            val message = (state.rows.getOrNull(index) as? ChatRow.Msg)?.item?.message
            if (message?.protectedUnavailable == true) {
                snapshotFlow {
                    (state.rows.firstOrNull { it.key == event.messageId.value } as? ChatRow.Msg)?.item?.message?.protectedUnavailable
                }.first { it != true }
                continue
            }
            val effect = message?.localEmojiEffect(Clock.System.now())
            if (message != null && (effect != null || message.isStandaloneEggplant()) && !message.isExpired(Clock.System.now())) {
                previousPlaybackStart?.let { start ->
                    delay(emojiReplayDelay(previousEventTime, event.createdAt, start.elapsedNow()))
                }
                listState.scrollToItem(index)
                val item =
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == event.messageId.value } }
                        .filterNotNull()
                        .first()
                val x = if ((state.rows[index] as ChatRow.Msg).item.mine) listWidth * 0.8f else listWidth * 0.2f
                val origin = listOrigin + Offset(x, item.offset + item.size / 2f)
                val playbackStart =
                    kotlin.time.TimeSource.Monotonic
                        .markNow()
                if (effect == null) {
                    eggplantSplash.addWave(origin)
                    delay(1_500)
                } else {
                    val burst = EmojiBurst(event.messageId, effect, origin)
                    emojiBurst = burst
                    snapshotFlow { burst.completed || emojiBurst !== burst }.first { it }
                    if (!burst.completed) continue
                }
                previousEventTime = event.createdAt
                previousPlaybackStart = playbackStart
            }
            try {
                viewModel.acknowledgeEmojiInteraction(event.id)
                snapshotFlow { emojiInteractions.none { it.id == event.id } }.first { it }
            } catch (_: io.github.valerait.ghostlink.core.model.GhostlinkError) {
                delay(2_000)
            }
        }
    }

    // Новое сообщение — показываем конец чата независимо от текущей позиции.
    val newestKey = state.rows.firstOrNull { it is ChatRow.Msg }?.key
    val newestOutgoingKey = state.rows.firstOrNull { it is ChatRow.Outgoing }?.key
    LaunchedEffect(newestKey, newestOutgoingKey) {
        if (state.rows.isNotEmpty()) listState.animateScrollToItem(0)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                actions = {
                    state.partner?.let { partner ->
                        key(
                            partner.id,
                        ) { PeerVerificationAction(viewModel.me, partner.id, state.chatId, state.protectedText, state.protectionRequested) }
                    }
                    DisappearingMenu(state.disappearing) { viewModel.onAction(ChatAction.SetDisappearing(it)) }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.action_back))
                    }
                },
                title = { ChatTitle(state, now, onGroupInfo) },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column {
                if (!state.protectedText && state.editing == null && state.attachedPhoto == null) {
                    RecordingControls(
                        onAttach = { viewModel.onAction(ChatAction.AttachPhoto(it)) },
                        onPickPhoto = pickPhoto,
                        onCall =
                            state.partner?.takeIf { state.group == null && onCall != null }?.let { partner ->
                                {
                                    onCall?.invoke(state.chatId.value, partner.id.value, partner.name)
                                    Unit
                                }
                            },
                        onFailed = { scope.launch { snackbar.showSnackbar(recordingFailed) } },
                    )
                }
                MessageInput(
                    replyingTo = state.replyingTo,
                    editing = state.editing,
                    attachedPhoto = state.attachedPhoto,
                    onRemovePhoto = { viewModel.onAction(ChatAction.RemoveAttachedPhoto) },
                    replyAuthor = { if (it.mine) you else nameOf(it.message.senderId) },
                    onCancelReply = { viewModel.onAction(ChatAction.CancelReply) },
                    onCancelEdit = { viewModel.onAction(ChatAction.CancelEdit) },
                    onDraftChanged = { viewModel.onAction(ChatAction.DraftChanged(it)) },
                    onSend = { viewModel.onAction(ChatAction.Send(it)) },
                )
            }
        },
    ) { padding ->
        if (state.rows.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (state.loading) {
                    var waitingForHistory by remember(viewModel) { mutableStateOf(false) }
                    LaunchedEffect(viewModel) {
                        delay(5_000)
                        waitingForHistory = true
                    }
                    if (waitingForHistory) {
                        Text(
                            text = stringResource(Res.string.chat_waiting_for_history),
                            modifier = Modifier.padding(horizontal = 24.dp),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        CircularProgressIndicator()
                    }
                } else {
                    Text(
                        text = stringResource(Res.string.chat_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        LazyColumn(
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(vertical = 8.dp),
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .nestedScroll(hideKeyboardOnDrag)
                    .onGloballyPositioned {
                        listOrigin = it.positionInRoot()
                        listWidth = it.size.width
                    },
        ) {
            items(state.rows, key = { it.key }) { row ->
                when (row) {
                    is ChatRow.Day -> {
                        DayHeader(dayLabel(row.time, now))
                    }

                    is ChatRow.Msg -> {
                        val message = row.item.message
                        val emojiEffect = message.localEmojiEffect(now)
                        MessageBubble(
                            item = row.item,
                            chatId = state.chatId,
                            myReaction = message.reactions[viewModel.me.value],
                            highlighted = message.id == highlightedId,
                            onOpenPhoto = { viewing = it },
                            quoteAuthor = if (row.item.replyToMine) you else nameOf(message.replyTo?.senderId),
                            onQuoteClick = showOriginal,
                            onEggplantTap = { origin ->
                                if (eggplantSplash.addWave(origin)) viewModel.sendEmojiInteraction(message)
                            },
                            emojiEffect = emojiEffect,
                            emojiBurst = activeEmojiBurst?.takeIf { it.messageId == message.id },
                            onEmojiTap = { origin ->
                                if (emojiEffect != null && message.localEmojiEffect(Clock.System.now()) == emojiEffect) {
                                    emojiBurst = EmojiBurst(message.id, emojiEffect, origin)
                                    viewModel.sendEmojiInteraction(message)
                                }
                            },
                            actions =
                                MessageActions(
                                    onReact = { emoji ->
                                        val selection = emoji.takeUnless { it == message.reactions[viewModel.me.value] }
                                        viewModel.onAction(ChatAction.React(message.id, selection))
                                    },
                                    onReply = { viewModel.onAction(ChatAction.StartReply(message.id)) },
                                    onEdit = { viewModel.onAction(ChatAction.StartEdit(message.id)) },
                                    onDelete = { confirmDeleteId = message.id.value },
                                ),
                        )
                    }

                    is ChatRow.Outgoing -> {
                        OutgoingPhotoBubble(
                            photo = row.photo,
                            onRetry = { viewModel.onAction(ChatAction.RetryPhoto(row.photo.id)) },
                            onDiscard = { viewModel.onAction(ChatAction.DiscardPhoto(row.photo.id)) },
                        )
                    }
                }
            }
            if (state.canLoadOlder) {
                item(key = "load_older_messages") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(onClick = viewModel::loadOlderMessages) {
                            Text(stringResource(Res.string.chat_load_older))
                        }
                    }
                }
            }
        }
        EggplantSplash(eggplantSplash, Modifier.fillMaxSize().padding(padding))
        activeEmojiBurst?.let { EmojiBurstOverlay(it, Modifier.fillMaxSize().padding(padding)) }
    }

    viewing?.let { PhotoViewer(state.chatId, it, onClose = { viewing = null }) }

    confirmDeleteId?.let { id ->
        DeleteMessageDialog(
            onConfirm = {
                confirmDeleteId = null
                viewModel.onAction(ChatAction.Delete(MessageId(id)))
            },
            onDismiss = { confirmDeleteId = null },
        )
    }
}

@Composable
private fun DayHeader(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        val chatStyle = LocalChatStyle.current
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = chatStyle.chipShape) {
            Text(
                text = text.uppercase(),
                style = MaterialTheme.typography.labelMedium.mono(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
@Suppress("CyclomaticComplexMethod")
private fun MessageBubble(
    item: MessageItem,
    chatId: ChatId,
    myReaction: String?,
    highlighted: Boolean,
    onOpenPhoto: (Attachment) -> Unit,
    quoteAuthor: String,
    onQuoteClick: (MessageId) -> Unit,
    onEggplantTap: (Offset) -> Unit,
    emojiEffect: LocalEmojiEffect?,
    emojiBurst: EmojiBurst?,
    onEmojiTap: (Offset) -> Unit,
    actions: MessageActions,
) {
    val mine = item.mine
    val copy = rememberCopyToClipboard()
    val scope = rememberCoroutineScope()
    val chatStyle = LocalChatStyle.current
    val haptics = LocalHapticFeedback.current
    val isEggplant = item.message.isStandaloneEggplant()
    val interactiveEmoji = isEggplant || emojiEffect != null
    val rapidTaps = remember(chatId, isEggplant, emojiEffect) { RapidTapSequence(repeatWhileTapping = isEggplant) }
    var eggplantTaps by remember(isEggplant) { mutableIntStateOf(0) }
    var emojiCoordinates by remember(chatId, isEggplant, emojiEffect) { mutableStateOf<LayoutCoordinates?>(null) }
    val emojiClickLabel =
        when {
            isEggplant -> stringResource(Res.string.chat_eggplant_play)
            emojiEffect != null -> stringResource(Res.string.chat_emoji_play)
            else -> null
        }
    var menuOpen by remember { mutableStateOf(false) }
    val highlight by animateColorAsState(
        targetValue = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.Transparent,
        label = "highlight",
    )
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(highlight)
                .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        // Долгое нажатие — меню действий, как в Telegram. Пока сообщение не дошло до сервера, его можно только скопировать.
        Box {
            Surface(
                color =
                    when {
                        interactiveEmoji -> Color.Transparent
                        mine -> chatStyle.outgoing
                        else -> chatStyle.incoming
                    },
                contentColor =
                    when {
                        interactiveEmoji -> MaterialTheme.colorScheme.onSurface
                        mine -> chatStyle.onOutgoing
                        else -> chatStyle.onIncoming
                    },
                shape = if (mine) chatStyle.outgoingShape else chatStyle.incomingShape,
                border = if (mine || interactiveEmoji) null else BorderStroke(1.dp, chatStyle.incomingBorder),
                modifier =
                    Modifier
                        .widthIn(max = 300.dp)
                        .clip(if (mine) chatStyle.outgoingShape else chatStyle.incomingShape)
                        .combinedClickable(
                            interactionSource = null,
                            indication = if (interactiveEmoji) null else LocalIndication.current,
                            enabled = !item.message.deleted,
                            onClickLabel = emojiClickLabel,
                            onLongClickLabel = stringResource(Res.string.chat_actions),
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                menuOpen = true
                            },
                            onClick = onClick@{
                                if (!interactiveEmoji || !rapidTaps.registerTap()) return@onClick
                                if (isEggplant) eggplantTaps++
                                val coordinates = emojiCoordinates?.takeIf { it.isAttached } ?: return@onClick
                                if (isEggplant) {
                                    val stem = Offset(coordinates.size.width * 0.23f, coordinates.size.height * 0.20f)
                                    onEggplantTap(coordinates.localToRoot(stem))
                                } else {
                                    val center = Offset(coordinates.size.width / 2f, coordinates.size.height / 2f)
                                    onEmojiTap(coordinates.localToRoot(center))
                                }
                            },
                        ),
            ) {
                Column(Modifier.width(IntrinsicSize.Max).padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 6.dp)) {
                    SenderName(item.senderName)
                    item.message.replyTo?.let { reply ->
                        ReplyQuote(
                            author = quoteAuthor,
                            preview = if (item.replyToDeleted) stringResource(Res.string.chat_deleted) else quotePreview(reply),
                            previewDeleted = item.replyToDeleted,
                            accent = LocalContentColor.current,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).clickable { onQuoteClick(reply.id) },
                        )
                    }
                    val emojiModifier =
                        Modifier.align(Alignment.CenterHorizontally).onGloballyPositioned { emojiCoordinates = it }
                    when {
                        isEggplant -> {
                            EggplantEmoji(eggplantTaps, emojiModifier)
                        }

                        emojiEffect != null -> {
                            AnimatedEmoji(emojiEffect, emojiBurst, emojiModifier)
                        }

                        else -> {
                            MessageBody(
                                message = item.message,
                                chatId = chatId,
                                onOpenPhoto = onOpenPhoto,
                                onLongPress = {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    menuOpen = true
                                },
                            )
                        }
                    }
                    if (!item.message.deleted && item.message.reactions.isNotEmpty()) {
                        val counts =
                            item.message.reactions.values
                                .groupingBy { it }
                                .eachCount()
                        Column {
                            reactionChoices.filter { it in counts }.chunked(4).forEach { choices ->
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    choices.forEach { emoji ->
                                        counts[emoji]?.let { count ->
                                            Surface(
                                                onClick = { actions.onReact(emoji) },
                                                enabled = !item.message.pending,
                                                shape = MaterialTheme.shapes.small,
                                                color =
                                                    if (emoji == myReaction) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceVariant
                                                    },
                                            ) {
                                                Text("$emoji $count", Modifier.padding(4.dp), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.message.editedAt != null) {
                            Text(
                                text = stringResource(Res.string.chat_edited),
                                style = MaterialTheme.typography.labelSmall,
                                color = mutedContentColor(),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        item.message.sentAt?.let {
                            Text(
                                text = formatTime(it),
                                style = MaterialTheme.typography.labelSmall.mono(),
                                color = mutedContentColor(),
                            )
                        }
                        item.status?.takeUnless { item.message.deleted }?.let {
                            Spacer(Modifier.width(4.dp))
                            StatusIcon(it)
                        }
                    }
                }
            }
            MessageMenu(
                expanded = menuOpen,
                mine = mine,
                sent = !item.message.pending,
                canCopy = item.message.text.isNotEmpty(),
                onDismiss = { menuOpen = false },
                actions =
                    actions.copy(
                        onCopy = {
                            copy(item.message.text)
                        },
                    ),
            )
        }
    }
}

@Composable
internal fun mutedContentColor(): Color = LocalContentColor.current.copy(alpha = 0.6f)

private fun TextStyle.mono(): TextStyle = copy(fontFamily = FontFamily.Monospace)

@Composable
internal fun StatusIcon(status: MessageStatus) {
    val read = status == MessageStatus.READ || status == MessageStatus.READ_ALL
    val tint = if (read) LocalChatStyle.current.readTick else mutedContentColor()
    if (status == MessageStatus.READ_ALL) {
        // Три галочки: двойная поверх одинарной со сдвигом влево.
        Box(Modifier.width(22.dp).height(16.dp)) {
            Icon(Icons.Filled.Done, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Icon(
                Icons.Filled.DoneAll,
                contentDescription = stringResource(Res.string.status_read_all),
                tint = tint,
                modifier = Modifier.size(16.dp).align(Alignment.CenterEnd),
            )
        }
        return
    }
    val (icon, description) =
        when (status) {
            MessageStatus.SENDING -> Icons.Filled.Schedule to Res.string.status_sending
            MessageStatus.SENT -> Icons.Filled.Done to Res.string.status_sent
            else -> Icons.Filled.DoneAll to Res.string.status_read
        }
    Icon(
        imageVector = icon,
        contentDescription = stringResource(description),
        tint = tint,
        modifier = Modifier.size(16.dp),
    )
}

@Composable
private fun ReplyQuote(
    author: String,
    preview: String,
    accent: Color,
    modifier: Modifier = Modifier,
    previewDeleted: Boolean = false,
) {
    Row(
        modifier =
            modifier
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(8.dp))
                .background(accent.copy(alpha = 0.1f)),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text(author, style = MaterialTheme.typography.labelMedium, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = preview,
                style = MaterialTheme.typography.bodySmall,
                fontStyle = if (previewDeleted) FontStyle.Italic else null,
                color = LocalContentColor.current.copy(alpha = 0.75f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MessageInput(
    replyingTo: MessageItem?,
    editing: MessageItem?,
    attachedPhoto: PhotoDraft?,
    onRemovePhoto: () -> Unit,
    replyAuthor: (MessageItem) -> String,
    onCancelReply: () -> Unit,
    onCancelEdit: () -> Unit,
    onDraftChanged: (String) -> Unit,
    onSend: (String) -> Unit,
) {
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    // Черновик, отложенный на время правки: после неё он возвращается в поле, как в Telegram.
    var draft by rememberSaveable { mutableStateOf("") }
    var wasEditing by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    val editingId = editing?.message?.id
    LaunchedEffect(editingId) {
        if (editing != null) {
            if (!wasEditing) draft = text.text
            text = TextFieldValue(editing.message.text, TextRange(editing.message.text.length))
            focus.requestFocus()
        } else if (wasEditing) {
            text = TextFieldValue(draft, TextRange(draft.length))
        }
        wasEditing = editing != null
    }
    LaunchedEffect(replyingTo?.message?.id) {
        if (replyingTo != null) focus.requestFocus()
    }

    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            when {
                editing != null -> {
                    InputContextBar(
                        icon = Icons.Outlined.Edit,
                        title = stringResource(Res.string.chat_editing),
                        preview = messagePreview(editing.message),
                        cancelLabel = stringResource(Res.string.chat_edit_cancel),
                        onCancel = onCancelEdit,
                    )
                }

                replyingTo != null -> {
                    InputContextBar(
                        icon = Icons.AutoMirrored.Filled.Reply,
                        title = replyAuthor(replyingTo),
                        preview = messagePreview(replyingTo.message),
                        cancelLabel = stringResource(Res.string.chat_reply_cancel),
                        onCancel = onCancelReply,
                    )
                }
            }
            if (attachedPhoto != null && editing == null) AttachedPhotoBar(attachedPhoto, onRemovePhoto)
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                TextField(
                    value = text,
                    onValueChange = {
                        text =
                            if (it.text.length > Message.TEXT_MAX_LENGTH) it.copy(text = it.text.take(Message.TEXT_MAX_LENGTH)) else it
                        onDraftChanged(text.text)
                    },
                    placeholder = { Text(stringResource(Res.string.chat_input_hint)) },
                    maxLines = 5,
                    shape = RoundedCornerShape(24.dp),
                    colors =
                        TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(
                    onClick = {
                        onSend(text.text)
                        text = TextFieldValue()
                    },
                    enabled = text.text.isNotBlank() || (attachedPhoto != null && editing == null),
                    modifier = Modifier.size(56.dp),
                ) {
                    if (editing != null) {
                        Icon(Icons.Filled.Check, contentDescription = stringResource(Res.string.action_save))
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(Res.string.action_send))
                    }
                }
            }
        }
    }
}

/** Плашка над полем ввода: на что отвечаем или что исправляем. */
@Composable
private fun InputContextBar(
    icon: ImageVector,
    title: String,
    preview: String,
    cancelLabel: String,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        ReplyQuote(
            author = title,
            preview = preview,
            accent = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onCancel) {
            Icon(Icons.Filled.Close, contentDescription = cancelLabel)
        }
    }
}
