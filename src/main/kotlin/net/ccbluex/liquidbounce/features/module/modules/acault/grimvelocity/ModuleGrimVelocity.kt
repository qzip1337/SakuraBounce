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
package net.ccbluex.liquidbounce.features.module.modules.acault.grimvelocity

import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerMovementTickEvent
import net.ccbluex.liquidbounce.event.events.PlayerTickEvent
import net.ccbluex.liquidbounce.event.events.PlayerVelocityStrafe
import net.ccbluex.liquidbounce.event.events.TickPacketProcessEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.sequenceHandler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.event.tickUntil
import net.ccbluex.liquidbounce.event.waitTicks
import net.ccbluex.liquidbounce.features.blink.TrackedEntityPosition
import net.ccbluex.liquidbounce.features.blink.esp.BlinkEspBox
import net.ccbluex.liquidbounce.features.blink.esp.BlinkEspData
import net.ccbluex.liquidbounce.features.blink.esp.BlinkEspModel
import net.ccbluex.liquidbounce.features.blink.esp.BlinkEspNone
import net.ccbluex.liquidbounce.features.blink.esp.BlinkEspWireframe
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.GrimNoSlowFood
import net.ccbluex.liquidbounce.features.module.modules.acault.s08freeze.ModuleS08Freeze
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.AccelerationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.InterpolationAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.LinearAngleSmooth
import net.ccbluex.liquidbounce.utils.aiming.features.processors.anglesmooth.impl.SigmoidAngleSmooth
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.isInteractable
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.ccbluex.liquidbounce.utils.entity.boxedDistanceTo
import net.ccbluex.liquidbounce.utils.entity.getBoundingBoxAt
import net.ccbluex.liquidbounce.utils.entity.rotation
import net.ccbluex.liquidbounce.utils.entity.shouldSwingHand
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.ccbluex.liquidbounce.utils.network.handlePacket
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundRespawnPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.network.protocol.game.ServerboundInteractPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.entity.animal.Animal
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3


/**
 * Knockback reduction built around the mechanics Grim actually simulates:
 * jumping out of the knockback, delaying the velocity packet and cancelling it
 * while making sure we never look like a "no knockback" client.
 *
 * This is intentionally a separate module from [net.ccbluex.liquidbounce.features.module.modules.combat.velocity.ModuleVelocity].
 */
object ModuleGrimVelocity : ClientModule("GrimVelocity", ModuleCategories.CUSTOM) {

    private val pauseOnFlag by int("PauseOnFlag", 0, 0..20, "ticks")
    private val stopBacktrack by boolean("StopBacktrack", true)
    internal val fakeTeleport by boolean("FakeTeleport", false)

    internal val shouldStopBacktrack: Boolean
        get() = stopBacktrack && mode.activeMode.shouldStopBacktrack

    internal val pauseOnFlagTicks: Int
        get() = pauseOnFlag

    internal val remainingPauseTicks: Int
        get() = pauseTicks
    private var pauseTicks = 0

    internal val paused: Boolean
        get() = pauseTicks > 0

    val mode = modes(this, "Mode", 0) {
        arrayOf(
            GrimVelocityAttackSlow(it),
            GrimVelocityReduce(it),
            GrimVelocityJumpReset(it),
            GrimVelocityNoXZ(it),
            GrimVelocityFull(it),
            GrimVelocityDelay(it),
            GrimVelocityAttackReduce2(it)
        )
    }

    override fun onEnabled() {
        pauseTicks = 0
        super.onEnabled()
    }

    override fun onDisabled() {
        pauseTicks = 0
        super.onDisabled()
    }

    @Suppress("unused")
    private val flagHandler = handler<PacketEvent> { event ->
        if (event.origin == TransferOrigin.INCOMING && event.packet is ClientboundPlayerPositionPacket) {
            pauseTicks = pauseOnFlag
        }
    }

    @Suppress("unused")
    private val pauseHandler = handler<GameTickEvent> {
        if (pauseTicks > 0) {
            pauseTicks--
        }
    }

    /**
     * Fake S08 (Rise's Grim2Velocity). Applies the teleport position locally, zeroes our
     * velocity and cancels the vanilla handler, so our rotation is not snapped and vanilla
     * does not process the setback. The accept packet is sent manually, otherwise the
     * server keeps resending the teleport every tick while awaiting our confirmation.
     */
    @Suppress("unused")
    private val fakeTeleportHandler = handler<PacketEvent>(
        priority = EventPriorityConvention.READ_FINAL_STATE
    ) { event ->
        if (!fakeTeleport || ModuleS08Freeze.enabled || event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        val packet = event.packet as? ClientboundPlayerPositionPacket ?: return@handler
        val current = PositionMoveRotation.of(player)
        val absolute = PositionMoveRotation.calculateAbsolute(current, packet.change, packet.relatives)

        player.setPos(absolute.position)
        player.deltaMovement = Vec3.ZERO
        event.cancelEvent()

        sendPacketSilently(
            ServerboundAcceptTeleportationPacket(
                packet.id,
                player.x,
                player.y,
                player.z,
                player.yRot,
                player.xRot
            )
        )
    }

}

abstract class GrimVelocityMode(name: String) : Mode(name) {

