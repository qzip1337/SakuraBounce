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
package net.ccbluex.liquidbounce.features.module.modules.acault.targethud

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import java.util.Locale

/**
 * Everything a [TargetHudStyle] needs to draw one target.
 */
@Suppress("LongParameterList")
internal class TargetHudData(
    val name: Component,
    val health: Float,
    val maxHealth: Float,
    val absorption: Float,
    val distance: Float,
    val armor: List<ItemStack>,
    val skin: Identifier?,
    val backgroundAlpha: Int,
    val corner: Float,
    val flash: Float,
    val barColor: Color4b,
) {

    val healthFraction: Float
        get() = (health / maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)

    val absorptionFraction: Float
        get() = (absorption / maxHealth.coerceAtLeast(1f)).coerceIn(0f, 1f)

    val healthText: String
        get() = String.format(Locale.ROOT, "%.1f", (health + absorption).coerceAtLeast(0f))

    val distanceText: String
        get() = String.format(Locale.ROOT, "%.1fm", distance)

    val panelColor: Color4b
        get() = Color4b(10, 12, 18, backgroundAlpha)

    val panelBottomColor: Color4b
        get() = Color4b(4, 5, 9, backgroundAlpha)

    val trackColor: Color4b
        get() = Color4b(255, 255, 255, 40)

    val textColor: Color4b
        get() = if (flash > 0f) Color4b.WHITE.interpolateTo(FLASH_COLOR, flash * 0.65f) else Color4b(238, 242, 250)

    companion object {
        val HEART_COLOR = Color4b(255, 66, 84)
        val FLASH_COLOR = Color4b(255, 96, 96)
        val ACCENT_COLOR = Color4b(64, 132, 255)
        val EMPTY_SLOT_COLOR = Color4b(255, 255, 255, 26)
    }

}
