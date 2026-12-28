/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.spearswap

import net.ccbluex.liquidbounce.additions.realSelectedSlot
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.combat.shouldBeAttacked
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.item.component.AttackRange
import net.minecraft.world.phys.EntityHitResult

/**
 * Exploits the vanilla spear swap bug (MC-302795): the client picks the crosshair target with
 * the spear's [AttackRange] and then attacks it with a normal weapon after switching back.
 *
 * The module does the same thing automatically. On a click, the crosshair pick is taken with the
 * spear of the hotbar and, if the target is out of the normal weapon reach, an attack is sent
 * with the carried-item packets for the spear and the weapon right before the attack packet.
 * Other attacks (e.g. KillAura) are extended the same way as long as the target is out of reach.
 */
object ModuleSpearSwap : ClientModule(
    "SpearSwap",
    ModuleCategories.COMBAT,
    aliases = listOf("SpearReach", "SpearExploit")
) {

    private val DEFAULT_SPEAR_RANGE = AttackRange(2.0f, 4.5f, 2.0f, 6.5f, 0.125f, 0.5f)

    private var pendingAttack = false

    @Suppress("unused")
    private val clickHandler = handler<MouseButtonEvent> { event ->
        if (event.isLeftClick && event.screen == null) {
            pendingAttack = true
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> { event ->
        if (!pendingAttack) return@handler
        pendingAttack = false
        if (attackBeyondReach()) {
            // We already handled this click, do not let vanilla turn it into a missed swing.
            mc.options.keyAttack.consumeClick()
        }
    }

    @Suppress("unused")
    private val attackPacketHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled) return@handler
        val packet = event.packet as? ServerboundAttackPacket ?: return@handler
        injectSpearSwap(packet.entityId)
    }

    private fun attackBeyondReach(): Boolean {
        val player = mc.player ?: return false
        if (mc.gui.screen() != null || player.isSpectator || player.isUsingItem || player.isHandsBusy) {
            return false
        }
        val weaponSlot = player.inventory.realSelectedSlot
        val weaponStack = player.inventory.getItem(weaponSlot)
        if (weaponStack.isEmpty || weaponStack.get(DataComponents.PIERCING_WEAPON) != null) {
            return false
        }
        val spearSlot = findSpearSlot(weaponSlot) ?: return false
        val attackRange = player.inventory.getItem(spearSlot).get(DataComponents.ATTACK_RANGE)
            ?: DEFAULT_SPEAR_RANGE
        val hit = attackRange.getClosesetHit(player, 1.0f) { entity ->
            entity !== player && entity.shouldBeAttacked()
        }
        val entityHit = hit as? EntityHitResult ?: return false
        if (player.eyePosition.distanceTo(entityHit.location) <= player.entityInteractionRange()) {
            return false
        }
        return attackEntity(entityHit.entity, SwingMode.DO_NOT_HIDE)
    }

    private fun injectSpearSwap(entityId: Int) {
        val player = mc.player ?: return
        val entity = mc.level?.getEntity(entityId) ?: return
        if (player.mainHandItem.get(DataComponents.PIERCING_WEAPON) != null) {
            return
        }
        val weaponSlot = player.inventory.realSelectedSlot
        val spearSlot = findSpearSlot(weaponSlot) ?: return
        val range = player.entityInteractionRange()
        if (entity.boundingBox.distanceToSqr(player.eyePosition) <= range * range) {
            return
        }
        sendPacketSilently(ServerboundSetCarriedItemPacket(spearSlot))
        sendPacketSilently(ServerboundSetCarriedItemPacket(weaponSlot))
    }

    private fun findSpearSlot(exceptSlot: Int): Int? {
        val inventory = mc.player?.inventory ?: return null
        for (slot in 0 until 9) {
            if (slot == exceptSlot) continue
            if (inventory.getItem(slot).get(DataComponents.PIERCING_WEAPON) != null) {
                return slot
            }
        }
        return null
    }
}
