package org.churchpresenter.server

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.churchpresenter.settings.utils.Constants

internal fun Route.hymnRoutes(
    server: CompanionServer,
    json: Json,
    scope: CoroutineScope,
) {
    get(Constants.ENDPOINT_HYMNS) {
        if (!server.checkApiKey(call)) return@get
        val query = call.request.queryParameters["query"].orEmpty().trim()
        val catalog = server._hymnCatalog.value
        val filtered = if (query.isEmpty()) catalog.hymns else catalog.hymns.filter {
            it.number.contains(query, ignoreCase = true) || it.title.contains(query, ignoreCase = true)
        }
        call.respond(HymnCatalogResponse(filtered, filtered.size))
    }
    post(Constants.ENDPOINT_HYMN_SELECT) {
        if (!call.checkPlaybackAllowed(server)) return@post
        val number = call.parameters["number"] ?: run {
            call.respond(HttpStatusCode.BadRequest, """{"ok":false,"reason":"missing_number"}""")
            return@post
        }
        scope.launch { server.onHymnSelect.emit(HymnSelectRequest(number)) }
        call.respondText("""{"ok":true}""", ContentType.Application.Json)
    }
    post(Constants.ENDPOINT_HYMN_PLAY) {
        if (!call.checkPlaybackAllowed(server)) return@post
        val number = call.parameters["number"] ?: run {
            call.respond(HttpStatusCode.BadRequest, """{"ok":false,"reason":"missing_number"}""")
            return@post
        }
        val body = runCatching { json.decodeFromString(HymnPlayRequest.serializer(), call.receiveText()) }.getOrNull()
        val audio = body?.audio?.lowercase()?.takeIf { it == "piano" || it == "vocal" || it == "none" } ?: "none"
        scope.launch { server.onHymnPlay.emit(HymnPlayRequest(number, audio)) }
        call.respondText("""{"ok":true}""", ContentType.Application.Json)
    }
    post(Constants.ENDPOINT_HYMN_AUDIO) {
        if (!call.checkPlaybackAllowed(server)) return@post
        val number = call.parameters["number"] ?: run {
            call.respond(HttpStatusCode.BadRequest, """{"ok":false,"reason":"missing_number"}""")
            return@post
        }
        val body = runCatching { json.decodeFromString(HymnAudioRequest.serializer(), call.receiveText()) }.getOrNull()
        val cmd = body?.command?.lowercase() ?: ""
        if (cmd !in setOf("play", "pause", "stop", "seek")) {
            call.respond(HttpStatusCode.BadRequest, """{"ok":false,"reason":"invalid_command"}""")
            return@post
        }
        scope.launch { server.onHymnAudio.emit(HymnAudioRequest(cmd, body?.positionMs)) }
        call.respondText("""{"ok":true}""", ContentType.Application.Json)
    }
    post(Constants.ENDPOINT_HYMN_STOP) {
        if (!call.checkPlaybackAllowed(server)) return@post
        scope.launch { server.onHymnStop.emit(Unit) }
        call.respondText("""{"ok":true}""", ContentType.Application.Json)
    }
    post(Constants.ENDPOINT_HYMN_GOTO) {
        if (!call.checkPlaybackAllowed(server)) return@post
        val number = call.parameters["number"] ?: run {
            call.respond(HttpStatusCode.BadRequest, """{"ok":false,"reason":"missing_number"}""")
            return@post
        }
        val body = runCatching { json.decodeFromString(HymnGotoRequest.serializer(), call.receiveText()) }.getOrNull()
        val index = body?.slideIndex?.coerceAtLeast(0) ?: 0
        scope.launch { server.onHymnGoto.emit(HymnGotoRequest(number, index)) }
        call.respondText("""{"ok":true}""", ContentType.Application.Json)
    }
}

internal suspend fun ApplicationCall.checkPlaybackAllowed(server: CompanionServer): Boolean {
    if (!server.clientPlaybackEnabled || server.clientPlaybackModule != Constants.CLIENT_PLAYBACK_MODULE_HYMN) {
        respond(HttpStatusCode.Forbidden, """{"ok":false,"reason":"playback_disabled"}""")
        return false
    }
    if (!server.checkApiKey(this)) return false
    val clientId = request.headers[Constants.HEADER_DEVICE_ID].orEmpty()
    if (!server.permits(clientId, DevicePermission.CONTROL_PLAYBACK)) {
        respond(HttpStatusCode.Forbidden, """{"ok":false,"reason":"not_permitted"}""")
        return false
    }
    if (!server.claimPlaybackController(clientId)) {
        respond(HttpStatusCode.Conflict, """{"ok":false,"reason":"playback_busy"}""")
        return false
    }
    return true
}
