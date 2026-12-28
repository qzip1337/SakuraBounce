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

import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.minecraft.network.chat.Component
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundAnimatePacket
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * Knockback "suspend" mode, ported from the NoXZ anti-knockback mode.
 *
 * While you are in the air the incoming knockback packet is held back and every
 * incoming/outgoing packet is buffered. Once you touch the ground the buffered
 * movement packets are flushed, the knockback is applied (where it is expected)
 * and a short attack sequence is played to burn the knockback into the target.
 */
@Suppress("TooManyFunctions")
internal class GrimVelocityNoXZ(parent: ModeValueGroup<*>) : GrimVelocityMode("NoXZ") {

    override val parent = parent

    private val attackAmount by int("AttackAmount", 5, 1..20)
    private val maxSuspendTicks by int("MaxSuspendTicks", 12, 1..40, "ticks")
    private val sprintStateCheck by boolean("SprintStateCheck", true)
    private val debug by boolean("Debug", false)
    private val chatInfo by boolean("ChatInfo", true)

    private val packetQueue = ArrayDeque<Packet<*>>()
    private val movePacketQueue = ArrayDeque<Packet<*>>()

    private var suspending = false
    private var suspendTicks = 0
    private var knockback: ClientboundSetEntityMotionPacket? = null
    private var flagCooldown = 0

    private var attackTarget: LivingEntity? = null
    private var attacksRemaining = 0
    private var attackCooldown = 0

    override fun enable() {
        reset()
        super.enable()
    }

    override fun disable() {
        release()
        reset()
        super.disable()
    }

    private fun reset() {
        suspending = false
        suspendTicks = 0
        knockback = null
        flagCooldown = 0
        attackCooldown = 0
        clearTarget()
        packetQueue.clear()
        movePacketQueue.clear()
    }

    private fun clearTarget() {
        attackTarget = null
        attacksRemaining = 0
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (ModuleGrimVelocity.paused || mc.player == null) {
            return@handler
        }

        when (event.origin) {
            TransferOrigin.OUTGOING -> {
                if (suspending && event.packet is ServerboundMovePlayerPacket) {
                    event.cancelEvent()
                    movePacketQueue.add(event.packet)
                }
            }

            TransferOrigin.INCOMING -> handleIncoming(event)

            else -> {}
        }
    }

    private fun handleIncoming(event: PacketEvent) {
        val localPlayer = player
        val packet = event.packet

        if (packet is ClientboundPlayerPositionPacket) {
            if (suspending) {
                release()
            }

            reset()
            flagCooldown = 2
            return
        }

        if (flagCooldown > 0) {
            return
        }

        if (suspending) {
            if (!isAllowedPacket(packet)) {
                event.cancelEvent()
                packetQueue.add(packet)
            }
            return
        }

        if (packet !is ClientboundSetEntityMotionPacket || packet.id() != localPlayer.id) {
            return
        }

        val movement = packet.movement()

        if (movement.horizontalDistanceSqr() <= 1.0E-4 && movement.y <= 0.0) {
            return
        }

        if (!localPlayer.onGround()) {
            suspending = true
            suspendTicks = 0
            knockback = packet
            event.cancelEvent()
            return
        }

        if (!localPlayer.isSprinting) {
            return
        }

        val target = attackTargetOf() ?: return
        attackTarget = target
        attacksRemaining = attackAmount
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (flagCooldown > 0) {
            flagCooldown--
        }

        if (attackCooldown > 0) {
            attackCooldown--
        }

        if (player.isDeadOrDying || !player.isAlive) {
            release()
            reset()
            return@handler
        }

        if (suspending) {
            suspendTicks++

            if (player.onGround() || suspendTicks >= maxSuspendTicks) {
                release()
            }

            return@handler
        }

        if (attacksRemaining > 0) {
            doAttackSequence()
        }
    }

    private fun release() {
        val connection = mc.player?.connection ?: return
        val wasSuspending = suspending

        suspending = false
        suspendTicks = 0

        while (packetQueue.isNotEmpty()) {
            runCatching {
                @Suppress("UNCHECKED_CAST")
                (packetQueue.removeFirst() as Packet<ClientGamePacketListener>).handle(connection)
            }
        }

        while (movePacketQueue.isNotEmpty()) {
            sendPacketSilently(movePacketQueue.removeFirst())
        }

        knockback?.let { packet ->
            runCatching { packet.handle(connection) }
        }
        knockback = null

        if (wasSuspending && debug) {
            debugMessage("released after knockback")
        }
    }

    private fun doAttackSequence() {
        val target = attackTarget ?: run {
            attacksRemaining = 0
            return
        }

        if (attackCooldown > 0) {
            return
        }

        if (!target.isAlive || target.isRemoved || distanceTo(target) > MAX_REACH) {
            clearTarget()
            return
        }

        if (sprintStateCheck && !player.isSprinting) {
            return
        }

        val wasSprinting = player.isSprinting

        if (wasSprinting) {
            player.isSprinting = false
        }

        mc.gameMode?.attack(player, target)
        SwingMode.DO_NOT_HIDE.interactSwing(InteractionHand.MAIN_HAND)

        if (wasSprinting) {
            val velocity = player.deltaMovement
            player.deltaMovement = Vec3(velocity.x * 0.6, velocity.y, velocity.z * 0.6)
        }

        attacksRemaining--
        attackCooldown = 2

        if (attacksRemaining <= 0) {
            clearTarget()
        }
    }

