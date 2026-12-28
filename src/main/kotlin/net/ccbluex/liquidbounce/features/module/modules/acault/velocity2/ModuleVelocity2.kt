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
package net.ccbluex.liquidbounce.features.module.modules.acault.velocity2

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.backtrack.ModuleBacktrack
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.Items
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Velocity2 - a faithful port of Southside's `Velocity`.
 *
 * On knockback the whole inbound packet flow is held back (like a server packet queue), so the
 * knockback is never applied. As soon as a KillAura target is close enough and inside the
 * server-side crosshair, the queue is released and the knockback is immediately decayed by chained
 * sprint attacks (each attack removes 60% of the horizontal velocity).
 */
@Suppress("TooManyFunctions")
object ModuleVelocity2 : ClientModule(
    "Velocity2", ModuleCategories.COMBAT,
    aliases = listOf("VelocityReduce", "KbDelay")
) {

    /** Horizontal speed the knockback must exceed to be held. */
    private val targetMotion by float("TargetMotion", 0.15f, 0.05f..0.5f, "b/t")

    /** Distance (eye to target box) at which the held packets are released. */
    private val releaseDistance by float("ReleaseDistance", 1.6f, 0.1f..3.0f, "blocks")

    private val maxHoldTicks by int("MaxHoldTicks", 40, 5..100, "ticks")
    private val delayTillGround by boolean("DelayTillGround", false)
    private val modernCombat by boolean("ModernCombat", false)
    private val fireballCooldown by boolean("FireballCooldown", true)

    /** NoXZ-like extra: also hold our own movement packets while the queue is active. */
    private val delayMovement by boolean("DelayMovement", false)

    private val debug by boolean("Debug", false)

    private val inboundQueue = ArrayDeque<Packet<*>>()
    private val outboundQueue = ArrayDeque<Packet<*>>()

    private var deSyncing = false
    private var deSyncTick = 0
    private var releasing = false
    private var attacksLeft = 0
    private var cooldownTicks = 0

    /**
     * While this is true, [ModuleBacktrack] must not queue any packets: holding both queues at the
     * same time would release two bursts and desync the server twice.
     */
    val backtrackBlocked: Boolean
        get() = deSyncing || attacksLeft > 0

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        if (releasing) {
            return@handler
        }

        val packet = event.packet

        if (event.origin == TransferOrigin.OUTGOING) {
            handleOutgoing(event, packet)
            return@handler
        }

        if (event.origin != TransferOrigin.INCOMING || isPassthrough(packet)) {
            return@handler
        }

        if (!deSyncing) {
            if (shouldStartHold(packet)) {
                event.cancelEvent()
                inboundQueue.addLast(packet)
                startHold()
            }
            return@handler
        }

        event.cancelEvent()
        inboundQueue.addLast(packet)

        if (inboundQueue.size >= MAX_QUEUED_PACKETS) {
            release("queue full")
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (cooldownTicks > 0) {
            cooldownTicks--

            if (cooldownTicks == 0) {
                reset()
            }
            return@handler
        }

        if (!deSyncing) {
            if (attacksLeft > 0) {
                attack()
            }
            return@handler
        }

        deSyncTick++

        if (deSyncTick > maxHoldTicks) {
            release("timeout")
            return@handler
        }

        handleSyncing()
    }

    private fun handleOutgoing(event: PacketEvent, packet: Packet<*>) {
        if (fireballCooldown && packet is ServerboundUseItemPacket && isHoldingFireCharge()) {
            cooldownTicks = FIREBALL_COOLDOWN_TICKS
        }

        if (!delayMovement || !deSyncing || packet !is ServerboundMovePlayerPacket) {
            return
        }

        event.cancelEvent()
        outboundQueue.addLast(packet)
    }

    private fun handleSyncing() {
        val target = ModuleKillAura.targetTracker.target ?: run {
            release("no target")
            return
        }

        if (!ready()) {
            return
        }

        val distance = sqrt(target.boundingBox.distanceToSqr(player.eyePosition))

        if (distance > releaseDistance || !isTargetInServerCrosshair(target)) {
            return
        }

        release("sync")
        attacksLeft = calcAttacks(horizontalSpeed()) + 1

        if (debug) {
            debugChat("released after $deSyncTick tick(s), $attacksLeft attack(s)")
        }
    }

    private fun shouldStartHold(packet: Packet<*>): Boolean {
        if (packet !is ClientboundSetEntityMotionPacket || packet.id != player.id) {
            return false
        }

        if (cooldownTicks > 0 || !ModuleKillAura.enabled || player.isUsingItem) {
            return false
        }

        return hypot(packet.movement.x, packet.movement.z) >= targetMotion
    }

    private fun startHold() {
        deSyncing = true
        deSyncTick = 0

        if (debug) {
            debugChat("holding inbound packets")
        }
    }

    /**
     * Flushes the whole queue: first every held inbound packet (which finally applies the knockback),
     * then the held movement packets so the server sees us at the same moment.
     */
    private fun release(reason: String) {
        if (!deSyncing && inboundQueue.isEmpty()) {
            reset()
            return
        }

        val held = inboundQueue.size
        deSyncing = false
        deSyncTick = 0
        releasing = true

        try {
            val incoming = inboundQueue.toList()
            inboundQueue.clear()

            // Replaying several stale teleports makes the client confirm an outdated teleport id
            // and the server answers with "invalid player movement", so only the newest one is kept.
            val lastTeleport = incoming.indexOfLast { it is ClientboundPlayerPositionPacket }

            incoming.forEachIndexed { index, packet ->
                if (packet is ClientboundPlayerPositionPacket && index != lastTeleport) {
                    return@forEachIndexed
                }

                applyIncoming(packet)
            }

            // Same reasoning as above for the outgoing side: only the newest position packet is
            // sent, otherwise the server sees a tick with more than one movement packet.
            var newestMovement: ServerboundMovePlayerPacket? = null

            while (true) {
                val packet = outboundQueue.removeFirstOrNull() ?: break

                if (packet is ServerboundMovePlayerPacket) {
                    newestMovement = packet
                    continue
                }

                network.send(packet)
            }

            newestMovement?.let { network.send(it) }
        } finally {
            releasing = false
        }

        if (debug) {
            debugChat("release ($reason), $held packet(s)")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun applyIncoming(packet: Packet<*>) {
        val listener = mc.connection ?: return

        try {
            (packet as Packet<ClientGamePacketListener>).handle(listener)
        } catch (exception: Exception) {
            if (debug) {
                debugChat("replay failed: ${exception.message}")
            }
        }
    }

    private fun isPassthrough(packet: Packet<*>): Boolean {
        return packet is ClientboundKeepAlivePacket ||
            packet is ClientboundPingPacket ||
            packet is ClientboundDisconnectPacket ||
            packet is ClientboundStartConfigurationPacket ||
            packet is ClientboundLoginPacket
    }

    private fun isTargetInServerCrosshair(target: Entity): Boolean {
        return isLookingAtEntity(
            toEntity = target,
            range = max(3.0, releaseDistance + 1.0),
            rotation = RotationManager.serverRotation
        ) != null
    }

    private fun ready(): Boolean {
        if (player.isUsingItem || !player.isSprinting) {
            return false
        }

        return !delayTillGround || player.onGround()
    }

    private fun attack() {
        val target = ModuleKillAura.targetTracker.target ?: run {
            reset()
            return
        }

        if (delayTillGround && !player.onGround()) {
            return
        }

        if (modernCombat && player.getAttackStrengthScale(0.5f) < 1.0f) {
            return
        }

        player.isSprinting = true

        if (!attackEntity(target, SwingMode.DO_NOT_HIDE, keepSprint = true)) {
            return
        }

        // Sprint-reset: every attack cuts 60% of the horizontal knockback.
        player.deltaMovement.x *= SPRINT_RESET_FACTOR
        player.deltaMovement.z *= SPRINT_RESET_FACTOR
        attacksLeft--

        if (debug) {
            debugChat("reduced, $attacksLeft attack(s) left")
        }
    }

    private fun horizontalSpeed(): Double = hypot(player.deltaMovement.x, player.deltaMovement.z)

    /**
     * Number of 0.6 decays needed until the horizontal speed drops below [targetMotion].
     */
    private fun calcAttacks(strength: Double): Int {
        if (strength < targetMotion) {
            return -1
        }

        var current = strength

        repeat(MAX_ATTACKS) { index ->
            current *= SPRINT_RESET_FACTOR

            if (current < targetMotion) {
                return index
            }
        }

        return MAX_ATTACKS
    }

    private fun isHoldingFireCharge(): Boolean {
        return player.mainHandItem.item == Items.FIRE_CHARGE || player.offhandItem.item == Items.FIRE_CHARGE
    }

    private fun reset() {
        deSyncing = false
        deSyncTick = 0
        attacksLeft = 0
        inboundQueue.clear()
        outboundQueue.clear()
    }

    override fun onEnabled() {
        reset()
        cooldownTicks = 0
    }

    override fun onDisabled() {
        release("disabled")
        reset()
        cooldownTicks = 0
    }

    private fun debugChat(message: String) {
        chat(Component.literal("§7[Velocity2] §f$message"))
    }

    private const val FIREBALL_COOLDOWN_TICKS = 10
    private const val SPRINT_RESET_FACTOR = 0.6
    private const val MAX_ATTACKS = 8
    private const val MAX_QUEUED_PACKETS = 8192

}
