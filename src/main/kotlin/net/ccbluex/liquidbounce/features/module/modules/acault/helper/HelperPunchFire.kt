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
package net.ccbluex.liquidbounce.features.module.modules.acault.helper

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.interaction
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.util.Mth
import net.minecraft.world.level.block.BaseFireBlock
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt

/**
 * Helper PunchFire
 *
 * Looks at the fire the player is standing in and punches it out, the same way a player would click it.
 */
object HelperPunchFire : ToggleableValueGroup(ModuleHelper, "PunchFire", true) {

    private val range by float("Range", 3f, 1f..4.5f, "blocks")
    private val interval by int("Interval", 5, 0..40, "ticks")
    private val maxTryCount by int("MaxTryCount", 5, 1..20)

    private val rotations = tree(RotationsValueGroup(this))
    private val timer = Chronometer()

    private var target: BlockPos? = null
    private var aim: Rotation? = null
    private var attempts = 0

    override fun onEnabled() {
        target = null
        aim = null
        attempts = 0
        timer.reset(0)
    }

    override fun onDisabled() {
        target = null
        aim = null
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        target = null
        aim = null
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        if (!player.isOnFire || attempts >= maxTryCount) {
            target = null
            aim = null
            return@handler
        }

        if (!timer.hasElapsed(interval.toLong() * 50L)) {
            return@handler
        }

        val firePos = findFire() ?: return@handler
        val rotation = Rotation.lookingAt(Vec3.atCenterOf(firePos), player.eyePosition)

        target = firePos
        aim = rotation

        RotationManager.setRotationTarget(
            rotation,
            valueGroup = rotations,
            priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
            provider = HelperPunchFire
        )
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!player.isOnFire) {
            attempts = 0
            target = null
            aim = null
            timer.reset()
            return@handler
        }

        val firePos = target ?: return@handler
        val rotation = aim ?: return@handler

        if (!isRotationApplied(rotation)) {
            return@handler
        }

        if (player.eyePosition.distanceTo(Vec3.atCenterOf(firePos)) > range + 0.5) {
            target = null
            aim = null
            return@handler
        }

        if (world.getBlockState(firePos).block !is BaseFireBlock) {
            target = null
            aim = null
            return@handler
        }

        punch(firePos)

        attempts++
        target = null
        aim = null
        timer.reset()
    }

    private fun punch(pos: BlockPos) {
        val eyes = player.eyePosition
        val face = Direction.getNearest(
            (eyes.x - pos.x - 0.5).roundToInt(),
            (eyes.y - pos.y - 0.5).roundToInt(),
            (eyes.z - pos.z - 0.5).roundToInt(),
            Direction.UP
        ) ?: Direction.UP

        SwingMode.DO_NOT_HIDE.attackSwing()

        interaction.startPrediction(world) { sequence ->
            interaction.destroyBlock(pos)
            ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face, sequence)
        }

        interaction.startPrediction(world) { sequence ->
            ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face, sequence)
        }
    }

    private fun isRotationApplied(rotation: Rotation): Boolean {
        val server = RotationManager.serverRotation
        val yaw = Mth.abs(Mth.wrapDegrees(server.yRot - rotation.yRot))
        val pitch = Mth.abs(Mth.wrapDegrees(server.xRot - rotation.xRot))
        return yaw <= APPLIED_ANGLE && pitch <= APPLIED_ANGLE
    }

    private fun findFire(): BlockPos? {
        val origin = player.blockPosition()
        var best: BlockPos? = null
        var bestDistance = Double.MAX_VALUE

        for (dx in -2..2) {
            for (dz in -2..2) {
                for (dy in -1..1) {
                    val pos = origin.offset(dx, dy, dz)

                    if (world.getBlockState(pos).block !is BaseFireBlock) {
                        continue
                    }

                    val distance = pos.distToCenterSqr(player.eyePosition)

                    if (distance > (range + 0.5) * (range + 0.5) || distance >= bestDistance) {
                        continue
                    }

                    best = pos
                    bestDistance = distance
                }
            }
        }

        return best
    }

    private const val APPLIED_ANGLE = 2f

}
