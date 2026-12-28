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
import net.minecraft.world.item.ItemUseAnimation

/**
 * GrimNoSlow Half
 *
 * Grim only slows the player down when the use item tick is divisible by three, so this mode
 * restores the full movement multiplier on every other tick.
 */
class GrimNoSlowHalf(
    override val parent: ModeValueGroup<*>,
    private val useActions: Array<ItemUseAnimation>,
) : Mode("Half", listOf()) {

    private var wasSlowdownActive = false
    private var pausePhase = false
    private var pauseTimer = 0

    override fun enable() {
        wasSlowdownActive = false
        pausePhase = false
        pauseTimer = 0
    }

    @Suppress("unused")
    private val useMultiplierHandler = handler<PlayerUseMultiplier> { event ->
        if (player.useItem.useAnimation !in useActions) {
            return@handler
        }

        if (player.ticksUsingItem % 3 == 0) {
            wasSlowdownActive = false
            pausePhase = false
            pauseTimer = 0
            return@handler
        }

        if (!wasSlowdownActive) {
            pausePhase = true
            pauseTimer = 0
            wasSlowdownActive = true
            return@handler
        }

        if (pausePhase) {
            pauseTimer--

            if (pauseTimer <= 0) {
                pausePhase = false
                event.forward = 1f
                event.sideways = 1f
                player.setSprinting(true)
            }

            return@handler
        }

        event.forward = 1f
        event.sideways = 1f
        player.setSprinting(true)
    }

}
