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
package net.ccbluex.liquidbounce.features.module.modules.acault.exdisabler

import kotlin.math.abs
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.common.ServerboundPongPacket
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.entity.player.Player

/**
 * Packet level "disablers" against prediction based anti-cheats.
 *
 * None of these change where you actually are, they only change what the server sees per tick.
 * Every technique is an independent switch so a bad interaction can be turned off in isolation.
 *
 *  - PacketDedupe  one movement sample per tick, no no-op duplicates
 *  - SprintFence   sprint state changes are sent after the movement packet of that tick
 *  - SlotFence     hotbar slot switches, same fence
 *  - ClickFence    container clicks, same fence (clicks while sprinting look like inventory cheats)
 *  - AckDelay      keeps transaction / keep-alive replies back for a few ticks, which widens the
 *                  window in which state based checks (knockback, reach) are unsure
 *  - PacketOrderB  always swings (punches) between two attacks, which is what Grim's PacketOrderB
 *                  ("Did not swing for attack") demands. Two attack packets without a swing in
 *                  between are the single most common KillAura flag.
 */
@Suppress("TooManyFunctions")
object ModuleExDisabler : ClientModule("ExDisabler", ModuleCategories.CUSTOM, aliases = listOf("EX Disabler")) {

    private val packetDedupe by boolean("PacketDedupe", true)

    private val sprintFence by boolean("SprintFence", true)

    private val slotFence by boolean("SlotFence", false)

    private val clickFence by boolean("ClickFence", true)

    private val packetOrderB by boolean("PacketOrderB", true)

    private val ackDelay by int("AckDelay", 0, 0..4, "ticks")

    private val fenceWindow by int("FenceWindow", 1, 1..3, "ticks")

    private val debug by boolean("Debug", false)

    /** Tick in which the movement packet of the current tick was sent, `-1` if none was sent yet. */
    private var moveSentTick = -1

    private var lastX = Double.NaN
    private var lastY = Double.NaN
    private var lastZ = Double.NaN
    private var lastYaw = Float.NaN
    private var lastPitch = Float.NaN
    private var lastOnGround = false
    private var lastHorizontalCollision = false

    private var deduped = 0
    private var fencedCount = 0
    private var stalled = 0
    private var released = 0

    private var swungSinceAttack = true

    private var punchInjected = 0

    private val fencedPackets = ArrayDeque<Pair<Int, Packet<*>>>()

    private val stalledAcks = ArrayDeque<Pair<Int, Packet<*>>>()

    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        val localizedPlayer = player
        val packet = event.packet

        if (packetOrderB) {
            trackSwingOrder(packet)
        }

        if (packet is ServerboundMovePlayerPacket) {
            if (packetDedupe && isDuplicate(packet, localizedPlayer)) {
                deduped++
                event.cancelEvent()
                return@handler
            }

            remember(packet, localizedPlayer)
            moveSentTick = localizedPlayer.tickCount
            flushFenced()
            return@handler
        }

        if (ackDelay > 0 && (packet is ServerboundPongPacket || packet is ServerboundKeepAlivePacket)) {
            stalled++
            event.cancelEvent()
            stalledAcks.addLast(localizedPlayer.tickCount to packet)
            return@handler
        }

        if (moveSentTick == localizedPlayer.tickCount) {
            return@handler
        }

        val shouldFence = (sprintFence && packet is ServerboundPlayerCommandPacket) ||
            (slotFence && packet is ServerboundSetCarriedItemPacket) ||
            (clickFence && packet is ServerboundContainerClickPacket)

        if (!shouldFence) {
            return@handler
        }

        fencedCount++
        event.cancelEvent()
        fencedPackets.addLast(localizedPlayer.tickCount to packet)
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val localizedPlayer = player

        while (fencedPackets.isNotEmpty() && localizedPlayer.tickCount - fencedPackets.first().first >= fenceWindow) {
            releaseFencedOne()
        }

        while (stalledAcks.isNotEmpty() && localizedPlayer.tickCount - stalledAcks.first().first >= ackDelay) {
            releaseAckOne()
        }

        if (debug && localizedPlayer.tickCount % 100 == 0) {
            chat(
                Component.literal(
                    "[ExDisabler] deduped=$deduped fenced=$fencedCount stalled=$stalled " +
                        "released=$released swings=$punchInjected"
                )
            )
        }
    }

    /**
     * PacketOrderB (Grim, "Did not swing for attack"): every attack has to be preceded by a swing.
     *
     * Vanilla swings in the same tick as the attack, but KillAura style modules and multi hit
     * attacks can send two attack packets without a swing in between. In that case we insert the
     * missing punch right before the attack, so the server never observes the gap.
     */
    private fun trackSwingOrder(packet: Packet<*>) {
        when (packet) {
            is ServerboundPunchPacket -> swungSinceAttack = true

            is ServerboundAttackPacket -> {
                if (!swungSinceAttack) {
                    sendPacketSilently(ServerboundPunchPacket.INSTANCE)
                    punchInjected++
                }

                swungSinceAttack = false
            }
        }
    }

    private fun isDuplicate(
        packet: ServerboundMovePlayerPacket,
        entity: Player,
    ): Boolean {
        val x = packet.getX(entity.x)
        val y = packet.getY(entity.y)
        val z = packet.getZ(entity.z)
        val yaw = packet.getYRot(entity.yRot)
        val pitch = packet.getXRot(entity.xRot)

        return abs(x - lastX) < 1.0E-4 && abs(y - lastY) < 1.0E-4 && abs(z - lastZ) < 1.0E-4 &&
            abs(yaw - lastYaw) < 1.0E-3 && abs(pitch - lastPitch) < 1.0E-3 &&
            packet.isOnGround == lastOnGround &&
            packet.horizontalCollision() == lastHorizontalCollision
    }

    private fun remember(packet: ServerboundMovePlayerPacket, entity: Player) {
        lastX = packet.getX(entity.x)
        lastY = packet.getY(entity.y)
        lastZ = packet.getZ(entity.z)
        lastYaw = packet.getYRot(entity.yRot)
        lastPitch = packet.getXRot(entity.xRot)
        lastOnGround = packet.isOnGround
        lastHorizontalCollision = packet.horizontalCollision()
    }

    private fun flushFenced() {
        while (fencedPackets.isNotEmpty()) {
            releaseFencedOne()
        }
    }

    private fun flushAcks() {
        while (stalledAcks.isNotEmpty()) {
            releaseAckOne()
        }
    }

    private fun releaseFencedOne() {
        val (_, packet) = fencedPackets.removeFirst()
        released++
        sendPacketSilently(packet)
    }

    private fun releaseAckOne() {
        val (_, packet) = stalledAcks.removeFirst()
        released++
        sendPacketSilently(packet)
    }

    override fun onDisabled() {
        flushFenced()
        flushAcks()
        moveSentTick = -1
        lastX = Double.NaN
        lastY = Double.NaN
        lastZ = Double.NaN
        lastYaw = Float.NaN
        lastPitch = Float.NaN
    }
}
