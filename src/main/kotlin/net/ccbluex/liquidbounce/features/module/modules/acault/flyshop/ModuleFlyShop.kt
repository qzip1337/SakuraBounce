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

package net.ccbluex.liquidbounce.features.module.modules.acault.flyshop

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.additions.grabWithoutClosingScreen
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.AnvilScreen
import net.minecraft.client.gui.screens.inventory.BeaconScreen
import net.minecraft.client.gui.screens.inventory.BlastFurnaceScreen
import net.minecraft.client.gui.screens.inventory.BrewingStandScreen
import net.minecraft.client.gui.screens.inventory.CartographyTableScreen
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.gui.screens.inventory.CraftingScreen
import net.minecraft.client.gui.screens.inventory.DispenserScreen
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen
import net.minecraft.client.gui.screens.inventory.FurnaceScreen
import net.minecraft.client.gui.screens.inventory.HopperScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.gui.screens.inventory.LoomScreen
import net.minecraft.client.gui.screens.inventory.ShulkerBoxScreen
import net.minecraft.client.gui.screens.inventory.SmokerScreen
import net.minecraft.client.gui.screens.inventory.StonecutterScreen
import net.minecraft.world.inventory.ChestMenu
import net.minecraft.world.inventory.PlayerEnderChestContainer
import net.minecraft.world.level.block.entity.BarrelBlockEntity

/**
 * Hides the container screens selected below.
 *
 * The container stays open, both on the server and on the client, the client just does not render it.
 * While it is hidden the mouse stays grabbed (so you can look around), movement keys are passed to the
 * player and clicking inside of the container does nothing.
 *
 * Press the reopen key to show the container again and interact with it, press it again to hide it.
 *
 * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.client.MixinGui
 * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.client.MixinKeyboardHandler
 * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.gui.MixinScreen
 * @see net.ccbluex.liquidbounce.injection.mixins.minecraft.gui.MixinAbstractContainerScreen
 */
@Suppress("TooManyFunctions")
object ModuleFlyShop : ClientModule("FlyShop", ModuleCategories.CUSTOM) {

    private val chest by boolean("Chest", true)
    private val barrel by boolean("Barrel", true)
    private val enderChest by boolean("EnderChest", true)
    private val shulker by boolean("ShulkerBox", true)
    private val furnace by boolean("Furnace", true)
    private val smoker by boolean("Smoker", true)
    private val blastFurnace by boolean("BlastFurnace", true)
    private val hopper by boolean("Hopper", true)
    private val dispenser by boolean("Dispenser", true)
    private val crafting by boolean("CraftingTable", true)
    private val anvil by boolean("Anvil", true)
    private val enchanting by boolean("Enchanting", true)
    private val brewing by boolean("BrewingStand", true)
    private val cartography by boolean("CartographyTable", true)
    private val loom by boolean("Loom", true)
    private val stonecutter by boolean("Stonecutter", true)
    private val beacon by boolean("Beacon", true)

    /**
     * Key that shows / hides the currently open container again.
     */
    private val reopenKey by bind("ReopenKey")

    /**
     * Container screen that is currently open, but not shown on the client.
     */
    private var hiddenScreen: AbstractContainerScreen<*>? = null

    /**
     * Whether [hiddenScreen] is currently shown (instead of being hidden).
     */
    private var shown = false

    /**
     * The container screen that is currently hidden, if any. Used by render features that want to
     * show what is inside the container while it is not visible.
     */
    internal val retainedScreenOrNull: AbstractContainerScreen<*>?
        get() = hiddenScreen

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val player = mc.player ?: return@handler
        val screen = mc.gui.screen()
        val retained = hiddenScreen

        // The player inventory is opened on top of the hidden container. Keep the container
        // retained, otherwise it could never be reopened after looking at the inventory.
        if (screen is InventoryScreen && retained != null && player.containerMenu === retained.menu) {
            return@handler
        }

        if (screen !is AbstractContainerScreen<*> || !isTargetScreen(screen)) {
            // Only the screen is gone, the container itself is still open (ESC hides instead of closes)
            if (screen == null && retained != null && player.containerMenu === retained.menu) {
                shown = false
                if (!mc.mouseHandler.isMouseGrabbed) {
                    mc.mouseHandler.grabWithoutClosingScreen()
                }
                return@handler
            }

            // The container was closed (or replaced), nothing left to toggle
            hiddenScreen = null
            shown = false
            return@handler
        }

        // The server closed the container and a different one is open now
        if (player.containerMenu !== screen.menu) {
            hiddenScreen = null
            shown = false
            return@handler
        }

        // The server re-opened the container (e.g. switching to another shop page). Keep the
        // current visibility state, so a shop that is shown stays shown instead of disappearing.
        if (hiddenScreen !== screen) {
            val stayVisible = shown
            hiddenScreen = screen
            shown = stayVisible
        }

