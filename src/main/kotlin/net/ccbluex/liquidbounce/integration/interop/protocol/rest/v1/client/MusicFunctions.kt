/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
@file:Suppress("TooManyFunctions")

package net.ccbluex.liquidbounce.integration.interop.protocol.rest.v1.client

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import net.ccbluex.liquidbounce.features.module.modules.acault.music.MusicPlayerHost
import net.ccbluex.liquidbounce.features.module.modules.acault.music.MusicState
import net.ccbluex.liquidbounce.features.module.modules.acault.music.NeteaseApi
import net.ccbluex.liquidbounce.features.module.modules.acault.music.NeteaseApi.Track

// GET /api/v1/client/music/status
private fun Route.musicStatus() = get("/status") {
    if (NeteaseApi.nickname == null) {
        NeteaseApi.refreshProfile()
    }

    val body = JsonObject().apply {
        addProperty("loggedIn", NeteaseApi.isLoggedIn)
        addProperty("nickname", NeteaseApi.nickname)
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

// GET /api/v1/client/music/login/qr
private fun Route.musicLoginQr() = get("/login/qr") {
    val key = runCatching { NeteaseApi.fetchQrKey() }

    if (key.isFailure) {
        val error = JsonObject().apply {
            addProperty("error", key.exceptionOrNull()?.message ?: "unknown error")
        }
        call.respondText(error.toString(), ContentType.Application.Json, HttpStatusCode.BadGateway)
        return@get
    }

    val body = JsonObject().apply {
        addProperty("key", key.getOrThrow())
        addProperty("url", NeteaseApi.qrUrl(key.getOrThrow()))
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

// GET /api/v1/client/music/login/poll?key=...
private fun Route.musicLoginPoll() = get("/login/poll") {
    val key = call.request.queryParameters["key"]

    if (key.isNullOrBlank()) {
        call.respond(HttpStatusCode.BadRequest, "Missing key")
        return@get
    }

    val poll = runCatching { NeteaseApi.pollQr(key) }

    if (poll.isFailure) {
        val error = JsonObject().apply {
            addProperty("error", poll.exceptionOrNull()?.message ?: "unknown error")
        }
        call.respondText(error.toString(), ContentType.Application.Json, HttpStatusCode.BadGateway)
        return@get
    }

    val result = poll.getOrThrow()

    val body = JsonObject().apply {
        addProperty("code", result.code)
        addProperty("message", result.message)
        addProperty("loggedIn", result.loggedIn)
        addProperty("nickname", NeteaseApi.nickname)
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

// POST /api/v1/client/music/logout
private fun Route.musicLogout() = post("/logout") {
    NeteaseApi.logout()
    call.respond(HttpStatusCode.NoContent)
}

// GET /api/v1/client/music/search?query=...&limit=...
private fun Route.musicSearch() = get("/search") {
    val query = call.request.queryParameters["query"]

    if (query.isNullOrBlank()) {
        call.respondText("[]", ContentType.Application.Json)
        return@get
    }

    val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 20
    val tracks = NeteaseApi.search(query, limit)

    call.respondText(tracksToJson(tracks).toString(), ContentType.Application.Json)
}

// GET /api/v1/client/music/url?id=...
private fun Route.musicSongUrl() = get("/url") {
    val id = call.request.queryParameters["id"]?.toLongOrNull()

    if (id == null) {
        call.respond(HttpStatusCode.BadRequest, "Missing id")
        return@get
    }

    val url = NeteaseApi.songUrl(id)

    val body = JsonObject().apply {
        addProperty("url", url)
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

// GET /api/v1/client/music/lyric?id=...
private fun Route.musicLyric() = get("/lyric") {
    val id = call.request.queryParameters["id"]?.toLongOrNull()

    if (id == null) {
        call.respond(HttpStatusCode.BadRequest, "Missing id")
        return@get
    }

    val lines = JsonArray()

    for (line in NeteaseApi.lyric(id)) {
        lines.add(JsonObject().apply {
            addProperty("time", line.time)
            addProperty("text", line.text)
            addProperty("translation", line.translation)
        })
    }

    call.respondText(lines.toString(), ContentType.Application.Json)
}

private fun tracksToJson(tracks: List<Track>): JsonArray {
    val array = JsonArray()

    for (track in tracks) {
        array.add(JsonObject().apply {
            addProperty("id", track.id)
            addProperty("name", track.name)
            addProperty("artists", track.artists)
            addProperty("album", track.album)
            addProperty("duration", track.duration)
            addProperty("fee", track.fee)
        })
    }

    return array
}

// GET /api/v1/client/music/state
private fun Route.musicStateGet() = get("/state") {
    MusicPlayerHost.ensureStarted()

    val following = JsonArray()

    MusicState.following.forEach { following.add(it) }

    val queue = runCatching { JsonParser.parseString(MusicState.queue).asJsonArray }.getOrElse { JsonArray() }

    val body = JsonObject().apply {
        addProperty("title", MusicState.title)
        addProperty("artists", MusicState.artists)
        addProperty("trackId", MusicState.trackId)
        addProperty("line", MusicState.line)
        addProperty("translation", MusicState.translation)
        add("following", following)
        addProperty("playing", MusicState.playing)
        addProperty("position", MusicState.position)
        addProperty("duration", MusicState.duration)
        addProperty("index", MusicState.index)
        add("queue", queue)
        addProperty("volume", MusicState.volume)
        addProperty("showTranslation", MusicState.showTranslation)
        addProperty("hostAlive", MusicPlayerHost.isRunning)
        addProperty("lastPublish", MusicState.lastPublish)
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

// POST /api/v1/client/music/state
private fun Route.musicStatePost() = post("/state") {
    val body = runCatching { JsonParser.parseString(call.receiveText()).asJsonObject }.getOrNull()

    if (body == null) {
        call.respond(HttpStatusCode.BadRequest, "Malformed state")
        return@post
    }

    MusicState.title = body.get("title")?.asString ?: ""
    MusicState.artists = body.get("artists")?.asString ?: ""
    MusicState.trackId = body.get("trackId")?.asLong ?: 0L
    MusicState.line = body.get("line")?.asString ?: ""
    MusicState.translation = body.get("translation")?.asString ?: ""
    MusicState.following = body.getAsJsonArray("following")?.map { it.asString } ?: emptyList()
    MusicState.playing = body.get("playing")?.asBoolean ?: false
    MusicState.position = body.get("position")?.asLong ?: 0L
    MusicState.duration = body.get("duration")?.asLong ?: 0L
    MusicState.index = body.get("index")?.asInt ?: -1
    MusicState.queue = body.getAsJsonArray("queue")?.let { array ->
        JsonArray().also { target -> array.forEach { target.add(it) } }
    }?.toString() ?: "[]"
    MusicState.volume = body.get("volume")?.asFloat ?: 0.6F
    MusicState.showTranslation = body.get("showTranslation")?.asBoolean ?: true
    MusicState.lastPublish = System.currentTimeMillis()

    call.respond(HttpStatusCode.NoContent)
}

// POST /api/v1/client/music/command
private fun Route.musicCommandPost() = post("/command") {
    MusicPlayerHost.ensureStarted()

    val body = runCatching { JsonParser.parseString(call.receiveText()).asJsonObject }.getOrNull()

    if (body == null) {
        call.respond(HttpStatusCode.BadRequest, "Malformed command")
        return@post
    }

    MusicState.enqueueCommand(body.toString())

    call.respond(HttpStatusCode.NoContent)
}

// GET /api/v1/client/music/commands
private fun Route.musicCommandsGet() = get("/commands") {
    val array = JsonArray()

    for (command in MusicState.drainCommands()) {
        runCatching { JsonParser.parseString(command) }.getOrNull()?.let { array.add(it) }
    }

    call.respondText(array.toString(), ContentType.Application.Json)
}

// GET /api/v1/client/music/diag
private fun Route.musicDiag() = get("/diag") {
    val started = System.currentTimeMillis()
    val search = runCatching { NeteaseApi.search("jay", 3) }

    val body = JsonObject().apply {
        addProperty("loggedIn", NeteaseApi.isLoggedIn)
        addProperty("nickname", NeteaseApi.nickname)
        addProperty("cookieLength", NeteaseApi.cookie.length)
        addProperty("elapsedMs", System.currentTimeMillis() - started)
        addProperty("searchOk", search.isSuccess)
        addProperty("searchHits", search.getOrNull()?.size ?: -1)
        addProperty("searchError", search.exceptionOrNull()?.message)
    }

    call.respondText(body.toString(), ContentType.Application.Json)
}

internal fun Route.musicRoutes() = route("/music") {
    musicStatus()
    musicLoginQr()
    musicLoginPoll()
    musicLogout()
    musicSearch()
    musicSongUrl()
    musicLyric()
    musicStateGet()
    musicStatePost()
    musicCommandPost()
    musicCommandsGet()
    musicDiag()
}