    open val shouldStopBacktrack: Boolean
        get() = false

    protected val pause: Boolean
        get() = ModuleGrimVelocity.paused

    protected val localKnockback: ClientboundSetEntityMotionPacket?
        get() = lastLocalKnockback

    private var lastLocalKnockback: ClientboundSetEntityMotionPacket? = null

    protected fun rememberKnockback(packet: PacketEvent): ClientboundSetEntityMotionPacket? {
        if (packet.origin != TransferOrigin.INCOMING) {
            return null
        }

        val motion = packet.packet as? ClientboundSetEntityMotionPacket ?: return null

        if (motion.id() != player.id) {
            return null
        }

        lastLocalKnockback = motion
        return motion
    }

}

internal class GrimVelocityJumpReset(parent: ModeValueGroup<*>) : GrimVelocityMode("JumpReset") {

    override val parent = parent

    private val chance by float("Chance", 100f, 1f..100f, "%")
    private val requireKillAura by boolean("RequireKillAura", true)

    private var pendingJump = false

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (ModuleGrimVelocity.paused) {
            return@handler
        }

        if (rememberKnockback(event) == null) {
            return@handler
        }

        if (requireKillAura && !ModuleKillAura.running) {
            return@handler
        }

        if (Random.nextFloat() * 100f <= chance) {
            pendingJump = true
        }
    }

    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event ->
        if (!pendingJump) {
            return@handler
        }

        if (!player.onGround() || mc.gui.screen() != null) {
            return@handler
        }

        event.jump = true
        pendingJump = false
    }

}

internal class GrimVelocityFull(parent: ModeValueGroup<*>) : GrimVelocityMode("Full") {

    override val parent = parent

    private val maxStuckTicks by int("MaxStuckTicks", 5, 1..20, "ticks")
    private val onlyOnGround by boolean("OnlyOnGround", false)
    private val jumpReset by boolean("JumpReset", true)

    private var stuckTicks = 0
    private var pendingJump = false

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (stuckTicks > 0) {
            stuckTicks--
        }
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (ModuleGrimVelocity.paused) {
            return@handler
        }

        if (rememberKnockback(event) == null) {
            return@handler
        }

        if (onlyOnGround && !player.onGround()) {
            return@handler
        }

        event.cancelEvent()
        stuckTicks = maxStuckTicks
        pendingJump = jumpReset
    }

    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event ->
        if (!pendingJump) {
            return@handler
        }

        if (!player.onGround() || mc.gui.screen() != null) {
            return@handler
        }

        event.jump = true
        pendingJump = false
    }

}


/**
 * "Attack slow" knockback reduction. Instead of hiding or delaying the velocity packet we let the server apply
 * it and then cancel it inside the simulation itself: a regular, fully charged sprint attack on the very same
 * tick multiplies our velocity by 0.6 (vanilla causeExtraKnockback), which is a velocity vector Grim explicitly
 * models as `VectorType.AttackSlow`. The predicted position therefore stays at zero offset, nothing is withheld,
 * nothing is delayed and the server never observes a missing knockback.
 */
@Suppress("TooManyFunctions")
internal class GrimVelocityAttackSlow(parent: ModeValueGroup<*>) : GrimVelocityMode("AttackSlow") {

    override val parent = parent

    private enum class BrakeMode(override val tag: String) : Tagged {
        OPPOSITE("Opposite"),
        RELEASE("Release"),
        NONE("None")
    }

    private val range by float("Range", 3.0f, 1f..3.5f, "blocks")
    private val attackWindow by int("AttackWindow", 2, 0..6, "ticks")
    private val forceSprint by boolean("ForceSprint", true)
    private val mirrorVelocity by boolean("MirrorVelocity", true)
    private val brakeMode by enumChoice("BrakeMode", BrakeMode.OPPOSITE)
    private val brakeTicks by int("BrakeTicks", 2, 0..8, "ticks")
    private val brakeOnlyOnGround by boolean("BrakeOnlyOnGround", true)
    private val requireKillAura by boolean("RequireKillAura", true)
    private val jumpReset by boolean("JumpReset", true)
    private val jumpChance by float("JumpChance", 100f, 1f..100f, "%")
    private val debug by boolean("Debug", false)

