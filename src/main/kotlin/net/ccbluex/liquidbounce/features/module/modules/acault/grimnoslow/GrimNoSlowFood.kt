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
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes.GrimNoSlowDrop
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes.GrimNoSlowHalf
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes.GrimNoSlowNoC0F
import net.minecraft.world.item.ItemUseAnimation

/**
 * GrimNoSlow Food
 *
 * Keeps your speed while eating or drinking.
 */
object GrimNoSlowFood : ToggleableValueGroup(ModuleGrimNoSlow, "Food", true) {

    val useActions = arrayOf(ItemUseAnimation.EAT, ItemUseAnimation.DRINK)

    val modes = choices("Mode", 0) {
        arrayOf(
            GrimNoSlowNoC0F(it, useActions),
            GrimNoSlowHalf(it, useActions),
            GrimNoSlowDrop(it),
        )
    }

    /**
     * Whether a use is currently hidden from the server by the NoC0F mode.
     */
    val isWorking: Boolean
        get() = running && (modes.activeMode as? GrimNoSlowNoC0F)?.isWorking == true

}
