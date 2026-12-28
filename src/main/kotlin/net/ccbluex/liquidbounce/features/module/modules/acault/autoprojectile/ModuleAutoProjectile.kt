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
package net.ccbluex.liquidbounce.features.module.modules.acault.autoprojectile

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.interaction
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.minecraft.util.Util
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.Items

/**
 * Throws snowballs and eggs at the enemy we are already aiming at.
 *
 * Ported from EDNeko's AutoProjectile. It only throws when the current server rotation actually faces the
 * target, so it never looks like a silent aim or an inventory exploit.
 */
object ModuleAutoProjectile : ClientModule(
    "AutoProjectile",
    ModuleCategories.COMBAT,
    aliases = listOf("Snowballer", "EggThrower")
) {

    private val range by float("Range", 6f, 2f..12f, "blocks")
    private val throwDelay by intRange("ThrowDelay", 1000..1500, 50..2000, "ms")
    private val switchBackDelay by int("SwitchBackDelay", 500, 50..2000, "ms")
    private val onlyFacing by boolean("OnlyFacing", true)
    private val debug by boolean("Debug", false)

    private var nextThrow = 0L

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val now = Util.getMillis()

        if (now < nextThrow || !hasTargetInSight()) {
            return@handler
        }

        val slot = findProjectileSlot() ?: return@handler

        SilentHotbar.selectSlotSilently(this, slot, holdTicks())
        interaction.useItem(player, InteractionHand.MAIN_HAND)
        nextThrow = now + throwDelay.random()

        if (debug) {
            chat("§7[AutoProjectile] §fthrew from slot §c$slot")
        }
    }

    private fun holdTicks(): Int = (switchBackDelay / TICK_MILLIS).coerceIn(1, MAX_HOLD_TICKS)

    private fun hasTargetInSight(): Boolean {
        if (!onlyFacing) {
            return true
        }

        val target = selectTarget() ?: return false

        return isLookingAtEntity(
            toEntity = target,
            range = range.toDouble() + 0.5,
            rotation = RotationManager.serverRotation
        ) != null
    }

    private fun selectTarget(): Entity? {
        val auraTarget = if (ModuleKillAura.running) ModuleKillAura.targetTracker.target else null

        if (auraTarget != null && isReachable(auraTarget)) {
            return auraTarget
        }

        return world.players()
            .asSequence()
            .filter { it !== player && isReachable(it) }
            .minByOrNull { player.distanceToSqr(it) }
    }

    private fun isReachable(entity: Entity): Boolean {
        if (!entity.isAlive || entity.isSpectator || player.distanceTo(entity) > range) {
            return false
        }

        return !FriendManager.isFriend(entity) && !ProtectedPlayers.isProtected(entity) && !IrcRoster.isMember(entity)
    }

    private fun findProjectileSlot(): Int? {
        return (0..8).firstOrNull {
            val item = player.inventory.getItem(it).item
            item === Items.SNOWBALL || item === Items.EGG
        }
    }

    private const val TICK_MILLIS = 50
    private const val MAX_HOLD_TICKS = 40

}
