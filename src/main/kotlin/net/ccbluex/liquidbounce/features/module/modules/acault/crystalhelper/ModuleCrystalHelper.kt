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
package net.ccbluex.liquidbounce.features.module.modules.acault.crystalhelper

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.ModuleCrystalAura
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleSurround
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.collection.blockSortedSetOf
import net.ccbluex.liquidbounce.utils.block.placer.BlockPlacer
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * CrystalHelper
 *
 * Boxes the player in with their own blocks and lets the built-in crystal aura work on that box.
 *
 * Both parts are the stock LiquidBounce features - [ModuleSurround] keeps the walls and [ModuleCrystalAura]
 * places and pops the crystals - so the placement uses the same silent hotbar switching and the same
 * server-side rotations as always: the held item keeps sitting in the player's hand and the camera is
 * never turned.
 */
object ModuleCrystalHelper : ClientModule(
    "CrystalHelper",
    ModuleCategories.VANILLA,
    aliases = listOf("SelfCrystal", "CrystalBox")
) {

    private val surround by boolean("Surround", true)
    private val crystalAura by boolean("CrystalAura", true)

    /**
     * Takes over the block list of [ModuleSurround] so the box is built from the blocks picked here.
     */
    private val forceBlocks by boolean("ForceBlocks", true)
    private val blocks by blocks("Blocks", blockSortedSetOf(Blocks.OBSIDIAN))

    /**
     * Extends the floor around the player so the fight does not happen on a one block island.
     */
    private val extend by boolean("Extend", true)
    private val extendRange by int("ExtendRange", 5, 1..10, "blocks")
    private val extendCooldown by int("ExtendCooldown", 2, 1..20, "ticks")

    /**
     * The volume around the player can hold hundreds of blocks - the placer only needs the closest
     * ones per update, the rest follow on the next passes.
     */
    private const val MAX_EXTENSION_TARGETS = 192

    private val extensionPlacer = tree(BlockPlacer(
        "Extend",
        this,
        Priority.IMPORTANT_FOR_USAGE_1,
        { _ -> Slots.Hotbar.findSlot { stack -> blocks.any { it === stack.item } } }
    ))

    private val debug by boolean("Debug", false)

    private var surroundEnabledByUs = false
    private var crystalAuraEnabledByUs = false
    private var previousSurroundBlocks: List<Block>? = null
    private var extendTicks = 0
    private var extensionActive = false

    override fun onDisabled() {
        if (extensionActive) {
            extensionPlacer.disable()
            extensionActive = false
        }

        if (surroundEnabledByUs && ModuleSurround.enabled) {
            ModuleSurround.enabled = false
        }

        if (crystalAuraEnabledByUs && ModuleCrystalAura.enabled) {
            ModuleCrystalAura.enabled = false
        }

        previousSurroundBlocks?.let { restoreSurroundBlocks(it) }

        surroundEnabledByUs = false
        crystalAuraEnabledByUs = false
        previousSurroundBlocks = null
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        syncSurround()
        syncCrystalAura()
        syncExtension()
    }

    private fun syncExtension() {
        if (!extend) {
            if (extensionActive) {
                extensionPlacer.disable()
                extensionActive = false
            }
            return
        }

        extensionActive = true

        if (extendTicks > 0) {
            extendTicks--
            return
        }

        extendTicks = extendCooldown
        extensionPlacer.update(extensionPositions())
    }

    /**
     * Targets in a five block radius around the player in every direction except upwards, so the
     * fight can be moved off the edge of a platform instead of ending on a one block island.
     *
     * A block is a candidate when it can be replaced and touches an existing solid block (the
     * placer needs a face to click anyway). Deeper layers are generated first, so a hanging edge
     * grows downwards over a couple of updates instead of trying to float in mid air.
     */
    private fun extensionPositions(): List<BlockPos> {
        val feet = player.blockPosition()
        val positions = ArrayList<BlockPos>()

        for (dy in -extendRange..-1) {
            collectLayer(positions, feet, dy)

            if (positions.size >= MAX_EXTENSION_TARGETS) {
                break
            }
        }

        return positions
    }

    private fun collectLayer(positions: MutableList<BlockPos>, feet: BlockPos, dy: Int) {
        val layerRadius = floor(sqrt((extendRange * extendRange - dy * dy).toDouble())).toInt()
        if (layerRadius <= 0) return

        val layerRadiusSq = layerRadius * layerRadius

        for (dx in -layerRadius..layerRadius) {
            for (dz in -layerRadius..layerRadius) {
                if (positions.size >= MAX_EXTENSION_TARGETS) return
                if (dx * dx + dz * dz > layerRadiusSq) continue

                val pos = feet.offset(dx, dy, dz)
                if (isExtensionCandidate(pos)) {
                    positions.add(pos)
                }
            }
        }
    }

    private fun isExtensionCandidate(pos: BlockPos): Boolean {
        if (!world.getBlockState(pos).canBeReplaced()) return false

        for (direction in Direction.values()) {
            val neighbour = world.getBlockState(pos.relative(direction))
            if (!neighbour.isAir && !neighbour.canBeReplaced()) return true
        }

        return false
    }

    private fun syncSurround() {
        if (!surround) {
            if (surroundEnabledByUs && ModuleSurround.enabled) {
                ModuleSurround.enabled = false
            }
            surroundEnabledByUs = false
            return
        }

        if (forceBlocks) {
            if (previousSurroundBlocks == null) {
                previousSurroundBlocks = ModuleSurround.blockList.toList()
            }

            if (ModuleSurround.blockList.toList() != blocks.toList()) {
                applySurroundBlocks()
            }
        }

        if (!ModuleSurround.enabled) {
            ModuleSurround.enabled = true
            surroundEnabledByUs = true
            log("surround enabled")
        }
    }

    private fun syncCrystalAura() {
        if (!crystalAura) {
            if (crystalAuraEnabledByUs && ModuleCrystalAura.enabled) {
                ModuleCrystalAura.enabled = false
            }
            crystalAuraEnabledByUs = false
            return
        }

        if (!ModuleCrystalAura.enabled) {
            ModuleCrystalAura.enabled = true
            crystalAuraEnabledByUs = true
            log("crystal aura enabled")
        }
    }

    private fun applySurroundBlocks() {
        ModuleSurround.blockList.clear()
        ModuleSurround.blockList.addAll(blocks)
    }

    private fun restoreSurroundBlocks(previous: List<Block>) {
        ModuleSurround.blockList.clear()
        ModuleSurround.blockList.addAll(previous)
    }

    private fun log(message: String) {
        if (debug) {
            chat("§7[CrystalHelper] §f$message")
        }
    }

}