    private var attackUntilTick = 0
    private var brakeUntilTick = 0
    private var knockbackVector: Vec3? = null
    private var attacked = false
    private var sprintRequestTick = -1
    private var pendingJump = false
    private var jumpUntilTick = 0

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (!ModuleGrimVelocity.paused) {
            readKnockback(event)
        }
    }

    @Suppress("unused")
    private val attackHandler = handler<PlayerMovementTickEvent> {
        if (attacked || attackUntilTick == 0 || player.tickCount > attackUntilTick) {
            return@handler
        }

        val target = selectTarget() ?: return@handler
        tryAttack(target)
    }

    /**
     * Attacks the target with a legal, fully charged sprint hit and mirrors the knockback the server will apply
     * inside [net.minecraft.world.entity.player.Player.causeExtraKnockback] so that client and server keep
     * computing the exact same motion.
     */
    private fun tryAttack(target: Entity) {
        if (!ensureSprint() || player.isUsingItem) {
            return
        }

        if (player.tickCount <= sprintRequestTick) {
            return
        }

        if (player.getAttackStrengthScale(0.5f) <= FULL_STRENGTH_SCALE) {
            return
        }

        val before = player.deltaMovement

        if (!attackEntity(target, SwingMode.DO_NOT_HIDE, keepSprint = true)) {
            return
        }

        attacked = true
        attackUntilTick = 0

        if (mirrorVelocity) {
            player.deltaMovement = player.deltaMovement.multiply(LATERAL_FACTOR, 1.0, LATERAL_FACTOR)
        }

        if (debug) {
            chat(
                "\u00a77[GrimVelocity] \u00a7fattack slow on \u00a7c${target.name.string} " +
                    "\u00a77(${horizontalSpeed(before)} \u2192 ${horizontalSpeed(player.deltaMovement)})"
            )
        }
    }

    /**
     * The extra knockback only happens when the server sees us sprinting when the attack is processed. We must not
     * send the start-sprinting packet ourselves: doing that while the game also (re)sends its own sprint state is
     * exactly what Grim flags as BadPacketsF ("sent duplicate sprinting status"). Instead we only flip the flag and
     * let the ordinary client sprint syncing push it out, then attack on one of the following ticks of the window.
     */
    private fun ensureSprint(): Boolean {
        if (player.isSprinting) {
            return true
        }

        if (!forceSprint) {
            return false
        }

        player.isSprinting = true
        sprintRequestTick = player.tickCount
        return false
    }

    @Suppress("unused")
    private val inputHandler = handler<MovementInputEvent> { event ->
        val direction = knockbackVector

        if (direction != null && brakeMode == BrakeMode.OPPOSITE && shouldBrake(direction)) {
            event.directionalInput = oppositeInput(direction)
        }

        applyJumpReset(event)
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (player.tickCount > attackUntilTick && player.tickCount > brakeUntilTick) {
            knockbackVector = null
        }

        if (player.tickCount > jumpUntilTick) {
            pendingJump = false
        }
    }

    private fun readKnockback(event: PacketEvent) {
        val motion = rememberKnockback(event) ?: return
        val movement = motion.movement()

        if (movement.x * movement.x + movement.z * movement.z < MIN_KNOCKBACK_SQ) {
            return
        }

        knockbackVector = movement
        attacked = false
        attackUntilTick = player.tickCount + attackWindow
        brakeUntilTick = player.tickCount + brakeTicks
        scheduleJump()
    }

    private fun horizontalSpeed(movement: Vec3): String =
        String.format(Locale.ROOT, "%.3f", hypot(movement.x, movement.z))

    private fun scheduleJump() {
        if (!jumpReset || Random.nextFloat() * 100f > jumpChance) {
            return
        }

        pendingJump = true
        jumpUntilTick = player.tickCount + JUMP_WINDOW_TICKS
    }

    private fun applyJumpReset(event: MovementInputEvent) {
        if (!pendingJump) {
            return
        }

        if (player.tickCount > jumpUntilTick) {
            pendingJump = false
            return
        }

        if (!player.onGround() || mc.gui.screen() != null) {
            return
        }

        event.jump = true
        pendingJump = false

        if (debug) {
            chat("\u00a77[GrimVelocity] \u00a7fjump reset")
        }
    }

    private fun shouldBrake(knockback: Vec3): Boolean {
        if (brakeMode == BrakeMode.NONE || brakeTicks <= 0 || player.tickCount > brakeUntilTick) {
            return false
        }

        if (brakeOnlyOnGround && !player.onGround()) {
            return false
        }

        return knockback.horizontalDistanceSqr() > 0.0
    }

    private fun selectTarget(): Entity? {
        val auraTarget = if (ModuleKillAura.running) ModuleKillAura.targetTracker.target else null

        if (auraTarget != null && canAttack(auraTarget)) {
            return auraTarget
        }

        if (requireKillAura) {
            return null
        }

        return world.players()
            .asSequence()
            .filter { it !== player && canAttack(it) }
            .minByOrNull { player.distanceToSqr(it) }
    }

    private fun canAttack(entity: Entity): Boolean {
        if (entity === player || !entity.isAlive || entity.isSpectator) {
            return false
        }

        if (FriendManager.isFriend(entity) || ProtectedPlayers.isProtected(entity) || IrcRoster.isMember(entity)) {
            return false
        }

        if (player.distanceTo(entity) > range) {
            return false
        }

        return isLookingAtEntity(
            toEntity = entity,
            range = range.toDouble() + 0.25,
            rotation = RotationManager.serverRotation
        ) != null
    }

    private fun oppositeInput(knockback: Vec3): DirectionalInput {
        val yaw = Math.toRadians(player.yRot.toDouble())
        val forwardX = -sin(yaw)
        val forwardZ = cos(yaw)
        val leftX = cos(yaw)
        val leftZ = sin(yaw)
        val targetX = -knockback.x
        val targetZ = -knockback.z

        var bestForward = 0
        var bestLeft = 0
        var bestDot = Double.NEGATIVE_INFINITY

        for (forward in -1..1) {
            for (left in -1..1) {
                if (forward == 0 && left == 0) {
                    continue
                }

                val dot = (forwardX * forward + leftX * left) * targetX +
                    (forwardZ * forward + leftZ * left) * targetZ

                if (dot > bestDot) {
                    bestDot = dot
                    bestForward = forward
                    bestLeft = left
                }
            }
        }

        return DirectionalInput(
            forwards = bestForward > 0,
            backwards = bestForward < 0,
            left = bestLeft > 0,
            right = bestLeft < 0
        )
    }

}

