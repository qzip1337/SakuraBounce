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

package net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.FactorAngleSmooth
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.minecraft.world.phys.Vec2
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Sigmoid based rotation smoothing that tries to look like a real mouse movement.
 *
 * The regular [SigmoidAngleSmooth] moves both axes with a constant speed which is easy to detect for
 * statistical anti-cheats like Spiter, they check if the rotation delta per tick is always the same or
 * if yaw and pitch follow the same profile. This mode therefore:
 *
 * - eases into the movement instead of jumping to full speed on the very first tick
 * - adds a small amount of random variation per tick (human hands are never consistent)
 * - quantises every step to a mouse like step size (GCD), so deltas are multiples of a constant value
 * - moves yaw and pitch with independent speeds, like a real mouse would
 */
class SpiterSigmoidAngleSmooth(parent: ModeValueGroup<*>) : FactorAngleSmooth(
    "Spiter", parent, listOf("SpiterSigmoid")
) {

    private val horizontalTurnSpeed by floatRange("HorizontalTurnSpeed", 120.0f..180.0f, 0.0f..180.0f)
    private val verticalTurnSpeed by floatRange("VerticalTurnSpeed", 100.0f..180.0f, 0.0f..180.0f)

    private val steepness by float("Steepness", 9.0f, 0.0f..20.0f)
    private val midpoint by float("Midpoint", 0.35f, 0.0f..1.0f)

    private val minStep by float("MinStep", 1.2f, 0.0f..10.0f, "°")
    private val gcd by float("GCD", 0.12f, 0.0f..1.0f, "°")
    private val jitter by float("Jitter", 12.0f, 0.0f..45.0f, "%")
    private val rampTicks by int("RampTicks", 2, 0..6, "ticks")

    private var activeTicks = 0
    private var previousDifference = 0f

    override fun process(
        rotationTarget: RotationTarget,
        currentRotation: Rotation,
        targetRotation: Rotation
    ): Rotation {
        val difference = currentRotation.rotationDeltaLengthTo(targetRotation)

        // The target moved away, so we are starting a new movement and have to ease in again
        if (difference > previousDifference + 1f) {
            activeTicks = 0
        } else {
            activeTicks++
        }
        previousDifference = difference

        return super.process(rotationTarget, currentRotation, targetRotation)
    }

    override fun calculateFactors(
        rotationTarget: RotationTarget?,
        currentRotation: Rotation,
        targetRotation: Rotation
    ): Vec2 {
        val delta = currentRotation.rotationDeltaTo(targetRotation)
        val difference = currentRotation.rotationDeltaLengthTo(targetRotation).coerceAtMost(180f)

        // Pick a speed inside the configured range for every single movement, like a hand that
        // never moves with the exact same speed. Calculating the tick count has to be deterministic.
        val (horizontalSpeed, verticalSpeed) = if (rotationTarget != null) {
            horizontalTurnSpeed.random() to verticalTurnSpeed.random()
        } else {
            horizontalTurnSpeed.start to verticalTurnSpeed.start
        }

        val horizontalStep = calculateStep(abs(delta.deltaYaw), difference, horizontalSpeed, rotationTarget != null)
        val verticalStep = calculateStep(abs(delta.deltaPitch), difference, verticalSpeed, rotationTarget != null)

        return Vec2(horizontalStep, verticalStep)
    }

    private fun calculateStep(
        axisDelta: Float,
        difference: Float,
        turnSpeed: Float,
        addVariation: Boolean
    ): Float {
        if (axisDelta <= 0.01f) {
            return 0f
        }

        // The further away the target is, the faster a human moves the mouse, but never linearly
        val scaledDifference = difference / 120f
        val sigmoid = 1.0 / (1.0 + exp((-steepness * (scaledDifference - midpoint)).toDouble()))

        var step = (sigmoid * turnSpeed).toFloat().coerceAtLeast(minStep)

        if (addVariation) {
            step = applyVariation(step)
        }

        return step.coerceIn(0f, 180f)
    }

    private fun applyVariation(step: Float): Float {
        var result = step

        // Do not jump to the full speed on the very first ticks of a new movement
        if (activeTicks < rampTicks) {
            result *= 0.5f + 0.5f * (activeTicks.toFloat() / rampTicks.coerceAtLeast(1))
        }

        // Real hands are never perfectly consistent
        result *= 1f + (Random.nextFloat() - 0.5f) * 2f * (jitter / 100f)

        // Real mice move in multiples of a fixed step, anti-cheats use this to detect npc like rotations
        if (gcd > 0.001f) {
            result = (result / gcd).roundToInt().coerceAtLeast(1) * gcd
        }

        return result
    }

}
