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

package net.ccbluex.liquidbounce.features.module.modules.acault.itemphysics

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.minecraft.util.Mth
import net.minecraft.world.entity.item.ItemEntity
import kotlin.random.Random

/**
 * Dropped items behave like objects lying on the floor instead of sprites that all spin in sync.
 *
 * Vanilla gives every item entity the same rotation speed, computed from its age, and lets it hover
 * up and down. That is why a pile of drops looks like a carousel: every item spins at the same pace,
 * always perfectly flat, always at the same height.
 *
 * Every item now gets a stable orientation derived from its own seed, a small tilt in two axes and a
 * slow drift, so a pile looks like a pile. The vertical bobbing is removed, items rest on the ground
 * unless [keepBounce] is enabled.
 */
object ModuleItemPhysics : ClientModule("ItemPhysics", ModuleCategories.RENDER) {

    private val rotateSpeed by float("RotateSpeed", 0.6f, -8.0f..8.0f, "°/tick")
    private val tilt by float("Tilt", 9.0f, 0.0f..45.0f, "°")
    private val offsetY by float("OffsetY", -0.02f, -0.2f..0.2f, "blocks")
    private val keepBounce by boolean("KeepBounce", false)

    /**
     * Replaces the transform vanilla applied right before the item model is submitted.
     *
     * The caller already sits inside the translation and the Y rotation of the vanilla renderer, so
     * the vanilla spin is undone first and the physics orientation is applied on top of it.
     */
    @JvmStatic
    fun applyTransform(poseStack: PoseStack, seed: Int, ageInTicks: Float, bobOffset: Float) {
        val vanillaSpin = ItemEntity.getSpin(ageInTicks, bobOffset)
        val bob = Mth.sin(ageInTicks / 10.0 + bobOffset.toDouble()).toFloat() * 0.1f + 0.1f

        val random = Random(seed.toLong() * 0x9E3779B9L)
        val baseYaw = random.nextFloat() * 360.0f
        val tiltX = (random.nextFloat() - 0.5f) * 2.0f * tilt
        val tiltZ = (random.nextFloat() - 0.5f) * 2.0f * tilt

        poseStack.translate(0.0f, (if (keepBounce) 0.0f else -bob) + offsetY, 0.0f)

        val yaw = Math.toRadians((baseYaw + ageInTicks * rotateSpeed).toDouble()).toFloat()
        poseStack.rotate(Axis.YP, yaw - vanillaSpin)
        poseStack.rotate(Axis.XP, Math.toRadians(tiltX.toDouble()).toFloat())
        poseStack.rotate(Axis.ZP, Math.toRadians(tiltZ.toDouble()).toFloat())
    }

}
