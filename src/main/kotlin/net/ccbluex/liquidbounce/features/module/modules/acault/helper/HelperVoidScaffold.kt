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

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ModuleScaffold2
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.client.Chronometer
import net.ccbluex.liquidbounce.utils.client.notification
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * Helper VoidScaffold
 *
 * Detects a fall into the void and enables Freeze (卡空) and Scaffold automatically.
 */
object HelperVoidScaffold : ToggleableValueGroup(ModuleHelper, "VoidScaffold", true) {

    private val scaffold by boolean("Scaffold", true)
    private val scaffoldType = choices("ScaffoldType", 0) { parent ->
        arrayOf(VoidScaffoldTarget(parent, "Scaffold", false), VoidScaffoldTarget(parent, "Scaffold2", true))
    }
    private val freeze by boolean("Freeze", true)
    private val voidOnly by boolean("VoidOnly", true)
    private val checkDepth by int("CheckDepth", 8, 1..32, "blocks")
    private val nearbyRange by int("NearbyRange", 2, 1..6, "blocks")
    private val requireBlocks by boolean("RequireBlocks", true)
    private val restore by boolean("Restore", true)
    private val rescueTime by float("RescueTime", 0.5f, 0.1f..5f, "s")

    private val notificationCooldown = Chronometer(0)

    private var enabledScaffold = false
    private var enabledScaffold2 = false
    private var enabledFreeze = false

    private var rescueStartedAt = 0L
    private var gaveUp = false

    private val rescueActive
        get() = enabledScaffold || enabledScaffold2 || enabledFreeze

    override fun onDisabled() {
        resetRescue()
        notificationCooldown.reset()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!player.isAlive || player.onGround() || player.isInWater) {
            resetRescue()
            return@handler
        }

        // We already tried our best in this fall - wait until we land before trying again.
        if (gaveUp) {
            return@handler
        }

        val overVoid = isOverVoid() && hasReachableBlock()

        if (rescueActive) {
            if (!overVoid) {
                // The void is gone, we made it out.
                resetRescue()
                return@handler
            }

            if (System.currentTimeMillis() - rescueStartedAt >= (rescueTime * 1000f).toLong()) {
                giveUp()
            }

            return@handler
        }

        // Scaffold is already handled by the user, or we are not falling at all - do not interfere.
        if (!overVoid || isHandledByUser() || !isFalling()) {
            return@handler
        }

