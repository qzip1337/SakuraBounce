/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.moredamage

import net.ccbluex.liquidbounce.additions.realSelectedSlot
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.item.attackDamage
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.tags.ItemTags
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments

/**
 * Attacks with the strongest weapon in the hotbar even if it is not the one currently held.
 *
 * The attack packet is sent between two slot change packets, so the server resolves the attack
 * with the better weapon while the client keeps showing (and using) the old slot.
 */
object ModuleMoreDamage : ClientModule("MoreDamage", ModuleCategories.COMBAT) {

    private val minSharp by int("MinSharp", 1, 1..5)
    private val onGap by boolean("OnGap", false)
    private val maxSwaps by int("MaxSwaps", 6, 1..20, "/s")
    private val debug by boolean("Debug", false)

    private val swapTimestamps = ArrayDeque<Long>()

    @Suppress("unused")
    private val attackHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled) return@handler

        val packet = event.packet as? ServerboundAttackPacket ?: return@handler
        val player = mc.player ?: return@handler

        if (!onGap && isEatingGapple()) return@handler

        val currentSlot = player.inventory.realSelectedSlot
        val betterSlot = findSharpnessSlot(currentSlot) ?: return@handler
        if (!allowSwap()) return@handler

        event.cancelEvent()
        sendPacketSilently(ServerboundSetCarriedItemPacket(betterSlot))
        sendPacketSilently(packet)
        sendPacketSilently(ServerboundSetCarriedItemPacket(currentSlot))

        debugMessage("attacked with slot $betterSlot instead of $currentSlot")
    }

    private fun isEatingGapple(): Boolean {
        val player = mc.player ?: return false
        if (!player.isUsingItem) return false

        val useItem = player.useItem
        return useItem.`is`(Items.GOLDEN_APPLE) || useItem.`is`(Items.ENCHANTED_GOLDEN_APPLE)
    }

    private fun allowSwap(): Boolean {
        val now = System.currentTimeMillis()
        while (swapTimestamps.isNotEmpty() && now - swapTimestamps.first() > 1_000L) {
            swapTimestamps.removeFirst()
        }

        if (swapTimestamps.size >= maxSwaps) return false

        swapTimestamps.addLast(now)
        return true
    }

    private fun findSharpnessSlot(currentSlot: Int): Int? {
        val player = mc.player ?: return null
        val inventory = player.inventory

        var bestSlot = -1
        var bestDamage = inventory.getItem(currentSlot).takeIf { isWeapon(it) }?.attackDamage ?: -1.0

        for (slot in 0..8) {
            val stack = inventory.getItem(slot)
            if (!isWeapon(stack)) continue
            if (stack.getEnchantment(Enchantments.SHARPNESS) < minSharp) continue

            val damage = stack.attackDamage
            if (damage > bestDamage + 1.0E-6) {
                bestDamage = damage
                bestSlot = slot
            }
        }

        return bestSlot.takeIf { it != -1 }
    }

    private fun isWeapon(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        return stack.`is`(ItemTags.SWORDS) || stack.`is`(ItemTags.AXES)
    }

    override fun onDisabled() = swapTimestamps.clear()

    private fun debugMessage(message: String) {
        if (debug) {
            chat("§9[MoreDamage] §7$message", this)
        }
    }
}
