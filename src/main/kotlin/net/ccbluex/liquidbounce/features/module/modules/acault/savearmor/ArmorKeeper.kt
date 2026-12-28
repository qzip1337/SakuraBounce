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

import net.ccbluex.liquidbounce.features.module.modules.player.invcleaner.InventoryCleanupPlan
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.item.armor.ArmorEvaluation
import net.minecraft.world.entity.EquipmentSlot

/**
 * Keeps spare armor pieces from being disposed by the inventory cleaner.
 */
internal object ArmorKeeper {

    private val ARMOR_SLOTS = arrayOf(
        EquipmentSlot.HEAD,
        EquipmentSlot.CHEST,
        EquipmentSlot.LEGS,
        EquipmentSlot.FEET,
    )

    fun keepArmor(plan: InventoryCleanupPlan, slots: List<ItemSlot>) {
        if (!ModuleSaveArmor.running) {
            return
        }

        val keepCounts = IntArray(ARMOR_SLOTS.size) { ModuleSaveArmor.getKeepCount(ARMOR_SLOTS[it]) }
        val highestCount = keepCounts.max()

        if (highestCount <= 0) {
            return
        }

        val remaining = slots.toMutableList()
        val usefulItems = plan.usefulItems
        val keptCounts = IntArray(ARMOR_SLOTS.size)

        repeat(highestCount) {
            val bestPieces = ArmorEvaluation.findBestArmorPieces(
                slots = remaining,
                durabilityThreshold = Int.MIN_VALUE,
            )
            var progressed = false

            for (index in ARMOR_SLOTS.indices) {
                if (keptCounts[index] >= keepCounts[index]) {
                    continue
                }

                val itemSlot = bestPieces[ARMOR_SLOTS[index]]?.itemSlot ?: continue

                if (usefulItems.add(itemSlot)) {
                    remaining.remove(itemSlot)
                    keptCounts[index]++
                    progressed = true
                } else if (remaining.remove(itemSlot)) {
                    keptCounts[index]++
                    progressed = true
                }
            }

            if (!progressed) {
                return
            }
        }
    }

}