        rescueStartedAt = System.currentTimeMillis()
        rescue()
    }

    private fun isFalling(): Boolean {
        return !player.onGround() && player.deltaMovement.y < 0.0
    }

    /**
     * Ray traces straight down and treats everything with a collision shape as ground. This is both
     * faster and much more accurate than scanning block by block, because the world height varies
     * and blocks such as slabs or stairs have a shape but a solid block state.
     */
    private fun isOverVoid(): Boolean {
        val from = player.position().add(0.0, 0.1, 0.0)
        val bottom = if (voidOnly) world.minY - 1.0 else from.y - checkDepth
        val hit = world.clip(
            ClipContext(
                from,
                Vec3(from.x, bottom, from.z),
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                player,
            ),
        )

        return hit.type == HitResult.Type.MISS
    }

    /**
     * A hole in the void only makes sense to bridge when there is a block around us that a scaffold
     * can actually be placed against. Blocks the player cannot reach (behind a wall, too far away)
     * do not count, otherwise we would freeze mid air without being able to build anything.
     */
    private fun hasReachableBlock(): Boolean {
        val reach = player.blockInteractionRange()

        if (reach < 1.0) {
            return false
        }

        val range = minOf(nearbyRange.toDouble(), reach).toInt()

        if (range < 1) {
            return false
        }

        val eyePos = player.eyePosition
        val eyeY = eyePos.y.toInt()
        val origin = player.blockPosition()

        for (dx in -range..range) {
            for (dz in -range..range) {
                if (dx * dx + dz * dz > range * range) {
                    continue
                }

                for (dy in -range..0) {
                    val pos = BlockPos(origin.x + dx, eyeY + dy, origin.z + dz)

                    if (!isReachableFrom(eyePos, pos, reach)) {
                        continue
                    }

                    return true
                }
            }
        }

        return false
    }

    private fun isReachableFrom(eyePos: Vec3, pos: BlockPos, reach: Double): Boolean {
        val state = world.getBlockState(pos)

        if (state.isAir || state.canBeReplaced()) {
            return false
        }

        // Only blocks at or below eye level can be built against while falling.
        if (pos.y + 1 > player.y) {
            return false
        }

        val center = Vec3.atCenterOf(pos)

        if (eyePos.distanceToSqr(center) > reach * reach) {
            return false
        }

        val direction = center.subtract(eyePos).normalize()
        val hit = world.clip(
            ClipContext(
                eyePos,
                eyePos.add(direction.scale(reach)),
                ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE,
                player,
            ),
        )

        return hit.type == HitResult.Type.BLOCK && hit.blockPos == pos
    }

    private fun rescue() {
        val actions = mutableListOf<String>()

        if (freeze && !ModuleFreeze.enabled) {
            ModuleFreeze.enabled = true
            enabledFreeze = true
            actions += "Freeze"
        }

        if (scaffold && (!requireBlocks || hasPlaceableBlocks())) {
            if (scaffoldType.activeMode.scaffold2) {
                if (!ModuleScaffold2.enabled) {
                    ModuleScaffold2.enabled = true
                    enabledScaffold2 = true
                    actions += "Scaffold2"
                }
            } else if (!ModuleScaffold.enabled) {
                ModuleScaffold.enabled = true
                enabledScaffold = true
                actions += "Scaffold"
            }
        }

        if (actions.isEmpty() || !notificationCooldown.hasElapsed(1_000)) {
            return
        }

        notification(
            "VoidScaffold",
            "Void detected, enabled ${actions.joinToString(" and ")}",
            NotificationEvent.Severity.INFO,
        )
        notificationCooldown.reset()
    }

    private fun hasPlaceableBlocks(): Boolean {
        return Slots.OffhandWithHotbar.any { ScaffoldBlockItemSelection.isValidBlock(it.itemStack) }
    }

    /**
     * True when the user already has one of the scaffold modules enabled on their own. In that case
     * this feature must not interfere at all - not even with Freeze.
     */
    private fun isHandledByUser(): Boolean {
        return (!enabledScaffold && ModuleScaffold.enabled) || (!enabledScaffold2 && ModuleScaffold2.enabled)
    }

    /**
     * Stops the rescue after the configured amount of time. The modules we enabled are switched off
     * again and we will not try once more until the player is back on the ground.
     */
    private fun giveUp() {
        gaveUp = true
        rescueStartedAt = 0L
        restoreModules()

        if (!notificationCooldown.hasElapsed(1_000)) {
            return
        }

        notification(
            "VoidScaffold",
            "Rescue failed after ${rescueTime}s, waiting to land",
            NotificationEvent.Severity.ERROR,
        )
        notificationCooldown.reset()
    }

    private fun resetRescue() {
        gaveUp = false
        rescueStartedAt = 0L
        restoreModules()
    }

    private fun restoreModules() {
        if (!restore) {
            return
        }

        if (enabledScaffold) {
            enabledScaffold = false

            if (ModuleScaffold.enabled) {
                ModuleScaffold.enabled = false
            }
        }

        if (enabledScaffold2) {
            enabledScaffold2 = false

            if (ModuleScaffold2.enabled) {
                ModuleScaffold2.enabled = false
            }
        }

        if (enabledFreeze) {
            enabledFreeze = false

            if (ModuleFreeze.enabled) {
                ModuleFreeze.enabled = false
            }
        }
    }

}

internal class VoidScaffoldTarget(
    override val parent: ModeValueGroup<*>,
    name: String,
    val scaffold2: Boolean,
) : Mode(name)
