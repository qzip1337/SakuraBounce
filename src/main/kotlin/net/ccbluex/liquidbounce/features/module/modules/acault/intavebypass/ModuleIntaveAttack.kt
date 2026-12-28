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

package net.ccbluex.liquidbounce.features.module.modules.acault.intavebypass

import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import kotlin.random.Random

/**
 * IntaveAttack
 *
 * `PreAttackHeuristic` expects the attack to be preceded by a rotation packet for the angle that is being attacked
 * with - killing a packet that arrives "out of nowhere" with an angle the server never saw. KillAura normally rotates
 * on the same tick, but a fast target switch, a click on a different entity or the very first attack of a fight can
 * produce an attack with no matching rotation.
 *
 * Instead of blocking the attack (which is what a naive "anti-flag" would do), the attack is re-sent behind a fresh
 * rotation packet for the exact aim we are attacking with. The total amount of flying packets per tick is unchanged:
 * the injection is skipped when a rotation was already sent on this tick.
 */
object ModuleIntaveAttack : ClientModule(
    "IntaveAttack",
    ModuleCategories.CUSTOM,
    aliases = listOf("IntaveSwing", "PreAttackFix")
) {

    private val injectRotation by boolean("InjectRotation", true)
    private val minRotationTicks by int("MinRotationTicks", 2, 1..10, "ticks")

    private var lastRotationTick = Int.MIN_VALUE
    private var rewriting = false

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = FIRST_PRIORITY) { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled || rewriting) {
            return@handler
        }

        val packet = event.packet

        if (packet is ServerboundMovePlayerPacket) {
            if (packet.hasRotation()) {
                lastRotationTick = player.tickCount
            }
            return@handler
        }

        if (packet !is ServerboundAttackPacket || !injectRotation) {
            return@handler
        }

        val age = player.tickCount - lastRotationTick

        if (lastRotationTick != Int.MIN_VALUE && age <= minRotationTicks) {
            return@handler
        }

        val yaw = player.yRot + (Random.nextFloat() * 2f - 1f) * INJECT_NOISE
        val pitch = (player.xRot + (Random.nextFloat() * 2f - 1f) * INJECT_NOISE).coerceIn(-89f, 89f)

        event.cancelEvent()
        rewriting = true
        try {
            network.send(
                ServerboundMovePlayerPacket.Rot(yaw, pitch, player.onGround(), player.horizontalCollision)
            )
            network.send(packet)
            lastRotationTick = player.tickCount
        } finally {
            rewriting = false
        }
    }

    private const val INJECT_NOISE = 0.12f

}
