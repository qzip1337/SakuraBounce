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

package net.ccbluex.liquidbounce.features.module.modules.acault.morekb

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.config.utils.percentageChance
import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.kotlin.random
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.LivingEntity

/**
 * Modern take on the classic "more knockback" trick.
 *
 * In 1.21 the extra knockback is decided by the server: if the attacker is sprinting when the hit is processed,
 * [net.minecraft.world.entity.player.Player.attack] calls `causeExtraKnockback`, which both launches the target
 * further and resets the attacker's own sprint. This module makes sure the server sees the sprint flag at the exact
 * moment the attack packet is handled, and restores the sprint afterwards so the following hits keep the bonus.
 */
object ModuleMoreKB : ClientModule(
    "MoreKB",
    ModuleCategories.COMBAT,
    aliases = listOf("MoreKnockback", "WTap")
) {

    enum class Mode(override val tag: String) : Tagged {
        PACKET("Packet"),
        SPRINT_TAP("SprintTap"),
        LEGIT("Legit")
    }

    private val mode by enumChoice("Mode", Mode.PACKET)
    private val chance = percentageChance("Chance", 100f)
    private val delay by int("Delay", 120, 0..500, "ms")
    private val targetHurtTime by intRange("TargetHurtTime", 0..10, 0..10)
    private val ownHurtTime by intRange("OwnHurtTime", 0..10, 0..10)
    private val onlyGround by boolean("OnlyGround", false)
    private val onlyMove by boolean("OnlyMove", true)
    private val ticksUntilBlock by intRange("TicksUntilBlock", 0..2, 0..10)
    private val reSprintTicks by intRange("ReSprintTicks", 1..2, 1..10)
    private val debug by boolean("Debug", false)

    private var lastAttackAt = 0L
    private var resumeInTicks = 0
    private var blockTicks = 0

    private val attackHandler = handler<AttackEntityEvent> { event ->
        val target = event.entity as? LivingEntity ?: return@handler
        if (!canActivate(target)) {
            return@handler
        }

        when (mode) {
            Mode.PACKET -> forceSprint()
            Mode.SPRINT_TAP -> {
                stopSprint()
                resumeInTicks = reSprintTicks.random()
            }

            Mode.LEGIT -> {
                blockTicks = ticksUntilBlock.random()
                resumeInTicks = blockTicks + reSprintTicks.random()
            }
        }

        lastAttackAt = System.currentTimeMillis()
        if (debug) {
            chat("§7[MoreKB] §f${mode.tag} §8(${target.name.string})")
        }
    }

    private val tickHandler = handler<GameTickEvent> {
        if (blockTicks > 0) {
            blockTicks--
        }

        if (resumeInTicks > 0 && --resumeInTicks == 0) {
            forceSprint()
        }
    }

    private val inputHandler = handler<MovementInputEvent> { event ->
        if (blockTicks > 0) {
            event.directionalInput = DirectionalInput.NONE
        }
    }

    private fun canActivate(target: LivingEntity): Boolean {
        if (target.hurtTime !in targetHurtTime || player.hurtTime !in ownHurtTime) {
            return false
        }

        if (!chance.asBoolean || System.currentTimeMillis() - lastAttackAt < delay) {
            return false
        }

        if (onlyGround && !player.onGround()) {
            return false
        }

        return !onlyMove || player.deltaMovement.horizontalDistanceSqr() > MOVE_EPSILON
    }

    private fun forceSprint() {
        if (!player.isSprinting) {
            player.isSprinting = true
        }

        network.send(ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.START_SPRINTING))
    }

    private fun stopSprint() {
        if (player.isSprinting) {
            player.isSprinting = false
        }

        network.send(ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.STOP_SPRINTING))
    }

    override fun onEnabled() {
        resumeInTicks = 0
        blockTicks = 0
    }

    override fun onDisabled() {
        resumeInTicks = 0
        blockTicks = 0
    }

    private const val MOVE_EPSILON = 1.0E-4

}
