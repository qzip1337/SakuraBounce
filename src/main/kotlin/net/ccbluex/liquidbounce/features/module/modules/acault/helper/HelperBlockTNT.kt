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
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.GrimNoSlowFood
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.block.placer.BlockPlacer
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.combat.CombatManager
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.item.getBlock
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.PrimedTnt
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Helper BlockTNT
 *
 * Builds a wall between you and a primed TNT to block its explosion.
 */
object HelperBlockTNT : ToggleableValueGroup(ModuleHelper, "BlockTNT", true) {

    private val detectionRange by float("DetectionRange", 10f, 1f..20f, "blocks")
    private val buildTriggerRange by float("BuildTriggerRange", 3f, 1f..10f, "blocks")
    private val wallHeight by int("WallHeight", 2, 1..5)
    private val wallWidth by int("WallWidth", 2, 1..5)
    private val minBlockCount by int("MinBlockCount", 1, 0..8)
    private val notDuringCombat by boolean("NotDuringCombat", true)
    private val preferHarderBlocks by boolean("PreferHarderBlocks", true)

    private val blockPlacer = tree(
        BlockPlacer("Placer", ModuleHelper, Priority.NOT_IMPORTANT, ::slotFinder, allowSupportPlacements = false)
    )

    private val knownExplosiveIds = hashSetOf<Int>()
    private val wallPositions = hashSetOf<BlockPos>()
    private val cooldownTimer = Chronometer(0)

    private var lastExplosiveId: Int? = null
    private var wallAnchor: BlockPos? = null

    override fun onDisabled() {
        blockPlacer.disable()
        wallPositions.clear()
        knownExplosiveIds.clear()
        lastExplosiveId = null
        wallAnchor = null
        cooldownTimer.reset()
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        wallPositions.clear()
        blockPlacer.clear()
        lastExplosiveId = null
        wallAnchor = null
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!canProceedWithBuilding()) {
            return@handler
        }

        val explosive = findNearbyExplosive(detectionRange)?.takeIf {
            it.position().distanceToSqr(player.position()) <= buildTriggerRange.toDouble() * buildTriggerRange
        } ?: run {
            if (wallPositions.isNotEmpty()) {
                wallPositions.clear()
                blockPlacer.clear()
            }
            return@handler
        }

        val currentAnchor = player.blockPosition()
        val needsRebuild = lastExplosiveId != explosive.id ||
            wallAnchor != currentAnchor ||
            wallPositions.isEmpty()

        if (needsRebuild) {
            startNewWall(explosive, currentAnchor)
        }

        if (wallPositions.isEmpty()) {
            return@handler
        }

        blockPlacer.update(wallPositions)

        if (blockPlacer.isDone()) {
            wallPositions.clear()
            lastExplosiveId = null
            wallAnchor = null
            cooldownTimer.reset()
        }
    }

    private fun canProceedWithBuilding(): Boolean {
        if (player.mainHandItem.item == Items.FIRE_CHARGE) {
            return false
        }

        return !player.isUsingItem &&
            (!notDuringCombat || !CombatManager.isInCombat) &&
            !ModuleScaffold.running &&
            !GrimNoSlowFood.isWorking
    }

    private fun findNearbyExplosive(range: Float): Entity? {
        val pos = player.position()
        val box = AABB(
            pos.x - range, pos.y - range, pos.z - range,
            pos.x + range, pos.y + range, pos.z + range
        )

        val candidates = mutableListOf<Entity>()

        candidates += world.getEntitiesOfClass(PrimedTnt::class.java, box) { it.fuse > 0 }
        candidates += world.getEntitiesOfClass(MinecartTNT::class.java, box) { it.isPrimed && it.fuse > 0 }

        return candidates.minByOrNull { it.position().distanceToSqr(pos) }
            ?.takeIf { it.position().distanceToSqr(pos) <= range.toDouble() * range }
    }

    private fun startNewWall(explosive: Entity, anchor: BlockPos) {
        if (!canBuildWall(explosive.position())) {
            return
        }

        if (slotFinder(null) == null) {
            return
        }

        val positions = getWallPositions(explosive.position())
        if (positions.isEmpty()) {
            return
        }

        wallPositions.clear()

        val explosivePos = BlockPos.containing(explosive.position())
        for (pos in positions) {
            if (pos != explosivePos && world.getBlockState(pos).isAir) {
                wallPositions.add(pos)
            }
        }

        if (wallPositions.isEmpty()) {
            return
        }

        lastExplosiveId = explosive.id
        wallAnchor = anchor
        knownExplosiveIds.add(explosive.id)
    }

    private fun canBuildWall(explosivePos: Vec3): Boolean {
        val positions = getWallPositions(explosivePos)
        if (positions.isEmpty() || positions.contains(BlockPos.containing(explosivePos))) {
            return false
        }

        return positions.all { world.getBlockState(it).isAir }
    }

    private fun getWallPositions(explosivePos: Vec3): List<BlockPos> {
        val playerPos = player.blockPosition()
        val delta = explosivePos.subtract(player.position())
        val length = delta.length()
        val normalized = if (length > 0.0) delta.scale(1.0 / length) else Vec3.ZERO
        val (directionX, directionZ) = wallDirection(normalized)

        return buildWallPrism(playerPos.offset(directionX, 0, directionZ), wallHeight, wallWidth)
    }

    private fun wallDirection(normalized: Vec3): Pair<Int, Int> {
        val useX = abs(normalized.x) > abs(normalized.z)
        val directionX = if (useX) {
            if (normalized.x > 0.0) 1 else -1
        } else {
            0
        }
        val directionZ = if (useX) {
            0
        } else {
            if (normalized.z > 0.0) 1 else -1
        }

        return directionX to directionZ
    }

    private fun buildWallPrism(start: BlockPos, height: Int, width: Int): List<BlockPos> {
        val positions = mutableListOf<BlockPos>()

        for (y in 0 until height) {
            for (x in 0 until width) {
                for (z in 0 until width) {
                    positions.add(start.offset(x, y, z))
                }
            }
        }

        return positions
    }

    private fun slotFinder(@Suppress("UNUSED_PARAMETER") pos: BlockPos?): HotbarItemSlot? {
        var best: HotbarItemSlot? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (slot in Slots.OffhandWithHotbar) {
            val stack = slot.itemStack
            if (stack.count < minBlockCount) {
                continue
            }

            if (stack.item == Items.FIRE_CHARGE || !ScaffoldBlockItemSelection.isValidBlock(stack)) {
                continue
            }

            val score = if (preferHarderBlocks) {
                (stack.item as? BlockItem)?.block?.defaultDestroyTime() ?: 0f
            } else {
                stack.count.toFloat()
            }

            if (best == null || score > bestScore) {
                best = slot
                bestScore = score
            }
        }

        return best
    }

}
