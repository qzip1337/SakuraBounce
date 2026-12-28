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
package net.ccbluex.liquidbounce.features.module.modules.acault.targethud

import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.style.StyleCompact
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import kotlin.math.min

/**
 * Shows a HUD right next to the enemy you are hitting.
 */
object ModuleTargetHud : ClientModule("TargetHud", ModuleCategories.RENDER) {

    private val fonts = modes(this, "Font", 0) {
        arrayOf(
            HudFontMode("SemiBold", "Inter SemiBold", it),
            HudFontMode("Bold", "Inter Bold", it),
            HudFontMode("ExtraBold", "Inter ExtraBold", it),
            HudFontMode("Medium", "Inter Medium", it),
            HudFontMode("Regular", "Inter Regular", it),
        )
    }

    private val scale by float("Scale", 1f, 0.5f..2f, "x")
    private val offsetX by int("OffsetX", 22, -200..400, "px")
    private val offsetY by int("OffsetY", 0, -400..400, "px")
    private val trackTicks by int("TrackTicks", 100, 20..400, "ticks")
    private val backgroundAlpha by int("BackgroundAlpha", 170, 0..255)
    private val smoothHealth by boolean("SmoothHealth", true)
    private val animate by boolean("Animate", true)

    private val armorSlots = arrayOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)

    private val barColor = Color4b(56, 138, 255)
    private val flashBarColor = Color4b(255, 78, 78)

    private var target: LivingEntity? = null
    private var ticksSinceAttack = 0
    private var displayedHealth = 0f
    private var previousHealth = 0f
    private var flash = 0f
    private var animation = 0f

    private val attackHandler = handler<AttackEntityEvent> { event ->
        val attacked = event.entity as? LivingEntity ?: return@handler

        if (attacked === mc.player || attacked.isRemoved) {
            return@handler
        }

        if (attacked !== target) {
            target = attacked
            displayedHealth = attacked.health
            previousHealth = attacked.health
            animation = 0f
        }

        ticksSinceAttack = 0
    }

    private val tickHandler = handler<GameTickEvent> {
        val current = target ?: return@handler

        if (current.isRemoved || mc.player?.level() !== current.level()) {
            clear()
            return@handler
        }

        ticksSinceAttack++
        if (ticksSinceAttack > trackTicks) {
            clear()
            return@handler
        }

        if (current.health < previousHealth - 0.01f) {
            flash = 1f
        }
        previousHealth = current.health

        displayedHealth = if (smoothHealth) {
            displayedHealth + (current.health - displayedHealth) * 0.25f
        } else {
            current.health
        }

        flash *= 0.88f
        animation = min(1f, animation + 0.2f)
    }

    private val renderHandler = handler<OverlayRenderEvent> { event ->
        val current = target ?: return@handler

        if (current.isRemoved) {
            return@handler
        }

        // Use the interpolated position, otherwise the HUD jumps once per tick instead of following smoothly.
        val anchor = WorldToScreen.calculateScreenPos(
            current.getPosition(event.tickDelta).add(0.0, current.bbHeight * 0.6, 0.0),
        ) ?: return@handler

        val context = event.context
        HudFont.mode = fonts.activeMode
        val data = buildData(current)
        val hudScale = if (animate) scale * (0.9f + 0.1f * animation) else scale
        val hudWidthUnscaled = StyleCompact.measure(data)
        val hudWidth = hudWidthUnscaled * hudScale
        val hudHeight = StyleCompact.HEIGHT * hudScale

        val slideIn = if (animate) (1f - animation) * 12f else 0f
        val left = (anchor.x + offsetX + slideIn).coerceIn(2f, context.guiWidth() - hudWidth - 2f)
        val top = (anchor.y + offsetY - hudHeight / 2f).coerceIn(2f, context.guiHeight() - hudHeight - 2f)

        context.pose().withPush {
            translate(left, top)
            scale(hudScale, hudScale)
            StyleCompact.draw(context, data, hudWidthUnscaled)
        }
    }

    private fun buildData(living: LivingEntity): TargetHudData = TargetHudData(
        name = living.displayName,
        health = displayedHealth,
        maxHealth = living.maxHealth,
        absorption = living.absorptionAmount,
        distance = mc.player?.let { living.distanceTo(it) } ?: 0f,
        armor = armorSlots.map { living.getItemBySlot(it) },
        skin = (living as? AbstractClientPlayer)?.skin?.body?.texturePath(),
        backgroundAlpha = backgroundAlpha,
        corner = 8f,
        flash = flash,
        barColor = barColor.interpolateTo(flashBarColor, flash * 0.6f),
    )

    private fun clear() {
        target = null
        ticksSinceAttack = 0
        animation = 0f
        flash = 0f
        displayedHealth = 0f
        previousHealth = 0f
    }

    override fun onDisabled() {
        clear()
    }

}
