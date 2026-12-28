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
package net.ccbluex.liquidbounce.features.module.modules.acault.music

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.config.ConfigSystem
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Minimal NetEase Cloud Music client.
 *
 * Only the plain `/api/` endpoints are used (no `weapi` encryption), which is enough for search, lyric, song url
 * and QR-code login. The session cookie is stored in `acault/netease.json` and sent with every request.
 */
@Suppress("TooManyFunctions")
object NeteaseApi {

    private const val BASE = "https://music.163.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val SESSION_FILE = "netease.json"
    private val SESSION_COOKIE_NAMES = listOf("MUSIC_U", "__csrf", "NMTID")

    /**
     * NetEase hands the session out as `Set-Cookie` headers (not as a JSON field) when the QR login completes,
     * so every response cookie is collected here and merged into the stored session afterwards.
     */
    private val sessionCookies = ConcurrentHashMap<String, String>()

    private val loginCookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            cookies.forEach { sessionCookies[it.name] = it.value }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .cookieJar(loginCookieJar)
        .build()

    private val sessionFile: File
        get() = File(ConfigSystem.rootFolder, SESSION_FILE)

    @Volatile
    var cookie: String = loadCookie()
        private set

    @Volatile
    var nickname: String? = null
        private set

    data class Track(
        val id: Long,
        val name: String,
        val artists: String,
        val album: String,
        val duration: Long,
        val fee: Int,
        val albumId: Long
    )

    data class LyricLine(val time: Long, val text: String, val translation: String?)

    data class QrPoll(val code: Int, val message: String, val loggedIn: Boolean)

    val isLoggedIn: Boolean
        get() = cookie.contains("MUSIC_U=")

    fun qrUrl(key: String): String = "$BASE/login?codekey=$key"

    suspend fun fetchQrKey(): String = withContext(Dispatchers.IO) {
        val body = JsonParser.parseString(
            post("/api/login/qrcode/unikey", FormBody.Builder().add("type", "1").build())
        ).asJsonObject

        body.get("unikey")?.asString ?: error("NetEase did not return a QR key")
    }

    suspend fun pollQr(key: String): QrPoll = withContext(Dispatchers.IO) {
        var json = pollRaw(key)
        absorbSession(json)

        if (codeOf(json) == 803 && !isLoggedIn) {
            // Some sessions only hand the cookie out on the follow-up poll, so ask once more before giving up.
            json = pollRaw(key)
            absorbSession(json)
        }

        if (isLoggedIn) {
            refreshProfile()
        }

        QrPoll(codeOf(json), json.get("message")?.asString ?: "", isLoggedIn)
    }

    private fun pollRaw(key: String): JsonObject = JsonParser.parseString(
        post("/api/login/qrcode/client/login", FormBody.Builder().add("key", key).add("type", "1").build())
    ).asJsonObject

    private fun codeOf(json: JsonObject): Int = json.get("code")?.asInt ?: -1

    private fun absorbSession(json: JsonObject) {
        if (codeOf(json) != 803) {
            return
        }

        val merged = mergeSession(json.get("cookie")?.asString.orEmpty(), jarSession())

        if (merged.contains("MUSIC_U=")) {
            cookie = merged
            saveCookie(merged)
        }
    }

    private fun jarSession(): String = SESSION_COOKIE_NAMES
        .mapNotNull { name -> sessionCookies[name]?.let { "$name=$it" } }
        .joinToString("; ")

    private fun mergeSession(fromJson: String, fromJar: String): String =
        (fromJson.split(';') + fromJar.split(';'))
            .map { it.trim() }
            .filter { it.contains('=') }
            .distinctBy { it.substringBefore('=') }
            .joinToString("; ")

    suspend fun refreshProfile() = withContext(Dispatchers.IO) {
        if (!isLoggedIn) {
            nickname = null
            return@withContext
        }

        runCatching {
            val json = JsonParser.parseString(get("/api/nuser/account/get")).asJsonObject
            val profile = json.getAsJsonObject("profile")
            nickname = profile?.get("nickname")?.asString
        }
    }

    suspend fun logout() {
        cookie = ""
        nickname = null
        sessionFile.delete()
    }

