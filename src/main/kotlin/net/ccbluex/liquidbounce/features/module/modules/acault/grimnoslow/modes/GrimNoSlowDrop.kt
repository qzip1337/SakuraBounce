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
package net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.events.PlayerUseMultiplier
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.moving
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemUseAnimation

/**
 * GrimNoSlow Drop
 *
 * Interrupts the eating process while moving by dropping a single item of the stack, which
 * resets the use timer and therefore the slowdown.
 */
class GrimNoSlowDrop(
    override val parent: ModeValueGroup<*>,
) : Mode("Drop", listOf()) {

    private var dropped = false

    override fun enable() {
        dropped = false
    }

    @Suppress("unused")
    private val useMultiplierHandler = handler<PlayerUseMultiplier> { event ->
        val useItem = player.useItem

        if (useItem.useAnimation != ItemUseAnimation.EAT || player.useItemRemainingTicks <= 0) {
            dropped = false
            return@handler
        }

        if (!dropped && player.moving) {
            val hand = player.usedItemHand
            val stack = if (hand == InteractionHand.MAIN_HAND) player.mainHandItem else player.offhandItem

            if (stack.count > 1) {
                player.stopUsingItem()
                dropped = true
            }

            return@handler
        }

        player.setSprinting(true)
        event.forward = 1f
        event.sideways = 1f
    }

}
