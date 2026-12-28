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
package net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns

import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.RandomizationContext
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.RandomizationGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.RandomizationOffset
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.RandomizationPattern
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Alternates the offset between both sides of the target, like a player micro-correcting.
 */
object ZigZagPattern : RandomizationPattern("ZigZag", RandomizationGroup.NOISE) {

    private val amplitude by float("Amplitude", 0.7f, 0.0f..5.0f, "°")
    private val interval by int("Interval", 2, 1..10, "ticks")

    private var sign = 1.0f

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        if (context.tick % interval == 0) {
            sign = -sign
        }

        offset.add(amplitude * sign, amplitude * sign * 0.25f)
    }

}

/**
 * Stays calm most of the time, then throws in a short flick that settles back down.
 */
object LazyFlickPattern : RandomizationPattern("LazyFlick", RandomizationGroup.DIRECTIONAL) {

    private val chance by float("Chance", 3.0f, 0.0f..30.0f, "%")
    private val magnitude by float("Magnitude", 3.0f, 0.5f..10.0f, "°")

    private var remaining = 0
    private var flickYaw = 0.0f
    private var flickPitch = 0.0f

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        if (remaining > 0) {
            remaining--
            offset.add(flickYaw, flickPitch)
            flickYaw *= 0.55f
            flickPitch *= 0.55f
            return
        }

        if (Random.nextFloat() * 100.0f > chance) {
            return
        }

        flickYaw = (Random.nextFloat() * 2.0f - 1.0f) * magnitude
        flickPitch = (Random.nextFloat() * 2.0f - 1.0f) * magnitude * 0.35f
        remaining = 2

        offset.add(flickYaw, flickPitch)
    }

}

/**
 * Adds a little extra rotation in the direction we are already turning, mimicking overshoot.
 */
object OvershootPattern : RandomizationPattern("Overshoot", RandomizationGroup.DIRECTIONAL) {

    private val factor by float("Factor", 0.12f, 0.0f..0.6f)
    private val limit by float("Limit", 2.5f, 0.0f..10.0f, "°")

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        val yawDelta = context.rotation.yaw - context.previousRotation.yaw
        val pitchDelta = context.rotation.pitch - context.previousRotation.pitch

        offset.add(
            (yawDelta * factor).coerceIn(-limit, limit),
            (pitchDelta * factor).coerceIn(-limit, limit)
        )
    }

}

/**
 * Tiny high frequency noise, the base layer that keeps the crosshair from being pixel perfect.
 */
object MicroJitterPattern : RandomizationPattern("MicroJitter", RandomizationGroup.NOISE) {

    private val amplitude by float("Amplitude", 0.18f, 0.0f..2.0f, "°")

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        offset.add(
            gaussian(amplitude),
            gaussian(amplitude * 0.6f)
        )
    }

    private fun gaussian(amplitude: Float): Float {
        val first = Random.nextFloat()
        val second = Random.nextFloat()

        return ((first + second + Random.nextFloat()) / 1.5f - 1.0f) * amplitude
    }

}

/**
 * Slow smooth drift along a sine curve, keeps the movement organic over longer fights.
 */
object BezierDriftPattern : RandomizationPattern("BezierDrift", RandomizationGroup.DIRECTIONAL) {

    private val amplitude by float("Amplitude", 0.6f, 0.0f..5.0f, "°")
    private val period by int("Period", 60, 10..200, "ticks")

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        val phase = context.tick.toDouble() / period.toDouble() * Math.PI * 2.0

        offset.add(
            (sin(phase) * amplitude).toFloat(),
            (cos(phase * 1.7) * amplitude * 0.4f).toFloat()
        )
    }

}

/**
 * Completely random flick with a random direction.
 */
object RandomFlickPattern : RandomizationPattern("RandomFlick", RandomizationGroup.DIRECTIONAL) {

    private val chance by float("Chance", 1.5f, 0.0f..30.0f, "%")
    private val magnitude by float("Magnitude", 2.5f, 0.5f..10.0f, "°")

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        if (Random.nextFloat() * 100.0f > chance) {
            return
        }

        offset.add(
            (Random.nextFloat() * 2.0f - 1.0f) * magnitude,
            (Random.nextFloat() * 2.0f - 1.0f) * magnitude * 0.3f
        )
    }

}

/**
 * Mean reverting random walk (Ornstein-Uhlenbeck process), the most natural looking noise.
 */
object OrnsteinUhlenbeckPattern : RandomizationPattern("OrnsteinUhlenbeck", RandomizationGroup.NOISE) {

    private val theta by float("Theta", 0.35f, 0.0f..1.0f)
    private val sigma by float("Sigma", 0.22f, 0.0f..2.0f, "°")
    private val limit by float("Limit", 3.0f, 0.0f..12.0f, "°")

    private var yaw = 0.0f
    private var pitch = 0.0f

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        yaw = step(yaw)
        pitch = step(pitch)

        offset.add(yaw, pitch)
    }

    private fun step(current: Float): Float {
        val next = current + (-theta * current) + sigma * (Random.nextFloat() * 2.0f - 1.0f)

        return next.coerceIn(-limit, limit)
    }

}

/**
 * Noise that grows with how fast we are currently turning.
 */
object SpeedCoupledNoisePattern : RandomizationPattern("SpeedCoupledNoise", RandomizationGroup.NOISE) {

    private val factor by float("Factor", 0.06f, 0.0f..0.5f)
    private val limit by float("Limit", 2.0f, 0.0f..10.0f, "°")

    override fun apply(context: RandomizationContext, offset: RandomizationOffset) {
        val scale = (context.turnSpeed * factor).coerceIn(0.0f, limit)

        offset.add(
            (Random.nextFloat() * 2.0f - 1.0f) * scale,
            (Random.nextFloat() * 2.0f - 1.0f) * scale * 0.5f
        )
    }

}
