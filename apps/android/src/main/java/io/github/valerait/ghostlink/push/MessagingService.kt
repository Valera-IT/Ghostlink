package io.github.valerait.ghostlink.push

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.valerait.ghostlink.core.platform.AppLifecycle
import io.github.valerait.ghostlink.core.platform.PushTokens
import io.github.valerait.ghostlink.data.settings.LanguagePreferences
import org.koin.android.ext.android.get
import java.util.concurrent.TimeUnit

/** Push от Worker. Реакция видна в открытом чате, а вне него показывается уведомление. */
class MessagingService : FirebaseMessagingService() {
    // Уведомление на языке, выбранном в настройках приложения, а не системы.
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(get<LanguagePreferences>().wrap(newBase))
    }

    override fun onNewToken(token: String) {
        (get<PushTokens>() as? FcmPushTokens)?.update(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val reactionOutsideChat = data["kind"] == "reaction" && data["chatId"] != MessageNotifications.openChatId
        if (get<AppLifecycle>().isForeground.value && !reactionOutsideChat) return
        if (data["kind"] == "call" && !isRinging(data)) return
        MessageNotifications(this).show(data)
    }

    @Suppress("ReturnCount", "MagicNumber") // Reject invalid invitations before the bounded server lookup.
    private fun isRinging(data: Map<String, String>): Boolean {
        val id = data["callId"] ?: return false
        val expires = data["expires"]?.toLongOrNull() ?: return false
        if (expires <= System.currentTimeMillis()) return false
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return false
        return try {
            val task =
                FirebaseFirestore
                    .getInstance()
                    .collection("calls")
                    .document(id)
                    .get(Source.SERVER)
            val doc = Tasks.await(task, 4, TimeUnit.SECONDS)
            doc.getString("callee") == uid && doc.getString("state") == "ringing" && doc.getString("chat") == data["chatId"]
        } catch (_: Exception) {
            false
        }
    }
}
