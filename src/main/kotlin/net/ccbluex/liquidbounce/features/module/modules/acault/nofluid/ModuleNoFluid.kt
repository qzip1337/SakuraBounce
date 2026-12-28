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
package net.ccbluex.liquidbounce.features.module.modules.acault.nofluid

import net.ccbluex.liquidbounce.event.events.FluidPushEvent
import net.ccbluex.liquidbounce.event.events.PlayerFluidCollisionCheckEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.tags.FluidTags
import net.minecraft.tags.TagKey
import net.minecraft.world.level.material.Fluid

/**
 * NoFluid - stops liquids from dragging the player around.
 *
 * Two independent parts, both purely client side:
 * - `NoCurrent` ignores the current of the liquid the player is inside of
 *   ([PlayerFluidCollisionCheckEvent]), which removes the sideways drift in water and lava.
 * - `NoPush` ignores the flow push of neighbouring liquid blocks ([FluidPushEvent]).
 *
 * The old 1.8 trick of sending `STOP_DESTROY_BLOCK` packets at every neighbouring liquid block is
 * not ported, modern servers treat it as a broken digging packet and no longer fall for it.
 *
 * Ported from EDNeko's NoFluid.
 */
object ModuleNoFluid : ClientModule(
    "NoFluid",
    ModuleCategories.MOVEMENT,
    aliases = listOf("NoLiquidPush", "AntiLiquid")
) {

    private val water by boolean("Water", true)
    private val lava by boolean("Lava", true)
    private val noCurrent by boolean("NoCurrent", true)
    private val noPush by boolean("NoPush", true)

    @Suppress("unused")
    private val currentHandler = handler<PlayerFluidCollisionCheckEvent> { event ->
        if (noCurrent && isSelected(event.fluid)) {
            event.cancelEvent()
        }
    }

    @Suppress("unused")
    private val pushHandler = handler<FluidPushEvent> { event ->
        if (!noPush) {
            return@handler
        }

        if (water && player.isInWater || lava && player.isInLava) {
            event.cancelEvent()
        }
    }

    private fun isSelected(fluid: TagKey<Fluid>): Boolean {
        return water && fluid == FluidTags.WATER || lava && fluid == FluidTags.LAVA
    }

}
