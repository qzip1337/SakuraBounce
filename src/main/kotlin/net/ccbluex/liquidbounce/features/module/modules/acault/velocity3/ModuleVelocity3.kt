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

package net.ccbluex.liquidbounce.features.module.modules.acault.velocity3

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.config.utils.percentageChance
import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import kotlin.math.hypot
import kotlin.random.Random

/**
 * Velocity3 - a collection of the knockback policies that used to be shipped as one module per anticheat.
 *
 * Every policy works on the single incoming [ClientboundSetEntityMotionPacket] that carries our own knockback,
 * so nothing here touches the packet stream order (no packet flooding, no holding other packets hostage).
 *
 * The 1.8 originals relied on the old `S12PacketEntityVelocity` + `C03/C06` flying packet layout, so a few of them
 * cannot be expressed 1:1 on 1.21:
 *  - `Grim` (freeze movement, place a block under yourself and rotate down) is reduced to "hold the knockback until
 *    you land, then jump reset" - the block/rotation part is what Grim's `BadPackets`/`Rotation` checks punish now.
 *  - `Karhu` (fake slab collision under the feet) was dropped, it needs a client side block AABB override that clashes
 *    with our AntiCactus module.
 *  - `Vulcan`/`Watchdog` (packet stack + entity look spam) were dropped, they are timeout exploits that 1.21 servers
 *    simply kick for.
 */
