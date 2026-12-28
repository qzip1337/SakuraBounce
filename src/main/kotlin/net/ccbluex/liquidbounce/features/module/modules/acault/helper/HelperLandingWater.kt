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
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.acault.ModuleHelper
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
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
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.ccbluex.liquidbounce.utils.world.waterEvaporates
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.tags.FluidTags
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import kotlin.math.abs

/**
 * Helper LandingWater
 *
 * Classic water bucket MLG: once we are about to hit the ground after a long fall, a water bucket is
 * placed below us and picked up again after landing.
 *
 * The rotation is requested through [RotationManager] on [RotationUpdateEvent] (that is the only way
 * the rotation actually reaches the player look direction) and the placement then waits until the
 * rotation is close enough - exactly how [net.ccbluex.liquidbounce.features.module.modules.world.ModuleExtinguish]
 * does it.
 */
@Suppress("TooManyFunctions")
object HelperLandingWater : ToggleableValueGroup(ModuleHelper, "LandingWater", true) {

    private enum class Phase {
        IDLE,
        PLACE,
        WAIT_LAND,
        PICKUP
    }

    private val minFall by float("MinFall", 3f, 1f..30f, "blocks")
    private val predictTicks by int("PredictTicks", 6, 1..20, "ticks")
    private val searchDepth by int("SearchDepth", 16, 4..64, "blocks")
    private val rotations = tree(RotationsValueGroup(this, MovementCorrection.CHANGE_LOOK))
    private val rotationMode = choices("Rotation", 0) { parent ->
        arrayOf(
            LandingWaterRotation(parent, "Instant", instant = true, silent = false),
            LandingWaterRotation(parent, "Smooth", instant = false, silent = false),
            LandingWaterRotation(parent, "Silent", instant = false, silent = true),
        )
    }
    private val pickup by boolean("Pickup", true)
    private val pickupDelay by int("PickupDelay", 8, 0..40, "ticks")

    private val timer = Chronometer()
    private val pickupTimer = Chronometer()

    private var phase = Phase.IDLE
    private var currentPlan: PlacementPlan? = null
    private var waterPos: BlockPos? = null
    private var phaseStartedAt = 0

    override fun onEnabled() {
        reset()
    }

    override fun onDisabled() {
        reset()
        SilentHotbar.resetSlot(this)
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
    }