    suspend fun search(query: String, limit: Int): List<Track> = withContext(Dispatchers.IO) {
        val url = "/api/search/get?s=${encode(query)}&type=1&limit=${limit.coerceIn(1, 50)}&offset=0"
        val json = JsonParser.parseString(get(url)).asJsonObject
        val songs = json.getAsJsonObject("result")?.getAsJsonArray("songs") ?: return@withContext emptyList()

        songs.mapNotNull { element ->
            runCatching {
                val song = element.asJsonObject
                val artists = song.getAsJsonArray("artists")
                    ?.joinToString("/") { it.asJsonObject.get("name")?.asString ?: "" }
                    ?: ""
                val album = song.getAsJsonObject("album")

                Track(
                    id = song.get("id").asLong,
                    name = song.get("name")?.asString ?: "",
                    artists = artists,
                    album = album?.get("name")?.asString ?: "",
                    duration = song.get("duration")?.asLong ?: 0L,
                    fee = song.get("fee")?.asInt ?: 0,
                    albumId = album?.get("id")?.asLong ?: 0L
                )
            }.getOrNull()
        }
    }

    suspend fun songUrl(id: Long, bitrate: Int = 320000): String? = withContext(Dispatchers.IO) {
        val json = JsonParser.parseString(
            get("/api/song/enhance/player/url?id=$id&ids=%5B$id%5D&br=$bitrate")
        ).asJsonObject

        json.getAsJsonArray("data")
            ?.firstOrNull()
            ?.asJsonObject
            ?.get("url")
            ?.takeIf { !it.isJsonNull }
            ?.asString
    }

    suspend fun lyric(id: Long): List<LyricLine> = withContext(Dispatchers.IO) {
        val json = JsonParser.parseString(get("/api/song/lyric?os=pc&id=$id&lv=-1&kv=-1&tv=-1")).asJsonObject

        val main = json.getAsJsonObject("lrc")?.get("lyric")?.asString ?: return@withContext emptyList()
        val translation = json.getAsJsonObject("tlyric")?.get("lyric")?.asString
        val translatedByTime = parseLrc(translation).associate { it.time to it.text }

        parseLrc(main).map { line ->
            LyricLine(line.time, line.text, translatedByTime[line.time])
        }
    }

    private fun parseLrc(raw: String?): List<LyricLine> {
        if (raw.isNullOrBlank()) {
            return emptyList()
        }

        val stamp = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
        val lines = mutableListOf<LyricLine>()

        for (line in raw.lineSequence()) {
            val matches = stamp.findAll(line).toList()

            if (matches.isEmpty()) {
                continue
            }

            val text = line.substring(matches.last().range.last + 1).trim()

            for (match in matches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fraction = match.groupValues[3]
                val millis = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100
                    2 -> fraction.toLong() * 10
                    else -> fraction.toLong()
                }

                lines += LyricLine((minutes * 60 + seconds) * 1000 + millis, text, null)
            }
        }

        return lines.sortedBy { it.time }
    }

    private fun get(path: String): String {
        val request = Request.Builder()
            .url(BASE + path)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE/")
            .header("Cookie", cookies())
            .build()

        return http.newCall(request).execute().use { response ->
            response.body?.string() ?: error("Empty response from NetEase")
        }
    }

    private fun post(path: String, body: FormBody): String {
        val request = Request.Builder()
            .url(BASE + path)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE/")
            .header("Cookie", cookies())
            .post(body)
            .build()

        return http.newCall(request).execute().use { response ->
            response.body?.string() ?: error("Empty response from NetEase")
        }
    }

    private fun cookies(): String {
        val merged = mergeSession(jarSession(), cookie)

        return if (merged.isBlank()) "os=pc; appver=2.9.7" else "$merged; os=pc; appver=2.9.7"
    }

    private fun loadCookie(): String = runCatching {
        val file = File(ConfigSystem.rootFolder, SESSION_FILE)

        if (!file.exists()) {
            ""
        } else {
            JsonParser.parseString(file.readText()).asJsonObject.get("cookie")?.asString ?: ""
        }
    }.getOrDefault("")

    private fun saveCookie(value: String) {
        runCatching {
            sessionFile.parentFile?.mkdirs()
            sessionFile.writeText("""{"cookie":"$value"}""")
        }
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

}
