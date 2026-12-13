package io.github.valerait.ghostlink.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.valerait.ghostlink.MainActivity
import io.github.valerait.ghostlink.R
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.platform.DeepLinks

/**
 * Уведомления Worker по чату. Нажатие открывает чат через ghostlink://chat/<id>.
 */
class MessageNotifications(
    private val context: Context,
) {
    private val manager = NotificationManagerCompat.from(context)

    @Suppress("ReturnCount") // Invalid or expired notifications must not be shown.
    fun show(data: Map<String, String>) {
        val chatId = data["chatId"]?.let(::ChatId) ?: return
        if (!canNotify()) return
        val isCall = data["kind"] == "call"
        val isReaction = data["kind"] == "reaction"
        val remaining = (data["expires"]?.toLongOrNull() ?: 0L) - System.currentTimeMillis()
        if (isCall && remaining <= 0) return
        ensureChannel()
        val sender = data["senderName"].orEmpty()
        val chatName = data["chatName"].orEmpty()
        val text =
            if (isReaction) {
                val reaction = data["reaction"]?.takeIf { it.isNotBlank() } ?: return
                context.getString(R.string.notification_message_reaction, reaction)
            } else {
                context.getString(R.string.notification_new_message)
            }
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context, R.color.ghost_icon_foreground))
                .setContentTitle(chatName.ifEmpty { sender })
                .setContentText(
                    if (isCall) {
                        context.getString(R.string.incoming_call)
                    } else if (chatName.isEmpty()) {
                        text
                    } else {
                        context.getString(R.string.notification_group_line, sender, text)
                    },
                ).setCategory(if (isCall) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_MESSAGE)
                .setTimeoutAfter(if (isCall) remaining else 0L)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setGroup(GROUP)
                .setAutoCancel(true)
                .setContentIntent(openChat(chatId))
                .build()
        @Suppress("MissingPermission") // проверено в canNotify(): areNotificationsEnabled учитывает и разрешение
        manager.notify(
            if (isCall) data["callId"] else chatId.value,
            if (isReaction) REACTION_ID else NOTIFICATION_ID,
            notification,
        )
    }

    /** Чат открыт: его уведомление уже не нужно. */
    fun cancel(chatId: ChatId) {
        manager.cancel(chatId.value, NOTIFICATION_ID)
        manager.cancel(chatId.value, REACTION_ID)
    }

    // До Android 13 разрешения нет, но пользователь мог выключить уведомления в настройках.
    private fun canNotify() = manager.areNotificationsEnabled()

    private fun ensureChannel() {
        val channel =
            NotificationChannel(CHANNEL_ID, context.getString(R.string.notification_channel_messages), NotificationManager.IMPORTANCE_HIGH)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun openChat(chatId: ChatId): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(DeepLinks.chatLink(chatId).toUri())
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            chatId.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        @Volatile
        internal var openChatId: String? = null

        private const val CHANNEL_ID = "messages"
        private const val GROUP = "messages"
        private const val NOTIFICATION_ID = 1
        private const val REACTION_ID = 2
    }
}