    /**
     * Rotations have to be requested before [RotationManager.update] runs, otherwise the target is
     * only consumed on the next tick and the camera never turns while we are already placing.
     */
    @Suppress("unused")
    private val rotationUpdateHandler = handler<RotationUpdateEvent> {
        val plan = findPlan()
        currentPlan = plan

        if (plan != null && !rotationMode.activeMode.silent) {
            RotationManager.setRotationTarget(
                plan.placementTarget.rotation,
                valueGroup = rotations,
                priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
                provider = HelperLandingWater,
            )
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        when (phase) {
            Phase.IDLE -> startIfFalling()
            Phase.PLACE -> placeWater()
            Phase.WAIT_LAND -> waitForLanding()
            Phase.PICKUP -> pickWaterUp()
        }
    }

    private fun startIfFalling() {
        if (world.waterEvaporates) {
            return
        }

        if (player.onGround() || player.isInWater || player.isInLava) {
            return
        }

        if (player.fallDistance < minFall || !timer.hasElapsed(50L)) {
            return
        }

        val ground = findGround() ?: return

        if (impactTicks(ground) > predictTicks) {
            return
        }

        if (Slots.OffhandWithHotbar.findClosestSlot(Items.WATER_BUCKET) == null) {
            return
        }

        enterPhase(Phase.PLACE)
    }

    private fun placeWater() {
        if (player.tickCount - phaseStartedAt > MAX_PLACED_TICKS) {
            reset()
            return
        }

        val plan = currentPlan ?: return

        if (!click(plan)) {
            return
        }

        waterPos = plan.placementTarget.placedBlock
        enterPhase(Phase.WAIT_LAND)
    }

    private fun waitForLanding() {
        if (player.onGround() || player.isInWater) {
            pickupTimer.reset()
            enterPhase(Phase.PICKUP)
            return
        }

        if (player.tickCount - phaseStartedAt > MAX_PLACED_TICKS) {
            reset()
        }
    }

    private fun pickWaterUp() {
        if (!pickup) {
            reset()
            return
        }

        if (!pickupTimer.hasElapsed(pickupDelay.toLong() * 50L)) {
            return
        }

        if (player.tickCount - phaseStartedAt > MAX_PLACED_TICKS) {
            reset()
            return
        }

        val plan = currentPlan ?: return

        if (!click(plan)) {
            return
        }

        reset()
    }

    private fun click(plan: PlacementPlan): Boolean {
        val mode = rotationMode.activeMode
        val target = plan.placementTarget.rotation
        var rotation: Rotation

        if (mode.silent) {
            rotation = target
            sendSilentRotation(target)
        } else if (mode.instant) {
            rotation = target
        } else {
            rotation = RotationManager.currentRotation ?: player.rotation

            if (rotation.rotationDeltaTo(target).length() > SMOOTH_TOLERANCE) {
                return false
            }
        }

        val hit = plan.placementTarget.verifyClick(rotation) ?: return false

        if (!SilentHotbar.selectSlotSilently(this, plan.hotbarItemSlot, 1)) {
            return false
        }

        var success = false

        doPlacement(
            hit,
            rotation,
            hand = plan.hotbarItemSlot.useHand,
            onPlacementSuccess = { success = true; true },
            onItemUseSuccess = { success = true; true },
        )

        return success
    }

    private fun sendSilentRotation(rotation: Rotation) {
        sendPacketSilently(
            ServerboundMovePlayerPacket.Rot(rotation.yaw, rotation.pitch, player.onGround(), false),
        )
    }

    private fun findPlan(): PlacementPlan? = when (phase) {
        Phase.PLACE -> planWaterPlacement()
        Phase.PICKUP -> {
            if (pickup && pickupTimer.hasElapsed(pickupDelay.toLong() * 50L)) planPickup() else null
        }
        else -> null
    }

    private fun planWaterPlacement(): PlacementPlan? {
        val ground = findGround() ?: return null
        val target = ground.blockPos.above()

        if (!world.getBlockState(target).canBeReplaced()) {
            return null
        }

        val waterBucketSlot = Slots.OffhandWithHotbar.findClosestSlot(Items.WATER_BUCKET) ?: return null

        return planPlacementAtPos(target, waterBucketSlot)
    }

    private fun planPickup(): PlacementPlan? {
        val pos = waterPos ?: return null

        if (!world.getFluidState(pos).`is`(FluidTags.WATER) || !world.getBlockState(pos).isAir) {
            return null
        }

        val bucketSlot = Slots.OffhandWithHotbar.findClosestSlot(Items.BUCKET) ?: return null

        return planPlacementAtPos(pos, bucketSlot)
    }

    private fun findGround(): BlockHitResult? {
        val from = player.position()
        val to = from.subtract(0.0, searchDepth + player.fallDistance, 0.0)

        val hit = world.clip(
            ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player),
        )

        return hit.takeIf { it.type == HitResult.Type.BLOCK }
    }

    private fun impactTicks(ground: BlockHitResult): Double {
        val gap = player.y - (ground.blockPos.y + 1.0)
        val speed = abs(player.deltaMovement.y).coerceAtLeast(MIN_FALL_SPEED)

        return gap / speed
    }

    private fun enterPhase(phase: Phase) {
        this.phase = phase
        this.phaseStartedAt = player.tickCount
        this.currentPlan = null
    }

    private fun reset() {
        phase = Phase.IDLE
        currentPlan = null
        waterPos = null
        phaseStartedAt = 0
        timer.reset()
        pickupTimer.reset()
    }

    private const val SMOOTH_TOLERANCE = 4.0
    private const val MIN_FALL_SPEED = 0.08
    private const val MAX_PLACED_TICKS = 200

}

internal class LandingWaterRotation(
    override val parent: ModeValueGroup<*>,
    name: String,
    val instant: Boolean,
    val silent: Boolean,
) : Mode(name)