/**
 * Rise-style "reduce". After the server knocks us back we keep attacking a nearby target for a short window.
 * Every sprint attack the server processes counts as a legal "attack slow" event, so the ordinary 0.6 velocity
 * reduction happens inside the simulation: nothing is hidden, nothing is delayed, no velocity packet is cancelled.
 *
 * The important part compared to a plain "swing whenever hit" loop is the bad packet guard: attacks, swings, slot
 * switches, block placements and inventory clicks all have to wait for the next movement packet before we may
 * attack again, otherwise the burst of action packets right after a hit is what gets flagged.
 */
@Suppress("TooManyFunctions")
internal class GrimVelocityReduce(parent: ModeValueGroup<*>) : GrimVelocityMode("Reduce") {

    override val parent = parent

    private val range by float("Range", 7.0f, 1f..7.0f, "blocks")
    private val window by int("Window", 6, 0..20, "ticks")
    private val targetPlayers by boolean("TargetPlayers", true)
    private val targetInvisibles by boolean("TargetInvisibles", false)
    private val targetAnimals by boolean("TargetAnimals", false)
    private val targetMobs by boolean("TargetMobs", true)
    private val targetTeammates by boolean("TargetTeammates", true)
    private val mirrorVelocity by boolean("MirrorVelocity", true)
    private val requireKillAura by boolean("RequireKillAura", false)
    private val debug by boolean("Debug", false)

    private var velocityTick = -1
    private var badPacket = false

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        when (event.origin) {
            TransferOrigin.INCOMING -> onKnockback(event)
            TransferOrigin.OUTGOING -> trackBadPacket(event.packet)
        }
    }

    @Suppress("unused")
    private val attackHandler = handler<PlayerMovementTickEvent> {
        reduce()
    }

    private fun onKnockback(event: PacketEvent) {
        if (ModuleGrimVelocity.paused) {
            return
        }

        val movement = rememberKnockback(event)?.movement() ?: return

        if (movement.x * movement.x + movement.z * movement.z < MIN_KNOCKBACK_SQ) {
            return
        }

        velocityTick = player.tickCount
    }

    /**
     * Every action packet that the anti-cheat expects to be followed by a movement packet marks the current
     * "position sync" as dirty. Only a movement packet clears it again.
     */
    private fun trackBadPacket(packet: Packet<*>) {
        if (packet is ServerboundMovePlayerPacket) {
            badPacket = false
            return
        }

        if (isActionPacket(packet)) {
            badPacket = true
        }
    }

    private fun isActionPacket(packet: Packet<*>): Boolean = when (packet) {
        is ServerboundSetCarriedItemPacket,
        is ServerboundPunchPacket,
        is ServerboundAttackPacket,
        is ServerboundInteractPacket,
        is ServerboundUseItemOnPacket,
        is ServerboundUseItemPacket,
        is ServerboundPlayerActionPacket,
        is ServerboundContainerClickPacket,
        is ServerboundContainerButtonClickPacket,
        is ServerboundContainerClosePacket -> true
        else -> false
    }

    private fun reduce() {
        if (ModuleGrimVelocity.paused || badPacket || velocityTick < 0) {
            return
        }

        val age = player.tickCount - velocityTick

        if (age !in 0..window) {
            return
        }

        if (player.isUsingItem || !player.isSprinting) {
            return
        }

        if (player.getAttackStrengthScale(0.5f) <= FULL_STRENGTH_SCALE) {
            return
        }

        val target = selectTarget() ?: return

        if (!attackEntity(target, SwingMode.DO_NOT_HIDE, keepSprint = true)) {
            return
        }

        if (mirrorVelocity) {
            player.deltaMovement = player.deltaMovement.multiply(LATERAL_FACTOR, 1.0, LATERAL_FACTOR)
        }

        velocityTick = -1

        if (debug) {
            chat("\u00a77[GrimVelocity] \u00a7freduce on \u00a7c${target.name.string}\u00a77 (age=$age)")
        }
    }

    private fun selectTarget(): Entity? {
        if (requireKillAura) {
            if (!ModuleKillAura.running) {
                return null
            }

            val auraTarget = ModuleKillAura.targetTracker.target ?: return null
            return auraTarget.takeIf { canAttack(it) }
        }

        return world.players()
            .asSequence()
            .filter { it !== player && canAttack(it) }
            .minByOrNull { player.distanceToSqr(it) }
    }

    private fun canAttack(entity: Entity): Boolean {
        if (entity === player || !entity.isAlive || entity.isSpectator) {
            return false
        }

        if (entity.isInvisible && !targetInvisibles) {
            return false
        }

        if (!matchesType(entity)) {
            return false
        }

        if (entity is Player && !targetTeammates && sameTeam(entity)) {
            return false
        }

        if (FriendManager.isFriend(entity) || ProtectedPlayers.isProtected(entity) || IrcRoster.isMember(entity)) {
            return false
        }

        if (player.distanceTo(entity) > range) {
            return false
        }

        return isLookingAtEntity(
            toEntity = entity,
            range = range.toDouble() + 0.25,
            rotation = RotationManager.serverRotation
        ) != null
    }

    private fun matchesType(entity: Entity): Boolean = when (entity) {
        is Player -> targetPlayers
        is Animal -> targetAnimals
        is Monster -> targetMobs
        else -> entity is LivingEntity && targetMobs
    }

    private fun sameTeam(entity: Player): Boolean {
        val ourColor = player.team?.color
        val theirColor = entity.team?.color
        return ourColor != null && ourColor == theirColor
    }

}

