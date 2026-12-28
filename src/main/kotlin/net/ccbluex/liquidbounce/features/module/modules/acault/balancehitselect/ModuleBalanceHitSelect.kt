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
package net.ccbluex.liquidbounce.features.module.modules.acault.balancehitselect

import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Module BalanceHitSelect
 *
 * Blinks every outgoing packet while the enemy is inside of the start reach and releases
 * the queue when the enemy gets close enough to be hit (or after a timeout), which makes
 * the position of the player jump right before the hit lands.
 */
@Suppress("MagicNumber")
object ModuleBalanceHitSelect : ClientModule(
    "BalanceHitSelect",
    ModuleCategories.COMBAT,
    aliases = listOf("HitSelect", "BHS"),
) {

    private val startReach by float("StartReach", 4.0f, 0.5f..10.0f, "blocks")
    private val attackReach by float("AttackReach", 3.0f, 1.0f..6.0f, "blocks")
    private val fovCheck by boolean("FovCheck", true)
    private val distanceCheck by boolean("DistanceCheck", true)
    private val timeout by int("Timeout", 750, 100..3000, "ms")
    private val debug by boolean("Debug", false)

    private val cachedPackets = ArrayDeque<Packet<*>>()
    private var caching = false
    private var releasing = false
    private var lastEnterTime = 0L

    override fun onDisabled() {
        release("disabled")
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        if (releasing || !caching || event.isCancelled || event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        cachedPackets.addLast(event.packet)
        event.cancelEvent()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!player.isAlive) {
            release("dead")
            return@handler
        }

        val target = findClosestPlayer()
        if (target == null) {
            release("no target")
            return@handler
        }

        val distance = player.distanceTo(target)
        val shouldCache = distance < startReach &&
            (!fovCheck || isInFov(target)) &&
            (!distanceCheck || distance >= attackReach)

        if (shouldCache) {
            if (!caching) {
                begin()
            }
        } else if (caching) {
            release(reasonFor(distance, target))
        }

        if (caching && System.currentTimeMillis() - lastEnterTime >= timeout) {
            release("timeout")
        }
    }

    @Suppress("unused")
    private val attackHandler = handler<AttackEntityEvent> {
        release("attack")
    }

    private fun begin() {
        caching = true
        lastEnterTime = System.currentTimeMillis()
        debugMessage("Cache | distance entries")
    }

    private fun reasonFor(distance: Float, target: LivingEntity): String = when {
        distanceCheck && distance < attackReach -> "too close"
        distance >= startReach -> "too far"
        fovCheck && !isInFov(target) -> "out of fov"
        else -> "condition not met"
    }

    private fun release(reason: String) {
        if (!caching) {
            flush()
            return
        }

        caching = false
        debugMessage("Release | $reason | ${cachedPackets.size} packet(s)")
        flush()
    }

    private fun flush() {
        if (cachedPackets.isEmpty()) {
            return
        }

        releasing = true
        try {
            while (cachedPackets.isNotEmpty()) {
                network.send(cachedPackets.removeFirst())
            }
        } finally {
            releasing = false
        }
    }

    private fun findClosestPlayer(): LivingEntity? {
        var closest: LivingEntity? = null
        var closestDistance = Float.MAX_VALUE

        for (entity in world.players()) {
            if (entity === player || !entity.isAlive || FriendManager.isFriend(entity)) {
                continue
            }

            val distance = player.distanceTo(entity)
            if (distance < closestDistance) {
                closestDistance = distance
                closest = entity
            }
        }

        return closest
    }

    private fun isInFov(target: LivingEntity): Boolean {
        val diffX = target.x - player.x
        val diffZ = target.z - player.z
        val angle = Math.toDegrees(atan2(diffZ, diffX)) - player.yRot.toDouble() - 90.0
        return abs(Mth.wrapDegrees(angle)) <= 90.0
    }

    private fun debugMessage(message: String) {
        if (debug) {
            chat(Component.literal("[BHS] $message"))
        }
    }
}
