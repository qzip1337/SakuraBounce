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
package net.ccbluex.liquidbounce.features.module.modules.acault.invmanager

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.SprintEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.event.tickHandler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.intavebypass.ModuleIntaveInventory
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ModuleScaffold2
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.InventoryManager
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.item.attackDamage
import net.ccbluex.liquidbounce.utils.item.getDestroySpeedWithEnchantment
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.tags.ItemTags
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.BowItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.FishingRodItem
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.PotionItem
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.block.Blocks
import kotlin.random.Random

/**
 * Nilore-style inventory manager.
 *
 * Keeps a fixed hotbar layout (sword slot, block slot, ...), throws excess items and never freezes the player
 * while doing it: the clicks are sent straight to the player inventory without opening a screen, so walking,
 * jumping and fighting keep working.
 */
@Suppress("TooManyFunctions")
object ModuleInvManager : ClientModule(
    "InvManager",
    ModuleCategories.PLAYER,
    aliases = listOf("InventoryManager", "HotbarManager", "InvSort"),
) {

    private val moveStyle by enumChoice("MoveStyle", MoveStyle.KEEP_MOVING)
    private val onlyInInventory by boolean("OnlyInInventory", false)
    private val silent by boolean("Silent", true)
    private val actionDelay by int("ActionDelay", 180, 0..500, "ms")
    private val dropDelay by int("DropDelay", 70, 0..500, "ms")
    private val fastThrow by boolean("FastThrow", false)
    private val openDelay by int("OpenDelay", 2, 0..10, "ticks")
    private val pauseOnKillAura by boolean("PauseOnKillAura", true)
    private val suppressSprint by boolean("SuppressSprint", true)
    private val keepTnt by boolean("KeepTnt", true)
    private val throwJunk by boolean("ThrowJunk", true)
    private val onlyWhenFull by boolean("OnlyWhenFull", false)
    private val debug by boolean("Debug", false)

    init {
        tree(HotbarLayout)
        tree(ItemLimits)
    }

    private var nextActionAt = 0L
    private var inventoryOpenedAt = 0L
    private var haltUntilTick = 0
    private var sprintSuppressUntil = 0L

    private val tickHandler = tickHandler {
        if (!inGame) {
            return@tickHandler
        }
        val now = System.currentTimeMillis()
        if (now < nextActionAt || !canAct(now)) {
            return@tickHandler
        }
        val delay = act()
        if (delay > 0) {
            nextActionAt = now + delay
            sprintSuppressUntil = now + SPRINT_SUPPRESS_MILLIS
        }
    }

    private val sprintHandler = handler<SprintEvent>(priority = EventPriorityConvention.MODEL_STATE) {
        if (suppressSprint && System.currentTimeMillis() < sprintSuppressUntil) {
            it.sprint = false
        }
    }

    private val haltHandler = handler<MovementInputEvent> {
        if (moveStyle == MoveStyle.STOP && player.tickCount <= haltUntilTick) {
            it.directionalInput = DirectionalInput.NONE
            it.jump = false
        }
    }

    override fun onDisabled() {
        nextActionAt = 0L
        sprintSuppressUntil = 0L
        haltUntilTick = 0
        InventoryManager.performInventoryActionsOffscreen = false
    }

    private fun canAct(now: Long): Boolean {
        val screen = mc.gui.screen()

        if (screen is InventoryScreen) {
            if (inventoryOpenedAt == 0L) inventoryOpenedAt = now
        } else {
            inventoryOpenedAt = 0L
        }

        val externalContainer = screen is AbstractContainerScreen<*> && screen !is InventoryScreen
        val waitingForInventory = onlyInInventory &&
            (screen !is InventoryScreen || now - inventoryOpenedAt < openDelay * 50L)
        val mustOpenInventory = !silent && screen !is InventoryScreen
        val busy = !player.containerMenu.carried.isEmpty ||
            (pauseOnKillAura && ModuleKillAura.targetTracker.target != null) ||
            ModuleScaffold.enabled ||
            ModuleScaffold2.enabled

        if (externalContainer || waitingForInventory || mustOpenInventory || busy) {
            return false
        }

        InventoryManager.performInventoryActionsOffscreen = silent
        return InventoryManager.canClickPlayerInventory
    }

    /**
     * Performs at most one action and returns how long to wait before the next one.
     */
    private fun act(): Long {
        if (pinLayout()) {
            if (moveStyle == MoveStyle.STOP) {
                haltUntilTick = player.tickCount + HALT_TICKS
            }
            return jittered(actionDelay.toLong())
        }
        if (throwExcess()) {
            return if (fastThrow) 0L else jittered(dropDelay.toLong())
        }
        if (throwJunk && throwJunkItem()) {
            return if (fastThrow) 0L else jittered(dropDelay.toLong())
        }
        return 0L
    }

    private fun pinLayout(): Boolean {
        if (!HotbarLayout.enabled) {
            return false
        }
        return pin(HotbarLayout.gappleSlot, PinType.GAPPLE) ||
            pin(HotbarLayout.blockSlot, PinType.BLOCK) ||
            pin(HotbarLayout.swordSlot, PinType.SWORD) ||
            pin(HotbarLayout.pickaxeSlot, PinType.PICKAXE) ||
            pin(HotbarLayout.bowSlot, PinType.BOW) ||
            pin(HotbarLayout.axeSlot, PinType.AXE) ||
            pin(HotbarLayout.projectileSlot, PinType.PROJECTILE) ||
            pin(HotbarLayout.pearlSlot, PinType.PEARL) ||
            pin(HotbarLayout.waterSlot, PinType.WATER)
    }

    private fun pin(configuredSlot: Int, type: PinType): Boolean {
        if (configuredSlot <= 0) {
            return false
        }
        val target = HotbarItemSlot(configuredSlot - 1)
        val best = bestSlotFor(type) ?: return false
        if (best === target) {
            return false
        }
        val bestScore = type.score(best.itemStack)
        if (bestScore <= type.score(target.itemStack)) {
            return false
        }
        return sendClick(InventoryAction.Click.performSwap(screen = null, from = best, to = target))
    }

    private fun bestSlotFor(type: PinType): ItemSlot? = Slots.HotbarAndInventory
        .filter { !it.itemStack.isEmpty && type.matches(it.itemStack) }
        .maxByOrNull { type.score(it.itemStack) }

    private fun throwExcess(): Boolean {
        if (!ItemLimits.enabled) {
            return false
        }
        return throwBeyond(ItemLimits.maxBlocks, PinType.BLOCK) ||
            throwBeyond(ItemLimits.maxFood, PinType.FOOD) ||
            throwBeyond(ItemLimits.maxRods, PinType.ROD) ||
            throwBeyond(ItemLimits.maxProjectiles, PinType.PROJECTILE) ||
            throwBeyond(ItemLimits.maxArrows, PinType.ARROW)
    }

    /**
     * Throws the worst stack of [type] until the inventory holds at most [cap] of them.
     */
    private fun throwBeyond(cap: Int, type: PinType): Boolean {
        val matching = Slots.HotbarAndInventory.filter {
            !it.itemStack.isEmpty && type.matches(it.itemStack) && !isPinned(it)
        }
        val total = matching.sumOf { it.itemStack.count }
        if (total <= cap) {
            return false
        }
        val victim = matching.minByOrNull { type.score(it.itemStack) } ?: return false
        log("excess $type: $total > $cap, throwing ${victim.itemStack.hoverName.string}")
        return sendClick(InventoryAction.Click.performThrow(screen = null, slot = victim))
    }

    private fun throwJunkItem(): Boolean {
        if (onlyWhenFull && Slots.HotbarAndInventory.count { it.itemStack.isEmpty } > 0) {
            return false
        }
        val victim = Slots.HotbarAndInventory.firstOrNull {
            !it.itemStack.isEmpty && !isPinned(it) && !isUseful(it.itemStack)
        } ?: return false
        log("throwing junk ${victim.itemStack.hoverName.string}")
        return sendClick(InventoryAction.Click.performThrow(screen = null, slot = victim))
    }

    private fun isPinned(slot: ItemSlot): Boolean {
        if (slot !is HotbarItemSlot || slot.isOffHand) {
            return false
        }
        val index = slot.hotbarIndex ?: return false
        return index + 1 in HotbarLayout.configuredSlots
    }

    private fun isUseful(stack: ItemStack): Boolean = when {
        stack.`is`(ItemTags.SWORDS) || stack.`is`(ItemTags.AXES) || stack.`is`(ItemTags.PICKAXES) -> true
        stack.item is BowItem || stack.item is CrossbowItem -> true
        stack.item is FishingRodItem || stack.item is PotionItem -> true
        stack.item is BlockItem -> stack.item !== Items.TNT || keepTnt
        stack.`is`(ItemTags.ARROWS) -> true
        stack.get(DataComponents.FOOD) != null -> true
        stack.get(DataComponents.EQUIPPABLE) != null -> true
        stack.item === Items.SHIELD || stack.item === Items.TOTEM_OF_UNDYING -> true
        stack.item === Items.FLINT_AND_STEEL || stack.item === Items.EXPERIENCE_BOTTLE -> true
        stack.item === Items.ENDER_PEARL || stack.item === Items.WATER_BUCKET -> true
        stack.item === Items.LAVA_BUCKET || stack.item === Items.ENDER_EYE -> true
        stack.item === Items.COBWEB -> true
        else -> false
    }

    private fun sendClick(action: InventoryAction): Boolean {
        if (!InventoryManager.canClickPlayerInventory) {
            log("cannot click player inventory (server controlled or pending)")
            return false
        }
        if (!ModuleIntaveInventory.prepareClick()) {
            return false
        }
        val performed = action.performAction()
        if (debug && performed) {
            log(action.toString())
        }
        return performed
    }

    private fun log(message: String) {
        if (debug) {
            chat(Component.literal("§7[InvManager] §f$message"))
        }
    }

    private fun jittered(base: Long): Long {
        if (base <= 0) {
            return 0
        }
        return (base + Random.nextInt(-JITTER_MILLIS, JITTER_MILLIS + 1)).coerceAtLeast(0)
    }

    private enum class MoveStyle(override val tag: String) : Tagged {
        KEEP_MOVING("KeepMoving"),
        STOP("Stop"),
    }

    /**
     * Which stack a hotbar slot should hold.
     */
    enum class PinType {
        SWORD, AXE, PICKAXE, BOW, BLOCK, GAPPLE, PEARL, WATER, PROJECTILE, FOOD, ROD, ARROW;

        fun matches(stack: ItemStack): Boolean = when (this) {
            SWORD -> stack.`is`(ItemTags.SWORDS)
            AXE -> stack.`is`(ItemTags.AXES)
            PICKAXE -> stack.`is`(ItemTags.PICKAXES)
            BOW -> stack.item is BowItem || stack.item is CrossbowItem
            BLOCK -> stack.item is BlockItem && stack.item !== Items.TNT
            GAPPLE -> stack.item === Items.GOLDEN_APPLE || stack.item === Items.ENCHANTED_GOLDEN_APPLE
            PEARL -> stack.item === Items.ENDER_PEARL
            WATER -> stack.item === Items.WATER_BUCKET
            PROJECTILE -> stack.item === Items.EGG || stack.item === Items.SNOWBALL
            FOOD -> stack.get(DataComponents.FOOD) != null
            ROD -> stack.item is FishingRodItem
            ARROW -> stack.`is`(ItemTags.ARROWS)
        }

        fun score(stack: ItemStack): Double = when {
            stack.isEmpty -> 0.0
            this == SWORD || this == AXE -> stack.attackDamage + stack.getEnchantment(Enchantments.SHARPNESS) * 1.25
            this == PICKAXE -> stack.getDestroySpeedWithEnchantment(Blocks.STONE.defaultBlockState())
                .toDouble() * 10.0 + stack.getEnchantment(Enchantments.EFFICIENCY)
            this == BOW -> stack.getEnchantment(Enchantments.POWER) +
                stack.getEnchantment(Enchantments.PUNCH) * 0.5 +
                stack.getEnchantment(Enchantments.MULTISHOT) * 2.0 +
                (if (stack.item is CrossbowItem) 1.0 else 0.0)
            this == GAPPLE ->
                stack.count.toDouble() + (if (stack.item === Items.ENCHANTED_GOLDEN_APPLE) 1000.0 else 0.0)
            else -> stack.count.toDouble()
        }
    }

    object HotbarLayout : ToggleableValueGroup(this, "HotbarLayout", true) {
        val swordSlot by int("SwordSlot", 1, 0..9, "slot")
        val blockSlot by int("BlockSlot", 2, 0..9, "slot")
        val axeSlot by int("AxeSlot", 0, 0..9, "slot")
        val pickaxeSlot by int("PickaxeSlot", 0, 0..9, "slot")
        val bowSlot by int("BowSlot", 0, 0..9, "slot")
        val pearlSlot by int("PearlSlot", 0, 0..9, "slot")
        val gappleSlot by int("GappleSlot", 0, 0..9, "slot")
        val waterSlot by int("WaterSlot", 0, 0..9, "slot")
        val projectileSlot by int("ProjectileSlot", 0, 0..9, "slot")

        val configuredSlots: Set<Int>
            get() = setOf(swordSlot, blockSlot, axeSlot, pickaxeSlot, bowSlot, pearlSlot, gappleSlot, waterSlot,
                projectileSlot).filter { it > 0 }.toSet()
    }

    object ItemLimits : ToggleableValueGroup(this, "Limits", true) {
        val maxBlocks by int("MaxBlocks", 256, 0..512, "items")
        val maxFood by int("MaxFood", 128, 0..256, "items")
        val maxRods by int("MaxRods", 1, 0..16, "items")
        val maxProjectiles by int("MaxProjectiles", 64, 0..256, "items")
        val maxArrows by int("MaxArrows", 256, 0..512, "items")
    }

    private const val SPRINT_SUPPRESS_MILLIS = 400L
    private const val HALT_TICKS = 2
    private const val JITTER_MILLIS = 20
}