private const val JUMP_WINDOW_TICKS = 3
private const val FULL_STRENGTH_SCALE = 0.9f
private const val MIN_KNOCKBACK_SQ = 0.01
private const val LATERAL_FACTOR = 0.6

@Suppress("unused", "TooManyFunctions", "CognitiveComplexMethod", "ReturnCount")
internal class GrimVelocityDelay(parent: ModeValueGroup<*>) : GrimVelocityMode("Delay") {

    override val parent = parent

    private val delayMode = modes("Mode", 1) {
        arrayOf(
            GrimVelocityDelayInAir(it),
            GrimVelocityDelayByTicks(it),
        )
    }

    private val requireKillAura by boolean("RequireKillAura", true)

    private val renderTargetMode = modes("RenderTargetMode", 2) {
        arrayOf(
            BlinkEspBox(it, ::getEspData),
            BlinkEspModel(it, getEspData = ::getEspData),
            BlinkEspWireframe(it, ::getEspData),
            BlinkEspNone(it),
        )
    }.apply {
        doNotIncludeAlways()
    }

    private var delaying = false
    private var damage = false
    private var delayTicks = 0
    private var jump = false
    private var target: Entity? = null
    private var targetPos: TrackedEntityPosition? = null
    private val packets = ConcurrentLinkedQueue<Packet<*>>()

    override val shouldStopBacktrack: Boolean
        get() = delaying

    private fun getEspData(): BlinkEspData? {
        val target = target ?: return null
        val targetPos = targetPos ?: return null
        return BlinkEspData(target, targetPos.base, target.rotation)
    }

    override fun disable() {
        delaying = false
        damage = false
        delayTicks = 0
        jump = false
        target = null
        targetPos = null
        packets.clear()
    }

    private fun handle() {
        val queued = packets.toList()
        packets.clear()
        queued.forEach { handlePacket(it) }
        delaying = false
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        val packet = event.packet

        if (delaying) {
            when (packet) {
                is ClientboundDisconnectPacket,
                is ClientboundRespawnPacket,
                is ClientboundLoginPacket,
                is ClientboundPlayerPositionPacket -> handle()

                is ClientboundMoveEntityPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = target
                    val targetPos = targetPos
                    if (target != null && targetPos != null && packet.getEntity(world) == target) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundTeleportEntityPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = target
                    val targetPos = targetPos
                    if (target != null && targetPos != null && packet.id == target.id) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundEntityPositionSyncPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = target
                    val targetPos = targetPos
                    if (target != null && targetPos != null && packet.id == target.id) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundSetEntityMotionPacket,
                is ClientboundPingPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                }
            }
            return@handler
        }

        if (pause) {
            return@handler
        }

        if (packet is ClientboundDamageEventPacket && packet.entityId == player.id) {
            damage = true
        }
        if (!damage || packet !is ClientboundSetEntityMotionPacket || packet.id != player.id) {
            return@handler
        }
        damage = false

        if (requireKillAura && (!ModuleKillAura.running || ModuleKillAura.targetTracker.target == null)) {
            return@handler
        }

        val activeMode = delayMode.activeMode
        if (activeMode is GrimVelocityDelayInAir && player.onGround()) {
            if (activeMode.jumpReset) {
                jump = (1..100).random() <= activeMode.jumpResetChance
            }
            return@handler
        }

        delayTicks = when (activeMode) {
            is GrimVelocityDelayInAir -> 40
            is GrimVelocityDelayByTicks -> activeMode.delay.random()
            else -> 0
        }
        delaying = true

        if (ModuleKillAura.running) {
            ModuleKillAura.targetTracker.target?.let { killAuraTarget ->
                target = killAuraTarget
                targetPos = TrackedEntityPosition(killAuraTarget)
            }
        }

