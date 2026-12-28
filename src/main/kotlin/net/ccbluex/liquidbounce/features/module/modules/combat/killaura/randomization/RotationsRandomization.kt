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

import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.BezierDriftPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.LazyFlickPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.MicroJitterPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.OrnsteinUhlenbeckPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.OvershootPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.RandomFlickPattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.SpeedCoupledNoisePattern
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.randomization.patterns.ZigZagPattern
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3

/**
 * Rotation randomization for KillAura, so the crosshair never looks like it is glued to a
 * single point. Every pattern contributes a small offset which is verified against the
 * target hitbox before it is used.
 */
object RotationsRandomization : ValueGroup("Randomization") {

    val active by boolean("Enabled", false)

    private val strength by float("Strength", 1.0f, 0.0f..3.0f)
    private val directionalStrength by float("Directional", 1.0f, 0.0f..3.0f)
    private val noiseStrength by float("Noise", 0.35f, 0.0f..3.0f)
    private val normalizeByCount by boolean("Normalize", true)
    private val chance by float("Chance", 100.0f, 0.0f..100.0f, "%")
    private val skipWhenStill by boolean("StopWhenPlayerStill", false)

    private val patterns = arrayOf(
        ZigZagPattern,
        LazyFlickPattern,
        OvershootPattern,
        MicroJitterPattern,
        BezierDriftPattern,
        RandomFlickPattern,
        OrnsteinUhlenbeckPattern,
        SpeedCoupledNoisePattern
    )

    private val engine = RotationRandomizationEngine(
        patterns = { patterns.toList() },
        strength = { strength },
        directionalStrength = { directionalStrength },
        noiseStrength = { noiseStrength },
        normalizeByCount = { normalizeByCount },
        chance = { chance },
        skipWhenStill = { skipWhenStill }
    )

    init {
        patterns.forEach { tree(it) }
    }

    fun process(target: Entity, rotation: Rotation, eyes: Vec3, range: Double, moving: Boolean): Rotation {
        if (!active) {
            return rotation
        }

        return engine.process(target, rotation, eyes, range, moving)
    }

    fun reset() {
        engine.reset()
    }

}
