package net.ccbluex.liquidbounce.features.module.modules.acault.irc

import net.ccbluex.liquidbounce.event.events.ChatSendEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.logger
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundInteractPacket

/**
 * Announces this client on an IRC channel and collects everybody else doing the same.
 *
 * The roster built here is used to tag friendly players in blue and to stop attacking them.
 * No chat message is relayed into or out of Minecraft.
 */
object ModuleIrc : ClientModule("IRC", ModuleCategories.CUSTOM) {
    private const val ANNOUNCE_PREFIX = "acault:hello "

    /**
     * Fixed server: the address and port are not exposed as settings so they cannot be pointed
     * elsewhere, and the connection is always plain IRC without TLS.
     */
    private const val IRC_HOST = "acaultirc.ccwu.cc"
    private const val IRC_PORT = 6667

    private val channel by text("Channel", "#acault")
    private val nickName by text("Nick", "acault")
    private val announceInterval by int("AnnounceInterval", 30, 5..300, "s")
    private val sendCommands by boolean("SendCommands", true)
    private val commandPrefix by text("CommandPrefix", "!")
    private val debug by boolean("Debug", true)

    private var client: IrcClient? = null
    private var ticksUntilAnnounce = 0
    private var announcedFor: String? = null

    override fun onEnabled() {
        announcedFor = null
        ticksUntilAnnounce = 0

        val connection = IrcClient(
            host = IRC_HOST,
            port = IRC_PORT,
            useTls = false,
            nickName = nickName,
            channel = channel,
            debug = false,
            onJoined = ::announce,
            onMessage = ::onIrcMessage,
            onNotice = ::onIrcNotice,
            onClosed = ::onIrcClosed,
        )
        client = connection

        if (!connection.connect()) {
            logger.warn("[IRC] unable to connect to {}:{}", IRC_HOST, IRC_PORT)
            client = null
            disableLater()
        }
    }

    override fun onDisabled() {
        client?.disconnect()
        client = null
        ticksUntilAnnounce = 0
        announcedFor = null
        IrcRoster.clear()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (client == null) {
            return@handler
        }

        // The channel join happens before a world is loaded, so keep announcing once a player exists.
        val name = mc.player?.gameProfile?.name

        if (name != null && name != announcedFor) {
            announcedFor = name
            ticksUntilAnnounce = 0
        }

        if (ticksUntilAnnounce-- > 0) {
            return@handler
        }

        ticksUntilAnnounce = announceInterval * 20
        IrcRoster.prune()
        announce()
    }

    /**
     * Messages starting with the command prefix are sent to the IRC channel instead of the server,
     * so channel administration (!ban, !op, ...) can be used straight from the Minecraft chat.
     */
    @Suppress("unused")
    private val commandHandler = handler<ChatSendEvent> { event ->
        val connection = client ?: return@handler
        val prefix = commandPrefix

        if (!sendCommands || prefix.isEmpty() || !event.message.startsWith(prefix)) {
            return@handler
        }

        event.cancelEvent()
        connection.sendPrivmsg(event.message.trim())
    }

    /**
     * Last line of defence: never let an attack packet for a roster member leave the client,
     * no matter which module or call path produced it.
     */
    @Suppress("unused")
    private val attackGuard = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        val entityId = when (val packet = event.packet) {
            is ServerboundAttackPacket -> packet.entityId
            is ServerboundInteractPacket -> packet.entityId
            else -> return@handler
        }

        val target = mc.level?.getEntity(entityId) ?: return@handler

        if (!IrcRoster.isMember(target)) {
            return@handler
        }

        event.cancelEvent()

        if (debug) {
            chat("§9[IRC] §7拦住了对 §b${target.name.string} §7的攻击")
        }
    }

    private fun announce() {
        val name = mc.player?.gameProfile?.name ?: return

        IrcRoster.report(name)
        client?.sendPrivmsg(ANNOUNCE_PREFIX + name)
    }

    private fun onIrcMessage(text: String) {
        val index = text.indexOf(ANNOUNCE_PREFIX)

        if (index < 0) {
            return
        }

        val name = text.substring(index + ANNOUNCE_PREFIX.length).trim().substringBefore(' ')

        if (IrcRoster.report(name) && debug) {
            chat("§9[IRC] §b+$name §7(自己人 ${IrcRoster.size()})")
        }
    }

    private fun onIrcNotice(text: String) {
        chat("§9[IRC] §7$text")
    }

    private fun onIrcClosed(reason: String) {
        logger.info("[IRC] closed: {}", reason)
        disableLater()
    }

    private fun disableLater() {
        mc.execute { enabled = false }
    }
}
