/*
 * This file is part of acault (https://github.com/acault)
 *
 * acault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * acault is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with acault. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes.GrimNoSlowHalf
import net.minecraft.world.item.ItemUseAnimation

/**
 * GrimNoSlow Bow
 *
 * Keeps your speed while drawing a bow, blocking with a shield or charging a trident.
 */
object GrimNoSlowBow : ToggleableValueGroup(ModuleGrimNoSlow, "Bow", true) {

    val useActions = arrayOf(ItemUseAnimation.BOW, ItemUseAnimation.BLOCK, ItemUseAnimation.TRIDENT)

    val modes = choices("Mode", 0) {
        arrayOf(
            GrimNoSlowHalf(it, useActions),
        )
    }

}
