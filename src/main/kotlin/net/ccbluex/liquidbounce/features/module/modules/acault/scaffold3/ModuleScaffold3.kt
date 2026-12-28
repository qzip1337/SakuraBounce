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
package net.ccbluex.liquidbounce.features.module.modules.acault.scaffold3

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PlayerMoveEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.SprintEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ScaffoldBlockItemSelection.isValidBlock
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleSafeWalk
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.doPlacement
import net.ccbluex.liquidbounce.utils.block.isInteractable
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.entity.getMovementDirectionOfInput
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.math.anyNotEmpty
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Scaffold3 - port of OpenMyau's Scaffold (rotations, tower / up-telly, keep-y, eagle, multi-place, snap rotations).
 *
 * The Myau module works on 1.8.9 and heavily relies on mutating the movement input and the rotation events.
 * This port uses the corresponding LiquidBounce 26.3 APIs:
 * - [RotationUpdateEvent] + [RotationManager.setRotationTarget] instead of event.setRotation
 * - [MovementInputEvent] / [PlayerMoveEvent] / [SprintEvent] instead of
 *   StrafeEvent / MoveInputEvent / LivingUpdateEvent
 * - [traceFromPlayer] + [doPlacement] instead of RotationUtil.rayTrace + onPlayerRightClick
 */
