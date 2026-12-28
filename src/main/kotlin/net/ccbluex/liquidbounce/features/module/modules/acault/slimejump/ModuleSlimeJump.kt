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
package net.ccbluex.liquidbounce.features.module.modules.acault.slimejump

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.PlayerJumpEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.block.isBlockAtPosition
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.box
import net.minecraft.world.level.block.SlimeBlock

/**
 * SlimeJump - custom jump power while standing on a slime block.
 *
 * [net.ccbluex.liquidbounce.features.module.modules.movement.ModuleBlockBounce] adds to the jump
 * power of bouncy blocks, this module exposes the exact value instead (Set) or still adds to it
 * (Add), which is useful to tune the bounce height without editing the module each time.
 *
 * Ported from EDNeko's SlimeJump.
 */
object ModuleSlimeJump : ClientModule(
    "SlimeJump",
    ModuleCategories.MOVEMENT,
    aliases = listOf("SlimeBounce")
) {

    private enum class Mode(override val tag: String) : Tagged {
        SET("Set"),
        ADD("Add")
    }

    private val motion by float("Motion", 0.42f, 0.2f..1f)
    private val mode by enumChoice("Mode", Mode.ADD)

    @Suppress("unused")
    private val jumpHandler = handler<PlayerJumpEvent> { event ->
        if (!standingOnSlime()) {
            return@handler
        }

        when (mode) {
            Mode.SET -> event.motion = motion
            Mode.ADD -> event.motion += motion
        }
    }

    private fun standingOnSlime(): Boolean {
        val boundingBox = player.box
        val detectionBox = boundingBox.setMinY(boundingBox.minY - 0.01)

        return detectionBox.isBlockAtPosition { block -> block is SlimeBlock }
    }

}
