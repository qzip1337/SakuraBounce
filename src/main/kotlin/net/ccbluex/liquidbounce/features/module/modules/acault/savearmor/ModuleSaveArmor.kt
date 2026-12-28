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
package net.ccbluex.liquidbounce.features.module.modules.acault.savearmor

import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.minecraft.world.entity.EquipmentSlot

/**
 * SaveArmor module
 *
 * Keeps a configurable amount of spare armor pieces of every type in your inventory, so the
 * inventory cleaner never throws them away.
 */
object ModuleSaveArmor : ClientModule("SaveArmor", ModuleCategories.CUSTOM) {

    private val head by int("Head", 1, 0..10)
    private val chest by int("Chest", 1, 0..10)
    private val legs by int("Legs", 1, 0..10)
    private val feet by int("Feet", 1, 0..10)

    /**
     * Returns how many additional pieces of the given armor type should be kept.
     * Always zero when the module is disabled.
     */
    fun getKeepCount(equipmentSlot: EquipmentSlot): Int {
        if (!running) {
            return 0
        }

        return when (equipmentSlot) {
            EquipmentSlot.HEAD -> head
            EquipmentSlot.CHEST -> chest
            EquipmentSlot.LEGS -> legs
            EquipmentSlot.FEET -> feet
            else -> 0
        }
    }

}