@Suppress("TooManyFunctions")
object ModuleVelocity3 : ClientModule(
    "Velocity3",
    ModuleCategories.COMBAT,
    aliases = listOf("VelocityModes", "AntiKnockback2"),
) {

    private enum class Mode(override val tag: String) : Tagged {
        STANDARD("Standard"),
        BUFFER_ABUSE("BufferAbuse"),
        DELAY("Delay"),
        LEGIT("Legit"),
        GROUND("Ground"),
        INTAVE("Intave"),
        MATRIX("Matrix"),
        AAC("AAC"),
        MMC("MMC"),
        TICK("Tick"),
        BOUNCE("Bounce"),
        UNIVERSOCRAFT("Universocraft"),
        WATCHDOG("Watchdog"),
        WATCHDOG_PREDICTION("WatchdogPrediction"),
        GRIM("Grim"),
        GRIM_REDUCE("GrimReduce"),
        GRIM2("Grim2"),
    }

    private val mode by enumChoice("Mode", Mode.STANDARD)

    // Scale applied to the knockback, 0% = the vector is dropped completely.
    private val horizontal by int("Horizontal", 0, 0..100, "%")
    private val vertical by int("Vertical", 0, 0..100, "%")

    // BufferAbuse
    private val buffer by int("Buffer", 1, 1..3)

    // Delay / GrimReduce
    private val delayTicks by int("DelayTicks", 5, 0..40, "ticks")
    private val reduceTicks by int("ReduceTicks", 14, 1..20, "ticks")

    // WatchdogPrediction
    private val letThrough by float("LetThrough", 0.3f, 0.0f..0.6f)

    // Tick / Bounce
    private val tick by int("Tick", 1, 0..6, "ticks")
    private val bounceVertical by boolean("BounceVertical", false)

    // Grim2 – nudges rotations that land exactly on a multiple of 90 degrees
    private val rotationFix by boolean("RotationFix", true)
    private val rotationNoise by float("RotationNoise", 0.01f, 0.0f..0.1f)

    private val jumpReset by boolean("JumpReset", true)
    private val jumpChance by percentageChance("JumpChance", 100f)

    private val onSwing by boolean("OnSwing", false)
    private val debug by boolean("Debug", false)

    private var storedVelocity: Vec3? = null
    private var releaseTick = 0
    private var ticksSinceKnockback = 0
    private var swallowed = 0
    private var pendingJump = false
    private var jumpUntilTick = 0
    private var lastAttackTick = -100
    private var intaveApplied = false
    private var rewriting = false

    private val packetHandler = handler<PacketEvent>(priority = FIRST_PRIORITY) { event ->
        if (event.origin == TransferOrigin.OUTGOING) {
            handleOutgoingRotation(event)
            return@handler
        }

        if (event.origin != TransferOrigin.INCOMING || event.isCancelled) {
            return@handler
        }

        val packet = event.packet
        if (packet !is ClientboundSetEntityMotionPacket || packet.id != player.id) {
            return@handler
        }

        if (onSwing && player.tickCount - lastAttackTick > SWING_WINDOW_TICKS) {
            return@handler
        }

        handleKnockback(event, packet.movement)
    }

    private val attackHandler = handler<AttackEntityEvent> {
        lastAttackTick = player.tickCount
        intaveApplied = false
    }

    private val jumpHandler = handler<MovementInputEvent> { event ->
        if (!pendingJump) {
            return@handler
        }

        if (player.tickCount > jumpUntilTick || !player.onGround() || mc.gui.screen() != null) {
            return@handler
        }

        event.jump = true
        pendingJump = false
        log("jump reset")
    }

    private val tickHandler = handler<GameTickEvent> {
        ticksSinceKnockback++

        when (mode) {
            Mode.DELAY -> releaseWhen(player.tickCount >= releaseTick)
            Mode.GROUND -> releaseWhen(player.onGround())
            Mode.WATCHDOG -> releaseWhen(player.onGround() || recentlyAttacked())
            Mode.GRIM, Mode.GRIM_REDUCE -> grimTick()
            Mode.TICK -> if (ticksSinceKnockback == tick) stopHorizontal()
            Mode.BOUNCE -> if (ticksSinceKnockback == tick) bounce()
            Mode.AAC -> aacTick()
            Mode.INTAVE -> intaveTick()
            else -> Unit
        }
    }

    private fun handleKnockback(event: PacketEvent, motion: Vec3) {
        ticksSinceKnockback = 0
        storedVelocity = null

        when (mode) {
            Mode.STANDARD -> applyScaled(event, motion)
            Mode.BUFFER_ABUSE -> bufferAbuse(event, motion)
            Mode.DELAY -> hold(event, motion, delayTicks)
            Mode.LEGIT -> Unit
            Mode.GROUND, Mode.WATCHDOG, Mode.GRIM -> hold(event, motion, Int.MAX_VALUE)
            Mode.GRIM_REDUCE -> hold(event, motion, reduceTicks)
            Mode.INTAVE -> Unit
            Mode.MATRIX -> {
                event.cancelEvent()
                player.deltaMovement = Vec3(0.0, motion.y, 0.0)
            }
            Mode.AAC -> Unit
            Mode.MMC -> {
                event.cancelEvent()
                player.deltaMovement = Vec3(0.0, minOf(motion.y, 0.0), 0.0)
            }
            Mode.TICK, Mode.BOUNCE -> {
                event.cancelEvent()
                player.deltaMovement = motion
            }
            Mode.UNIVERSOCRAFT -> {
                event.cancelEvent()
                player.deltaMovement = Vec3(0.0, UNIVERSOCRAFT_BOOST - Math.random() / 100.0, 0.0)
            }
            Mode.WATCHDOG_PREDICTION -> {
                event.cancelEvent()
                player.deltaMovement = limitHorizontal(motion)
            }
            Mode.GRIM2 -> {
                event.cancelEvent()
                log("cancelled knockback")
            }
        }

        if (mode != Mode.INTAVE && mode != Mode.AAC) {
            scheduleJump()
        }

        log("velocity ${mode.tag} handled at tick $ticksSinceKnockback")
    }

    private fun handleOutgoingRotation(event: PacketEvent) {
        if (mode != Mode.GRIM2 || !rotationFix || rewriting || event.isCancelled) {
            return
        }

        val packet = event.packet as? ServerboundMovePlayerPacket ?: return
        if (!packet.hasRotation()) {
            return
        }

        val yaw = packet.getYRot(0f)
        val pitch = packet.getXRot(0f)
        val fixedYaw = desnap(yaw)
        val fixedPitch = desnap(pitch)

        if (fixedYaw == yaw && fixedPitch == pitch) {
            return
        }

        val onGround = packet.isOnGround
        val horizontalCollision = packet.horizontalCollision()
        val replacement = when (packet) {
            is ServerboundMovePlayerPacket.Rot -> ServerboundMovePlayerPacket.Rot(
                fixedYaw, fixedPitch, onGround, horizontalCollision
            )
            is ServerboundMovePlayerPacket.PosRot -> ServerboundMovePlayerPacket.PosRot(
                player.position(), fixedYaw, fixedPitch, onGround, horizontalCollision
            )
            else -> return
        }

        event.cancelEvent()
        rewriting = true
        try {
            network.send(replacement)
        } finally {
            rewriting = false
        }
    }

    private fun desnap(angle: Float): Float {
        if (rotationNoise <= 0f) {
            return angle
        }

        val remainder = Mth.positiveModulo(angle, 90f)
        if (remainder > DESNAP_THRESHOLD && remainder < 90f - DESNAP_THRESHOLD) {
            return angle
        }

        return angle + if (Random.nextBoolean()) rotationNoise else -rotationNoise
    }

    private fun applyScaled(event: PacketEvent, motion: Vec3) {
        event.cancelEvent()
        player.deltaMovement = scale(motion)
    }

    private fun bufferAbuse(event: PacketEvent, motion: Vec3) {
        if (swallowed < buffer) {
            swallowed++
            event.cancelEvent()
            log("swallowed ${swallowed}/${buffer}")
            return
        }

        swallowed = 0
        applyScaled(event, motion)
    }

    private fun hold(event: PacketEvent, motion: Vec3, ticks: Int) {
        event.cancelEvent()
        storedVelocity = motion
        releaseTick = if (ticks == Int.MAX_VALUE) Int.MAX_VALUE else player.tickCount + ticks
    }

    private fun releaseWhen(condition: Boolean) {
        if (!condition) {
            return
        }

        storedVelocity?.let {
            storedVelocity = null
            player.deltaMovement = it
            log("released after $ticksSinceKnockback ticks")
        }
    }

    private fun grimTick() {
        val waiting = storedVelocity ?: return
        val timedOut = mode == Mode.GRIM_REDUCE && ticksSinceKnockback >= reduceTicks

        if (!player.onGround() && !timedOut) {
            return
        }

        storedVelocity = null
        player.deltaMovement = waiting
        log("grim release after $ticksSinceKnockback ticks")
    }

    private fun aacTick() {
        if (ticksSinceKnockback !in 1..AAC_DAMP_TICKS || !player.onGround()) {
            return
        }

        player.deltaMovement = player.deltaMovement.multiply(AAC_DAMP_FACTOR, 1.0, AAC_DAMP_FACTOR)
    }

    private fun intaveTick() {
        if (intaveApplied || !recentlyAttacked() || !player.isSprinting) {
            return
        }

        intaveApplied = true
        player.deltaMovement = player.deltaMovement.multiply(INTAVE_FACTOR, 1.0, INTAVE_FACTOR)
        player.isSprinting = false
        log("intave attack slow")
    }

    private fun stopHorizontal() {
        player.deltaMovement = Vec3(0.0, player.deltaMovement.y, 0.0)
        log("movement stopped at tick $tick")
    }

    private fun bounce() {
        val current = player.deltaMovement
        player.deltaMovement = Vec3(
            -current.x,
            if (bounceVertical) -current.y else current.y,
            -current.z,
        )
        log("movement bounced at tick $tick")
    }

    private fun scheduleJump() {
        if (!jumpReset || !jumpChance) {
            return
        }

        pendingJump = true
        jumpUntilTick = player.tickCount + JUMP_WINDOW_TICKS
    }

    private fun scale(motion: Vec3): Vec3 = Vec3(
        motion.x * horizontal / 100.0,
        motion.y * vertical / 100.0,
        motion.z * horizontal / 100.0,
    )

    private fun limitHorizontal(motion: Vec3): Vec3 {
        val speed = hypot(motion.x, motion.z)
        if (speed <= letThrough || speed <= 1.0E-6) {
            return motion
        }

        val factor = letThrough / speed
        return Vec3(motion.x * factor, motion.y, motion.z * factor)
    }

    private fun recentlyAttacked(): Boolean = player.tickCount - lastAttackTick <= SWING_WINDOW_TICKS

    private fun log(message: String) {
        if (debug) {
            chat("\u00a77[Velocity3] \u00a7f$message")
        }
    }

    override fun onDisabled() {
        storedVelocity = null
        pendingJump = false
        swallowed = 0
        intaveApplied = false
        rewriting = false
    }

    private const val SWING_WINDOW_TICKS = 3
    private const val JUMP_WINDOW_TICKS = 2
    private const val AAC_DAMP_TICKS = 9
    private const val AAC_DAMP_FACTOR = 0.6
    private const val INTAVE_FACTOR = 0.6
    private const val UNIVERSOCRAFT_BOOST = 0.1
    private const val DESNAP_THRESHOLD = 0.01f
}
