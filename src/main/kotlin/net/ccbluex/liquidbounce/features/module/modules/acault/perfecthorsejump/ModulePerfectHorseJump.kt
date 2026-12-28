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
package net.ccbluex.liquidbounce.features.module.modules.acault.perfecthorsejump

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket

/**
 * PerfectHorseJump - always jumps with the full horse jump power.
 *
 * The client charges a riding jump between 0 and 100 and sends that charge in the
 * `START_RIDING_JUMP` player command. This module rewrites the outgoing charge to the configured
 * power, so every release of the jump key is a perfect jump.
 *
 * Ported from EDNeko's PerfectHorseJump.
 */
object ModulePerfectHorseJump : ClientModule(
    "PerfectHorseJump",
    ModuleCategories.MOVEMENT,
    aliases = listOf("HorseJump", "PerfectJump")
) {

    private val power by int("Power", 100, 0..100, "%")

    /**
     * Sending the rewritten packet fires [PacketEvent] again, this guard keeps it from being
     * rewritten (and cancelled) forever.
     */
    private var rewriting = false

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        if (rewriting || event.isCancelled || event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        val packet = event.packet as? ServerboundPlayerCommandPacket ?: return@handler

        if (packet.action != ServerboundPlayerCommandPacket.Action.START_RIDING_JUMP) {
            return@handler
        }

        if (packet.data >= power) {
            return@handler
        }

        event.cancelEvent()

        rewriting = true
        try {
            network.send(
                ServerboundPlayerCommandPacket(
                    player,
                    ServerboundPlayerCommandPacket.Action.START_RIDING_JUMP,
                    power
                )
            )
        } finally {
            rewriting = false
        }
    }

}
