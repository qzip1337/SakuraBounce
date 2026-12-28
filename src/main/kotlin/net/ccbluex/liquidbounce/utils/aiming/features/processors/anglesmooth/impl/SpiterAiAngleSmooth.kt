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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The AI angle smooth with a mouse in front of it.
 *
 * The trajectory itself is decided by the model: it already eases in, follows a moving target and
 * ends on the target. This mode does not try to be smarter than the model, it only makes the final
 * movement something a mouse can produce:
 *
 * - a single step is never larger than [maxStep], which keeps flicks inside one tick
 * - every step is a multiple of [gcd], the smallest movement the sensor can report, and the dropped
 *   remainder is carried over so a slow correction does not stall
 * - once the remaining distance is under [finish] the exact model rotation is used, so an attack
 *   sent at that moment is perfectly on target
 *
 * This is deliberate: adding artificial error, pauses or cross axis drift to the *output* is what
 * makes aim checks fail, because the client then attacks while it is still a fraction of a degree
 * off target. Realism has to come from the trajectory, not from a hand that refuses to aim.
 *
 * Without a trained model it falls back to the [SpiterSigmoidAngleSmooth] movement, so the mode is
 * usable out of the box.
 */
class SpiterAiAngleSmooth(parent: ModeValueGroup<*>) : AiAngleSmooth(
    parent,
    SpiterSigmoidAngleSmooth(parent),
    "SpiterAI"
) {

    private val maxStep by float("MaxStep", 30.0f, 5.0f..90.0f, "°")
    private val gcd by float("GCD", 0.12f, 0.0f..1.0f, "°")
    private val finish by float("Finish", 0.08f, 0.01f..1.0f, "°")

    private var yawCarry = 0f
    private var pitchCarry = 0f

    override fun process(
        rotationTarget: RotationTarget,
        currentRotation: Rotation,
        targetRotation: Rotation
    ): Rotation {
        val base = super.process(rotationTarget, currentRotation, targetRotation)

        // The model has arrived - use its rotation untouched so the attack that follows is aligned
        if (currentRotation.rotationDeltaLengthTo(base) <= finish) {
            yawCarry = 0f
            pitchCarry = 0f
            return base
        }

        val delta = currentRotation.rotationDeltaTo(base)
        val yaw = quantise(delta.deltaYaw.coerceIn(-maxStep, maxStep), isYaw = true)
        val pitch = quantise(delta.deltaPitch.coerceIn(-maxStep, maxStep), isYaw = false)

        return currentRotation.add(y = yaw, x = pitch)
    }

    /**
     * Snaps a step to the mouse grid and carries the dropped remainder over to the next tick, so the
     * aim keeps moving at low speeds while the sent rotation stays something a real sensor produces.
     */
    private fun quantise(value: Float, isYaw: Boolean): Float {
        if (gcd <= 0.001f) {
            return value
        }

        val carry = if (isYaw) yawCarry else pitchCarry
        val total = value + carry
        val steps = (total / gcd).roundToInt()
        val snapped = steps * gcd
        val remainder = total - snapped

        if (isYaw) {
            yawCarry = remainder
        } else {
            pitchCarry = remainder
        }

        // Never add a step just because of the remainder, that would make the aim jitter
        return if (abs(snapped) > abs(value) * 1.5f) value else snapped
    }

}
