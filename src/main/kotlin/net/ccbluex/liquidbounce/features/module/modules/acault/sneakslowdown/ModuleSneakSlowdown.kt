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
package net.ccbluex.liquidbounce.features.module.modules.acault.sneakslowdown

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PlayerSneakMultiplier
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.player
import kotlin.math.abs
import kotlin.math.hypot

/**
 * SneakSlowdown - controls how much the client slows down while crouching.
 *
 * Minecraft multiplies the movement input by the `minecraft:player.sneaking_speed` attribute
 * (0.3 by default) while crouching. LiquidBounce hooks that value, so this module can either
 * remove the slowdown completely (Vanilla), use a fixed multiplier (Custom) or apply the
 * dynamic Intave bypass multiplier that stays close enough to the vanilla simulation to keep
 * the movement prediction happy.
 *
 * Ported from EDNeko's SneakSlowdown.
 */
object ModuleSneakSlowdown : ClientModule(
    "SneakSlowdown",
    ModuleCategories.MOVEMENT,
    aliases = listOf("SneakSpeed", "NoSneakSlow")
) {

    private enum class Mode(override val tag: String) : Tagged {
        INTAVE("Intave"),
        VANILLA("Vanilla"),
        CUSTOM("Custom")
    }

    private val mode by enumChoice("Mode", Mode.INTAVE)

    private val customMultiplier by float("Multiplier", 0.6f, 0.3f..1f)

    private val intaveTargetSpeed by float("IntaveTargetSpeed", 0.76f, 0.3f..1f)
    private val intaveMovingBoost by float("IntaveMovingBoost", 0.04f, 0f..0.3f)
    private val intaveGroundBoost by float("IntaveGroundBoost", 0.02f, 0f..0.1f)
    private val intaveEdgeSneakBoost by float("IntaveEdgeSneakBoost", 0.03f, 0f..0.1f)
    private val intaveSmallMotionBoost by float("IntaveSmallMotionBoost", 0.02f, 0f..0.1f)
    private val intaveTicksSinceSneakLimit by int("IntaveTicksSinceSneakLimit", 3, 1..10)

    private var ticksSneaking = 0
    private var lastSneaking = false

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val sneaking = player.isCrouching

        if (sneaking && !lastSneaking) {
            ticksSneaking = 0
        }

        ticksSneaking = if (sneaking) ticksSneaking + 1 else 0
        lastSneaking = sneaking
    }

    @Suppress("unused")
    private val sneakMultiplierHandler = handler<PlayerSneakMultiplier> { event ->
        event.multiplier = when (mode) {
            Mode.INTAVE -> intaveMultiplier().toDouble()
            Mode.VANILLA -> 1.0
            Mode.CUSTOM -> customMultiplier.toDouble()
        }
    }

    private fun intaveMultiplier(): Float {
        var multiplier = intaveTargetSpeed

        if (isMoving()) {
            multiplier += intaveMovingBoost
        }

        if (player.onGround()) {
            multiplier += intaveGroundBoost
        }

        if (isSmallMotion()) {
            multiplier += intaveSmallMotionBoost
        }

        if (ticksSneaking <= intaveTicksSinceSneakLimit) {
            multiplier += intaveEdgeSneakBoost
        }

        return multiplier.coerceIn(MIN_MULTIPLIER, MAX_MULTIPLIER)
    }

    private fun isMoving(): Boolean {
        return hypot(player.deltaMovement.x, player.deltaMovement.z) > MOVING_THRESHOLD
    }

    private fun isSmallMotion(): Boolean {
        return abs(player.deltaMovement.x) < SMALL_MOTION && abs(player.deltaMovement.z) < SMALL_MOTION
    }

    override fun onEnabled() {
        reset()
    }

    override fun onDisabled() {
        reset()
    }

    private fun reset() {
        ticksSneaking = 0
        lastSneaking = false
    }

    private const val MIN_MULTIPLIER = 0.3f
    private const val MAX_MULTIPLIER = 1f
    private const val MOVING_THRESHOLD = 0.001
    private const val SMALL_MOTION = 0.08

}
