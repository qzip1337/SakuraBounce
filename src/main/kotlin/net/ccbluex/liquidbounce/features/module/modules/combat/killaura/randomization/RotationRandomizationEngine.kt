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

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Perturbs the rotation KillAura wants to use so that the crosshair does not sit perfectly
 * still on the target. Every offset is validated against the target hitbox, so the
 * randomization can never make us miss on purpose.
 */
class RotationRandomizationEngine(
    private val patterns: () -> List<RandomizationPattern>,
    private val strength: () -> Float,
    private val directionalStrength: () -> Float,
    private val noiseStrength: () -> Float,
    private val normalizeByCount: () -> Boolean,
    private val chance: () -> Float,
    private val skipWhenStill: () -> Boolean
) {

    private val referenceHistory = ArrayDeque<Rotation>(REFERENCE_SIZE)
    private val directionalOffset = RandomizationOffset()
    private val noiseOffset = RandomizationOffset()

    private var tick = 0

    fun process(target: Entity, rotation: Rotation, eyes: Vec3, range: Double, moving: Boolean): Rotation {
        tick++

        val base = rotation.normalize()
        val previous = referenceHistory.lastOrNull() ?: base

        if (shouldSkip(moving)) {
            remember(base)
            return base
        }

        directionalOffset.reset()
        noiseOffset.reset()

        val box = target.boundingBox
        val context = RandomizationContext(
            rotation = base,
            previousRotation = previous,
            eyes = eyes,
            box = box,
            targetCenter = box.center,
            range = range,
            moving = moving,
            tick = tick
        )

        val collected = collectOffsets(context)
        val forceApply = collected.forceApply

        if (directionalOffset.isZero && noiseOffset.isZero) {
            remember(base)
            return base
        }

        clampOffsets()

        val directionalScale = groupScale(collected.directionalCount)
        val noiseScale = groupScale(collected.noiseCount)

        // Try the full offset first, then shrink it until the ray still hits the hitbox.
        var scale = 1.0f
        repeat(SHRINK_STEPS) {
            val candidate = applyOffset(base, directionalScale, noiseScale, scale)
            val hit = box.clip(eyes, eyes.add(directionOf(candidate).scale(range))).orElse(null) != null

            if (hit || forceApply) {
                remember(candidate)
                return candidate
            }

            scale *= 0.5f
        }

        remember(base)
        return base
    }

    private fun collectOffsets(context: RandomizationContext): CollectedOffsets {
        var directionalCount = 0
        var noiseCount = 0
        var forceApply = false

        for (pattern in patterns()) {
            if (!pattern.enabled) {
                continue
            }

            when (pattern.group) {
                RandomizationGroup.DIRECTIONAL -> {
                    pattern.apply(context, directionalOffset)
                    directionalCount++
                }

                RandomizationGroup.NOISE -> {
                    pattern.apply(context, noiseOffset)
                    noiseCount++
                }
            }

            forceApply = forceApply || pattern.forceApply
        }

        return CollectedOffsets(directionalCount, noiseCount, forceApply)
    }

    fun reset() {
        referenceHistory.clear()
        directionalOffset.reset()
        noiseOffset.reset()
        tick = 0
    }

    private fun shouldSkip(moving: Boolean): Boolean {
        if (skipWhenStill() && !moving) {
            return true
        }

        val roll = chance()
        return roll < 100.0f && Random.nextFloat() * 100.0f > roll
    }

    private fun remember(rotation: Rotation) {
        referenceHistory.addLast(rotation)

        while (referenceHistory.size > REFERENCE_SIZE) {
            referenceHistory.removeFirst()
        }
    }

    private fun groupScale(count: Int): Float {
        if (count <= 1 || !normalizeByCount()) {
            return 1.0f
        }

        return (1.0 / sqrt(count.toDouble())).toFloat()
    }

    private fun clampOffsets() {
        directionalOffset.yaw = directionalOffset.yaw.coerceIn(-MAX_OFFSET, MAX_OFFSET)
        directionalOffset.pitch = directionalOffset.pitch.coerceIn(-MAX_OFFSET, MAX_OFFSET)
        noiseOffset.yaw = noiseOffset.yaw.coerceIn(-MAX_OFFSET, MAX_OFFSET)
        noiseOffset.pitch = noiseOffset.pitch.coerceIn(-MAX_OFFSET, MAX_OFFSET)
    }

    private fun applyOffset(
        base: Rotation,
        directionalScale: Float,
        noiseScale: Float,
        shrink: Float
    ): Rotation {
        val multiplier = strength() * shrink
        val yaw = base.yaw +
            (directionalOffset.yaw * directionalScale * directionalStrength() +
                noiseOffset.yaw * noiseScale * noiseStrength()) * multiplier
        val pitch = base.pitch +
            (directionalOffset.pitch * directionalScale * directionalStrength() +
                noiseOffset.pitch * noiseScale * noiseStrength()) * multiplier

        return Rotation(yaw, pitch.coerceIn(-90.0f, 90.0f)).normalize()
    }

    private fun directionOf(rotation: Rotation): Vec3 {
        val yaw = Math.toRadians(rotation.yaw.toDouble())
        val pitch = Math.toRadians(rotation.pitch.toDouble())
        val cosPitch = cos(pitch)

        return Vec3(-sin(yaw) * cosPitch, -sin(pitch), cos(yaw) * cosPitch)
    }

    private data class CollectedOffsets(
        val directionalCount: Int,
        val noiseCount: Int,
        val forceApply: Boolean
    )

    private companion object {
        const val REFERENCE_SIZE = 3
        const val SHRINK_STEPS = 4
        const val MAX_OFFSET = 12.0f
    }

}