@Suppress("TooManyFunctions", "LargeClass")
object ModuleScaffold3 : ClientModule(
    "Scaffold3", ModuleCategories.CUSTOM, aliases = listOf("MyauScaffold", "UpTelly")
) {

    private enum class RotationMode(override val tag: String) : Tagged {
        NONE("None"),
        DEFAULT("Default"),
        BACKWARDS("Backwards"),
        SIDEWAYS("Sideways"),
        GODBRIDGE("GodBridge"),
        SMOOTH("Smooth"),
        HYPIXEL("Hypixel"),
        SNAP("Snap"),
        THREE_FMC("3FMC"),
        SNAP2("Snap2"),
        HPYX2("Hpyx2"),
    }

    private enum class TowerMode(override val tag: String) : Tagged {
        NONE("None"),
        VANILLA("Vanilla"),
        EXTRA("Extra"),
        TELLY("Telly"),
    }

    private enum class KeepYMode(override val tag: String) : Tagged {
        NONE("None"),
        VANILLA("Vanilla"),
        EXTRA("Extra"),
        TELLY("Telly"),
        EXTRA_TELLY("ExtraTelly"),
    }

    private data class BlockData(val blockPos: BlockPos, val facing: Direction)

    private data class BestHit(val rotation: Rotation, val hitVec: Vec3)

    internal object Scaffold3RotationValueGroup : RotationsValueGroup(this) {
        val considerInventory by boolean("ConsiderInventory", false)
    }

    init {
        tree(Scaffold3RotationValueGroup)
    }

    private val rotationMode by enumChoice("Rotations", RotationMode.BACKWARDS)
    private val tellyStartMin by float("TellyStartMinSpeed", 90f, 1f..180f)
    private val tellyStartMax by float("TellyStartMaxSpeed", 95f, 1f..180f)
    private val tellyNormalMin by float("TellyNormalMinSpeed", 30f, 1f..180f)
    private val tellyNormalMax by float("TellyNormalMaxSpeed", 35f, 1f..180f)
    private val groundMotion by float("GroundMotion", 100f, 0f..1000f)
    private val airMotion by float("AirMotion", 100f, 0f..1000f)
    private val speedMotion by float("SpeedMotion", 100f, 0f..1000f)
    private val towerMode by enumChoice("Tower", TowerMode.NONE)
    private val towerHypixel by boolean("HypixelTower", false)
    private val keepYMode by enumChoice("KeepY", KeepYMode.NONE)
    private val keepYOnPress by boolean("KeepYOnPress", false)
    private val disableWhileJumpActive by boolean("DisableWhileJumpActive", false)
    private val multiPlace by boolean("MultiPlace", true)
    private val safeWalk by boolean("SafeWalk", true)
    private val eagle by boolean("Eagle", false)
    private val edgeDistance by float("EdgeDistance", 0.13f, 0f..0.5f)
    private val sneakDelay by int("SneakDelay", 80, 0..500, "ms")
    private val blocksPerSneak by int("BlocksPerSneak", 1, 1..5)

    private var rotationTick = 0
    private var blockCount = -1
    private var yaw = -180f
    private var pitch = 0f
    private var canRotate = false
    private var towerTick = 0
    private var towerDelay = 0
    private var stage = 0
    private var startY = 256
    private var shouldKeepY = false
    private var towering = false
    private var targetFacing: Direction? = null
    private var snapRotating = false
    private var placedThisTick = false
    private var threeFmcAirTicks = 0
    private var threeFmcGroundTicks = 0
    private var threeFmcPlaceCooldown = 0
    private var lastSnapPlaceYaw = Float.NaN
    private var lastSnapPlacePitch = Float.NaN
    private var eagleSneaking = false
    private var eagleSneakTicks = 0
    private var eagleLastSneakTime = 0L
    private var eagleBlocksPlaced = 0
    private var safeWalkForced = false
    private var pendingBlockData: BlockData? = null
    private var pendingRotation: Rotation? = null

    override fun onEnabled() {
        blockCount = -1
        rotationTick = 3
        yaw = -180f
        pitch = 0f
        canRotate = false
        towerTick = 0
        towerDelay = 0
        towering = false
        stage = 0
        shouldKeepY = false
        startY = 256
        targetFacing = null
        snapRotating = false
        placedThisTick = false
        threeFmcAirTicks = 0
        threeFmcGroundTicks = 0
        threeFmcPlaceCooldown = 0
        lastSnapPlaceYaw = Float.NaN
        lastSnapPlacePitch = Float.NaN
        eagleSneaking = false
        eagleSneakTicks = 0
        eagleBlocksPlaced = 0
        eagleLastSneakTime = 0L
        pendingBlockData = null
        pendingRotation = null
        if (safeWalk && mc.player != null && !ModuleSafeWalk.enabled) {
            ModuleSafeWalk.enabled = true
            safeWalkForced = true
        }
    }

    override fun onDisabled() {
        SilentHotbar.resetSlot(this)
        pendingBlockData = null
        pendingRotation = null
        targetFacing = null
        threeFmcAirTicks = 0
        threeFmcGroundTicks = 0
        threeFmcPlaceCooldown = 0
        eagleSneaking = false
        eagleSneakTicks = 0
        if (safeWalkForced) {
            ModuleSafeWalk.enabled = false
            safeWalkForced = false
        }
    }

    // ------------------------------------------------------------------ events

    private val rotationHandler = handler<RotationUpdateEvent> {
        if (mc.player == null) return@handler
        updateTickState()
        updateRotationTargets()
    }

    private val tickHandler = handler<GameTickEvent> {
        if (mc.player == null) return@handler
        updateTowerStrafe()
        performPlacement()
        handleTowerFacingPlacement()
        handleKeepYPlacement()
    }

    private val movementInputHandler = handler<MovementInputEvent> { event ->
        if (mc.player == null) return@handler
        if (!event.directionalInput.isMoving && !event.jump && !event.sneak) {
            // nothing
        }
        quietThreeFmcMovement()
        if (player.onGround() && stage > 0 && isForwardPressed()) {
            event.jump = true
        }
        if (eagleSneaking && !event.sneak) {
            event.sneak = true
        }
    }

    private val sprintHandler = handler<SprintEvent> {
        if (shouldStopSprint()) {
            it.sprint = false
        }
    }

    private val moveHandler = handler<PlayerMoveEvent> { event ->
        if (mc.player == null) return@handler
        val speed = getSpeed()
        if (speed != 1f) {
            val movement = event.movement
            event.movement = Vec3(movement.x * speed, movement.y, movement.z * speed)
        }
    }

    // ------------------------------------------------------------------ tick state

    private fun updateTickState() {
        placedThisTick = false
        updateThreeFmcState()
        quietThreeFmcMovement()
        if (rotationTick > 0) rotationTick--
        updateEagle()
        updateHypixelTower()
        updateStage()
    }

    private fun updateThreeFmcState() {
        if (!isThreeFmcMode()) {
            threeFmcAirTicks = 0
            threeFmcGroundTicks = 0
            threeFmcPlaceCooldown = 0
            return
        }
        if (player.onGround()) {
            threeFmcGroundTicks++
            threeFmcAirTicks = 0
        } else {
            threeFmcAirTicks++
            threeFmcGroundTicks = 0
        }
        if (threeFmcPlaceCooldown > 0) threeFmcPlaceCooldown--
    }

    private fun quietThreeFmcMovement() {
        if (!isThreeFmcMode() || isThreeFmcTellyMode()) return
        player.isSprinting = false
    }

    private fun updateHypixelTower() {
        if (!towerHypixel) return
        if (player.deltaMovement.y > 0.0 || player.deltaMovement.y < -0.09) return
        val motion = player.deltaMovement
        if (sqrt(motion.x * motion.x + motion.z * motion.z) > 0.02) return
        if (anyMovementKeyDown()) return
        if (!mc.options.keyJump.isDown) return
        setMotionY(-0.38)
    }

    private fun anyMovementKeyDown(): Boolean {
        val options = mc.options
        return options.keyUp.isDown || options.keyDown.isDown || options.keyLeft.isDown || options.keyRight.isDown
    }

    private fun updateStage() {
        if (!player.onGround()) return
        if (stage > 0) stage--
        if (stage < 0) stage++
        if (stage == 0 && canActivateStage()) {
            stage = 1
        }
        startY = if (shouldKeepY) startY else floor(player.y).toInt()
        shouldKeepY = false
        towering = false
    }

    private fun canActivateStage(): Boolean {
        if (keepYMode == KeepYMode.NONE) return false
        if (keepYOnPress && !player.isUsingItem) return false
        if (disableWhileJumpActive && player.hasEffect(MobEffects.JUMP_BOOST)) return false
        return !mc.options.keyJump.isDown
    }

    private fun updateEagle() {
        if (!eagle) {
            eagleSneaking = false
            eagleSneakTicks = 0
            return
        }
        if (eagleSneakTicks > 0) {
            eagleSneakTicks--
            if (eagleSneakTicks == 0) eagleSneaking = false
            return
        }
        if (shouldSneak()) {
            eagleSneaking = true
            eagleSneakTicks = 2
            eagleLastSneakTime = System.currentTimeMillis()
            eagleBlocksPlaced = 0
        }
    }

    private fun shouldSneak(): Boolean {
        if (!eagle || !player.onGround()) return false
        if (eagleBlocksPlaced < blocksPerSneak) return false
        if (System.currentTimeMillis() - eagleLastSneakTime < sneakDelay.toLong()) return false
        return isNearEdge()
    }

    private fun isNearEdge(): Boolean {
        if (!player.onGround()) return false
        val fracX = player.x - floor(player.x)
        val fracZ = player.z - floor(player.z)
        val threshold = edgeDistance.toDouble()
        val minDist = minOf(minOf(fracX, 1.0 - fracX), minOf(fracZ, 1.0 - fracZ))
        return minDist <= threshold
    }

    private fun updateBlockCount() {
        val selected = player.inventory.selectedSlot
        val stack = player.inventory.getItem(selected)
        val count = if (isValidBlock(stack)) stack.count else 0
        blockCount = min(blockCount, count)
        if (blockCount > 0) return
        val startSlot = if (blockCount == 0) selected - 1 else selected
        for (i in startSlot downTo startSlot - 8) {
            val hotbarSlot = (i % 9 + 9) % 9
            val candidate = player.inventory.getItem(hotbarSlot)
            if (isValidBlock(candidate)) {
                SilentHotbar.selectSlotSilently(this, hotbarSlot, 10)
                blockCount = candidate.count
                return
            }
        }
    }

    // ------------------------------------------------------------------ rotations

    private fun getCurrentYaw(): Float = getMovementDirectionOfInput(player.rotation.yaw)

    private fun isForwardPressed(): Boolean = mc.options.keyUp.isDown

    private fun isDiagonal(yawValue: Float): Boolean {
        val absYaw = abs(yawValue % 90f)
        return absYaw > 20f && absYaw < 70f
    }

    private fun isThreeFmcMode(): Boolean = rotationMode == RotationMode.THREE_FMC

    private fun isThreeFmcTellyMode(): Boolean =
        isThreeFmcMode() && (keepYMode == KeepYMode.TELLY || keepYMode == KeepYMode.EXTRA_TELLY)

    private fun isSnapMode(): Boolean = rotationMode == RotationMode.SNAP || rotationMode == RotationMode.SNAP2

    private fun isTowering(): Boolean {
        if (!player.onGround() || !isForwardPressed() || hasCollisionAbove()) {
            return false
        }
        val keepY = keepYMode == KeepYMode.TELLY || keepYMode == KeepYMode.EXTRA_TELLY
        val tower = towerMode == TowerMode.TELLY
        return (keepY && stage > 0) || (tower && mc.options.keyJump.isDown)
    }

    private fun hasCollisionAbove(): Boolean =
        world.getBlockCollisions(player, player.boundingBox.move(0.0, 1.0, 0.0)).anyNotEmpty()

    private fun hasCollisionBelow(): Boolean =
        world.getBlockCollisions(player, player.boundingBox.move(0.0, -1.0, 0.0)).anyNotEmpty()

    private fun shouldStopSprint(): Boolean {
        if (isThreeFmcMode() && !isThreeFmcTellyMode()) return true
        if (isTowering()) return false
        val stageActive = keepYMode == KeepYMode.VANILLA || keepYMode == KeepYMode.EXTRA ||
            keepYMode == KeepYMode.EXTRA_TELLY
        return !stageActive || stage <= 0
    }

    private fun getSpeed(): Float {
        if (!player.onGround()) return airMotion / 100f
        return if (player.hasEffect(MobEffects.SPEED)) speedMotion / 100f else groundMotion / 100f
    }

    @Suppress("CognitiveComplexMethod", "LongMethod")
    private fun updateRotationTargets() {
        val currentRotation = RotationManager.currentRotation ?: player.rotation
        val eventYaw = currentRotation.yaw
        val eventPitch = currentRotation.pitch
        updateBlockCount()
        val currentYaw = getCurrentYaw()
        val yawDiffTo180 = wrapAngleDiff(currentYaw - 180f, eventYaw)
        val diagonalYaw = if (isDiagonal(currentYaw)) {
            yawDiffTo180
        } else {
            wrapAngleDiff(currentYaw - 135f * (if ((currentYaw + 180f) % 90f < 45f) 1f else -1f), eventYaw)
        }
        val snapMode = isSnapMode()
        val threeFmcMode = isThreeFmcMode()
        val threeFmcTelly = isThreeFmcTellyMode()
        snapRotating = false
        if (!canRotate) {
            applyInitialRotation(eventYaw, eventPitch, currentYaw, yawDiffTo180, diagonalYaw)
        }
        var blockData = getBlockData()
        var hitVec: Vec3? = null
        if (blockData != null) {
            val best = findBestPlacement(blockData, eventYaw)
            if (best != null) {
                yaw = best.rotation.yaw
                pitch = best.rotation.pitch
                hitVec = best.hitVec
                canRotate = true
            } else if (threeFmcMode) {
                canRotate = false
            }
        }
        val towerRotating = towering || isTowering()
        var snapCanPlace = true
        if (snapMode && !towerRotating && blockData != null) {
            val currentMop = getPlacementHit(blockData, eventYaw, eventPitch)
            if (currentMop != null) {
                val snap = getSnapRotation(blockData, eventYaw, eventPitch)
                if (snap == null) {
                    snapCanPlace = false
                    hitVec = null
                } else {
                    yaw = snap[0]
                    pitch = snap[1]
                    canRotate = true
                    hitVec = getPlacementHit(blockData, yaw, pitch)?.location ?: currentMop.location
                    snapRotating = true
                    val snapDelay = if (rotationMode == RotationMode.SNAP2) 0 else 1
                    if (rotationTick > snapDelay) rotationTick = snapDelay
                }
            } else if (hitVec != null && canRotate) {
                val snap = getSnapRotation(blockData, yaw, pitch)
                if (snap == null) {
                    snapCanPlace = false
                    hitVec = null
                } else {
                    yaw = snap[0]
                    pitch = snap[1]
                    val snapMop = getPlacementHit(blockData, yaw, pitch)
                    if (snapMop != null) hitVec = snapMop.location
                    snapRotating = true
                    val snapDelay = if (rotationMode == RotationMode.SNAP2) 0 else 1
                    if (rotationTick > snapDelay) rotationTick = snapDelay
                }
            }
        }
        if (canRotate && isForwardPressed() && abs(Mth.wrapDegrees(yawDiffTo180 - yaw)) < 90f) {
            when (rotationMode) {
                RotationMode.BACKWARDS, RotationMode.HPYX2 -> yaw = quantizeAngle(yawDiffTo180)
                RotationMode.SIDEWAYS -> yaw = quantizeAngle(diagonalYaw)
                else -> Unit
            }
        }
        var placeYaw = yaw
        var placePitch = pitch
        val applyRotation = rotationMode != RotationMode.NONE && (!snapMode || snapRotating || towerRotating)
        if (applyRotation) {
            val state: RotationState? =
                targetRotation(eventYaw, eventPitch, towerRotating, threeFmcMode, threeFmcTelly, blockData, hitVec)
            if (state != null) {
                placeYaw = state.rotation.yaw
                placePitch = state.rotation.pitch
                hitVec = state.hitVec
                snapCanPlace = state.snapCanPlace
            }
        }
        if (threeFmcMode && blockData != null && hitVec != null) {
            hitVec = getPlacementHit(blockData, placeYaw, placePitch)?.location
            if (hitVec == null) snapCanPlace = false
        }
        if (applyRotation) {
            RotationManager.setRotationTarget(
                Rotation(placeYaw, placePitch).normalize(),
                considerInventory = false,
                valueGroup = Scaffold3RotationValueGroup,
                priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
                provider = this
            )
        }
        if (blockData != null && hitVec != null && snapCanPlace && rotationTick <= 0) {
            pendingBlockData = blockData
            pendingRotation = Rotation(placeYaw, placePitch)
            if (snapMode) rememberSnapRotation()
        }
    }

    private data class RotationState(val rotation: Rotation, val hitVec: Vec3?, val snapCanPlace: Boolean)

    @Suppress("CognitiveComplexMethod")
    private fun targetRotation(
        eventYaw: Float,
        eventPitch: Float,
        towerRotating: Boolean,
        threeFmcMode: Boolean,
        threeFmcTelly: Boolean,
        blockData: BlockData?,
        initialHitVec: Vec3?,
    ): RotationState {
        var targetYaw = yaw
        var targetPitch = pitch
        var hitVec = initialHitVec
        var snapCanPlace = true
        if ((!threeFmcMode || threeFmcTelly) && towering && (player.deltaMovement.y > 0.0 || player.y > startY + 1.0)) {
            val yawDiff = Mth.wrapDegrees(yaw - eventYaw)
            val tolerance = if (rotationTick >= 2) {
                nextFloat(tellyStartMin, tellyStartMax)
            } else {
                nextFloat(tellyNormalMin, tellyNormalMax)
            }
            if (abs(yawDiff) > tolerance) {
                val clampedYaw = clampAngle(yawDiff, tolerance)
                targetYaw = quantizeAngle(eventYaw + clampedYaw)
                rotationTick = maxOf(rotationTick, 1)
            }
        }
        if (towerRotating && isTowering()) {
            if (!threeFmcMode || threeFmcTelly) {
                val yawDelta = Mth.wrapDegrees(player.rotation.yaw - eventYaw)
                targetYaw = quantizeAngle(eventYaw + yawDelta * nextFloat(0.98f, 0.99f))
                targetPitch = quantizeAngle(nextFloat(30f, 80f))
            }
            rotationTick = 3
            towering = true
        }
        if (rotationMode == RotationMode.HPYX2 && !towerRotating) {
            val yawSpeed = if (rotationTick >= 2) nextFloat(75f, 90f) else nextFloat(32f, 45f)
            val pitchSpeed = if (rotationTick >= 2) nextFloat(35f, 45f) else nextFloat(17f, 27f)
            val yawDelta = Mth.wrapDegrees(targetYaw - eventYaw)
            val pitchDelta = (targetPitch - eventPitch).coerceIn(-90f, 90f)
            targetYaw = quantizeAngle(eventYaw + clampAngle(yawDelta, yawSpeed))
            targetPitch = quantizeAngle((eventPitch + clampAngle(pitchDelta, pitchSpeed)).coerceIn(-90f, 90f))
            if (blockData != null && hitVec != null) {
                val hpyx2Mop = getPlacementHit(blockData, targetYaw, targetPitch)
                if (hpyx2Mop == null) {
                    snapCanPlace = false
                } else {
                    hitVec = hpyx2Mop.location
                }
            }
        }
        return RotationState(Rotation(targetYaw, targetPitch), hitVec, snapCanPlace)
    }

    @Suppress("CognitiveComplexMethod")
    private fun applyInitialRotation(
        eventYaw: Float,
        eventPitch: Float,
        currentYaw: Float,
        yawDiffTo180: Float,
        diagonalYaw: Float,
    ) {
        when (rotationMode) {
            RotationMode.DEFAULT -> initYawPitch(diagonalYaw)
            RotationMode.BACKWARDS, RotationMode.HPYX2 -> initYawPitch(yawDiffTo180)
            RotationMode.SIDEWAYS, RotationMode.HYPIXEL -> initYawPitch(diagonalYaw)
            RotationMode.GODBRIDGE -> {
                yaw = quantizeAngle(Math.round(currentYaw / 45f) * 45f)
                pitch = quantizeAngle(79.3f)
            }
            RotationMode.SMOOTH -> {
                if (yaw == -180f && pitch == 0f) {
                    yaw = quantizeAngle(diagonalYaw)
                    pitch = quantizeAngle(85f)
                } else {
                    val targetYaw = if (isDiagonal(currentYaw)) diagonalYaw else yawDiffTo180
                    val yawDiff = Mth.wrapDegrees(targetYaw - yaw)
                    val pitchDiff = Mth.wrapDegrees(85f - pitch)
                    val yawTolerance = if (rotationTick >= 2) {
                        nextFloat(tellyStartMin, tellyStartMax)
                    } else {
                        nextFloat(tellyNormalMin, tellyNormalMax)
                    }
                    val pitchTolerance = if (rotationTick >= 2) {
                        nextFloat(tellyStartMin, tellyStartMax)
                    } else {
                        nextFloat(tellyNormalMin, tellyNormalMax)
                    }
                    yaw = quantizeAngle(yaw + clampAngle(yawDiff, yawTolerance))
                    pitch = quantizeAngle(pitch + clampAngle(pitchDiff, pitchTolerance))
                }
            }
            RotationMode.SNAP, RotationMode.SNAP2 -> {
                yaw = quantizeAngle(yawDiffTo180)
                pitch = quantizeAngle(85f)
            }
            RotationMode.THREE_FMC -> {
                if (yaw == -180f && pitch == 0f) {
                    yaw = quantizeAngle(eventYaw)
                    pitch = quantizeAngle(eventPitch)
                }
            }
            RotationMode.NONE -> Unit
        }
    }

    private fun initYawPitch(yawTarget: Float) {
        if (yaw == -180f && pitch == 0f) {
            yaw = quantizeAngle(yawTarget)
            pitch = quantizeAngle(85f)
        } else {
            yaw = quantizeAngle(yawTarget)
        }
    }

    @Suppress("CognitiveComplexMethod", "LongMethod")
    private fun findBestPlacement(blockData: BlockData, eventYaw: Float): BestHit? {
        val offsets = PLACE_OFFSETS
        val xs = when (blockData.facing) {
            Direction.EAST -> doubleArrayOf(1.0)
            Direction.WEST -> doubleArrayOf(0.0)
            else -> offsets
        }
        val ys = when (blockData.facing) {
            Direction.DOWN -> doubleArrayOf(0.0)
            Direction.UP -> doubleArrayOf(1.0)
            else -> offsets
        }
        val zs = when (blockData.facing) {
            Direction.NORTH -> doubleArrayOf(0.0)
            Direction.SOUTH -> doubleArrayOf(1.0)
            else -> offsets
        }
        val eye = player.eyePosition
        val baseYaw = wrapAngleDiff(yaw, eventYaw)
        var bestYaw = -180f
        var bestPitch = 0f
        var bestDiff = 0f
        var bestHit: Vec3? = null
        var found = false
        val reach = player.blockInteractionRange()
        for (dx in xs) {
            for (dy in ys) {
                for (dz in zs) {
                    val relX = blockData.blockPos.x + dx - player.x
                    val relY = blockData.blockPos.y + dy - eye.y
                    val relZ = blockData.blockPos.z + dz - player.z
                    val rotation = Rotation.fromRotationVec(relX, relY, relZ)
                    val candidateYaw = quantizeAngle(rotation.yaw)
                    val candidatePitch = quantizeAngle(rotation.pitch)
                    val mop = traceFromPlayer(Rotation(candidateYaw, candidatePitch), range = reach)
                    if (mop.type != HitResult.Type.BLOCK || mop.blockPos != blockData.blockPos ||
                        mop.direction != blockData.facing
                    ) {
                        continue
                    }
                    val totalDiff = abs(rotation.yaw - baseYaw) + abs(rotation.pitch - pitch)
                    if (!found || totalDiff < bestDiff) {
                        found = true
                        bestYaw = candidateYaw
                        bestPitch = candidatePitch
                        bestDiff = totalDiff
                        bestHit = mop.location
                    }
                }
            }
        }
        if (!found) return null
        return BestHit(Rotation(bestYaw, bestPitch), bestHit ?: return null)
    }

    private fun getPlacementHit(blockData: BlockData, yawValue: Float, pitchValue: Float): BlockHitResult? {
        val mop = traceFromPlayer(Rotation(yawValue, pitchValue), range = player.blockInteractionRange())
        if (mop.type == HitResult.Type.BLOCK && mop.blockPos == blockData.blockPos &&
            mop.direction == blockData.facing
        ) {
            return mop
        }
        return null
    }

    private fun isDuplicateSnapRotation(yawValue: Float): Boolean =
        !lastSnapPlaceYaw.isNaN() && abs(Mth.wrapDegrees(yawValue - lastSnapPlaceYaw)) < 0.35f

    private fun getSnapRotation(blockData: BlockData, yawValue: Float, pitchValue: Float): FloatArray? {
        val baseYaw = quantizeAngle(yawValue)
        val basePitch = quantizeAngle(pitchValue.coerceIn(-90f, 90f))
        if (!isDuplicateSnapRotation(baseYaw)) return floatArrayOf(baseYaw, basePitch)
        for (i in 0 until 24) {
            val yawStep = 0.35f + 0.075f * (i / 2)
            val pitchStep = 0.025f + 0.01f * (i / 3)
            val testYaw = quantizeAngle(baseYaw + if (i % 2 == 0) yawStep else -yawStep)
            val testPitch = quantizeAngle((basePitch + if (i % 4 < 2) pitchStep else -pitchStep).coerceIn(-90f, 90f))
            if (!isDuplicateSnapRotation(testYaw) && getPlacementHit(blockData, testYaw, testPitch) != null) {
                return floatArrayOf(testYaw, testPitch)
            }
        }
        return null
    }

    private fun rememberSnapRotation() {
        lastSnapPlaceYaw = yaw
        lastSnapPlacePitch = pitch
    }

    // ------------------------------------------------------------------ block target

    private fun getBlockData(): BlockData? {
        val startYPos = floor(player.y).toInt()
        val targetY = (if (stage != 0 && !shouldKeepY) min(startYPos, startY) else startYPos) - 1
        val targetPos = BlockPos(floor(player.x).toInt(), targetY, floor(player.z).toInt())
        if (!isReplaceable(targetPos)) return null
        val positions = ArrayList<BlockPos>()
        for (x in -4..4) {
            for (y in -4..0) {
                for (z in -4..4) {
                    val pos = targetPos.offset(x, y, z)
                    if (isPickCandidate(pos)) positions.add(pos)
                }
            }
        }
        if (positions.isEmpty()) return null
        positions.sortBy { it.distToCenterSqr(targetPos.x + 0.5, targetPos.y + 0.5, targetPos.z + 0.5) }
        val pos = positions[0]
        val facing = getBestFacing(pos, targetPos) ?: return null
        return BlockData(pos, facing)
    }

    private fun isPickCandidate(pos: BlockPos): Boolean {
        if (isReplaceable(pos) || isInteractableBlock(pos)) return false
        val reach = player.blockInteractionRange()
        if (player.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) > reach * reach) return false
        if (stage != 0 && !shouldKeepY && pos.y >= startY) return false
        return Direction.entries.any { it != Direction.DOWN && isReplaceable(pos.relative(it)) }
    }

    private fun isReplaceable(pos: BlockPos): Boolean = world.getBlockState(pos).canBeReplaced()

    private fun isInteractableBlock(pos: BlockPos): Boolean {
        val state = world.getBlockState(pos)
        return state.block.isInteractable(state)
    }

    private fun getBestFacing(pos: BlockPos, targetPos: BlockPos): Direction? {
        var best: Direction? = null
        var bestDistance = 0.0
        for (facing in Direction.entries) {
            if (facing == Direction.DOWN) continue
            val adjacent = pos.relative(facing)
            if (adjacent.y > targetPos.y) continue
            val distance = adjacent.distToCenterSqr(targetPos.x + 0.5, targetPos.y + 0.5, targetPos.z + 0.5)
            if (best == null || distance < bestDistance || (distance == bestDistance && facing == Direction.UP)) {
                best = facing
                bestDistance = distance
            }
        }
        return best
    }

    // ------------------------------------------------------------------ placement

    private fun canThreeFmcPlaceNow(): Boolean {
        if (!isThreeFmcMode()) return true
        if (placedThisTick || threeFmcPlaceCooldown > 0) return false
        if ((!isThreeFmcTellyMode() && player.isSprinting) || player.horizontalCollision ||
            player.hurtTime > 0
        ) {
            return false
        }
        if (player.onGround()) return abs(player.deltaMovement.y) < 1.0E-4 && threeFmcGroundTicks > 0
        return if (isThreeFmcTellyMode()) threeFmcAirTicks > 1 else threeFmcAirTicks > 2
    }

    private fun placeBlock(hitResult: BlockHitResult): Boolean {
        if (!canThreeFmcPlaceNow()) return false
        if (!isValidBlock(player.getItemInHand(InteractionHand.MAIN_HAND)) || blockCount <= 0) return false
        val rotation = RotationManager.currentRotation ?: player.rotation
        doPlacement(
            hitResult = hitResult,
            rotation = rotation,
            hand = InteractionHand.MAIN_HAND
        )
        if (!player.isCreative) blockCount--
        placedThisTick = true
        if (isThreeFmcMode()) threeFmcPlaceCooldown = 1
        eagleBlocksPlaced++
        return true
    }

    @Suppress("ReturnCount")
    private fun performPlacement() {
        val data = pendingBlockData
        val rotation = pendingRotation
        pendingBlockData = null
        pendingRotation = null
        if (data == null || rotation == null) return
        val current = RotationManager.currentRotation ?: player.rotation
        val hit = getPlacementHit(data, current.yaw, current.pitch) ?: return
        if (!placeBlock(hit)) return
        if (isSnapMode()) rememberSnapRotation()
        if (!multiPlace || isSnapMode()) return
        repeat(3) {
            val next = getBlockData() ?: return
            val now = RotationManager.currentRotation ?: player.rotation
            val nextHit = getPlacementHit(next, now.yaw, now.pitch) ?: return
            if (!placeBlock(nextHit)) return
        }
    }

    private fun handleTowerFacingPlacement() {
        val facing = targetFacing ?: return
        targetFacing = null
        if (isThreeFmcMode() || rotationTick > 0 || placedThisTick) return
        val below = BlockPos(floor(player.x).toInt(), floor(player.y).toInt() - 1, floor(player.z).toInt())
        val data = BlockData(below, facing)
        val hitResult = getPlacementHit(data, yaw, pitch)
            ?: BlockHitResult(clickVector(below, facing), facing, below, false)
        placeBlock(hitResult)
    }

    private fun handleKeepYPlacement() {
        if (keepYMode != KeepYMode.EXTRA && keepYMode != KeepYMode.EXTRA_TELLY) return
        if (stage <= 0 || player.onGround() || targetFacing != null) return
        val nextBlockY = floor(player.y + player.deltaMovement.y).toInt()
        if (nextBlockY > startY || player.y <= startY + 1.0) return
        shouldKeepY = true
        if (rotationTick > 0 || placedThisTick) return
        val data = getBlockData() ?: return
        val hit = getPlacementHit(data, yaw, pitch) ?: return
        placeBlock(hit)
    }

    // ------------------------------------------------------------------ tower

    private fun updateTowerStrafe() {
        val towerActive = towerMode == TowerMode.VANILLA || towerMode == TowerMode.EXTRA
        if (!towerActive) return
        if (isThreeFmcMode() && !isThreeFmcTellyMode()) {
            towerTick = 0
            towerDelay = 0
            return
        }
        val condition = !player.horizontalCollision && player.hurtTime <= 5 &&
            !player.hasEffect(MobEffects.JUMP_BOOST) && mc.options.keyJump.isDown && isHoldingBlock()
        if (!condition) {
            towerTick = 0
            towerDelay = 0
            return
        }
        val yState = (player.y % 1.0 * 100.0).toInt()
        when (towerMode) {
            TowerMode.VANILLA -> towerVanilla(yState)
            TowerMode.EXTRA -> towerExtra(yState)
            else -> {
                towerTick = 0
                towerDelay = 0
            }
        }
    }

    private fun isHoldingBlock(): Boolean = isValidBlock(player.getItemInHand(InteractionHand.MAIN_HAND)) ||
        isValidBlock(player.offhandItem)

    @Suppress("CognitiveComplexMethod")
    private fun towerVanilla(yState: Int) {
        when (towerTick) {
            0 -> if (player.onGround()) {
                towerTick = 1
                setMotionY(-0.0784000015258789)
            }
            1 -> if (yState == 0 && hasCollisionBelow()) {
                startY = floor(player.y).toInt()
                towerTick = 2
                setMotionY(0.42)
                if (!isForwardPressed()) stopHorizontal()
            } else {
                towerTick = 0
            }
            2 -> {
                towerTick = 3
                setMotionY(0.75 - player.y % 1.0)
            }
            3 -> {
                towerTick = 1
                setMotionY(1.0 - player.y % 1.0)
            }
            else -> towerTick = 0
        }
    }

    @Suppress("CognitiveComplexMethod", "LongMethod")
    private fun towerExtra(yState: Int) {
        when (towerTick) {
            0 -> if (player.onGround()) {
                towerTick = 1
                setMotionY(-0.0784000015258789)
            }
            1 -> if (yState != 0 || !hasCollisionBelow()) {
                towerTick = 0
                towerDelay = 0
            } else {
                startY = floor(player.y).toInt()
                towerTick = 2
                setMotionY(0.42)
                if (isForwardPressed()) {
                    towerDelay++
                } else {
                    towerDelay = 2
                    stopHorizontal()
                    val facing = yawToFacing(Mth.wrapDegrees(yaw - 180f))
                    val distance = distanceToEdge(facing)
                    if (distance <= 0.1) {
                        targetFacing = facing
                    } else if (player.onGround()) {
                        moveOffsetTowards(facing, distance)
                    }
                }
            }
            2 -> {
                towerTick = 3
                setMotionY(player.deltaMovement.y - nextDouble(0.00101, 0.00109))
            }
            3 -> if (towerDelay >= 4) {
                towerTick = 4
                towerDelay = 0
            } else {
                towerTick = 1
                setMotionY(1.0 - player.y % 1.0)
            }
            4 -> towerTick = 5
            5 -> if (!hasCollisionBelow()) {
                towerTick = 0
            } else {
                towerTick = 1
                var motion = player.deltaMovement.y
                motion = (motion - 0.08) * 0.98
                motion = (motion - 0.08) * 0.98
                setMotionY(motion)
            }
            else -> {
                towerTick = 0
                towerDelay = 0
            }
        }
    }

    private fun moveOffsetTowards(facing: Direction, distance: Double) {
        if (!player.onGround()) return
        val offset = min(getRandomOffset(), distance - 0.05)
        val jitter = nextDouble(0.02, 0.03)
        val dx = facing.stepX.toDouble()
        val dz = facing.stepZ.toDouble()
        val nextBox = player.boundingBox.move(dx * (offset - jitter), 0.0, dz * (offset - jitter))
        if (world.getBlockCollisions(player, nextBox).anyNotEmpty()) return
        setMotionY(-0.0784000015258789)
        player.setPos(
            nextBox.minX + (nextBox.maxX - nextBox.minX) / 2.0,
            nextBox.minY,
            nextBox.minZ + (nextBox.maxZ - nextBox.minZ) / 2.0
        )
    }

    private fun getRandomOffset(): Double = 0.2155 - nextDouble(1.0E-4, 9.0E-4)

    private fun yawToFacing(yawValue: Float): Direction = when {
        yawValue < -135f || yawValue > 135f -> Direction.NORTH
        yawValue < -45f -> Direction.EAST
        yawValue < 45f -> Direction.SOUTH
        else -> Direction.WEST
    }

    private fun distanceToEdge(facing: Direction): Double {
        return when (facing) {
            Direction.NORTH -> player.z - floor(player.z)
            Direction.EAST -> Math.ceil(player.x) - player.x
            Direction.SOUTH -> Math.ceil(player.z) - player.z
            else -> player.x - floor(player.x)
        }
    }

    // ------------------------------------------------------------------ utils

    private fun setMotionY(value: Double) {
        val motion = player.deltaMovement
        player.deltaMovement = Vec3(motion.x, value, motion.z)
    }

    private fun stopHorizontal() {
        val motion = player.deltaMovement
        player.deltaMovement = Vec3(0.0, motion.y, 0.0)
    }

    private fun clickVector(pos: BlockPos, facing: Direction): Vec3 {
        return Vec3(
            pos.x + 0.5 + facing.stepX * 0.5,
            pos.y + 0.5 + facing.stepY * 0.5,
            pos.z + 0.5 + facing.stepZ * 0.5
        )
    }

    private fun wrapAngleDiff(angle: Float, target: Float): Float = target + Mth.wrapDegrees(angle - target)

    private fun clampAngle(angle: Float, maxAngle: Float): Float {
        val limit = maxAngle.coerceIn(0f, 180f)
        return angle.coerceIn(-limit, limit)
    }

    private fun quantizeAngle(angle: Float): Float = angle - angle % 0.0096f

    private fun nextFloat(minValue: Float, maxValue: Float): Float =
        Random.nextFloat() * (maxValue - minValue) + minValue

    private fun nextDouble(minValue: Double, maxValue: Double): Double = Random.nextDouble(minValue, maxValue)

    private val PLACE_OFFSETS = doubleArrayOf(
        0.03125, 0.09375, 0.15625, 0.21875, 0.28125, 0.34375, 0.40625, 0.46875,
        0.53125, 0.59375, 0.65625, 0.71875, 0.78125, 0.84375, 0.90625, 0.96875
    )
}
