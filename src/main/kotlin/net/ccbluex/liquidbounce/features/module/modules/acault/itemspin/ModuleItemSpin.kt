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
package net.ccbluex.liquidbounce.features.module.modules.acault.itemspin

import com.mojang.math.Axis
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.ModuleSwordBlock
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.ShieldItem

/**
 * ItemSpin - spins the item in your hand around its own centre.
 *
 * The rotation itself is applied by [net.ccbluex.liquidbounce.injection.mixins.minecraft.item.MixinItemSpinLayer]
 * inside the item model space, so the item rotates in place instead of orbiting the hand.
 */
object ModuleItemSpin : ClientModule("ItemSpin", ModuleCategories.RENDER, aliases = listOf("Spin", "Rotate")) {

    private val speed by int("Speed", 20, -180..180, "°/tick")

    private val spinAxis = modes(this, "Axis", 0) { parent ->
        arrayOf(SpinAxis(parent, "Y", Axis.YP), SpinAxis(parent, "X", Axis.XP), SpinAxis(parent, "Z", Axis.ZP))
    }

    private val tilt by float("Tilt", 0f, -180f..180f, "°")

    private val mainHand by boolean("MainHand", true)

    private val offHand by boolean("OffHand", false)

    private val pauseWhenBlocking by boolean("PauseWhenBlocking", true)

    /**
     * Hand that is currently being submitted by the first person renderer, set by the mixin so the
     * layer mixin knows whether the item belongs to the main or the off hand.
     */
    @JvmField
    var renderingHand: InteractionHand? = null

    @JvmStatic
    fun shouldSpin(): Boolean {
        val hand = renderingHand ?: return false

        if (!running) {
            return false
        }

        if (if (hand == InteractionHand.OFF_HAND) !offHand else !mainHand) {
            return false
        }

        return !(pauseWhenBlocking && isBlocking())
    }

    private fun isBlocking(): Boolean {
        val player = mc.player ?: return false

        // Shields and 1.21.4+ swords (blocks_attacks component) both use the BLOCK use animation,
        // which is the pose the client draws while blocking with a sword.
        if (player.isUsingItem &&
            (player.useItem.useAnimation == ItemUseAnimation.BLOCK || player.useItem.item is ShieldItem)
        ) {
            return true
        }

        // SwordBlock applies the old shield-style animation for swords (pre 1.21.4 and ViaVersion).
        return ModuleSwordBlock.shouldAnimateSwordBlock(player)
    }

    @JvmStatic
    fun angleDegrees(): Float {
        val seconds = System.nanoTime() / 1_000_000_000.0
        // Wrap into 0..360 before narrowing to float: an unwrapped angle grows into the millions
        // of degrees over time, where float precision makes the spin visibly stutter.
        return (seconds * speed * 20.0 % 360.0).toFloat()
    }

    @JvmStatic
    fun tiltDegrees(): Float = tilt

    @JvmStatic
    fun rotationAxis(): Axis = spinAxis.activeMode.rotation

}

internal class SpinAxis(
    override val parent: ModeValueGroup<*>,
    name: String,
    val rotation: Axis
) : Mode(name)