        event.cancelEvent()
        packets.add(packet)
    }

    @Suppress("unused")
    private val tickPacketProcessEventHandler = handler<TickPacketProcessEvent> {
        if (!delaying) {
            return@handler
        }

        val activeMode = delayMode.activeMode
        val done = when (activeMode) {
            is GrimVelocityDelayInAir -> player.onGround() || delayTicks <= 0
            is GrimVelocityDelayByTicks -> delayTicks <= 0
            else -> true
        }
        if (!done) {
            return@handler
        }

        handle()
        if (activeMode is GrimVelocityDelayInAir && activeMode.jumpReset) {
            jump = (1..100).random() <= activeMode.jumpResetChance
        }
        target = null
        targetPos = null
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        if (!jump) {
            return@handler
        }
        if (!InventoryManager.isInventoryOpen &&
            mc.gui.screen() !is ContainerScreen &&
            player.onGround()
        ) {
            event.jump = true
        }
        jump = false
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (delaying) {
            delayTicks--
        }
    }

}

internal class GrimVelocityDelayInAir(parent: ModeValueGroup<*>) : Mode("InAir") {

    override val parent = parent

    val jumpReset by boolean("JumpReset", true)
    val jumpResetChance by int("JumpResetChance", 100, 0..100, "%")

}

internal class GrimVelocityDelayByTicks(parent: ModeValueGroup<*>) : Mode("ByTicks") {

    override val parent = parent

    val delay by intRange("Delay", 5..10, 0..60, "ticks")

}

@Suppress("unused", "TooManyFunctions", "CognitiveComplexMethod", "ReturnCount")
internal class GrimVelocityAttackReduce2(parent: ModeValueGroup<*>) : GrimVelocityMode("AttackReduce2") {

    override val parent = parent

    private enum class AttackMode(override val tag: String) : Tagged {
        ONE_TIME("OneTime"),
        PER_TICK("PerTick"),
    }

    private enum class JumpResetStep {
        NONE, SHOULD_JUMP, NO_JUMP, JUMP,
    }

    private val attackCount by intRange("AttackCount", 5..5, 0..20)
    private val autoAttackCount by boolean("AutoAttackCount", true)
    private val attackMode by enumChoice("AttackMode", AttackMode.PER_TICK)
    private val attackTargetRange by float("AttackTargetRange", 3f, 0f..6f)
    private val alinkInAir by boolean("AlinkInAir", true)
    private val alinkTargetRange by floatRange("AlinkTargetRange", 2f..6f, 0f..20f)
    private val alinkMaxDelay by int("AlinkMaxDelay", 30, 0..200, "ticks")

    private val autoRotate = tree(object : ToggleableValueGroup(this, "AutoRotate", true) {
        val rotationTime by int("RotationTime", 2, 0..20, "ticks")
        val angleSmooth = modes(this, "AngleSmooth", 0) {
            arrayOf(
                LinearAngleSmooth(it),
                SigmoidAngleSmooth(it),
                InterpolationAngleSmooth(it),
                AccelerationAngleSmooth(it),
            )
        }
        val notDuringKillAura by boolean("NotDuringKillAura", false)

        val canRotate: Boolean
            get() = enabled &&
                (!notDuringKillAura ||
                    !ModuleKillAura.running ||
                    ModuleKillAura.targetTracker.target == null)
    })

    private val jumpReset = tree(object : ToggleableValueGroup(this, "JumpReset", true) {
        val onlyPressJumpKey by boolean("OnlyPressJumpKey", true)
        val chance by int("Chance", 100, 1..100, "%")
    })

    private val requireKillAura by boolean("RequireKillAura", true)
    private val debug by boolean("Debug", false)

    private val renderTargetMode = modes("RenderTargetMode", 2) {
        arrayOf(
            BlinkEspBox(it, ::getEspData),
            BlinkEspModel(it, getEspData = ::getEspData),
            BlinkEspWireframe(it, ::getEspData),
            BlinkEspNone(it),
        )
    }.apply {
        doNotIncludeAlways()
    }

    private var target: Entity? = null
    private var renderTarget: Entity? = null
    private var renderTargetPos: TrackedEntityPosition? = null
    private var attackQueue = 0
    private var receiveDamage = false
    private var alinkTicks = -1
    private var releaseReason: String? = null
    private var velocity = 0.0
    private var jumpResetStep = JumpResetStep.NONE
    private val packets = ConcurrentLinkedQueue<Packet<*>>()

    override val shouldStopBacktrack: Boolean
        get() = alinkTicks >= 0 || attackQueue > 0

    private val isInAir: Boolean
        get() = !player.onGround() && !player.isInWater && !player.isInLava

    private fun getEspData(): BlinkEspData? {
        val target = renderTarget ?: return null
        val targetPos = renderTargetPos ?: return null
        return BlinkEspData(target, targetPos.base, target.rotation)
    }

    private fun chatDebug(message: String) {
        if (debug) {
            chat(message)
        }
    }

    override fun enable() {
        reset()
        jumpResetStep = JumpResetStep.NONE
    }

    override fun disable() {
        reset()
        jumpResetStep = JumpResetStep.NONE
    }

    private fun reset() {
        target = null
        renderTarget = null
        renderTargetPos = null
        attackQueue = 0
        receiveDamage = false
        alinkTicks = -1
        releaseReason = null
        velocity = 0.0
        packets.clear()
    }

