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
package net.ccbluex.liquidbounce.features.island

import java.util.ArrayDeque
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.BlockBreakingProgressEvent
import net.ccbluex.liquidbounce.event.events.BlockCountChangeEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.IslandStatusEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ModuleScaffold2
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.minecraft.core.BlockPos

/**
 * Collects the small bits of state the dynamic island HUD needs and forwards them to the browser.
 *
 * Everything measured here is client side only, so the island can show mining progress and how many
 * blocks the scaffold has left without any extra packet traffic.
 */
object IslandStatusProvider : EventListener, MinecraftShortcuts {

    private const val SAMPLE_WINDOW_MS = 1000L
    private const val DESTROY_STAGES = 9f
    private const val EMIT_EVERY_TICKS = 2

    private var breakingPos: BlockPos? = null
    private var lastStage = 0
    private val stageSamples = ArrayDeque<Pair<Long, Int>>()

    private var remainingBlocks = 0
    private var totalBlocks = 0
    private var tick = 0

    private val breakingHandler = handler<BlockBreakingProgressEvent> { event ->
        val gameMode = mc.gameMode ?: return@handler
        val now = System.currentTimeMillis()
        val stage = gameMode.destroyStage

        breakingPos = event.pos
        lastStage = stage
        stageSamples.addLast(now to stage)

        while (stageSamples.isNotEmpty() && now - stageSamples.first().first > SAMPLE_WINDOW_MS) {
            stageSamples.removeFirst()
        }
    }

    private val blockCountHandler = handler<BlockCountChangeEvent> { event ->
        val count = event.count ?: return@handler
        remainingBlocks = count
        if (count > totalBlocks) {
            totalBlocks = count
        }
    }

    private val tickHandler = handler<GameTickEvent> {
        if (++tick % EMIT_EVERY_TICKS != 0) {
            return@handler
        }

        val gameMode = mc.gameMode
        val localPlayer = mc.player
        val currentWorld = mc.level
        val position = breakingPos
        val breaking = gameMode != null && localPlayer != null && localPlayer.isAlive &&
            gameMode.isDestroying() && position != null

        val progress = if (breaking) {
            gameMode!!.destroyStage.coerceIn(0, DESTROY_STAGES.toInt()) / DESTROY_STAGES
        } else {
            0f
        }

        val title = if (breaking && currentWorld != null) {
            currentWorld.getBlockState(position!!).block.name.string
        } else {
            ""
        }

        EventManager.callEvent(
            IslandStatusEvent(
                breaking = breaking,
                progress = progress,
                title = title,
                rate = if (breaking) breakRate() else 0f,
                scaffold = ModuleScaffold.running || ModuleScaffold2.running,
                remaining = remainingBlocks,
                total = totalBlocks,
            ),
        )

        if (!breaking) {
            breakingPos = null
            stageSamples.clear()
        }
    }

    private fun breakRate(): Float {
        val samples = stageSamples
        if (samples.size < 2) {
            return 0f
        }

        val first = samples.first()
        val last = samples.last()
        val elapsed = last.first - first.first

        if (elapsed <= 0L) {
            return 0f
        }

        val stages = (last.second - first.second).coerceAtLeast(0)

        return stages / DESTROY_STAGES * 1000f / elapsed
    }

}
