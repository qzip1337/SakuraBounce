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
package net.ccbluex.liquidbounce.features.module.modules.acault.autokillaura

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.LivingEntity

/**
 * Turns KillAura on as soon as an enemy walks into range and off again once the fight is over.
 *
 * The module only ever disables KillAura if it was the one that enabled it, so a KillAura the player toggled
 * himself keeps running.
 */
object ModuleAutoKillAura : ClientModule(
    "AutoKillAura",
    ModuleCategories.COMBAT,
    aliases = listOf("AutoKA", "KillAuraTrigger")
) {

    private val range by float("Range", 6f, 1f..16f, "blocks")
    private val turnOff by boolean("TurnOff", true)
    private val holdTicks by int("HoldTicks", 20, 0..100, "ticks")
    private val debug by boolean("Debug", false)

    private var lastSeenTick = -1
    private var weEnabled = false

    override fun onEnabled() {
        lastSeenTick = -1
        weEnabled = false
    }

    override fun onDisabled() {
        if (weEnabled) {
            ModuleKillAura.enabled = false
            weEnabled = false
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val now = player.tickCount
        val target = findTarget()

        if (target != null) {
            lastSeenTick = now

            if (!ModuleKillAura.enabled) {
                ModuleKillAura.enabled = true
                weEnabled = true
                log("${target.name.string} entered range, enabling KillAura")
            }

            return@handler
        }

        if (!turnOff || !weEnabled || !ModuleKillAura.enabled) {
            return@handler
        }

        if (lastSeenTick >= 0 && now - lastSeenTick < holdTicks) {
            return@handler
        }

        ModuleKillAura.enabled = false
        weEnabled = false
        log("no target left, disabling KillAura")
    }

    private fun findTarget(): LivingEntity? {
        var best: LivingEntity? = null
        var bestDistance = Float.MAX_VALUE

        for (entity in world.players()) {
            if (entity === player || !entity.isAlive || entity.isDeadOrDying || entity.isSpectator) {
                continue
            }

            if (FriendManager.isFriend(entity) || ProtectedPlayers.isProtected(entity) ||
                IrcRoster.isMember(entity)
            ) {
                continue
            }

            val distance = player.distanceTo(entity)

            if (distance > range || distance >= bestDistance) {
                continue
            }

            best = entity
            bestDistance = distance
        }

        return best
    }

    private fun log(message: String) {
        if (debug) {
            chat(Component.literal("§7[AutoKillAura] §f$message"))
        }
    }

}
