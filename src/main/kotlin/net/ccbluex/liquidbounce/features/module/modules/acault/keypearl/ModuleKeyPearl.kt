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
package net.ccbluex.liquidbounce.features.module.modules.acault.keypearl

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.interaction
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Items

/**
 * Throws an ender pearl from the hotbar on a key press without switching the visible slot.
 *
 * Ported from EDNeko's KeyPearl.
 */
object ModuleKeyPearl : ClientModule(
    "KeyPearl",
    ModuleCategories.PLAYER,
    aliases = listOf("AutoPearl", "PearlBind")
) {

    private val mouse by boolean("Mouse", false)
    private val mouseButton by enumChoice("MouseButton", MouseKey.MIDDLE)
    private val trigger by key("Trigger", InputConstants.KEY_X)
    private val delayedSlotSwitch by boolean("DelayedSlotSwitch", true)
    private val holdTicks by int("HoldTicks", 2, 1..10, "ticks")
    private val notify by boolean("Notify", true)

    private var pendingReset = false

    @Suppress("unused")
    private val keyHandler = handler<KeyboardKeyEvent> { event ->
        if (mouse || !event.isPressed || event.screen != null || trigger != event.key) {
            return@handler
        }

        throwPearl()
    }

    @Suppress("unused")
    private val mouseHandler = handler<MouseButtonEvent> { event ->
        if (!mouse || !event.isPressed || event.screen != null || event.button != mouseButton.button) {
            return@handler
        }

        throwPearl()
    }

    @Suppress("unused")
    private val resetHandler = handler<GameTickEvent> {
        if (pendingReset) {
            SilentHotbar.resetSlot(this)
            pendingReset = false
        }
    }

    private fun throwPearl() {
        val slot = (0..8).firstOrNull { player.inventory.getItem(it).item === Items.ENDER_PEARL }

        if (slot == null) {
            if (notify) {
                chat("§6§lWarning: §aThere are no ender pearls in your hotbar.")
            }

            return
        }

        val switchDelayed = delayedSlotSwitch && player.inventory.selectedSlot != slot

        SilentHotbar.selectSlotSilently(this, slot, if (switchDelayed) holdTicks else 0)
        interaction.useItem(player, InteractionHand.MAIN_HAND)

        if (switchDelayed) {
            pendingReset = true
        } else {
            SilentHotbar.resetSlot(this)
            pendingReset = false
        }
    }

    private enum class MouseKey(override val tag: String, val button: Int) : Tagged {
        LEFT("Left", InputConstants.MOUSE_BUTTON_LEFT),
        RIGHT("Right", InputConstants.MOUSE_BUTTON_RIGHT),
        MIDDLE("Middle", InputConstants.MOUSE_BUTTON_MIDDLE),
        BUTTON4("MouseButton4", 3),
        BUTTON5("MouseButton5", 4)
    }

}
