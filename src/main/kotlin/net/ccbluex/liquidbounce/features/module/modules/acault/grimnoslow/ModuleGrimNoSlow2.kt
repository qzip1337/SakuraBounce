/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.grimnoslow

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.additions.realSelectedSlot
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerUseMultiplier
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.item.isInteractable
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundPongPacket
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.item.Items

/**
 * GrimNoSlow2 module
 *
 * Offhand NoSlow desync for Grim: while using an item the main hand use is released, a
 * transaction (Pong) is held back and the hands are swapped so the server starts using the item
 * from the other hand without synchronizing Grim's slowdown state. Afterwards the item use
 * multiplier is removed completely and sprinting is kept.
 *
 * The hand swap is always sent after the client's own `RELEASE_USE_ITEM` packet reached the
 * server (and never from inside the outgoing packet event, which fires before the release is
 * written): ACA's PacketAnalysis.UseItem flags a release while its use state is already cleared
 * by the preceding swap.
 */
@Suppress("TooManyFunctions")
object ModuleGrimNoSlow2 : ClientModule(
    "GrimNoSlow2",
    ModuleCategories.CUSTOM,
    aliases = listOf("OffhandNoSlow", "NoSlow2")
) {

    private enum class State {
        IDLE,
        WAITING,
        SWAPPING,
        USING,
        RESTORING
    }

    // BLOCK (shields, sword blocking) is intentionally excluded: it keeps pongs held for the
    // whole blocking duration and involves the server stopping/restarting item use on every
    // hand swap, which is both easy to flag and can leave the client stuck "blocking".
    private val usableAnimations = setOf(
        ItemUseAnimation.EAT,
        ItemUseAnimation.DRINK,
        ItemUseAnimation.CROSSBOW
    )

    private val keepSprinting by boolean("KeepSprinting", true)
    private val cooldown by int("Cooldown", 20, 0..200, "ticks")
    private val debug by boolean("Debug", false)

    private val pongQueue = ArrayDeque<ServerboundPongPacket>()
    private var state = State.IDLE
    private var didSwap = false
    private var useStarted = false
    private var lastUseRemaining = 0
    private var idleTicks = 0
    private var waitTicks = 0
    private var physicalUseDown = false
    private var startedPhysically = false
    private var releaseSeen = false
    private var pongPending = false
    private var swapAfterRelease = false
    private var resetAfterRelease = false
    private var otherHand: InteractionHand? = null
    private var restoreMainItem: Item? = null
    private var restoreOffItem: Item? = null
    private var cooldownTicks = 0

    /**
     * Whether this module is currently removing the use-item slowdown. The sprint hook in
     * `MixinLocalPlayer` only disables vanilla's slowdown for sprinting while this is true;
     * otherwise any unsupported use (shield, bow, trident, ...) would let us sprint at full
     * speed while Grim still predicts the slowdown and flags NoSlow.
     */
    val activeBypass: Boolean
        get() = state == State.USING && mc.player?.isUsingItem == true

    override fun onEnabled() {
        physicalUseDown = mc.options.keyUse.isDown
        cooldownTicks = 0
        resetState()
    }

    override fun onDisabled() {
        resetState()
        // Never leave the use key held down after the module turns off, otherwise the client
        // keeps blocking/eating forever (looks like we are in a ghost state: no attacks land
        // and shield block eats all the damage).
        setUseKeyDown(false)
    }

    @Suppress("unused")
    private val mouseHandler = handler<MouseButtonEvent> { event ->
        // Track the physical button regardless of the open screen. Releasing the button inside
        // an inventory/chat screen must not leave physicalUseDown stuck at true, or
        // restoreUseKeyState() would press the use key again after the screen closes.
        if (event.key == mc.options.keyUse.key) {
            physicalUseDown = event.isPressed
        }
    }

    @Suppress("unused")
    private val keyboardHandler = handler<KeyboardKeyEvent> { event ->
        if (event.key == mc.options.keyUse.key && (event.isPressed || event.isReleased)) {
            physicalUseDown = event.isPressed
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        onTick()
    }

    @Suppress("unused")
    private val multiplierHandler = handler<PlayerUseMultiplier> { event ->
        onUseMultiplier(event)
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        onPacket(event)
    }

    private fun onTick() {
        val player = mc.player
        if (player == null) {
            resetState()
            return
        }
        if (cooldownTicks > 0) {
            cooldownTicks--
        }
        if (state == State.IDLE && mc.gui.screen() == null && mc.options.keyUse.isDown != physicalUseDown) {
            // Keep vanilla's use key aligned with the physical button (vanilla only calls
            // KeyMapping.setAll() when the mouse is grabbed, so a mismatch can persist).
            mc.options.keyUse.setDown(physicalUseDown)
        }
        if (state != State.IDLE && player.isDeadOrDying) {
            resetState()
            return
        }
        if (resetAfterRelease) {
            resetAfterRelease = false
            resetState()
            return
        }
        if (swapAfterRelease && state == State.WAITING) {
            swapAfterRelease = false
            startSwapping("swapped hands after release")
            return
        }
        when (state) {
            State.IDLE -> tryStart(player)
            State.WAITING -> tickWaiting()
            State.SWAPPING -> tickSwapping()
            State.USING -> tickUsing(player)
            State.RESTORING -> tickRestoring()
        }
    }

    private fun tryStart(player: LocalPlayer) {
        if (cooldownTicks > 0) return
        val usedHand = player.usedItemHand ?: return
        if (!canStartUsing(player)) return
        otherHand = opposite(usedHand)
        startedPhysically = physicalUseDown
        state = State.WAITING
        waitTicks = 0
        releaseSeen = false
        pongPending = false
        swapAfterRelease = false
        setUseKeyDown(false)
        debugMessage("waiting for pong")
    }

    private fun canStartUsing(player: LocalPlayer): Boolean {
        if (mc.gui.screen() != null || player.isPassenger || player.isSpectator) return false
        if (!player.isUsingItem) return false
        val usedHand = player.usedItemHand ?: return false
        val item = player.useItem
        if (item.isEmpty || item.useAnimation !in usableAnimations) return false
        if (player.useItemRemainingTicks <= 0) return false
        if (!canSwapHands(player)) return false
        val otherHand = when (usedHand) {
            InteractionHand.MAIN_HAND -> InteractionHand.OFF_HAND
            InteractionHand.OFF_HAND -> InteractionHand.MAIN_HAND
        }
        return !isDangerous(player.getItemInHand(otherHand))
    }

    private fun tickWaiting() {
        setUseKeyDown(false)
        waitTicks++
        if (waitTicks <= 20) return
        if (releaseSeen) {
            startSwapping("no pong, swapping anyway")
        } else {
            debugMessage("no release, aborting")
            resetState()
        }
    }

    private fun tickSwapping() {
        waitTicks++
        if (waitTicks > 20) {
            debugMessage("swap timeout")
            resetState()
        }
    }

    private fun tickRestoring() {
        waitTicks++
        if (waitTicks > 30) {
            finishRestoring("restore timeout")
        }
    }

    /**
     * The swap-back confirmation arrived (or we waited long enough): the next item use may
     * start again. With the use key held down this is what makes eating several items in a
     * row work; restoring the key before the hands are actually swapped back would start the
     * next use mid-swap.
     */
    private fun finishRestoring(message: String) {
        state = State.IDLE
        restoreMainItem = null
        restoreOffItem = null
        cooldownTicks = cooldown
        restoreUseKeyState()
        debugMessage(message)
    }

    private fun tickUsing(player: LocalPlayer) {
        if (startedPhysically && !physicalUseDown) {
            // The user let go of the use key that started this use: stop the offhand use instead
            // of blocking forever. Uses started programmatically (auto-eat modules, clickers that
            // only queue clicks) never had the physical key down at start and must not be released.
            setUseKeyDown(false)
        }
        if (player.isUsingItem) {
            val remaining = player.useItemRemainingTicks
            if (useStarted && lastUseRemaining > 0 && remaining > lastUseRemaining) {
                // A new use started while the previous one ended in the same tick (chained
                // eating while holding right click). Without this the use never looks stopped,
                // so the pongs would stay held forever and the whole transaction stream blocks.
                setUseKeyDown(false)
                debugMessage("use restarted")
                resetState()
                return
            }
            lastUseRemaining = remaining
            useStarted = true
            idleTicks = 0
            return
        }
        if (useStarted) {
            setUseKeyDown(false)
            debugMessage("use ended")
            resetState()
            return
        }
        idleTicks++
        if (idleTicks > 20) {
            debugMessage("use did not start")
            resetState()
        }
    }

    private fun onUseMultiplier(event: PlayerUseMultiplier) {
        if (state != State.USING) return
        val player = mc.player ?: return
        if (!player.isUsingItem) return
        if (player.useItem.useAnimation !in usableAnimations) return
        event.forward = 1f
        event.sideways = 1f
        if (keepSprinting && player.input.hasForwardImpulse()) {
            player.isSprinting = true
        }
    }

    private fun onPacket(event: PacketEvent) {
        if (event.origin == TransferOrigin.OUTGOING) {
            onOutgoing(event)
        } else {
            onIncoming(event)
        }
    }

    private fun onOutgoing(event: PacketEvent) {
        if (state == State.IDLE || state == State.RESTORING) return
        val packet = event.packet
        if (packet is ServerboundPongPacket) {
            interceptPong(event, packet)
            return
        }
        if (state == State.USING && packet is ServerboundUseItemPacket) {
            rewriteOtherHandUseItem(event, packet)
            return
        }
        if (packet is ServerboundPlayerActionPacket &&
            packet.action == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM
        ) {
            onReleasePacket(event)
        }
    }

    /**
     * Vanilla's `Minecraft.startUseItem()` walks through both hands, so after the swap the hand
     * still holding the old item emits its own `ServerboundUseItemPacket`. Grim handles that
     * packet against its latency-compensated inventory (which still shows the swapped-in item
     * in that hand, because the pong holding the swap back has not been acknowledged), marks
     * us slowed and flags NoSlow while we move at full speed. Rewrite it to the hand that now
     * holds the used item instead of dropping it, so the packet sequence stays contiguous.
     */
    private fun rewriteOtherHandUseItem(event: PacketEvent, packet: ServerboundUseItemPacket) {
        if (event.isCancelled) return
        val hand = otherHand ?: return
        if (packet.hand == hand) return
        event.cancelEvent()
        sendPacketSilently(ServerboundUseItemPacket(hand, packet.sequence(), packet.yRot(), packet.xRot()))
        debugMessage("rewrote extra use item")
    }

    private fun onReleasePacket(event: PacketEvent) {
        if (event.isCancelled) return
        if (state == State.WAITING) {
            releaseSeen = true
            if (pongPending) {
                swapAfterRelease = true
            }
            debugMessage("release seen")
            return
        }
        if (state == State.USING) {
            debugMessage("released")
            resetAfterRelease = true
        }
    }

    private fun interceptPong(event: PacketEvent, packet: ServerboundPongPacket) {
        if (event.isCancelled) return
        event.cancelEvent()
        pongQueue.addLast(packet)
        pongPending = true
        if (state == State.WAITING && releaseSeen) {
            swapAfterRelease = true
        }
    }

    private fun onIncoming(event: PacketEvent) {
        if (state == State.IDLE || event.isCancelled) return
        val player = mc.player ?: return
        val packet = event.packet
        if (state == State.RESTORING) {
            if (isRestoreConfirmation(packet, player)) {
                finishRestoring("restored")
            }
            return
        }
        if (state == State.SWAPPING && isEquipmentChange(packet, player)) {
            onEquipmentChanged()
        }
    }

    private fun onEquipmentChanged() {
        state = State.USING
        useStarted = false
        lastUseRemaining = 0
        idleTicks = 0
        setUseKeyDown(true)
        debugMessage("using from the other hand")
    }

    private fun startSwapping(message: String) {
        state = State.SWAPPING
        waitTicks = 0
        didSwap = true
        sendSwappingPacket()
        debugMessage(message)
    }

    private fun sendSwappingPacket() {
        sendPacketSilently(
            ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                BlockPos.ZERO,
                Direction.DOWN
            )
        )
    }

    private fun resetState() {
        if (state != State.IDLE) {
            cooldownTicks = cooldown
        }
        while (pongQueue.isNotEmpty()) {
            sendPacketSilently(pongQueue.removeFirst())
        }
        val player = mc.player
        var restoring = false
        if (didSwap && player != null) {
            // After the swap-back the old main hand item ends up in the offhand (and vice versa).
            restoreMainItem = itemOrNull(player.offhandItem)
            restoreOffItem = itemOrNull(player.mainHandItem)
            sendSwappingPacket()
            restoring = true
        }
        state = if (restoring) State.RESTORING else State.IDLE
        didSwap = false
        useStarted = false
        lastUseRemaining = 0
        idleTicks = 0
        waitTicks = 0
        releaseSeen = false
        pongPending = false
        swapAfterRelease = false
        resetAfterRelease = false
        otherHand = null
        startedPhysically = false
        if (restoring) {
            // Do not press the use key before the hands are swapped back (a held right click
            // would otherwise start the next item use while the swap is still in flight and
            // tangle the two item uses).
            setUseKeyDown(false)
        } else {
            restoreMainItem = null
            restoreOffItem = null
            restoreUseKeyState()
        }
    }

    private fun itemOrNull(stack: ItemStack): Item? {
        return if (stack.isEmpty) null else stack.item
    }

    private fun opposite(hand: InteractionHand): InteractionHand {
        return if (hand == InteractionHand.MAIN_HAND) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
    }

    private fun setUseKeyDown(down: Boolean) {
        mc.options.keyUse.setDown(down)
    }

    private fun restoreUseKeyState() {
        val key = mc.options.keyUse
        val player = mc.player
        if (mc.gui.screen() == null && player != null && !player.isDeadOrDying) {
            key.setDown(physicalUseDown)
        } else {
            key.setDown(false)
        }
    }

    private fun canSwapHands(player: LocalPlayer): Boolean {
        val main = player.mainHandItem
        val off = player.offhandItem
        if (main.isEmpty || off.isEmpty) return true
        val mainItem = main.item
        val offItem = off.item
        if (isGoldenApplePair(mainItem, offItem)) return false
        return mainItem != offItem
    }

    private fun isGoldenApplePair(first: Item, second: Item): Boolean {
        return (first == Items.ENCHANTED_GOLDEN_APPLE && second == Items.GOLDEN_APPLE) ||
            (second == Items.ENCHANTED_GOLDEN_APPLE && first == Items.GOLDEN_APPLE)
    }

    private fun isDangerous(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        return stack.useAnimation != ItemUseAnimation.NONE || stack.isInteractable()
    }

    private fun isEquipmentChange(packet: Packet<*>, player: LocalPlayer): Boolean {
        if (packet is ClientboundSetPlayerInventoryPacket) {
            return packet.slot == Inventory.SLOT_OFFHAND || packet.slot == player.inventory.realSelectedSlot
        }
        if (packet is ClientboundContainerSetSlotPacket) {
            if (packet.containerId != 0) return false
            // Player inventory menu: 36..44 are the hotbar, 45 is the offhand slot.
            return packet.slot == 45 || packet.slot == 36 + player.inventory.realSelectedSlot
        }
        if (packet is ClientboundSetEquipmentPacket) {
            return packet.entity == player.id && packet.slots.any { it.first == EquipmentSlot.OFFHAND }
        }
        return false
    }

    /**
     * Matches the container update that proves the swap-back was processed. Only the item type
     * is compared: the food count may have changed in between, and the count change packet
     * itself must not be mistaken for the swap-back.
     */
    private fun isRestoreConfirmation(packet: Packet<*>, player: LocalPlayer): Boolean = when (packet) {
        is ClientboundSetPlayerInventoryPacket ->
            isRestoredSlot(packet.slot, itemOrNull(packet.contents), player)
        is ClientboundContainerSetSlotPacket -> packet.containerId == 0 && when (packet.slot) {
            45 -> itemOrNull(packet.item) == restoreOffItem
            36 + player.inventory.realSelectedSlot -> itemOrNull(packet.item) == restoreMainItem
            else -> false
        }
        is ClientboundSetEquipmentPacket -> packet.entity == player.id && packet.slots.any {
            it.first == EquipmentSlot.OFFHAND && itemOrNull(it.second) == restoreOffItem
        }
        else -> false
    }

    private fun isRestoredSlot(slot: Int, stack: Item?, player: LocalPlayer): Boolean = when (slot) {
        Inventory.SLOT_OFFHAND -> stack == restoreOffItem
        player.inventory.realSelectedSlot -> stack == restoreMainItem
        else -> false
    }

    private fun debugMessage(message: String) {
        if (debug) {
            chat("§7[GrimNoSlow2] §f$message")
        }
    }
}
