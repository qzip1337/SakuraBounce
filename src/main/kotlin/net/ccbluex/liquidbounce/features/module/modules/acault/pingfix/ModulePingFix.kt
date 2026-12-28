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
package net.ccbluex.liquidbounce.features.module.modules.acault.pingfix

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.common.ServerboundPongPacket

/**
 * PingFix - keeps the server-side latency accurate while other modules delay packets.
 *
 * Like FDPClient's PingFix, the replies to keep-alive / ping challenges are sent right away
 * instead of waiting in a delay queue. The server measures latency from keep-alive replies
 * (in 26.3 the pong reply handler is empty), so answering these packets immediately prevents
 * packet-delay modules (FireballLongJump, Blink, ...) from inflating the displayed ping.
 *
 * The reply is sent silently so it bypasses every outgoing packet listener (delay queues,
 * Disablers, etc.) and the original packet is cancelled so the reply is only sent once.
 */
object ModulePingFix : ClientModule(
    "PingFix", ModuleCategories.CUSTOM,
    aliases = listOf("LowPing", "PingBypass")
) {

    private val keepAlive by boolean("KeepAlive", true)

    private val ping by boolean("Ping", true)

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        if (event.isCancelled || event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        when (val packet = event.packet) {
            is ClientboundKeepAlivePacket -> if (keepAlive) {
                event.cancelEvent()
                sendPacketSilently(ServerboundKeepAlivePacket(packet.id))
            }

            is ClientboundPingPacket -> if (ping) {
                event.cancelEvent()
                sendPacketSilently(ServerboundPongPacket(packet.id))
            }
        }
    }

}
