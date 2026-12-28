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

package net.ccbluex.liquidbounce.features.module.modules.acault.smoothsetback

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/**
 * SmoothSetback
 *
 * When the server corrects our position (a setback, a rubber band, a teleport confirm, a grim "setback"), vanilla
 * snaps the camera to the new spot inside a single frame. That looks and feels like a teleport, which makes it very
 * hard to keep track of where you actually are.
 *
 * This module keeps the *server* position exactly as the server wants it (the player entity, the hitbox and every
 * outgoing packet stay untouched) and only slides the camera back over a few ticks: it starts at the old position,
 * accelerates, and lands on the corrected one. Because only the camera is moved, the view never rotates - the head
 * stays where you pointed it.
 *
 * Only corrections on the horizontal plane (and a damped vertical one) are smoothed, so falling into the void or
 * being teleported across the world still snaps instantly instead of sliding through the terrain.
 */
object ModuleSmoothSetback : ClientModule(
    "SmoothSetback",
    ModuleCategories.RENDER,
    aliases = listOf("SmoothPull", "SetbackSlide", "RubberBand")
) {

    private val minDistance by float("MinDistance", 1.0f, 0.2f..8.0f, "blocks")
    private val maxDistance by float("MaxDistance", 8.0f, 1.0f..32.0f, "blocks")
    private val duration by int("Duration", 7, 2..20, "ticks")
    private val vertical by float("Vertical", 0.4f, 0f..1f)
    private val debug by boolean("Debug", false)

    /**
     * Position we were standing on before the correction arrived. Consumed on the next tick, when the entity has
     * already been moved to the corrected spot.
     */
    private var pendingFrom: Vec3? = null

    private var startOffset: Vec3 = Vec3.ZERO
    private var elapsed = 0
    private var total = 0

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING || event.isCancelled) {
            return@handler
        }

        if (event.packet is ClientboundPlayerPositionPacket) {
            pendingFrom = player.position()
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val from = pendingFrom

        if (from != null) {
            pendingFrom = null
            begin(from)
        }

        if (total > 0) {
            elapsed++

            if (elapsed >= total) {
                reset()
            }
        }
    }

    /**
     * @return the camera offset for this frame, [Vec3.ZERO] when no correction is in flight.
     */
    @JvmStatic
    fun offset(partialTicks: Float): Vec3 {
        if (total <= 0 || elapsed >= total) {
            return Vec3.ZERO
        }

        val ratio = ((elapsed + partialTicks) / total.toFloat()).coerceIn(0f, 1f)

        // Squared fall off: the camera lingers at the old spot for a moment and then accelerates towards the
        // corrected one, which is the "sprinting back" feel instead of a hard teleport.
        val remaining = 1f - ratio * ratio

        if (remaining <= 0f) {
            return Vec3.ZERO
        }

        return startOffset.scale(remaining.toDouble())
    }

    private fun begin(from: Vec3) {
        val delta = from.subtract(player.position())
        val length = delta.length()
        val horizontal = sqrt(delta.x * delta.x + delta.z * delta.z)

        if (horizontal < minDistance && length < minDistance) {
            return
        }

        if (length > maxDistance) {
            log("correction of ${"%.1f".format(length)} blocks is too large to smooth")
            return
        }

        startOffset = Vec3(delta.x, delta.y * vertical, delta.z)
        elapsed = 0
        total = duration
        log("smoothing ${"%.1f".format(length)} blocks over $duration ticks")
    }

    private fun reset() {
        startOffset = Vec3.ZERO
        elapsed = 0
        total = 0
    }

    private fun log(message: String) {
        if (debug) {
            chat("§7[SmoothSetback] §f$message")
        }
    }

    override fun onDisabled() {
        pendingFrom = null
        reset()
    }

}
