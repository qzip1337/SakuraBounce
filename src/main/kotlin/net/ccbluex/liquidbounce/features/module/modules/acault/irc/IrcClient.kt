package net.ccbluex.liquidbounce.features.module.modules.acault.irc

import net.ccbluex.liquidbounce.utils.client.logger
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Minimal plain-TCP IRC client used by [ModuleIrc].
 *
 * Only the small subset of RFC 1459 needed for a chat channel is implemented:
 * registration, joining a channel, sending and receiving PRIVMSG and answering PING.
 */
internal class IrcClient(
    private val host: String,
    private val port: Int,
    private val useTls: Boolean,
    private val nickName: String,
    private val channel: String,
    private val debug: Boolean,
    private val onJoined: () -> Unit,
    private val onMessage: (String) -> Unit,
    private val onNotice: (String) -> Unit,
    private val onClosed: (String) -> Unit,
) {
    private val writeLock = Any()

    @Volatile
    private var running = false

    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    private var nickRetries = 0

    fun connect(): Boolean {
        if (running) {
            return true
        }

        return try {
            val plainSocket = Socket()
            plainSocket.tcpNoDelay = true
            plainSocket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)

            val connection = if (useTls) {
                try {
                    (SSLSocketFactory.getDefault() as SSLSocketFactory)
                        .createSocket(plainSocket, host, port, true)
                } catch (sslFailure: Exception) {
                    logger.warn("[IRC] TLS handshake failed ({}), retrying in plain text", sslFailure.message)
                    Socket().apply {
                        tcpNoDelay = true
                        connect(InetSocketAddress(host, port), CONNECT_TIMEOUT)
                    }
                }
            } else {
                plainSocket
            }

            socket = connection
            writer = BufferedWriter(OutputStreamWriter(connection.getOutputStream(), Charsets.UTF_8))
            running = true
            nickRetries = 0

            sendRaw("NICK $nickName")
            sendRaw("USER $nickName 0 * :$nickName")

            thread(isDaemon = true, name = "acault-irc-reader") {
                readLoop(BufferedReader(InputStreamReader(connection.getInputStream(), Charsets.UTF_8)))
            }

            true
        } catch (exception: Exception) {
            logger.warn("[IRC] connect failed: {}", exception.message)
            closeQuietly()
            false
        }
    }

    fun disconnect() {
        if (running) {
            sendRaw("QUIT :acault")
        }

        running = false
        closeQuietly()
    }

    fun sendPrivmsg(message: String) {
        val safe = message.replace('\r', ' ').replace('\n', ' ')
        sendRaw("PRIVMSG $channel :$safe")
    }

    private fun readLoop(reader: BufferedReader) {
        try {
            while (running) {
                val line = reader.readLine() ?: break
                handleLine(line)
            }
        } catch (exception: Exception) {
            logger.warn("[IRC] read failed: {}", exception.message)
        } finally {
            val wasRunning = running
            running = false
            closeQuietly()

            if (wasRunning) {
                onClosed("连接已断开")
            }
        }
    }

    private fun handleLine(line: String) {
        debugLine("<- $line")

        if (line.startsWith("PING ")) {
            sendRaw("PONG " + line.removePrefix("PING "))
            return
        }

        val prefix = if (line.startsWith(":")) line.substring(1).substringBefore(' ') else ""
        val command = if (line.startsWith(":")) {
            line.substringAfter(' ').substringBefore(' ')
        } else {
            line.substringBefore(' ')
        }

        when (command.uppercase()) {
            "001", "376" -> sendRaw("JOIN $channel")
            "366" -> onJoined()
            "433", "437" -> retryNick()
            "PRIVMSG" -> handlePrivmsg(prefix, line)
            "NOTICE" -> handleNotice(line)
            "ERROR" -> onClosed(line.substringAfter(':', "服务器断开").trim())
        }
    }

    private fun handleNotice(line: String) {
        val payload = line.substringAfter(" :", "")
        if (payload.isNotEmpty()) {
            onNotice(payload)
        }
    }

    private fun handlePrivmsg(prefix: String, line: String) {
        val payload = line.substringAfter(" :", "")
        if (payload.isEmpty()) {
            return
        }

        val sender = prefix.substringBefore('!').ifEmpty { prefix }
        onMessage("$sender: $payload")
    }

    private fun retryNick() {
        if (nickRetries >= MAX_NICK_RETRIES) {
            onClosed("昵称已被占用")
            return
        }

        nickRetries++
        sendRaw("NICK $nickName$nickRetries")
    }

    private fun sendRaw(line: String) {
        debugLine("-> $line")

        synchronized(writeLock) {
            val output = writer ?: return

            runCatching {
                output.write(line)
                output.write("\r\n")
                output.flush()
            }
        }
    }

    private fun closeQuietly() {
        runCatching { writer?.close() }
        runCatching { socket?.close() }
        writer = null
        socket = null
    }

    private fun debugLine(line: String) {
        if (debug) {
            logger.info("[IRC] {}", line)
        }
    }

    private companion object {
        private const val CONNECT_TIMEOUT = 5_000
        private const val MAX_NICK_RETRIES = 3
    }
}
