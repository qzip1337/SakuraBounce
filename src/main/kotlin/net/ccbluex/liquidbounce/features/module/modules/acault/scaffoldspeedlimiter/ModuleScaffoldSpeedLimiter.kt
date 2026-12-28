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
package net.ccbluex.liquidbounce.features.module.modules.acault.scaffoldspeedlimiter

import java.util.Locale
import kotlin.math.hypot
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ModuleScaffold2
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.entity.player.Player

/**
 * Stops moving while the scaffold speed gets too high and resumes as soon as it dropped again.
 *
 * This is the same idea anti-cheats use against "too fast while bridging": the position delta per tick is
 * sampled continuously, and the moment it exceeds [stopSpeed] the directional input is cleared for as long as
 * it stays above [resumeSpeed]. Optionally a short sneak is inserted every [blocks] placements, which also
 * resets the movement accumulation the server sees.
 */
object ModuleScaffoldSpeedLimiter : ClientModule(
    "ScaffoldSpeedLimiter",
    ModuleCategories.MOVEMENT,
    aliases = listOf("ScaffoldLimiter", "SpeedLimiter")
) {

    private val stopSpeed by float("StopSpeed", 4.0f, 0.1f..20.0f, "b/t")
    private val resumeSpeed by float("ResumeSpeed", 3.0f, 0.0f..20.0f, "b/t")
    private val autoSneak by boolean("AutoSneak", false)
    private val blocks by int("Blocks", 4, 1..64)
    private val sneakTicks by int("SneakTicks", 3, 1..20, "ticks")
    private val notWhileSpace by boolean("NotWhileSpace", false)
    private val requireScaffold by boolean("RequireScaffold", true)
    private val debug by boolean("Debug", false)

    private var limited = false
    private var trackedPlayer: Player? = null
    private var lastTick = -1
    private var lastX = 0.0
    private var lastZ = 0.0
    private var lastBps = 0.0

    private var placedCount = 0
    private var sneakUntilTick = -1
    private val placeKeys = ArrayDeque<String>()

    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event ->
        if (!isActive()) {
            reset("scaffold closed or player unavailable")
            return@handler
        }

        if (notWhileSpace && mc.options.keyJump.isDown()) {
            return@handler
        }

        sampleBps()

        if (limited) {
            if (lastBps <= resumeSpeed) {
                limited = false
                notify("resumed movement (${format(lastBps)} b/t)")
            }
        } else if (lastBps > stopSpeed) {
            limited = true
            notify("stopped movement (${format(lastBps)} b/t)")
        }

        if (autoSneak && player.tickCount < sneakUntilTick) {
            event.sneak = true
        }

        if (limited) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled) {
            return@handler
        }

        val packet = event.packet as? ServerboundUseItemOnPacket ?: return@handler

        if (!autoSneak || !isActive()) {
            return@handler
        }

        val hit = packet.hitResult()
        val pos = hit.blockPos
        val key = "${packet.hand()}:${pos.x},${pos.y},${pos.z}:${hit.direction}:${packet.sequence()}"

        if (placeKeys.contains(key)) {
            return@handler
        }

        placeKeys.addLast(key)

        if (placeKeys.size > MAX_PLACE_KEYS) {
            placeKeys.removeFirst()
        }

        placedCount++

        if (placedCount >= blocks) {
            placedCount = 0
            sneakUntilTick = player.tickCount + sneakTicks
            notify("auto sneak for $sneakTicks ticks")
        }
    }

    override fun onDisabled() {
        reset("module disabled")
        super.onDisabled()
    }

    private fun isActive(): Boolean {
        if (!running) {
            return false
        }

        if (requireScaffold && !ModuleScaffold.running && !ModuleScaffold2.running) {
            return false
        }

        if (mc.gui.screen() != null) {
            return false
        }

        return player.isAlive
    }

    private fun sampleBps() {
        val tick = player.tickCount
        val x = player.x
        val z = player.z

        if (trackedPlayer !== player || lastTick < 0 || tick < lastTick) {
            trackedPlayer = player
            lastTick = tick
            lastX = x
            lastZ = z
            return
        }

        if (tick == lastTick) {
            return
        }

        val dx = x - lastX
        val dz = z - lastZ
        lastBps = hypot(dx, dz) * TICKS_PER_SECOND / (tick - lastTick)
        lastTick = tick
        lastX = x
        lastZ = z
    }

    private fun reset(reason: String) {
        if (limited) {
            notify("released movement ($reason)")
        }

        limited = false
        trackedPlayer = null
        lastTick = -1
        lastBps = 0.0
        placedCount = 0
        sneakUntilTick = -1
        placeKeys.clear()
    }

    private fun format(value: Double): String = String.format(Locale.ROOT, "%.2f", value)

    private fun notify(message: String) {
        if (debug) {
            chat("\u00a77[ScaffoldSpeedLimiter] \u00a7f$message")
        }
    }

}

private const val MAX_PLACE_KEYS = 128
private const val TICKS_PER_SECOND = 20.0
