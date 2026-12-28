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
package net.ccbluex.liquidbounce.features.module.modules.acault.bridgehelper

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.BlockItem
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * Edge sneaking plus a small auto-bridge helper.
 *
 * Ported from the Quarter client ("BridgeHelper", Eagle + Telly) and rewritten for the 26.3 API.
 */
object ModuleBridgeHelper : ClientModule("BridgeHelper", ModuleCategories.CUSTOM) {
    private val eagle by boolean("Eagle", true)
    private val edgeDistance by float("EdgeDistance", 0.5f, 0.05f..1.3f, "blocks")
    private val onlyHoldingBlocks by boolean("OnlyHoldingBlocks", false)
    private val onlyOnGround by boolean("OnlyOnGround", true)
    private val telly by boolean("Telly", false)
    private val extraCps by float("ExtraCps", 6.0f, 0.0f..20.0f, "cps")
    private val swing by boolean("Swing", true)

    private var sneakCaptured = false
    private var jumpTicks = 0
    private var edgeTarget: BlockPos? = null
    private val clickTimer = Chronometer(0)

    private val movementHandler = handler<MovementInputEvent> { event ->
        if (eagle) {
            if (!player.onGround() && sneakCaptured) {
                event.sneak = true
            } else {
                val shouldSneak = shouldSneak(event.directionalInput)
                sneakCaptured = shouldSneak

                if (shouldSneak) {
                    event.sneak = true
                }
            }
        } else {
            // Eagle is turned off, release the sneak latch immediately so we stop sneaking mid-air too
            sneakCaptured = false
        }

        if (telly) {
            handleTelly(event)
        }
    }

    private val tickHandler = handler<GameTickEvent> {
        if (telly) {
            if (jumpTicks > 0) {
                jumpTicks--
                placeUnderFeet()
            }
        } else {
            jumpTicks = 0
        }

        if (extraCps > 0.0f) {
            extraRightClick()
        }
    }

    override fun onDisabled() {
        sneakCaptured = false
        jumpTicks = 0
        edgeTarget = null
    }

    private fun handleTelly(event: MovementInputEvent) {
        if (!player.onGround() || !event.directionalInput.isMoving) {
            return
        }

        if (onlyHoldingBlocks && !holdsBlock()) {
            return
        }

        if (player.xRot < 45f) {
            return
        }

        if (!isEdgeAhead(event.directionalInput)) {
            return
        }

        player.jumpFromGround()
        jumpTicks = 3
    }

    private fun placeUnderFeet() {
        val target = player.blockPosition().below()
        val world = player.level()

        if (!world.getBlockState(target).canBeReplaced()) {
            return
        }

        val slot = Slots.OffhandWithHotbar.findSlot { ScaffoldBlockItemSelection.isValidBlock(it) } ?: return

        val hit = BlockHitResult(
            Vec3(target.x + 0.5, target.y + 0.5, target.z + 0.5),
            Direction.UP,
            target,
            false
        )

        SilentHotbar.selectSlotSilently(this, slot, 1)

        doPlacement(hit, Rotation(player.yRot, player.xRot), InteractionHand.MAIN_HAND)

        SilentHotbar.resetSlot(this)
    }

    /**
     * Extra CPS: while standing at an edge, supplement right clicks at [extraCps] clicks per second.
     *
     * This does not pick a block or aim for you, it just performs the same right click the player
     * would perform with the item currently held in the main hand.
     */
    private fun extraRightClick() {
        val interval = (1000.0f / extraCps).toLong().coerceAtLeast(50L)

        if (!clickTimer.hasElapsed(interval)) {
            return
        }

        if (!holdsBlock() || !isAtEdge()) {
            return
        }

        val hit = player.pick(player.blockInteractionRange().toDouble(), 0.0f, false)

        // Only click when the crosshair is actually on a block, otherwise there is nothing to place on
        if (hit !is BlockHitResult || hit.type != HitResult.Type.BLOCK) {
            return
        }

        interaction.useItemOn(player, InteractionHand.MAIN_HAND, hit)

        if (swing) {
            // Same predicted swing vanilla does for a right click (local animation only, no packet)
            SwingMode.DO_NOT_HIDE.interactSwing(InteractionHand.MAIN_HAND)
        }

        clickTimer.reset()
    }

    private fun isAtEdge(): Boolean {
        if (sneakCaptured || edgeTarget != null) {
            return true
        }

        val world = player.level()
        val feet = player.blockPosition().below()

        for (side in Direction.values()) {
            if (side.axis.isVertical) {
                continue
            }

            if (world.getBlockState(feet.relative(side)).canBeReplaced()) {
                return true
            }
        }

        return false
    }

    private fun holdsBlock(): Boolean {
        return player.mainHandItem.item is BlockItem || holdsBlockInHotbar()
    }

    private fun holdsBlockInHotbar(): Boolean {
        return (0..8).any { slot -> ScaffoldBlockItemSelection.isValidBlock(player.inventory.getItem(slot)) }
    }

    private fun shouldSneak(input: DirectionalInput): Boolean {
        if (!running || !input.isMoving) {
            return false
        }

        if (onlyOnGround && !player.onGround()) {
            return false
        }

        if (onlyHoldingBlocks && !holdsBlock()) {
            return false
        }

        return isEdgeAhead(input)
    }

    /**
     * True when the block we would step onto next is missing (i.e. we are standing on the edge).
     */
    private fun isEdgeAhead(input: DirectionalInput): Boolean {
        val direction = directionOf(input) ?: return false
        val probe = player.position().add(direction.x * edgeDistance, -0.05, direction.z * edgeDistance)
        val below = BlockPos.containing(probe.x, player.y - 0.2, probe.z)

        val missing = !player.level().getBlockState(below).isSolid
        edgeTarget = if (missing) below else null

        return missing
    }

    private fun directionOf(input: DirectionalInput): Vec3? {
        val yaw = Math.toRadians(player.yRot.toDouble())
        val forwardX = -sin(yaw)
        val forwardZ = cos(yaw)

        var x = 0.0
        var z = 0.0

        if (input.forwards) {
            x += forwardX
            z += forwardZ
        }
        if (input.backwards) {
            x -= forwardX
            z -= forwardZ
        }
        if (input.left) {
            x -= forwardZ
            z += forwardX
        }
        if (input.right) {
            x += forwardZ
            z -= forwardX
        }

        val length = Math.hypot(x, z)

        if (length < 0.001) {
            return null
        }

        return Vec3(x / length, 0.0, z / length)
    }
}