    private fun flushPackets() {
        val queued = packets.toList()
        packets.clear()
        queued.forEach { handlePacket(it) }
    }

    private fun getCurrentAttackCount(): Int {
        if (!autoAttackCount) {
            return attackCount.random()
        }
        if (attackMode == AttackMode.PER_TICK) {
            return if (velocity < 1000.0) 0 else 5
        }
        return when {
            velocity < 1000.0 -> 0
            velocity < 2000.0 -> 3
            velocity < 10000.0 -> 4
            else -> 5
        }
    }

    private fun rotate(target: Entity, targetPos: Vec3) {
        val point = target.getBoundingBoxAt(targetPos).center
        val plan = RotationTarget(
            rotation = Rotation.lookingAt(point, player.eyePosition),
            entity = target,
            processors = listOf(autoRotate.angleSmooth.activeMode),
            ticksUntilReset = autoRotate.rotationTime,
            resetThreshold = 2f,
            considerInventory = false,
            movementCorrection = MovementCorrection.STRICT,
        )
        RotationManager.setRotationTarget(plan, Priority.IMPORTANT_FOR_USER_SAFETY, ModuleGrimVelocity)
    }

    private fun findTarget() {
        val targetAround = mc.hitResult as? EntityHitResult
        target = targetAround?.entity?.takeIf {
            !it.isRemoved && it.shouldBeAttacked() && it.boxedDistanceTo(player) <= alinkTargetRange.start
        }
        if (alinkTicks == -1) {
            renderTarget = target
        }
        if (target != null) {
            return
        }

        val candidate = world.entitiesForRendering()
            .filterIsInstance<LivingEntity>()
            .filter {
                it != player &&
                    !it.isRemoved &&
                    it.shouldBeAttacked() &&
                    it.boxedDistanceTo(player) <= alinkTargetRange.endInclusive &&
                    (renderTarget == null || it.id != renderTarget?.id)
            }
            .minByOrNull { it.distanceTo(player) }

        var bestTarget: Entity? = candidate
        var bestPos: Vec3? = candidate?.position()
        val currentRenderTarget = renderTarget
        val currentRenderTargetPos = renderTargetPos
        if (currentRenderTarget != null && currentRenderTargetPos != null) {
            if (bestPos != null && bestTarget != null) {
                val currentDistance = currentRenderTarget.getBoundingBoxAt(currentRenderTargetPos.base)
                    .distanceToSqr(player.eyePosition)
                val candidateDistance = bestTarget.getBoundingBoxAt(bestPos)
                    .distanceToSqr(player.eyePosition)
                if (currentDistance <= candidateDistance) {
                    bestTarget = currentRenderTarget
                    bestPos = currentRenderTargetPos.base
                }
            } else {
                bestTarget = currentRenderTarget
                bestPos = currentRenderTargetPos.base
            }
        }

        val finalTarget = bestTarget
        val finalPos = bestPos
        if (finalTarget != null && finalPos != null) {
            val box = finalTarget.getBoundingBoxAt(finalPos)
            if (box.distanceToSqr(player.eyePosition) <= (alinkTargetRange.start * alinkTargetRange.start).toDouble() &&
                autoRotate.canRotate
            ) {
                rotate(finalTarget, finalPos)
                if (alinkTicks >= 0) {
                    target = finalTarget
                }
            }
            if (alinkTicks == -1) {
                renderTarget = finalTarget
            }
        }
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        val packet = event.packet

        if (alinkTicks >= 0) {
            when (packet) {
                is ClientboundDisconnectPacket,
                is ClientboundRespawnPacket,
                is ClientboundLoginPacket -> reset()

                is ClientboundPlayerPositionPacket -> releaseReason = "flag"

                is ClientboundMoveEntityPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = renderTarget
                    val targetPos = renderTargetPos
                    if (target != null && targetPos != null && packet.getEntity(world) == target) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundTeleportEntityPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = renderTarget
                    val targetPos = renderTargetPos
                    if (target != null && targetPos != null && packet.id == target.id) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundEntityPositionSyncPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                    val target = renderTarget
                    val targetPos = renderTargetPos
                    if (target != null && targetPos != null && packet.id == target.id) {
                        targetPos.handlePacket(packet, world, target)
                    }
                }

                is ClientboundSetEntityMotionPacket,
                is ClientboundPingPacket -> {
                    event.cancelEvent()
                    packets.add(packet)
                }
            }
            return@handler
        }

        if (pause) {
            return@handler
        }

        if (packet is ClientboundDamageEventPacket && packet.entityId == player.id) {
            receiveDamage = true
        }

        if (packet !is ClientboundSetEntityMotionPacket || packet.id != player.id || !receiveDamage) {
            return@handler
        }
        receiveDamage = false

        if (ModuleFreeze.running ||
            requireKillAura && !ModuleKillAura.running ||
            GrimNoSlowFood.isWorking
        ) {
            return@handler
        }

        if (attackQueue > 0) {
            reset()
        }

