package io.github.valerait.ghostlink.ui.navigation

import com.google.firebase.auth.FirebaseAuth
import io.github.valerait.ghostlink.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal object CallWorker {
    suspend fun iceServers(chat: String): JSONArray =
        request("ice", JSONObject().put("chatId", chat))?.optJSONArray("iceServers")
            ?: JSONArray().put(JSONObject().put("urls", "stun:stun.cloudflare.com:3478"))

    suspend fun invite(
        chat: String,
        id: String,
    ) {
        request("push", JSONObject().put("chatId", chat).put("callId", id))
    }

    @Suppress("MagicNumber") // Millisecond network timeouts.
    private suspend fun request(
        route: String,
        body: JSONObject,
    ): JSONObject? =
        withContext(Dispatchers.IO) {
            if (BuildConfig.FIREBASE_EMULATOR_HOST != null) return@withContext null
            try {
                val token =
                    FirebaseAuth
                        .getInstance()
                        .currentUser
                        ?.getIdToken(false)
                        ?.await()
                        ?.token ?: return@withContext null
                val connection = URL("https://ghostlink.rangervalera.workers.dev/calls/$route").openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 3000
                    connection.readTimeout = 3000
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.doOutput = true
                    connection.outputStream.bufferedWriter().use { it.write(body.toString()) }
                    connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                } finally {
                    connection.disconnect()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
}
