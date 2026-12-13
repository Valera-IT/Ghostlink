@file:Suppress("TooManyFunctions") // по мапперу на документ и вложенное поле

package io.github.valerait.ghostlink.core.data

import dev.gitlive.firebase.firestore.Timestamp
import io.github.valerait.ghostlink.core.firebase.AttachmentDto
import io.github.valerait.ghostlink.core.firebase.ChatDto
import io.github.valerait.ghostlink.core.firebase.ChatPrefsDto
import io.github.valerait.ghostlink.core.firebase.DeviceDto
import io.github.valerait.ghostlink.core.firebase.GROUP_TYPE
import io.github.valerait.ghostlink.core.firebase.LinkRequestDto
import io.github.valerait.ghostlink.core.firebase.MessageDto
import io.github.valerait.ghostlink.core.firebase.PHOTO_TYPE
import io.github.valerait.ghostlink.core.firebase.ReplyToDto
import io.github.valerait.ghostlink.core.firebase.UserDto
import io.github.valerait.ghostlink.core.model.Attachment
import io.github.valerait.ghostlink.core.model.Chat
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.ChatPrefs
import io.github.valerait.ghostlink.core.model.Device
import io.github.valerait.ghostlink.core.model.DeviceId
import io.github.valerait.ghostlink.core.model.DisappearingTimer
import io.github.valerait.ghostlink.core.model.GroupInfo
import io.github.valerait.ghostlink.core.model.LastMessage
import io.github.valerait.ghostlink.core.model.LinkRequest
import io.github.valerait.ghostlink.core.model.LinkRequestId
import io.github.valerait.ghostlink.core.model.MediaKey
import io.github.valerait.ghostlink.core.model.Message
import io.github.valerait.ghostlink.core.model.MessageId
import io.github.valerait.ghostlink.core.model.Platform
import io.github.valerait.ghostlink.core.model.ReplyTo
import io.github.valerait.ghostlink.core.model.User
import io.github.valerait.ghostlink.core.model.UserId
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// DTO → domain. Чистые функции: тестируются без Firestore, а снимки документов разбирают репозитории.

internal val Timestamp.instant: Instant get() = Instant.fromEpochSeconds(seconds, nanoseconds)

internal fun Instant.toTimestamp(): Timestamp = Timestamp(epochSeconds, nanosecondsOfSecond)

// Платформа хранится строкой в нижнем регистре: так её пишут и читают все клиенты.
internal val Platform.wireName: String get() = name.lowercase()

internal fun platformOf(wireName: String?): Platform = Platform.entries.firstOrNull { it.wireName == wireName } ?: Platform.Unknown

internal fun UserDto.toUser(id: String) =
    User(id = UserId(id), name = name, online = online, lastSeen = lastSeen?.instant, avatarVersion = avatarVersion?.takeIf { it > 0 })

internal fun DeviceDto.toDevice(id: String) =
    Device(id = DeviceId(id), name = name, platform = platformOf(platform), lastActiveAt = lastActiveAt?.instant, pushToken = pushToken)

/** Документ без участников — битый или чужой формат: такой чат не показываем. */
internal fun ChatDto.toChat(id: String): Chat? {
    if (members.isEmpty()) return null
    return Chat(
        id = ChatId(id),
        members = members.map(::UserId),
        lastMessage =
            lastMessage?.let {
                LastMessage(
                    text = it.text,
                    senderId = UserId(it.senderId),
                    sentAt = it.sentAt?.instant,
                    ttl = it.ttl?.seconds,
                    photo = it.photo,
                    protected = it.protected,
                )
            },
        secureTextReady =
            secureTextReady
                .filterValues { it }
                .keys
                .map(::UserId)
                .toSet(),
        updatedAt = updatedAt?.instant,
        lastRead = lastRead.toInstantMap(),
        typing = typing.toInstantMap(),
        disappearing = DisappearingTimer.of(ttl?.seconds),
        group = if (type == GROUP_TYPE) GroupInfo(name = name.orEmpty(), ownerId = UserId(owner.orEmpty())) else null,
    )
}

private fun Map<String, Timestamp>.toInstantMap(): Map<UserId, Instant> = entries.associate { (uid, ts) -> UserId(uid) to ts.instant }

internal fun ChatPrefsDto.toChatPrefs() =
    ChatPrefs(pinnedAt = pinnedAt?.instant, muted = muted, clearedAt = clearedAt?.instant, hidden = hidden)

internal fun MessageDto.toMessage(
    id: String,
    pending: Boolean,
) = Message(
    id = MessageId(id),
    senderId = UserId(senderId),
    text = text,
    sentAt = sentAt?.instant,
    pending = pending,
    replyTo = replyTo?.takeIf { it.id.isNotEmpty() }?.let { ReplyTo(MessageId(it.id), UserId(it.senderId), it.preview, it.photo) },
    editedAt = editedAt?.instant,
    deletedAt = deletedAt?.instant,
    ttl = ttl?.seconds,
    attachment = attachment?.toAttachment(),
    attachmentExpired = attachment?.expired == true,
    protected = ciphertext != null,
    protectedUnavailable = ciphertext != null,
    reactions = reactions,
    eggplantTaps = eggplantTaps.toInstantMap(),
)

internal fun ReplyTo.toDto() = ReplyToDto(id = id.value, senderId = senderId.value, preview = preview, photo = photo)

/** Вложение незнакомого типа (из будущей версии) или без файлов не показываем: сообщение остаётся текстом. */
internal fun AttachmentDto.toAttachment(): Attachment? =
    if (type !in listOf(PHOTO_TYPE, "voice", "video", "video_square") || key.isEmpty() || thumbKey.isEmpty()) {
        null
    } else {
        Attachment(
            MediaKey(key),
            MediaKey(thumbKey),
            width.toInt(),
            height.toInt(),
            size.toInt(),
            type,
            duration,
            waveform
                .filter {
                    it in
                        '0'..'9'
                }.map { it.digitToInt() * WAVEFORM_AMPLITUDE / WAVEFORM_DIGIT },
        )
    }

internal fun Attachment.toDto() =
    AttachmentDto(
        type = type,
        key = key.value,
        thumbKey = thumbKey.value,
        size = size.toLong(),
        width = width.toLong(),
        height = height.toLong(),
        duration = duration,
        waveform =
            waveform.take(WAVEFORM_SAMPLES).joinToString("") {
                (
                    (it.coerceIn(0, WAVEFORM_AMPLITUDE) * WAVEFORM_DIGIT) /
                        WAVEFORM_AMPLITUDE
                ).toString()
            },
    )

/** Заявка без срока считается истёкшей: подтвердить её всё равно не дадут правила. */
internal fun LinkRequestDto.toLinkRequest(
    id: String,
    payload: ByteArray?,
) = LinkRequest(
    id = LinkRequestId(id),
    deviceName = deviceName,
    platform = platformOf(platform),
    expiresAt = expiresAt?.instant ?: Instant.DISTANT_PAST,
    payload = payload,
)

private const val WAVEFORM_AMPLITUDE = 100
private const val WAVEFORM_DIGIT = 9
private const val WAVEFORM_SAMPLES = 120
