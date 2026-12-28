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

package net.ccbluex.liquidbounce.features.module.modules.combat.velocity.mode

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.sequenceHandler
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.entity.shouldSwingHand
import net.ccbluex.liquidbounce.utils.network.isLocalPlayerDamage
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sign

/**
 * Velocity bypass for Grim based servers.
 *
 * The knockback packet is NOT cancelled here - that is exactly what Grim catches
 * (`checks/impl/velocity/KnockbackHandler.java`, check `AntiKB`, `Knockback.threshold` = 0.001,
 * immediate setback above 0.1). Instead the knockback is taken normally and its *effect* is
 * cancelled with vanilla mechanics, both of which Grim's prediction engine knows about:
 *
 * 1. Jump reset - jumping on the knockback tick replaces the vertical knockback with the regular
 *    jump velocity. Grim predicts jump inputs, so the resulting motion is legitimate.
 * 2. Block collision - placing a block in the cell we are pushed into makes us collide with it.
 *    Grim predicts collisions from the real world, and the block placement packet is processed
 *    before the movement packet, so the predicted position matches ours.
 *
 * Both mechanics are applied in [PlayerTickEvent], which is fired right before the player entity
 * ticks, so the knockback packet has already modified our velocity while the movement of this
 * tick has not happened yet.
 */
internal object VelocityGrim : VelocityMode("GrimVelocity") {

    private val jumpReset by boolean("JumpReset", true)

    private val blockPlace by boolean("BlockPlace", true)

    private val onlyOnDamage by boolean("OnlyOnDamage", true)

    private val placeSlotReset by int("PlaceSlotReset", 2, 1..10, "ticks")

    private var damage = false

    private var pendingKnockback: Vec3? = null

    override fun enable() {
        damage = false
        pendingKnockback = null
    }

    override fun disable() {
        damage = false
        pendingKnockback = null
    }

    @Suppress("unused")
    private val packetHandler = sequenceHandler<PacketEvent> { event ->
        val packet = event.packet

        if (packet.isLocalPlayerDamage()) {
            damage = true
            return@sequenceHandler
        }

        if (packet !is ClientboundSetEntityMotionPacket || packet.id != player.id) {
            return@sequenceHandler
        }

        if (onlyOnDamage && !damage) {
            return@sequenceHandler
        }

        damage = false
        pendingKnockback = packet.movement
    }

    @Suppress("unused")
    private val playerTickHandler = handler<PlayerTickEvent> {
        val knockback = pendingKnockback ?: return@handler

        pendingKnockback = null

        if (jumpReset && player.onGround()) {
            player.jumpFromGround()
        }

        if (blockPlace) {
            placeBlockTowards(knockback)
        }
    }

    private fun placeBlockTowards(knockback: Vec3) {
        val directionX = if (abs(knockback.x) >= abs(knockback.z)) knockback.x.sign.toInt() else 0
        val directionZ = if (directionX == 0) knockback.z.sign.toInt() else 0

        if (directionX == 0 && directionZ == 0) {
            return
        }

        val target = player.blockPosition().offset(directionX, 0, directionZ)
        val support = target.below()

        if (!world.getBlockState(target).canBeReplaced() || world.getBlockState(support).isAir) {
            return
        }

        val slot = findBlockSlot() ?: return

        if (!SilentHotbar.selectSlotSilently(this, slot, placeSlotReset)) {
            return
        }

        val hitResult = BlockHitResult(
            Vec3(target.x + 0.5, target.y.toDouble(), target.z + 0.5),
            Direction.UP,
            support,
            false
        )

        if (interaction.useItemOn(player, InteractionHand.MAIN_HAND, hitResult).shouldSwingHand()) {
            SwingMode.DO_NOT_HIDE.interactSwing(InteractionHand.MAIN_HAND)
        }

        SilentHotbar.resetSlot(this)
    }

    private fun findBlockSlot(): Int? {
        val inventory = player.inventory

        for (slot in 0 until 9) {
            val stack = inventory.getItem(slot)

            if (!stack.isEmpty && ScaffoldBlockItemSelection.isValidBlock(stack)) {
                return slot
            }
        }

        return null
    }

}
