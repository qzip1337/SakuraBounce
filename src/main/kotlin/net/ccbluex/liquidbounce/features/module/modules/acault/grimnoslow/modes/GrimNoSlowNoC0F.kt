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
package net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow.modes

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerUseMultiplier
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.network.handlePacket
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.client.KeyMapping
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ServerboundInteractPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.network.protocol.game.ServerboundPunchPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemUseAnimation
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * GrimNoSlow NoC0F
 *
 * Hides the item use packet from the server while the client keeps using the item. The use is
 * moved to the other hand with a simulated offhand swap, so the server only receives the use
 * packet once the eating animation is already half done - which is what Grim expects.
 */
@Suppress("TooManyFunctions")
class GrimNoSlowNoC0F(
    override val parent: ModeValueGroup<*>,
    private val useActions: Array<ItemUseAnimation>,
) : Mode("NoC0F", listOf()) {

    private enum class Step {
        NONE,
        CANCEL_C0F,
        SWAP_HANDS,
        EATING,
        RESET,
    }

    private var step = Step.NONE
    private val packets = ConcurrentLinkedQueue<Packet<*>>()
    private var useHand: InteractionHand? = null
    private var waitTicks = 0
    private var pendingInteract = false
    private var eatingTicks = 0
    private var itemUseTimeLeft = 0
    private var resetTicks = 0

    /**
     * Whether this mode is currently hiding a use from the server.
     */
    val isWorking: Boolean
        get() = running && step != Step.NONE

    override fun enable() {
        reset()
    }

    override fun disable() {
        packets.clear()
        reset()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        onTick()
    }

    @Suppress("unused")
    private val useMultiplierHandler = handler<PlayerUseMultiplier> { event ->
        onUseMultiplier(event)
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        onPacket(event)
    }

    private fun onUseMultiplier(event: PlayerUseMultiplier) {
        val localPlayer = player ?: return
        if (localPlayer.useItem.useAnimation !in useActions) {
            return
        }

        val hand = localPlayer.usedItemHand ?: return
        if (!localPlayer.isUsingItem || localPlayer.useItemRemainingTicks <= 0) {
            return
        }

        // Switching to a hand that is already holding a usable item would not work
        if (localPlayer.getItemInHand(oppositeHand(hand)).useAnimation in useActions) {
            return
        }

        if (step != Step.EATING) {
            setSwapKey(false)
        }

        when (step) {
            Step.NONE, Step.RESET -> {
                if (mc.gui.screen() != null) {
                    return
                }

                step = Step.CANCEL_C0F
                useHand = hand
                waitTicks = 0
                pendingInteract = false
                eatingTicks = 0
            }

            Step.EATING -> {
                localPlayer.setSprinting(true)
                event.forward = 1f
                event.sideways = 1f
            }

            else -> Unit
        }
    }

    private fun onPacket(event: PacketEvent) {
        if (event.isCancelled) {
            return
        }

        val localPlayer = player ?: return
        val packet = event.packet

        if (step != Step.NONE && step != Step.RESET) {
            handleInterception(event, packet, localPlayer)
        }

        when (step) {
            Step.SWAP_HANDS -> if (packet is ServerboundPunchPacket) {
                startEating()
            }

            Step.EATING -> if (packet is ServerboundPlayerActionPacket && packet.action == Action.START_DESTROY_BLOCK) {
                release()
            }

            Step.RESET -> if (packet is ServerboundPunchPacket) {
                step = Step.NONE
                resetTicks = 0
            }

            else -> Unit
        }
    }

    private fun handleInterception(event: PacketEvent, packet: Packet<*>, localPlayer: LocalPlayer) {
        if (packet is ServerboundUseItemPacket) {
            event.cancelEvent()
            packets.add(packet)

            if (step == Step.CANCEL_C0F) {
                step = Step.SWAP_HANDS
                waitTicks = 0

                mc.execute {
                    releaseUsingItem()
                }
            }
        }

        if (packet is ServerboundInteractPacket && packet.entityId == localPlayer.id) {
            packets.add(packet)
            event.cancelEvent()
        }

        if (packet is ServerboundPlayerCommandPacket) {
            release()
        }

        if (packet is ServerboundUseItemOnPacket) {
            event.cancelEvent()
        }
    }

    private fun startEating() {
        setSwapKey(true)
        step = Step.EATING
        waitTicks = 0
        pendingInteract = true
        eatingTicks = 0
    }

    private fun onTick() {
        if (resetTicks > 0) {
            resetTicks--

            if (resetTicks == 0) {
                step = Step.NONE
            }
        }

        val localPlayer = player ?: return

        if (step == Step.NONE) {
            return
        }

        if (ModuleScaffold.running || isSwapTimeout()) {
            release()
            return
        }

        if (step == Step.EATING) {
            updateEating(localPlayer)
        }
    }

    private fun isSwapTimeout(): Boolean {
        if (step != Step.CANCEL_C0F && step != Step.SWAP_HANDS) {
            return false
        }

        waitTicks++
        return waitTicks > 5
    }

    private fun updateEating(localPlayer: LocalPlayer) {
        if (pendingInteract) {
            pendingInteract = false
            val hand = useHand ?: localPlayer.usedItemHand ?: InteractionHand.MAIN_HAND
            mc.gameMode?.useItem(localPlayer, oppositeHand(hand))
        }

        if (!localPlayer.isUsingItem) {
            eatingTicks++

            if (eatingTicks > 5) {
                release()
                return
            }
        } else if (isEatingHalfway(localPlayer.useItemRemainingTicks)) {
            release()
            return
        } else {
            eatingTicks = 0
            itemUseTimeLeft = localPlayer.useItemRemainingTicks
        }

        if (!mc.options.keySwapOffhand.isDown) {
            release()
        }
    }

    private fun isEatingHalfway(remainingTicks: Int): Boolean {
        val half = remainingTicks / 2
        return half <= itemUseTimeLeft && itemUseTimeLeft <= remainingTicks
    }

    private fun release() {
        if (step == Step.RESET) {
            return
        }

        setSwapKey(false)

        while (true) {
            val packet = packets.poll() ?: break
            runCatching { handlePacket(packet) }
        }

        releaseUsingItem()

        reset()
        step = Step.RESET
        resetTicks = 5
    }

    private fun releaseUsingItem() {
        runCatching {
            sendPacketSilently(
                ServerboundPlayerActionPacket(Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN),
            )
        }
    }

    private fun setSwapKey(pressed: Boolean) {
        KeyMapping.set(mc.options.keySwapOffhand.defaultKey, pressed)
    }

    private fun oppositeHand(hand: InteractionHand): InteractionHand =
        if (hand == InteractionHand.MAIN_HAND) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND

    private fun reset() {
        step = Step.NONE
        useHand = null
        waitTicks = 0
        pendingInteract = false
        eatingTicks = 0
        itemUseTimeLeft = 0
        resetTicks = 0
    }

}
