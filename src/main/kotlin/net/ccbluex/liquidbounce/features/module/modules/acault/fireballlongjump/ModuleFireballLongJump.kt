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
package net.ccbluex.liquidbounce.features.module.modules.acault.fireballlongjump

import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.SuspendHandlerBehavior
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent
import net.ccbluex.liquidbounce.event.events.TickPacketProcessEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.suspendHandler
import net.ccbluex.liquidbounce.event.waitTicks
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.useItem
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.network.handlePacket
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundRespawnPacket
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.util.Mth
import net.minecraft.world.item.Items
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * FireballFly — port of BMW Client's module with the same name.
 *
 * Incoming packets are held back while the module throws a series of fire charges. The queue is
 * released after `fireballCount * fireballDelay` ticks, so the explosions arrive while the
 * fireballs are still being thrown.
 */
@Suppress("TooManyFunctions")
object ModuleFireballLongJump : ClientModule(
    "FireballLongJump",
    ModuleCategories.MOVEMENT,
    aliases = listOf("FireballFly", "FireChargeLongJump", "FlameLongJump", "FireballJump", "KnockbackSlow")
) {

    private val fireballDelay by int("FireballDelay", 10, 1..200, "ticks")
    private val maxFireballCount by int("MaxFireballCount", 4, 1..64)
    private val slotResetDelay by int("SlotResetDelay", 5, 0..40, "ticks")

    private object Jump : ToggleableValueGroup(this, "Jump", true) {
        val jumpDelay by int("JumpDelay", 3, 0..20, "ticks")
    }

    internal object Rotations : RotationsValueGroup(this) {
        val enabled by boolean("Enabled", false)
        val pitch by float("Pitch", 70f, 0f..90f)
        val backwards by boolean("Backwards", true)
    }

    init {
        tree(Jump)
        tree(Rotations)
    }

    private data class PacketSnapshot(
        val packet: Packet<*>,
        val timestamp: Long,
    )

    private val delayedPacketQueue = ConcurrentLinkedQueue<PacketSnapshot>()
    private val packetProcessQueue = ConcurrentLinkedQueue<Packet<*>>()

    private var canThrow = false
    private var canRotate = false
    private var delay = 0
    private var fireballCount = 0
    private var totalFireballCount = 0

    override fun onEnabled() {
        val fireballItem = Slots.OffhandWithHotbar.findClosestSlot(Items.FIRE_CHARGE)
        if (fireballItem != null) {
            val count = fireballItem.itemStack.count
            totalFireballCount = minOf(count, maxFireballCount)
            fireballCount = totalFireballCount
            delay = fireballCount * fireballDelay
            canThrow = true
            canRotate = true
        } else {
            enabled = false
        }
    }

    override fun onDisabled() {
        processPackets()
        canThrow = false
        canRotate = false
    }

    private fun invertYaw(yaw: Float) = Mth.wrapDegrees(yaw + 180f)

    private fun processPackets() {
        val now = System.currentTimeMillis()
        delayedPacketQueue.removeIf { snapshot ->
            if (snapshot.timestamp <= now - delay * 50L) {
                packetProcessQueue.add(snapshot.packet)
                true
            } else {
                false
            }
        }
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        when (val packet = event.packet) {
            is ClientboundPlayerChatPacket,
            is ClientboundSystemChatPacket,
            is ClientboundKeepAlivePacket -> return@handler

            is ClientboundPlayerPositionPacket,
            is ClientboundDisconnectPacket,
            is ClientboundRespawnPacket,
            is ClientboundLoginPacket -> {
                processPackets()
                return@handler
            }

            is ClientboundSoundPacket -> if (packet.sound.value() == SoundEvents.PLAYER_HURT) {
                return@handler
            }

            is ClientboundSetHealthPacket -> if (packet.health <= 0f) {
                processPackets()
                return@handler
            }
        }

        event.cancelEvent()
        delayedPacketQueue.add(PacketSnapshot(event.packet, System.currentTimeMillis()))
    }

    @Suppress("unused")
    private val rotationHandler = handler<RotationUpdateEvent> {
        if (canRotate && Rotations.enabled) {
            RotationManager.setRotationTarget(
                Rotation(
                    if (Rotations.backwards) invertYaw(player.yRot) else player.yRot,
                    Rotations.pitch
                ),
                considerInventory = false,
                valueGroup = Rotations,
                priority = Priority.IMPORTANT_FOR_PLAYER_LIFE,
                provider = this@ModuleFireballLongJump
            )
        }
    }

    @Suppress("unused")
    private val packetProcessHandler = handler<TickPacketProcessEvent> {
        processPackets()
        packetProcessQueue.removeIf { packet ->
            handlePacket(packet)
            true
        }
    }

    @Suppress("unused")
    private val tickHandler = suspendHandler<GameTickEvent>(behavior = SuspendHandlerBehavior.Exclusive.Drop) {
        if (!canThrow) {
            return@suspendHandler
        }
        canThrow = false

        val fireballItem = Slots.OffhandWithHotbar.findClosestSlot(Items.FIRE_CHARGE)
        if (fireballItem == null) {
            SilentHotbar.resetSlot(this)
            enabled = false
            return@suspendHandler
        }

        SilentHotbar.selectSlotSilently(this, fireballItem, slotResetDelay)

        if (Jump.enabled) {
            if (player.onGround()) {
                player.jumpFromGround()
            }
            waitTicks(Jump.jumpDelay)
        }

        useItem(fireballItem.useHand, 0f, 0f)
        fireballCount--
        chat("Thrown a fireball (${totalFireballCount - fireballCount} / $totalFireballCount)")

        if (fireballCount == 0) {
            chat("Release")
            canRotate = false
            waitTicks(delay + 5)
            enabled = false
            processPackets()
            canThrow = false
        } else {
            waitTicks(fireballDelay - if (Jump.enabled) Jump.jumpDelay else 0)
            canThrow = true
        }
    }

}