        if (shown) {
            if (mc.mouseHandler.isMouseGrabbed) {
                mc.mouseHandler.releaseMouse()
            }
            return@handler
        }

        if (!mc.mouseHandler.isMouseGrabbed) {
            mc.mouseHandler.grabWithoutClosingScreen()
        }
    }

    @Suppress("unused")
    private val reopenHandler = handler<KeyboardKeyEvent> { event ->
        if (!reopenKey.matchesKeyPress(event)) {
            return@handler
        }

        val player = mc.player ?: return@handler
        val screen = mc.gui.screen()

        val target = when {
            screen is AbstractContainerScreen<*> && isTargetScreen(screen) -> screen
            screen == null -> hiddenScreen
            else -> null
        } ?: return@handler

        // The server closed the container in the meantime
        if (player.containerMenu !== target.menu) {
            return@handler
        }

        hiddenScreen = target

        if (shown) {
            // Hide the container again, without telling the server that it was closed
            shown = false
            mc.gui.setScreen(null)
            if (!mc.mouseHandler.isMouseGrabbed) {
                mc.mouseHandler.grabWithoutClosingScreen()
            }
        } else {
            // Show the container again, the player can take items out of it while it is shown
            shown = true
            mc.gui.setScreen(target)
            mc.mouseHandler.releaseMouse()
        }
    }

    override fun onDisabled() {
        hiddenScreen = null
        shown = false
    }

    /**
     * Whether the given screen has to be hidden (and treated as "no screen" for the game input).
     */
    fun shouldHide(screen: Screen?): Boolean {
        if (!enabled || screen !is AbstractContainerScreen<*>) {
            return false
        }

        // The container was re-opened by the player, so it is shown (and clickable) again
        if (screen === hiddenScreen && shown) {
            return false
        }

        return isTargetScreen(screen)
    }

    /**
     * Whether closing the current container screen has to be cancelled.
     *
     * Closing a screen runs [net.minecraft.client.player.LocalPlayer.closeContainer], which tells the
     * server that the container is gone. That is exactly what must not happen when the player just
     * wants to hide the GUI again, so the packet is suppressed and the container stays open.
     */
    fun shouldCancelContainerClose(): Boolean {
        if (!enabled || hiddenScreen == null) {
            return false
        }

        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return false

        return screen === hiddenScreen && isTargetScreen(screen)
    }

    /**
     * Whether game input (module binds, etc.) should still be processed while this screen is the current one.
     *
     * A hidden container behaves like no screen at all, so the player can toggle modules without closing it.
     */
    fun allowsGameInput(screen: Screen?): Boolean = shouldHide(screen)

    /**
     * Vanilla only switches the hotbar slots with the number keys when no screen is open. A hidden
     * container still is a screen, so we have to do it ourselves.
     */
    @Suppress("unused")
    private val hotbarKeyHandler = handler<KeyboardKeyEvent> { event ->
        if (!event.isPressed) {
            return@handler
        }

        val screen = mc.gui.screen()

        if (screen == null || !shouldHide(screen)) {
            return@handler
        }

        val index = event.key.value - InputConstants.KEY_1

        if (index in 0..8) {
            mc.player?.inventory?.selectedSlot = index
        }
    }

    private fun isTargetScreen(screen: AbstractContainerScreen<*>): Boolean {
        return isStorageScreen(screen) || isCraftingScreen(screen) || isUtilityScreen(screen)
    }

    private fun isStorageScreen(screen: AbstractContainerScreen<*>): Boolean {
        return when (screen) {
            is ShulkerBoxScreen -> shulker
            is ContainerScreen -> isChestEnabled(screen)
            is HopperScreen -> hopper
            is DispenserScreen -> dispenser
            else -> false
        }
    }

    private fun isCraftingScreen(screen: AbstractContainerScreen<*>): Boolean {
        return when (screen) {
            is CraftingScreen -> crafting
            is AnvilScreen -> anvil
            is EnchantmentScreen -> enchanting
            is BrewingStandScreen -> brewing
            is CartographyTableScreen -> cartography
            is LoomScreen -> loom
            is StonecutterScreen -> stonecutter
            else -> false
        }
    }

    private fun isUtilityScreen(screen: AbstractContainerScreen<*>): Boolean {
        return when (screen) {
            is FurnaceScreen -> furnace
            is SmokerScreen -> smoker
            is BlastFurnaceScreen -> blastFurnace
            is BeaconScreen -> beacon
            else -> false
        }
    }

    private fun isChestEnabled(screen: ContainerScreen): Boolean {
        val menu = screen.menu as? ChestMenu ?: return chest

        return when (val container = menu.container) {
            is PlayerEnderChestContainer -> enderChest
            is BarrelBlockEntity -> barrel
            else -> chest
        }
    }

}
