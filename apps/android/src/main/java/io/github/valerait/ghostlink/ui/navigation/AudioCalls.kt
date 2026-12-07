package io.github.valerait.ghostlink.ui.navigation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import io.github.valerait.ghostlink.core.domain.repository.ChatRepository
import io.github.valerait.ghostlink.core.domain.usecase.recordCallHistory
import io.github.valerait.ghostlink.core.model.ChatId
import io.github.valerait.ghostlink.core.model.UserId
import io.github.valerait.ghostlink.core.ui.Avatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.koin.compose.koinInject
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Suppress("MagicNumber") // Ringing expires after 30 seconds.
private class AudioCall(
    val ref: DocumentReference,
    val chat: String,
    val peer: String,
    val offer: String? = null,
    val expires: Long = System.currentTimeMillis() + 30_000,
) {
    val startedAt = Date()
    var connectedAt: Long? = null
    val device = UUID.randomUUID().toString()
    var name by mutableStateOf(peer)
    var avatarVersion by mutableStateOf<Long?>(null)
    var started by mutableStateOf(false)
    var connected by mutableStateOf(false)
    var accepted by mutableStateOf(false)
    var muted by mutableStateOf(false)
    var published = offer != null
    var listener: ListenerRegistration? = null
    var engine: WebView? = null
    var closed = false

    @Suppress("ComplexCondition") // Only the owner of an accepted call may delete it.
    fun close(signal: Boolean) {
        if (closed) return
        closed = true
        listener?.remove()
        engine?.destroy()
        engine = null
        if (signal && published) {
            ref.firestore.runTransaction { tx ->
                val current = tx.get(ref)
                if (current.exists() && (
                        offer == null || current.getString("state") == "ringing" ||
                            current.getString("device") == device
                    )
                ) {
                    tx.delete(ref)
                }
                Unit
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod", "ReturnCount", "LoopWithTooManyJumpStatements") // Coordinates signaling, permissions and call UI.
@Composable
internal fun rememberAudioCalls(): ((String, String, String) -> Unit)? {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    if (FirebaseApp.getApps(context).isEmpty()) return null
    val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
    val db = FirebaseFirestore.getInstance()
    val chats = koinInject<ChatRepository>()
    val appScope = koinInject<CoroutineScope>()
    var active by remember(uid) { mutableStateOf<AudioCall?>(null) }

    fun end(
        call: AudioCall,
        signal: Boolean,
        reason: String? = null,
    ) {
        if (active !== call) return
        if (call.offer == null) {
            val connectedAt = call.connectedAt
            val duration = connectedAt?.let { (SystemClock.elapsedRealtime() - it) / 1000 } ?: 0
            val status =
                when {
                    connectedAt != null -> "Завершён"
                    reason != null -> reason
                    signal -> "Отменён"
                    else -> "Завершён до соединения"
                }
            val startedAt = DateFormat.getTimeInstance(DateFormat.SHORT).format(call.startedAt)
            appScope.launch { recordCallHistory(chats, ChatId(call.chat), UserId(uid), startedAt, duration, status) }
        }
        call.close(signal)
        active = null
        reason?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    DisposableEffect(uid) {
        val incoming =
            db
                .collection("calls")
                .whereEqualTo("callee", uid)
                .whereEqualTo("state", "ringing")
                .addSnapshotListener(MetadataChanges.INCLUDE) { result, _ ->
                    if (active != null || result == null || result.metadata.isFromCache) return@addSnapshotListener
                    for (doc in result.documents) {
                        val expires = (doc.getTimestamp("created")?.toDate()?.time ?: continue) + 30_000
                        if (expires <= System.currentTimeMillis()) continue
                        val peer = doc.getString("caller") ?: continue
                        val call =
                            AudioCall(doc.reference, doc.getString("chat") ?: continue, peer, doc.getString("offer") ?: continue, expires)
                        active = call
                        db.collection("users").document(peer).get().addOnSuccessListener {
                            call.name = it.getString("name") ?: peer
                            call.avatarVersion =
                                it.getLong("avatarVersion")
                        }
                        break
                    }
                }
        onDispose {
            incoming.remove()
            active?.close(true)
        }
    }

    active?.let { call ->
        key(call.ref.id) {
            fun fail() = end(call, true, "Не удалось установить соединение")

            fun listen() {
                call.listener =
                    call.ref.addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
                        if (call.closed) return@addSnapshotListener
                        when {
                            error != null -> {
                                end(call, false, "Вызов завершён")
                            }

                            doc == null || doc.metadata.isFromCache || doc.metadata.hasPendingWrites() -> {
                                Unit
                            }

                            !doc.exists() -> {
                                end(call, false)
                            }

                            doc.getString("state") == "accepted" && !call.accepted -> {
                                if (call.offer != null && doc.getString("device") != call.device) {
                                    end(call, false)
                                } else {
                                    call.accepted = true
                                    if (call.offer == null) {
                                        call.engine?.evaluateJavascript("answer(" + JSONObject.quote(doc.getString("answer")) + ")", null)
                                    }
                                }
                            }
                        }
                    }
            }

            fun start() {
                if (call.started || call.closed) return
                call.started = true
                scope.launch {
                    val servers = CallWorker.iceServers(call.chat)
                    if (call.closed) return@launch
                    call.engine =
                        audioEngine(context, call.offer, servers, { sdp ->
                            if (!call.closed) {
                                if (call.muted) call.engine?.evaluateJavascript("mute(true)", null)
                                if (call.offer == null) {
                                    call.published = true
                                    call.ref
                                        .set(
                                            mapOf(
                                                "chat" to call.chat,
                                                "caller" to uid,
                                                "callee" to call.peer,
                                                "created" to FieldValue.serverTimestamp(),
                                                "state" to "ringing",
                                                "offer" to sdp,
                                            ),
                                        ).addOnSuccessListener {
                                            if (call.closed) {
                                                call.ref.delete()
                                            } else {
                                                listen()
                                                scope.launch { CallWorker.invite(call.chat, call.ref.id) }
                                            }
                                        }.addOnFailureListener { fail() }
                                } else {
                                    call.ref
                                        .update(mapOf("state" to "accepted", "device" to call.device, "answer" to sdp))
                                        .addOnFailureListener { end(call, false, "Вызов уже недоступен") }
                                }
                            }
                        }, { state ->
                            when (state) {
                                "connected" -> {
                                    if (call.connectedAt == null) call.connectedAt = SystemClock.elapsedRealtime()
                                    call.connected = true
                                }

                                "failed", "closed" -> {
                                    fail()
                                }
                            }
                        })
                }
            }
            val permission =
                rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    if (it) start() else end(call, true, "Для звонка нужен доступ к микрофону")
                }

            fun requestMic() {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
                ) {
                    start()
                } else {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            LaunchedEffect(call) {
                if (call.offer == null) requestMic() else listen()
            }
            LaunchedEffect(call.accepted) {
                delay(if (call.accepted) 25_000 else (call.expires - System.currentTimeMillis()).coerceAtLeast(0))
                if (!call.connected) end(call, true, if (call.accepted) "Не удалось установить соединение" else "Нет ответа")
            }
            var speaker by remember { mutableStateOf(false) }
            var seconds by remember { mutableStateOf(0L) }
            if (call.started) {
                val audio = remember { context.getSystemService(AudioManager::class.java) }
                DisposableEffect(audio) {
                    val previousMode = audio.mode
                    val previousSpeaker = audio.isSpeakerphoneOn
                    audio.mode = AudioManager.MODE_IN_COMMUNICATION
                    onDispose {
                        audio.isSpeakerphoneOn = previousSpeaker
                        audio.mode = previousMode
                    }
                }
                LaunchedEffect(speaker) { audio.isSpeakerphoneOn = speaker }
            }
            LaunchedEffect(call.connected) {
                if (call.connected) {
                    val since = SystemClock.elapsedRealtime()
                    while (true) {
                        seconds = (SystemClock.elapsedRealtime() - since) / 1000
                        delay(1000)
                    }
                }
            }
            Dialog(onDismissRequest = { end(call, true) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                Column(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF101014)).padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(call.name, call.peer, size = 200.dp, photoVersion = call.avatarVersion)
                        Spacer(Modifier.height(20.dp))
                        Text(call.name, color = Color.White, fontSize = 32.sp)
                    }
                    Text(
                        when {
                            call.connected -> "%02d:%02d".format(seconds / 60, seconds % 60)
                            call.accepted || (call.offer != null && call.started) -> "Соединение…"
                            call.offer != null -> "Входящий аудиозвонок"
                            else -> "Вызов…"
                        },
                        color = Color.LightGray,
                        fontSize = 18.sp,
                    )
                    Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
                        if (call.offer != null && !call.started) {
                            CallControl("Отклонить", Icons.Default.CallEnd, Color(0xFFD93636)) { end(call, true) }
                            CallControl("Ответить", Icons.Default.Call, Color(0xFF25B85A), ::requestMic)
                        } else {
                            CallControl(
                                if (call.muted) "Включить" else "Микрофон",
                                if (call.muted) Icons.Default.MicOff else Icons.Default.Mic,
                                Color.DarkGray,
                            ) {
                                call.muted = !call.muted
                                call.engine?.evaluateJavascript("mute(" + call.muted + ")", null)
                            }
                            CallControl(
                                if (speaker) "К уху" else "Динамик",
                                Icons.Default.VolumeUp,
                                if (speaker) Color(0xFF007AFF) else Color.DarkGray,
                            ) { speaker = !speaker }
                            CallControl("Завершить", Icons.Default.CallEnd, Color(0xFFD93636)) { end(call, true) }
                        }
                    }
                }
            }
        }
    }
    return { chat, peer, name ->
        if (active == null) {
            active =
                AudioCall(db.collection("calls").document(), chat, peer).also { call ->
                    call.name = name
                    db
                        .collection("users")
                        .document(peer)
                        .get()
                        .addOnSuccessListener { call.avatarVersion = it.getLong("avatarVersion") }
                }
        }
    }
}

@Composable
private fun CallControl(
    label: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, modifier = Modifier.size(72.dp).background(color, CircleShape)) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = Color.White, fontSize = 12.sp)
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun audioEngine(
    context: Context,
    offer: String?,
    servers: JSONArray,
    description: (String) -> Unit,
    state: (String) -> Unit,
): WebView {
    val handler = Handler(Looper.getMainLooper())
    return WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        addJavascriptInterface(
            object {
                @JavascriptInterface fun description(sdp: String) {
                    handler.post { description.invoke(sdp) }
                }

                @JavascriptInterface fun state(value: String) {
                    handler.post { state.invoke(value) }
                }
            },
            "Call",
        )
        webChromeClient =
            object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    if (request.origin.host == "calls.invalid" && PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources) {
                        request.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
                    } else {
                        request.deny()
                    }
                }
            }
        webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ) = true

                override fun onPageFinished(
                    view: WebView,
                    url: String,
                ) {
                    if (url ==
                        "https://calls.invalid/"
                    ) {
                        view.evaluateJavascript("start(" + (offer?.let(JSONObject::quote) ?: "null") + "," + servers + ")", null)
                    }
                }
            }
        val html =
            context.assets
                .open("audio-call.html")
                .bufferedReader()
                .use { it.readText() }
        loadDataWithBaseURL("https://calls.invalid/", html, "text/html", "UTF-8", null)
    }
}
