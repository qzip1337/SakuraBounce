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

package net.ccbluex.liquidbounce.features.module.modules.acault.grimspeed

import kotlinx.coroutines.awaitCancellation
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.ccbluex.liquidbounce.utils.entity.moving
import net.ccbluex.liquidbounce.utils.entity.withStrafe
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ShieldItem
import kotlin.math.min

/**
 * GrimSpeed
 *
 * Small speed boost aimed at Grim based servers: it only pushes the horizontal speed slightly above vanilla
 * instead of trying to reach insane BPS.
 *
 * The bypass part fakes an item use: it starts using the held item (use item packet) for a single tick and
 * releases it on the next one, over and over. Grim only flags a not-slowed player after two consecutive ticks
 * of the same item use, so alternating ticks keeps its NoSlow check quiet.
 *
 * Freeze (卡空) optionally hovers in the air by enabling the Freeze module while the player is not on ground.
 */
object ModuleGrimSpeed : ClientModule("GrimSpeed", ModuleCategories.CUSTOM) {

    private val maxSpeed by float("MaxSpeed", 0.31F, 0.24F..0.45F, "b/t")
    private val airStrafe by boolean("AirStrafe", false)
    private val autoJump by boolean("AutoJump", true)
    private val jumpEvery by int("JumpEvery", 1, 1..10, "ticks")

    private val freeze by boolean("Freeze", false)

    private val bowPackets by boolean("BowPackets", true)
    private val bowInterval by int("BowInterval", 2, 1..10, "ticks")
    private val requireUsableItem by boolean("RequireUsableItem", true)

    private var jumpCounter = 0
    private var packetCounter = 0
    private var fakedItemUse = false
    private var freezeEnabledByUs = false

    override suspend fun enabledEffect() {
        try {
            awaitCancellation()
        } finally {
            releaseFreeze()
        }
    }

    private val speedHandler = tickHandler {
        if (!player.moving || player.isUsingItem) {
            return@tickHandler
        }

        if (player.onGround()) {
            player.deltaMovement = player.deltaMovement
                .withStrafe(speed = min(player.deltaMovement.horizontalDistance() + 0.02, maxSpeed.toDouble()))
        } else if (airStrafe) {
            player.deltaMovement = player.deltaMovement.withStrafe(speed = maxSpeed.toDouble())
        }
    }

    private val jumpHandler = handler<GameTickEvent> {
        if (!autoJump || !player.onGround() || !player.moving) {
            return@handler
        }

        if (jumpCounter++ % jumpEvery != 0) {
            return@handler
        }

        player.jumpFromGround()
    }

    private val freezeHandler = tickHandler {
        if (!freeze) {
            return@tickHandler
        }

        if (player.onGround() || player.isUsingItem) {
            releaseFreeze()
        } else if (!freezeEnabledByUs) {
            freezeEnabledByUs = true
            ModuleFreeze.enabled = true
        }
    }

    private val bowHandler = tickHandler {
        if (!bowPackets) {
            return@tickHandler
        }

        if (fakedItemUse) {
            fakedItemUse = false
            releaseItemUse()
            return@tickHandler
        }

        if (++packetCounter < bowInterval) {
            return@tickHandler
        }

        packetCounter = 0
        if (requireUsableItem && !hasUsableItem()) {
            return@tickHandler
        }

        startItemUse()
        fakedItemUse = true
    }

    private fun releaseFreeze() {
        if (!freezeEnabledByUs) {
            return
        }

        freezeEnabledByUs = false
        ModuleFreeze.enabled = false
    }

    private fun hasUsableItem(): Boolean = isUsable(player.mainHandItem) || isUsable(player.offhandItem)

    private fun isUsable(stack: ItemStack): Boolean = !stack.isEmpty && (
        stack.item is BowItem ||
            stack.item is CrossbowItem ||
            stack.item is ShieldItem ||
            stack.has(DataComponents.FOOD)
        )

    private fun startItemUse() {
        val hand = if (isUsable(player.mainHandItem)) InteractionHand.MAIN_HAND else InteractionHand.OFF_HAND

        interaction.startPrediction(world) { sequence ->
            ServerboundUseItemPacket(hand, sequence, player.yRot, player.xRot)
        }
    }

    private fun releaseItemUse() {
        sendPacketSilently(
            ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                BlockPos.ZERO,
                Direction.DOWN
            )
        )
    }

}
