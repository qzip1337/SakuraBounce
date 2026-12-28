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
package net.ccbluex.liquidbounce.features.module.modules.acault.keeprange

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Keeps the player at the configured attack distance by dropping or reversing the movement input that would
 * otherwise walk straight into the target.
 *
 * Ported from Rise's KeepRange (aka S Tap).
 */
object ModuleKeepRange : ClientModule(
    "KeepRange",
    ModuleCategories.COMBAT,
    aliases = listOf("STap", "KeepDistance")
) {

    private val range by float("Range", 3f, 0f..6f, "blocks")
    private val mode by enumChoice("Mode", Mode.STOP)
    private val disableNearEdge by boolean("DisableNearEdge", true)
    private val edgeRange by int("EdgeRange", 1, 0..5, "blocks")
    private val comboToStart by int("ComboToStart", 2, 0..6, "hits")
    private val debug by boolean("Debug", false)

    private var nearEdge = false
    private var comboTicks = 0

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        nearEdge = findNearEdge()

        val target = selectTarget()

        if (target == null) {
            comboTicks = 0
            return@handler
        }

        if (target.hurtTime > 0) {
            comboTicks++
        }

        if (player.hurtTime > 0) {
            comboTicks = 0
        }
    }

    @Suppress("unused")
    private val inputHandler = handler<MovementInputEvent> { event ->
        val target = selectTarget()

        if (target == null || (nearEdge && disableNearEdge) || !comboReady()) {
            return@handler
        }

        val distance = hypot(target.x - player.x, target.z - player.z).toFloat()

        if (distance >= keepDistance() - DISTANCE_EPSILON) {
            return@handler
        }

        val awayX = player.x - target.x
        val awayZ = player.z - target.z
        val length = hypot(awayX, awayZ).toFloat()

        if (length < 0.001f) {
            return@handler
        }

        val yaw = Math.toRadians(player.yRot.toDouble())
        val forward = (awayX / length * -sin(yaw) + awayZ / length * cos(yaw)).toFloat()
        val sideways = (awayX / length * -cos(yaw) + awayZ / length * -sin(yaw)).toFloat()

        event.directionalInput = when (mode) {
            Mode.STOP -> cancelTowards(event.directionalInput, forward, sideways)
            Mode.BACKWARDS -> awayInput(forward, sideways)
        }
    }

    /**
     * Only removes the input components that would keep closing the distance, which is what a real player does
     * when tapping "S" instead of running into the enemy.
     */
    private fun cancelTowards(current: DirectionalInput, forward: Float, sideways: Float): DirectionalInput {
        return DirectionalInput(
            forwards = current.forwards && forward > -STRAFE_THRESHOLD,
            backwards = current.backwards && forward < STRAFE_THRESHOLD,
            left = current.left && sideways < STRAFE_THRESHOLD,
            right = current.right && sideways > -STRAFE_THRESHOLD
        )
    }

    private fun awayInput(forward: Float, sideways: Float): DirectionalInput {
        return DirectionalInput(
            forwards = forward > STRAFE_THRESHOLD,
            backwards = forward < -STRAFE_THRESHOLD,
            left = sideways < -STRAFE_THRESHOLD,
            right = sideways > STRAFE_THRESHOLD
        )
    }

    private fun comboReady(): Boolean {
        return comboToStart <= 0 || comboTicks > comboToStart * COMBO_HIT_TICKS
    }

    private fun keepDistance(): Float {
        return if (player.health <= LOW_HEALTH) range - LOW_HEALTH_REDUCTION else range
    }

    private fun findNearEdge(): Boolean {
        if (!disableNearEdge || !player.onGround()) {
            return false
        }

        val baseX = Mth.floor(player.x)
        val baseY = Mth.floor(player.y)
        val baseZ = Mth.floor(player.z)

        for (offsetX in -edgeRange..edgeRange) {
            for (offsetZ in -edgeRange..edgeRange) {
                if (isColumnAir(baseX + offsetX, baseY, baseZ + offsetZ)) {
                    return true
                }
            }
        }

        return false
    }

    private fun isColumnAir(x: Int, y: Int, z: Int): Boolean {
        for (depth in 1..EDGE_DEPTH) {
            if (!world.getBlockState(BlockPos(x, y - depth, z)).isAir) {
                return false
            }
        }

        return true
    }

    private fun selectTarget(): LivingEntity? {
        val auraTarget = if (ModuleKillAura.running) ModuleKillAura.targetTracker.target else null

        if (auraTarget is LivingEntity && isReachable(auraTarget)) {
            return auraTarget
        }

        return world.players()
            .asSequence()
            .filter { it !== player && it is LivingEntity && isReachable(it) }
            .minByOrNull { player.distanceToSqr(it) } as? LivingEntity
    }

    private fun isReachable(entity: Entity): Boolean {
        if (!entity.isAlive || entity.isSpectator) {
            return false
        }

        if (hypot(entity.x - player.x, entity.z - player.z) > SEARCH_RANGE) {
            return false
        }

        return !FriendManager.isFriend(entity) && !ProtectedPlayers.isProtected(entity) && !IrcRoster.isMember(entity)
    }

    override fun onDisabled() {
        nearEdge = false
        comboTicks = 0
    }

    private enum class Mode(override val tag: String) : Tagged {
        STOP("Stop"),
        BACKWARDS("BackWards")
    }

    private const val SEARCH_RANGE = 10.0
    private const val EDGE_DEPTH = 5
    private const val COMBO_HIT_TICKS = 8
    private const val STRAFE_THRESHOLD = 0.38f
    private const val DISTANCE_EPSILON = 0.05f
    private const val LOW_HEALTH = 7f
    private const val LOW_HEALTH_REDUCTION = 0.2f

}
