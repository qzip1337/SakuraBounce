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

package net.ccbluex.liquidbounce.features.module.modules.acault.s08freeze

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.isSingleplayer
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.phys.Vec3

/**
 * S08Freeze
 *
 * While enabled we stay in the "S08 state": the server has sent a teleport (S08) that we never confirm.
 * Vanilla ignores every movement packet while a teleport is awaiting confirmation and re-sends the teleport
 * every 20 ticks, so the server keeps us at the teleport position but still accepts our rotation and attacks
 * (we can still hit people).
 *
 * - Enabling sends one far-away position packet, which makes the vanilla server answer with "moved too quickly"
 *   and a teleport back to our real position (this enters the S08 state without needing a flag/setback).
 * - Every incoming teleport is applied locally with zeroed velocity and the vanilla handler is cancelled, so no
 *   accept packet is sent and the state is kept.
 * - Disabling confirms the last teleport, which leaves the S08 state and returns to vanilla handling.
 */
object ModuleS08Freeze : ClientModule("S08Freeze", ModuleCategories.CUSTOM) {

    private var teleportId = -1
    private var teleportX = 0.0
    private var teleportY = 0.0
    private var teleportZ = 0.0

    override fun onEnabled() {
        teleportId = -1

        val player = mc.player ?: return
        if (player.isPassenger || mc.isSingleplayer) {
            return
        }

        // Claims a position far away: the server answers with a teleport back to our actual position.
        sendPacketSilently(
            ServerboundMovePlayerPacket.Pos(
                player.x + FAR_CLAIM,
                player.y,
                player.z,
                player.onGround(),
                false
            )
        )
    }

    override fun onDisabled() {
        val id = teleportId
        teleportId = -1
        if (id < 0) {
            return
        }

        val player = mc.player ?: return
        sendPacketSilently(
            ServerboundAcceptTeleportationPacket(id, teleportX, teleportY, teleportZ, player.yRot, player.xRot)
        )
        player.setPos(teleportX, teleportY, teleportZ)
        player.deltaMovement = Vec3.ZERO
    }

    @Suppress("unused")
    private val teleportHandler = handler<PacketEvent>(priority = EventPriorityConvention.READ_FINAL_STATE) { event ->
        if (event.origin != TransferOrigin.INCOMING || event.isCancelled) {
            return@handler
        }

        val packet = event.packet as? ClientboundPlayerPositionPacket ?: return@handler
        val absolute = PositionMoveRotation.calculateAbsolute(
            PositionMoveRotation.of(player),
            packet.change,
            packet.relatives
        )

        player.setPos(absolute.position)
        player.deltaMovement = Vec3.ZERO

        teleportId = packet.id
        teleportX = absolute.position.x
        teleportY = absolute.position.y
        teleportZ = absolute.position.z

        // No accept packet: the teleport stays pending, which keeps us in the S08 state.
        event.cancelEvent()
    }

    private const val FAR_CLAIM = 1000.0

}
