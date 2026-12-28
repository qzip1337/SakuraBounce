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
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.liquid.planPlacementAtPos
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementPlan
import net.ccbluex.liquidbounce.utils.block.targetfinding.verifyClick
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.world.waterEvaporates
import net.minecraft.core.BlockPos
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.BaseFireBlock
import kotlin.math.max

/**
 * Helper PutOutFire
 *
 * Puts yourself out by placing a water bucket at the fire you are standing in.
 */
object HelperPutOutFire : ToggleableValueGroup(ModuleHelper, "PutOutFire", true) {

    private val interval by int("Interval", 10, 0..100, "ticks")
    private val maxTryCount by int("MaxTryCount", 5, 1..20)

    private val rotations = tree(RotationsValueGroup(this))
    private val timer = Chronometer()

    private var plan: PlacementPlan? = null
    private var attempts = 0

    override fun onEnabled() {
        plan = null
        attempts = 0
        timer.reset(0)
    }

    override fun onDisabled() {
        plan = null
        attempts = 0
        SilentHotbar.resetSlot(this)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        plan = null
    }

    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        plan = null

        if (!player.isOnFire || world.waterEvaporates) {
            return@handler
        }

        if (attempts >= maxTryCount) {
            return@handler
        }

        if (!timer.hasElapsed(interval.toLong() * 50L)) {
            return@handler
        }

        val waterBucketSlot = Slots.OffhandWithHotbar.findClosestSlot(Items.WATER_BUCKET) ?: return@handler
        val firePos = findFire() ?: return@handler

        val plan = planPlacementAtPos(firePos, waterBucketSlot) ?: return@handler
        this.plan = plan

        RotationManager.setRotationTarget(
            plan.placementTarget.rotation,
            valueGroup = rotations,
            priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
            provider = HelperPutOutFire
        )
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!player.isOnFire) {
            attempts = 0
            plan = null
            timer.reset()
            SilentHotbar.resetSlot(this)
            return@handler
        }

        val plan = plan ?: return@handler
        val rotation = RotationManager.currentRotation ?: player.rotation
        val hit = plan.placementTarget.verifyClick(rotation) ?: return@handler

        if (!SilentHotbar.selectSlotSilently(this, plan.hotbarItemSlot, 1)) {
            return@handler
        }

        var success = false
        val onSuccess = {
            success = true
            true
        }

        doPlacement(
            hit,
            rotation,
            hand = plan.hotbarItemSlot.useHand,
            onPlacementSuccess = onSuccess,
            onItemUseSuccess = onSuccess,
        )

        if (success) {
            attempts++
            timer.reset()
            this.plan = null
        }
    }

    private fun findFire(): BlockPos? {
        val origin = player.blockPosition()
        var best: BlockPos? = null
        var bestDistance = Double.MAX_VALUE

        for (dx in -1..1) {
            for (dz in -1..1) {
                for (dy in -1..1) {
                    val pos = origin.offset(dx, dy, dz)
                    if (world.getBlockState(pos).block !is BaseFireBlock) {
                        continue
                    }

                    val distance = pos.distToCenterSqr(player.position())
                    if (distance < bestDistance) {
                        best = pos
                        bestDistance = distance
                    }
                }
            }
        }

        return best
    }

}
