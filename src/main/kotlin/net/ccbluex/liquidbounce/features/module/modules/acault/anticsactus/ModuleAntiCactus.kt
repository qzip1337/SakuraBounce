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
package net.ccbluex.liquidbounce.features.module.modules.acault.anticsactus

import net.ccbluex.liquidbounce.event.events.BlockShapeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.minecraft.world.level.block.CactusBlock
import net.minecraft.world.phys.shapes.Shapes

/**
 * AntiCactus - turns the cactus collision box into a full block.
 *
 * A cactus only damages entities that touch its thin shape, so replacing that shape with a full
 * cube means the player collides with the cactus like with any other block and can never stand
 * inside it. Only the shape sent to the collision sweeper is changed, no packets are involved.
 *
 * Ported from EDNeko's AntiCactus.
 */
object ModuleAntiCactus : ClientModule(
    "AntiCactus",
    ModuleCategories.PLAYER,
    aliases = listOf("NoCactus")
) {

    @Suppress("unused")
    private val shapeHandler = handler<BlockShapeEvent> { event ->
        if (event.state.block !is CactusBlock) {
            return@handler
        }

        event.shape = Shapes.block()
    }

}
