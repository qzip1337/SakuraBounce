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

package net.ccbluex.liquidbounce.features.module.modules.acault.intavebypass

import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.util.Util
import kotlin.math.hypot
import kotlin.random.Random

/**
 * IntaveInventory
 *
 * `OnMoveCheck` cancels a window click - and closes the inventory - when the player is *pressing a movement key* and
 * has moved more than 0.1 blocks (0.04 while sneaking) during that tick. Both halves matter:
 *
 * - it looks at the key presses the server was told about, and
 * - it measures the distance the server has already acknowledged.
 *
 * So the cheap legal path is to send one tick of "no keys pressed" while the click happens: momentum carries the
 * player along, the movement itself is untouched, but the server sees `keyForward == keyStrafe == 0` and lets the
 * click through. That is a bypass of the check, not a suppression of the action - the click still happens, one tick
 * later, and the player never stops moving.
 *
 * The pacing part avoids the `RegrDelayAnalyzer` / `EqualDelay` pattern: click intervals are drawn from a jittered
 * window instead of being a constant.
 */
object ModuleIntaveInventory : ClientModule(
    "IntaveInventory",
    ModuleCategories.CUSTOM,
    aliases = listOf("IntaveInv", "InventoryBypass")
) {

    private val moveCheck by boolean("MoveCheck", true)
    private val zeroInput by boolean("ZeroInput", true)
    private val speedLimit by float("SpeedLimit", 0.1f, 0.02f..0.2f, "b/t")
    private val sneakLimit by float("SneakLimit", 0.04f, 0.01f..0.1f, "b/t")
    private val clickPacing by boolean("ClickPacing", true)
    private val minDelay by int("MinDelay", 90, 50..200, "ms")
    private val maxDelay by int("MaxDelay", 180, 100..300, "ms")
    private val debug by boolean("Debug", false)

    private var zeroInputRequest = false
    private var zeroedTick = Int.MIN_VALUE
    private var nextActionAt = 0L

    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event ->
        if (!zeroInputRequest) {
            return@handler
        }

        zeroInputRequest = false
        zeroedTick = player.tickCount
        event.directionalInput = DirectionalInput.NONE

        if (debug) {
            chat("§7[IntaveInventory] §fsent one key-less tick")
        }
    }

    /**
     * Called by inventory modules before a window click is sent. Returns `false` when the click has to wait one tick.
     */
    @JvmStatic
    fun prepareClick(): Boolean {
        if (!running) {
            return true
        }

        val now = Util.getMillis()

        if (clickPacing && nextActionAt != 0L && now < nextActionAt) {
            return false
        }

        if (moveCheck && zeroInput) {
            val pressing = keysPressed()
            val speed = hypot(player.deltaMovement.x, player.deltaMovement.z)
            val limit = if (player.isCrouching) sneakLimit else speedLimit

            if (pressing && speed > limit && zeroedTick != player.tickCount - 1) {
                // Ask the next tick to carry no movement keys, then let the click through.
                zeroInputRequest = true
                return false
            }
        }

        if (clickPacing) {
            nextActionAt = now + Random.nextLong(minDelay.toLong(), maxDelay.toLong() + 1L)
        }

        return true
    }

    private fun keysPressed(): Boolean {
        val options = mc.options
        return options.keyUp.isDown || options.keyDown.isDown || options.keyLeft.isDown || options.keyRight.isDown
    }

    override fun onEnabled() {
        nextActionAt = 0L
        zeroInputRequest = false
        zeroedTick = Int.MIN_VALUE
    }

    override fun onDisabled() {
        nextActionAt = 0L
        zeroInputRequest = false
    }

}
