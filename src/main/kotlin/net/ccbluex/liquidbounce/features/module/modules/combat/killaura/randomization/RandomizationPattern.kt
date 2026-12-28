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
package net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization

import kotlin.math.abs
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Two independent buckets of rotation perturbation.
 *
 * [DIRECTIONAL] offsets follow the direction of the current aim and are meant to look like
 * a human tracking the target, while [NOISE] offsets are high frequency and small.
 */
enum class RandomizationGroup {
    DIRECTIONAL,
    NOISE
}

/**
 * Immutable snapshot handed to every [RandomizationPattern] for a single tick.
 */
class RandomizationContext(
    val rotation: Rotation,
    val previousRotation: Rotation,
    val eyes: Vec3,
    val box: AABB,
    val targetCenter: Vec3,
    val range: Double,
    val moving: Boolean,
    val tick: Int
) {

    /** How far we are currently turning, in degrees per tick. */
    val turnSpeed: Float
        get() = abs(rotation.yaw - previousRotation.yaw) +
            abs(rotation.pitch - previousRotation.pitch)

}

/**
 * A single source of rotation perturbation. Each pattern owns its own settings and writes
 * degrees of offset into the bucket it belongs to.
 */
abstract class RandomizationPattern(
    name: String,
    val group: RandomizationGroup
) : ValueGroup(name) {

    val enabled by boolean("Enabled", true)

    /**
     * Adds an offset in degrees. Implementations should stay in a sane range, the engine
     * scales and clamps the final result anyway.
     */
    abstract fun apply(context: RandomizationContext, offset: RandomizationOffset)

    /** Patterns that must be applied even when the resulting ray no longer hits the box. */
    open val forceApply: Boolean
        get() = false

}
