package io.github.valerait.ghostlink.core.data

import io.github.valerait.ghostlink.core.model.DeviceId
import io.github.valerait.ghostlink.core.model.GhostlinkError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal class WorkerDeviceSession(
    private val url: String,
    private val deviceId: DeviceId,
    private val http: HttpClient,
) {
    suspend fun exchange(passwordToken: String): String? {
        val response =
            http.post("${url.trimEnd('/')}/sessions/exchange") {
                header(HttpHeaders.Authorization, "Bearer $passwordToken")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(ExchangeRequest(deviceId.value)))
            }
        if (response.status != HttpStatusCode.OK) {
            throw GhostlinkError.PermissionDenied(IllegalStateException("Session exchange returned ${response.status.value}"))
        }
        return Json.decodeFromString<ExchangeResponse>(response.bodyAsText()).customToken
    }

    @Serializable
    private class ExchangeRequest(
        val deviceId: String,
    )

    @Serializable
    private class ExchangeResponse(
        val customToken: String?,
    )
}