        velocity = hypot(packet.movement.x, packet.movement.z) * 8000.0

        val count = getCurrentAttackCount()
        if (count == 0) {
            return@handler
        }

        findTarget()
        if (renderTarget == null && (!alinkInAir || !isInAir)) {
            return@handler
        }

        if (target == null || !player.isSprinting || alinkInAir && isInAir) {
            chatDebug(if (!player.isSprinting) "Alink... (not sprinting)" else "Alink...")
            val renderTarget = renderTarget
            if (renderTarget != null) {
                renderTargetPos = TrackedEntityPosition(renderTarget)
            }
            alinkTicks = alinkMaxDelay
            event.cancelEvent()
            packets.add(packet)
        } else if (target != null) {
            attackQueue = count
            chatDebug("Attack count: $attackQueue")
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (alinkTicks > 0) {
            alinkTicks--
        }
        if (attackQueue <= 0) {
            return@handler
        }

        val target = target
        if (target == null || !world.entitiesForRendering().contains(target)) {
            reset()
            return@handler
        }

        when (attackMode) {
            AttackMode.ONE_TIME -> {
                if (!player.isSprinting) {
                    chatDebug("Not sprinting")
                    reset()
                    return@handler
                }
                repeat(attackQueue) {
                    if (!world.entitiesForRendering().contains(target)) {
                        return@repeat
                    }
                    player.isSprinting = false
                    attackEntity(target, SwingMode.DO_NOT_HIDE)
                    player.deltaMovement = player.deltaMovement.multiply(0.6, 1.0, 0.6)
                }
                reset()
            }

            AttackMode.PER_TICK -> {
                if (target.boxedDistanceTo(player) > attackTargetRange) {
                    chatDebug("Unable to attack")
                    attackQueue--
                    if (attackQueue == 0) {
                        reset()
                    }
                } else if (!player.isSprinting) {
                    chatDebug("Not sprinting")
                    attackQueue--
                    if (attackQueue == 0) {
                        reset()
                    }
                } else {
                    if (autoRotate.canRotate) {
                        rotate(target, target.position())
                    }
                    player.isSprinting = false
                    attackEntity(target, SwingMode.DO_NOT_HIDE)
                    player.deltaMovement = player.deltaMovement.multiply(0.6, 1.0, 0.6)
                    attackQueue--
                    if (attackQueue == 0) {
                        reset()
                    }
                }
            }
        }
    }

    @Suppress("unused")
    private val tickPacketProcessEventHandler = handler<TickPacketProcessEvent> {
        val releaseReason = releaseReason ?: return@handler

        flushPackets()
        if (debug) {
            if (releaseReason.isEmpty()) {
                chat("Finish alink")
                chat("Attack count: $attackQueue")
            } else {
                chat("Finish alink ($releaseReason)")
                reset()
            }
        }
        alinkTicks = -1
        renderTarget = null
        renderTargetPos = null
        this.releaseReason = null
        if (jumpResetStep == JumpResetStep.SHOULD_JUMP) {
            jumpResetStep = if (jumpReset.onlyPressJumpKey) JumpResetStep.NONE else JumpResetStep.JUMP
        } else if (jumpResetStep == JumpResetStep.NO_JUMP) {
            jumpResetStep = JumpResetStep.NONE
        }
    }

    @Suppress("unused")
    private val movementInputHandler = handler<MovementInputEvent> { event ->
        if (attackQueue > 0) {
            event.directionalInput = DirectionalInput(true, false, false, false)
        }

        if (alinkTicks >= 0 && releaseReason == null) {
            findTarget()
            val renderTargetPos = renderTargetPos
            if (alinkTicks == 0) {
                releaseReason = "max delay"
            } else if (player.abilities.flying) {
                releaseReason = "spectator"
            } else if (!world.entitiesForRendering().contains(renderTarget) && !isInAir) {
                releaseReason = "no target"
            } else if (renderTargetPos != null &&
                player.position().distanceTo(renderTargetPos.base) > alinkTargetRange.endInclusive &&
                !isInAir
            ) {
                releaseReason = "out of range"
            } else if (target != null && (!alinkInAir || !isInAir)) {
                attackQueue = getCurrentAttackCount()
                releaseReason = ""
                event.directionalInput = DirectionalInput(true, false, false, false)
            }

            if (releaseReason != null && releaseReason!!.isNotEmpty() && player.onGround() && player.isSprinting) {
                player.isSprinting = false
            }
        }

        if (releaseReason != null && jumpReset.enabled) {
            if ((1..100).random() <= jumpReset.chance) {
                jumpResetStep = JumpResetStep.SHOULD_JUMP
                event.jump = false
            } else {
                jumpResetStep = JumpResetStep.NO_JUMP
            }
        }
        if (jumpResetStep == JumpResetStep.JUMP) {
            event.jump = true
            jumpResetStep = JumpResetStep.NONE
        }
    }

    @Suppress("unused")
    private val playerVelocityStrafeHandler = handler<PlayerVelocityStrafe> {
        if (jumpResetStep == JumpResetStep.JUMP) {
            player.isSprinting = true
        }
    }

}
