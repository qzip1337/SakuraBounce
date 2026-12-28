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
package net.ccbluex.liquidbounce.features.module.modules.acault.autoweb

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.block.placer.BlockPlacer
import net.ccbluex.liquidbounce.utils.client.FloatValueProvider
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.collection.Filter
import net.ccbluex.liquidbounce.utils.collection.getSlot
import net.ccbluex.liquidbounce.utils.combat.TargetPriority
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.TargetRenderer
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Blocks
import java.util.Comparator.comparingDouble

/**
 * Module AutoWeb
 *
 * Traps enemies in cobwebs by placing them where the target stands, where the target is going to
 * stand, or above/below the target.
 */
@Suppress("MagicNumber")
object ModuleAutoWeb : ClientModule("AutoWeb", ModuleCategories.COMBAT, aliases = listOf("WebAura", "WebTrap")) {

    private val placeAt by multiEnumChoice("PlaceAt", PlaceAt.PREDICT, canBeNone = false)
    private val predictTicks by int("PredictTicks", 3, 1..8, "ticks")
    private val onlyWhenFalling by boolean("OnlyWhenFalling", false)

    private val targetTracker = tree(TargetTracker(
        TargetPriority.DIRECTION,
        FloatValueProvider("Range", 4.5f, 1f..8f),
    ))

    private val cobwebs = setOf(Blocks.COBWEB)
    private val placer = tree(BlockPlacer("Place", this, Priority.NORMAL, { Filter.WHITELIST.getSlot(cobwebs) }))

    init {
        tree(TargetRenderer(this, targetTracker))
    }

    override fun onDisabled() {
        placer.disable()
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        targetTracker.selectFirst()

        val target = targetTracker.target
        if (target == null) {
            if (!placer.isDone()) {
                placer.clear()
            }

            return@handler
        }

        if (onlyWhenFalling && target.onGround()) {
            if (!placer.isDone()) {
                placer.clear()
            }

            return@handler
        }

        placer.update(findPlan(target).sortedWith(CLOSEST).toSet())
    }

    private fun findPlan(target: Entity): Set<BlockPos> {
        val feet = target.blockPosition()
        val plan = mutableSetOf<BlockPos>()

        if (PlaceAt.FEET in placeAt) {
            plan += feet
        }

        if (PlaceAt.HEAD in placeAt) {
            plan += feet.above()
        }

        if (PlaceAt.BELOW in placeAt) {
            plan += feet.below()
        }

        if (PlaceAt.PREDICT in placeAt) {
            plan += predictPositions(target)
        }

        plan.removeIf { !isPlaceable(it) }
        return plan
    }

    /**
     * Follows the horizontal movement of the target so that the web is placed in front of it,
     * where the target is going to step next.
     */
    private fun predictPositions(target: Entity): Set<BlockPos> {
        val velocity = target.deltaMovement
        val result = mutableSetOf<BlockPos>()

        for (ticks in 1..predictTicks) {
            val x = target.x + velocity.x * ticks
            val y = target.y + velocity.y * ticks
            val z = target.z + velocity.z * ticks

            val feetPos = BlockPos.containing(x, y, z)
            result += feetPos
            result += feetPos.above()
        }

        return result
    }

    private fun isPlaceable(pos: BlockPos): Boolean {
        if (!world.getBlockState(pos).canBeReplaced()) {
            return false
        }

        // Never trap ourselves.
        return !player.boundingBox.inflate(0.0).intersects(
            pos.x.toDouble(),
            pos.y.toDouble(),
            pos.z.toDouble(),
            pos.x + 1.0,
            pos.y + 1.0,
            pos.z + 1.0,
        )
    }

    private val CLOSEST = comparingDouble<BlockPos> { it.distToCenterSqr(player.position()) }

    private enum class PlaceAt(override val tag: String) : Tagged {
        FEET("Feet"),
        HEAD("Head"),
        BELOW("Below"),
        PREDICT("Predict"),
    }
}
