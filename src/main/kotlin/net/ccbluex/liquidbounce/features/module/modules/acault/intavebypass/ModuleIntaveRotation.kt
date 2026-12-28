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

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.util.Mth
import kotlin.random.Random

/**
 * IntaveRotation
 *
 * Intave's killaura heuristics look at the *shape* of the rotation stream rather than at where you aim:
 *
 * - `RotationExactHeuristic` flags a rotation that is exactly the perfect aim angle (float equality) right after an
 *   attack.
 * - `RotationModuloResetHeuristic` flags yaw jumps that land on a rounded value while the target stays in sight.
 * - `RotationSensitivityHeuristic` / `RotationStandardDeviationHeuristic` look for deltas that are too uniform - a
 *   constant offset added to every packet is a pattern in itself, so the noise magnitude is varied as well.
 *
 * Everything here only changes the packet, never the client rotation, so aiming and hit registration are unaffected
 * beyond a fraction of a degree.
 */
object ModuleIntaveRotation : ClientModule(
    "IntaveRotation",
    ModuleCategories.CUSTOM,
    aliases = listOf("Intave", "AntiIntaveRotation")
) {

    private val rotationNoise by float("RotationNoise", 0.15f, 0f..1f, "°")
    private val noiseVariance by float("NoiseVariance", 0.5f, 0f..1f)
    private val avoidRounded by boolean("AvoidRounded", true)
    private val avoidAxis by boolean("AvoidAxis", true)
    private val pitchLimit by float("PitchLimit", 89.5f, 80f..90f, "°")

    private var rewriting = false

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled || rewriting) {
            return@handler
        }

        val packet = event.packet as? ServerboundMovePlayerPacket ?: return@handler

        if (!packet.hasRotation()) {
            return@handler
        }

        val yaw = nudgeYaw(packet.getYRot(0f))
        val pitch = nudgePitch(packet.getXRot(0f))

        if (yaw == packet.getYRot(0f) && pitch == packet.getXRot(0f)) {
            return@handler
        }

        val replacement = if (packet.hasPosition()) {
            ServerboundMovePlayerPacket.PosRot(
                player.position(), yaw, pitch, packet.isOnGround, packet.horizontalCollision()
            )
        } else {
            ServerboundMovePlayerPacket.Rot(yaw, pitch, packet.isOnGround, packet.horizontalCollision())
        }

        event.cancelEvent()
        rewriting = true
        try {
            network.send(replacement)
        } finally {
            rewriting = false
        }
    }

    private fun nudgeYaw(value: Float): Float {
        var result = value + randomNoise()

        if (avoidRounded && nearStep(result, ROUNDED_STEP)) {
            result += ROUNDED_PUSH
        }

        // Yaw values of exactly 0/90/180 are the ones snap-reset heuristics look for.
        if (avoidAxis && nearStep(result, AXIS_STEP)) {
            result += AXIS_PUSH
        }

        return result
    }

    private fun nudgePitch(value: Float): Float {
        var result = value + randomNoise()

        if (avoidRounded && nearStep(result, ROUNDED_STEP)) {
            result += ROUNDED_PUSH
        }

        return result.coerceIn(-pitchLimit, pitchLimit)
    }

    /**
     * Noise whose magnitude changes every packet: a fixed offset produces a constant delta, which is exactly what the
     * standard-deviation heuristic looks for.
     */
    private fun randomNoise(): Float {
        if (rotationNoise <= 0f) {
            return 0f
        }

        val scale = 1f - noiseVariance * Random.nextFloat()
        return (Random.nextFloat() * 2f - 1f) * rotationNoise * scale
    }

    private fun nearStep(value: Float, step: Float): Boolean {
        val offset = Mth.positiveModulo(value, step)
        return offset < STEP_EPSILON || offset > step - STEP_EPSILON
    }

    private const val ROUNDED_STEP = 45f
    private const val AXIS_STEP = 90f
    private const val STEP_EPSILON = 0.05f
    private const val ROUNDED_PUSH = 0.07f
    private const val AXIS_PUSH = 0.11f

}
