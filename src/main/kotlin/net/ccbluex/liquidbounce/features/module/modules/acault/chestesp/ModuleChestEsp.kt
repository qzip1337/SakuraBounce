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
package net.ccbluex.liquidbounce.features.module.modules.acault.chestesp

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.drawBox
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.renderEnvironment
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.ChestBlockEntity
import net.minecraft.world.level.block.entity.EnderChestBlockEntity
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * ChestEsp - paints chest-like containers through walls.
 *
 * Green means "not opened yet", red means "already opened during this session". The state is
 * tracked from the container menu, so it also works when the GUI stays hidden (e.g. silent loot).
 */
object ModuleChestEsp : ClientModule("ChestEsp", ModuleCategories.CUSTOM) {

    private val range by int("Range", 24, 8..64)

    private val refresh by int("Refresh", 20, 2..100, "ticks")

    private val openDist by float("OpenDist", 2.5f, 1f..5f, "blocks")

    private val chests by boolean("Chests", true)

    private val barrels by boolean("Barrels", true)

    private val shulkerBoxes by boolean("ShulkerBoxes", true)

    private val enderChests by boolean("EnderChests", false)

    private val outline by boolean("Outline", true)

    private val unlootedColor by color("UnlootedColor", Color4b(89, 229, 125, 110))

    private val lootedColor by color("LootedColor", Color4b(255, 82, 82, 110))

    private val found = HashSet<BlockPos>()

    private val opened = HashSet<BlockPos>()

    private var tick = 0

    /**
     * Immutable snapshot read by the render thread: position to "already opened".
     */
    @Volatile
    private var boxes: List<Pair<BlockPos, Boolean>> = emptyList()

    private val scanHandler = handler<GameTickEvent> {
        tick++

        if (tick >= refresh) {
            tick = 0
            scan()
        }

        if (player.containerMenu.containerId != 0) {
            markNearestOpened()
        }
    }

    /**
     * Another dimension means another world - every position and every "already opened" flag we
     * remembered belongs to the old one and has to go.
     */
    private val worldChangeHandler = handler<WorldChangeEvent> {
        resetState()
    }

    private val renderHandler = handler<WorldRenderEvent> { event ->
        val snapshot = boxes

        if (snapshot.isEmpty()) {
            return@handler
        }

        val outlineColor = if (outline) unlootedColor.with(a = 180) else null

        event.renderEnvironment {
            for ((pos, looted) in snapshot) {
                val fill = if (looted) lootedColor else unlootedColor
                val outlineForBox = if (outline) {
                    (if (looted) lootedColor else unlootedColor).with(a = 180)
                } else {
                    outlineColor
                }

                withPositionRelativeToCamera(Vec3.atLowerCornerOf(pos)) {
                    drawBox(AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0), fill, outlineForBox)
                }
            }
        }
    }

    private fun scan() {
        val level = mc.level ?: return

        found.clear()

        val origin = player.blockPosition()
        val half = range
        val rangeSq = (range * range).toDouble()

        val minChunkX = (origin.x - half) shr 4
        val maxChunkX = (origin.x + half) shr 4
        val minChunkZ = (origin.z - half) shr 4
        val maxChunkZ = (origin.z + half) shr 4

        for (chunkX in minChunkX..maxChunkX) {
            for (chunkZ in minChunkZ..maxChunkZ) {
                val chunk = level.getChunk(chunkX, chunkZ)

                for ((pos, blockEntity) in chunk.blockEntities) {
                    if (!matches(blockEntity)) {
                        continue
                    }

                    val dx = pos.x + 0.5 - player.x
                    val dy = pos.y + 0.5 - player.y
                    val dz = pos.z + 0.5 - player.z

                    if (dx * dx + dy * dy + dz * dz > rangeSq) {
                        continue
                    }

                    found.add(pos)
                }
            }
        }

        published()
    }

    private fun matches(blockEntity: BlockEntity): Boolean {
        return when (blockEntity) {
            is ChestBlockEntity -> chests
            is BarrelBlockEntity -> barrels
            is ShulkerBoxBlockEntity -> shulkerBoxes
            is EnderChestBlockEntity -> enderChests
            else -> false
        }
    }

    private fun markNearestOpened() {
        val limit = (openDist * openDist).toDouble()

        var best: BlockPos? = null
        var bestDistance = limit

        for (pos in found) {
            val dx = (pos.x + 0.5) - player.x
            val dy = (pos.y + 0.5) - player.y
            val dz = (pos.z + 0.5) - player.z
            val distance = dx * dx + dy * dy + dz * dz

            if (distance < bestDistance) {
                bestDistance = distance
                best = pos
            }
        }

        if (best != null && opened.add(best)) {
            published()
        }
    }

    private fun published() {
        boxes = found.map { it to opened.contains(it) }
    }

    private fun resetState() {
        found.clear()
        opened.clear()
        boxes = emptyList()
        tick = 0
    }

    override fun onEnabled() {
        resetState()
    }

    override fun onDisabled() {
        resetState()
    }

}