    private fun attackTargetOf(): LivingEntity? {
        val killAuraTarget = ModuleKillAura.targetTracker.target

        if (killAuraTarget != null && killAuraTarget.isAlive && !killAuraTarget.isRemoved &&
            distanceTo(killAuraTarget) <= MAX_REACH
        ) {
            return killAuraTarget
        }

        val hit = mc.hitResult

        if (hit is EntityHitResult && hit.type == HitResult.Type.ENTITY) {
            val entity = hit.entity

            if (entity is LivingEntity && entity !== player && entity.isAlive && !entity.isSpectator) {
                return entity
            }
        }

        return null
    }

    private fun distanceTo(entity: Entity): Double {
        val eyePosition = player.eyePosition
        val box: AABB = entity.boundingBox

        val clampedX = box.minX.coerceAtLeast(eyePosition.x).coerceAtMost(box.maxX)
        val clampedY = box.minY.coerceAtLeast(eyePosition.y).coerceAtMost(box.maxY)
        val clampedZ = box.minZ.coerceAtLeast(eyePosition.z).coerceAtMost(box.maxZ)

        return eyePosition.distanceTo(Vec3(clampedX, clampedY, clampedZ))
    }

    private fun isAllowedPacket(packet: Packet<*>): Boolean = when (packet) {
        is ClientboundSetEntityMotionPacket,
        is ClientboundSetHealthPacket,
        is ClientboundPlayerPositionPacket,
        is ClientboundSoundPacket,
        is ClientboundPlayerChatPacket,
        is ClientboundPlayerCombatKillPacket,
        is ClientboundContainerClosePacket,
        is ClientboundHurtAnimationPacket,
        is ClientboundSetTitleTextPacket,
        is ClientboundSetPlayerTeamPacket,
        is ClientboundSystemChatPacket,
        is ClientboundAnimatePacket -> true

        else -> false
    }

    private fun debugMessage(message: String) {
        chat(Component.literal("[GrimVelocity] $message"))
    }


    private var lastLabel: String? = null
    private var lastDone = -1
    private var lastInfoTick = 0

    /**
     * The bar is gone, the phases are reported in chat instead. A phase change is always printed,
     * a progress change at most every [INFO_INTERVAL_TICKS] ticks so a pause countdown does not
     * flood the chat.
     */
    @Suppress("unused")
    private val infoHandler = handler<GameTickEvent> {
        if (!chatInfo) {
            return@handler
        }

        val state = barState()
        val now = player.tickCount
        val phaseChanged = state.label != lastLabel
        val progressChanged = state.done != lastDone

        if (!phaseChanged && !(progressChanged && now - lastInfoTick >= INFO_INTERVAL_TICKS)) {
            return@handler
        }

        lastLabel = state.label
        lastDone = state.done
        lastInfoTick = now

        chat(
            Component.literal(
                when (state.label) {
                    PAUSE_LABEL -> "§c[NoXZ] §fPAUSE §7${state.done}/${state.total}"
                    HOLD_LABEL -> "§e[NoXZ] §fHOLD §7${state.done}/${state.total}"
                    HITS_LABEL -> "§a[NoXZ] §fHITS §7${state.done}/${state.total}"
                    else -> "§7[NoXZ] §fREADY"
                }
            )
        )
    }

    /**
     * Collects the data that is currently worth showing. Only one phase is ever active, so there
     * is exactly one progress bar at any time. When nothing is active the bar stays visible in a
     * neutral idle state.
     */
    private fun barState(): BarState {
        val pauseTotal = ModuleGrimVelocity.pauseOnFlagTicks
        val pauseLeft = ModuleGrimVelocity.remainingPauseTicks

        if (pauseLeft > 0 && pauseTotal > 0) {
            return BarState(PAUSE_LABEL, pauseTotal, pauseLeft)
        }

        if (suspending && maxSuspendTicks > 0) {
            return BarState(HOLD_LABEL, maxSuspendTicks, suspendTicks)
        }

        if (attacksRemaining > 0 && attackAmount > 0) {
            return BarState(HITS_LABEL, attackAmount, attackAmount - attacksRemaining)
        }

        return BarState(READY_LABEL, 0, 0)
    }

    private data class BarState(val label: String, val total: Int, val done: Int)

    private companion object {
        private const val MAX_REACH = 3.7
        private const val INFO_INTERVAL_TICKS = 5

        private const val PAUSE_LABEL = "PAUSE"
        private const val READY_LABEL = "READY"
        private const val HOLD_LABEL = "HOLD"
        private const val HITS_LABEL = "HITS"
    }

}
