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
package net.ccbluex.liquidbounce.features.module.modules.acault.autopot

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.entity.fallingPlayer
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.item.getPotionEffects
import net.minecraft.util.Util
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.SplashPotionItem
import java.util.concurrent.ThreadLocalRandom

/**
 * Throws splash potions at the player's own feet when a configured effect is missing or health is low.
 *
 * Ported from EDNeko's AutoPot, but the splash is sent with a silent hotbar switch plus a packet rotation, so the
 * camera is never moved and nothing looks like an inventory exploit.
 */
object ModuleAutoPot : ClientModule(
    "AutoPot",
    ModuleCategories.COMBAT,
    aliases = listOf("AutoPotion", "SplashAura")
) {

    private val health by float("Health", 15f, 1f..20f)
    private val delay by int("Delay", 500, 250..1500, "ms")
    private val healPotion by boolean("HealPotion", true)
    private val regenerationPotion by boolean("RegenPotion", true)
    private val fireResistancePotion by boolean("FireResPotion", true)
    private val strengthPotion by boolean("StrengthPotion", true)
    private val speedPotion by boolean("SpeedPotion", true)
    private val jumpPotion by boolean("JumpPotion", false)
    private val groundDistance by float("GroundDistance", 2f, 0f..5f, "blocks")
    private val debug by boolean("Debug", false)

    private var nextThrow = 0L

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val now = Util.getMillis()

        if (now < nextThrow || !player.isAlive || player.isUsingItem) {
            return@handler
        }

        val slot = findPotionSlot() ?: return@handler

        if (!isSafeToThrow()) {
            return@handler
        }

        throwPotion(slot, now)
    }

    private fun throwPotion(slot: HotbarItemSlot, now: Long) {
        val rotation = Rotation(player.yRot, ThreadLocalRandom.current().nextFloat(MIN_PITCH, MAX_PITCH))

        useHotbarSlotOrOffhand(
            slot,
            yRot = rotation.yRot,
            xRot = rotation.xRot
        )

        nextThrow = now + delay

        if (debug) {
            chat("§7[AutoPot] §fthrew a potion from slot §c${slot.hotbarIndex}")
        }
    }

    private fun findPotionSlot(): HotbarItemSlot? {
        for (index in 0..8) {
            val stack = player.inventory.getItem(index)

            if (stack.isEmpty || stack.item !is SplashPotionItem) {
                continue
            }

            if (wantsEffect(stack)) {
                return HotbarItemSlot(index)
            }
        }

        return null
    }

    private fun wantsEffect(stack: ItemStack): Boolean {
        return stack.getPotionEffects().any { effect ->
            when (effect.effect) {
                MobEffects.INSTANT_HEALTH -> healPotion && player.health <= health
                MobEffects.REGENERATION -> {
                    regenerationPotion && player.health <= health && !player.hasEffect(MobEffects.REGENERATION)
                }
                MobEffects.FIRE_RESISTANCE -> {
                    fireResistancePotion && !player.hasEffect(MobEffects.FIRE_RESISTANCE)
                }
                MobEffects.STRENGTH -> strengthPotion && !player.hasEffect(MobEffects.STRENGTH)
                MobEffects.SPEED -> speedPotion && !player.hasEffect(MobEffects.SPEED)
                MobEffects.JUMP_BOOST -> jumpPotion && !player.hasEffect(MobEffects.JUMP_BOOST)
                else -> false
            }
        }
    }

    /**
     * Refuses to throw while standing over a drop, because the potion would shatter far below the player.
     */
    private fun isSafeToThrow(): Boolean {
        val collision = player.fallingPlayer().findCollision(20)?.pos ?: return false

        return player.y - collision.y - 1.0 <= groundDistance
    }

    override fun onDisabled() {
        nextThrow = 0L
    }

    private const val MIN_PITCH = 85f
    private const val MAX_PITCH = 90f

}
