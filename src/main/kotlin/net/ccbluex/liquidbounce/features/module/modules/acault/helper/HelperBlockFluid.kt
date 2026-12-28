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
package net.ccbluex.liquidbounce.features.module.modules.acault.helper

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.block.placer.BlockPlacer
import net.ccbluex.liquidbounce.utils.block.searchBlocksInCuboid
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.core.BlockPos
import net.minecraft.tags.FluidTags
import net.minecraft.tags.TagKey
import net.minecraft.world.level.material.Fluid
import kotlin.math.max

/**
 * Helper BlockFluid
 *
 * Seals liquid sources near you by placing blocks into them.
 */
class HelperBlockFluid(
    name: String,
    private val fluidTag: TagKey<Fluid>,
) : ToggleableValueGroup(ModuleHelper, name, true) {

    private val range by float("Range", 4f, 1f..8f, "blocks")
    private val minFluidLevel by int("MinFluidLevel", 1, 1..8)
    private val interval by int("Interval", 5, 0..20, "ticks")
    private val maxPlaceCount by int("MaxPlaceCount", 3, 1..10)

    private val placer = tree(
        BlockPlacer("Placer", ModuleHelper, Priority.NOT_IMPORTANT, ::slotFinder, allowSupportPlacements = false)
    )

    private var ticks = 0

    override fun onDisabled() {
        placer.disable()
        ticks = 0
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        if (ticks > 0) {
            ticks--
            return@handler
        }

        ticks = interval

        if (slotFinder(null) == null) {
            if (!placer.isDone()) {
                placer.clear()
            }
            return@handler
        }

        placer.update(findTargets())
    }

    private fun findTargets(): List<BlockPos> {
        val eyePos = player.eyePosition
        val scanRange = max(placer.range, placer.wallRange).toDouble()

        return eyePos.searchBlocksInCuboid(scanRange.toFloat()) { _, state ->
            if (!state.canBeReplaced()) {
                return@searchBlocksInCuboid false
            }

            val fluidState = state.fluidState
            if (fluidState.isEmpty || !fluidState.`is`(fluidTag)) {
                return@searchBlocksInCuboid false
            }

            fluidLevel(fluidState.isSource, fluidState.ownHeight) >= minFluidLevel
        }
            .mapTo(mutableListOf()) { (pos, _) -> pos }
            .sortedBy { it.distToCenterSqr(eyePos) }
            .take(maxPlaceCount)
    }

    private fun fluidLevel(isSource: Boolean, ownHeight: Float): Int {
        if (isSource) {
            return 8
        }

        return max(1, (ownHeight * 9f).toInt())
    }

    private fun slotFinder(@Suppress("UNUSED_PARAMETER") pos: BlockPos?): HotbarItemSlot? {
        var best: HotbarItemSlot? = null
        var bestCount = Int.MIN_VALUE

        for (slot in Slots.OffhandWithHotbar) {
            val stack = slot.itemStack
            if (!ScaffoldBlockItemSelection.isValidBlock(stack)) {
                continue
            }

            if (best == null || stack.count > bestCount) {
                best = slot
                bestCount = stack.count
            }
        }

        return best
    }

}

@Suppress("unused")
val HelperBlockLava = HelperBlockFluid("BlockLava", FluidTags.LAVA)

@Suppress("unused")
val HelperBlockWater = HelperBlockFluid("BlockWater", FluidTags.WATER)
