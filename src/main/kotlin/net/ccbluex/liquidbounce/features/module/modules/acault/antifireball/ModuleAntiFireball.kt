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
package net.ccbluex.liquidbounce.features.module.modules.acault.antifireball

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawConvexPolygon
import net.ccbluex.liquidbounce.render.engine.font.HorizontalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Punches incoming fireballs out of the air before they can connect.
 *
 * Ported from EDNeko's AntiFireball, but without forced rotations: a fireball is only attacked when the
 * server-side rotation already looks at it, so the hit is always a legal one.
 */
object ModuleAntiFireball : ClientModule(
    "AntiFireball",
    ModuleCategories.COMBAT,
    aliases = listOf("FireballDeflect", "FireballAura")
) {

    private val range by float("Range", 4.5f, 2f..8f, "blocks")
    private val fireballTickCheck by boolean("FireballTickCheck", true)
    private val minFireballTick by int("MinFireballTick", 10, 1..20, "ticks")
    private val swing by enumChoice("Swing", SwingStyle.NORMAL)
    private val indicator by boolean("Indicator", true)
    private val size by float("Size", 0.7f, 0.65f..1.25f)
    private val radius by float("Radius", 50f, 15f..150f)
    private val debug by boolean("Debug", false)

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val fireball = findFireball() ?: return@handler

        if (!isAimedAt(fireball)) {
            return@handler
        }

        if (attackEntity(fireball, swing.mode) && debug) {
            chat("§7[AntiFireball] §fdeflected a fireball")
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!indicator) {
            return@handler
        }

        val context = event.context
        val centerX = context.guiWidth() / 2f
        val centerY = context.guiHeight() / 2f

        world.entitiesForRendering()
            .filterIsInstance<Fireball>()
            .filter { it.isAlive && player.distanceTo(it) <= INDICATOR_DISTANCE }
            .sortedBy { player.distanceToSqr(it) }
            .take(INDICATOR_LIMIT)
            .forEach { drawIndicator(context, it, centerX, centerY) }
    }

    private fun drawIndicator(context: GuiGraphicsExtractor, fireball: Fireball, centerX: Float, centerY: Float) {
        val diffX = fireball.x - player.x
        val diffZ = fireball.z - player.z
        val distance = hypot(diffX, diffZ).toFloat()

        if (distance < 0.5f) {
            return
        }

        val absoluteYaw = -Math.toDegrees(atan2(diffX, diffZ))
        val relative = Math.toRadians(absoluteYaw - player.yRot)
        val dirX = sin(relative).toFloat()
        val dirY = -cos(relative).toFloat()
        val arrowX = centerX + dirX * radius
        val arrowY = centerY + dirY * radius
        val length = ARROW_LENGTH * size
        val width = ARROW_HALF_WIDTH * size
        val color = indicatorColor(distance)

        val points = floatArrayOf(
            arrowX + dirX * length, arrowY + dirY * length,
            arrowX - dirX * 2f + -dirY * width, arrowY - dirY * 2f + dirX * width,
            arrowX - dirX * 2f - -dirY * width, arrowY - dirY * 2f - dirX * width
        )
        context.drawConvexPolygon(arrowX, arrowY, points, 3, color.argb)

        FontManager.FONT_RENDERER.draw(
            context,
            Component.literal(String.format(Locale.ROOT, "%.1fm", distance)),
            arrowX,
            arrowY + length + 1f,
            color,
            scale = 10f * size / FontManager.FONT_RENDERER.height,
            horizontalAnchor = HorizontalAnchor.CENTER
        )
    }

    private fun indicatorColor(distance: Float): Color4b {
        return when {
            distance <= 2.5f -> CLOSE_COLOR
            distance <= 5f -> MID_COLOR
            else -> FAR_COLOR
        }
    }

    private fun findFireball(): Fireball? {
        return world.entitiesForRendering()
            .filterIsInstance<Fireball>()
            .filter { it.isAlive && isOldEnough(it) && player.distanceTo(it) <= range }
            .minByOrNull { player.distanceToSqr(it) }
    }

    private fun isOldEnough(fireball: Fireball): Boolean {
        return !fireballTickCheck || fireball.tickCount >= minFireballTick
    }

    private fun isAimedAt(fireball: Fireball): Boolean {
        return isLookingAtEntity(
            toEntity = fireball,
            range = range.toDouble() + 0.5,
            rotation = RotationManager.serverRotation
        ) != null
    }

    private enum class SwingStyle(override val tag: String) : Tagged {
        NORMAL("Normal"),
        PACKET("Packet"),
        NONE("None");

        val mode: SwingMode
            get() = when (this) {
                NORMAL -> SwingMode.DO_NOT_HIDE
                PACKET -> SwingMode.HIDE_CLIENT
                NONE -> SwingMode.HIDE_BOTH
            }
    }

    private const val INDICATOR_DISTANCE = 32f
    private const val INDICATOR_LIMIT = 8
    private const val ARROW_LENGTH = 9f
    private const val ARROW_HALF_WIDTH = 5f
    private val CLOSE_COLOR = Color4b(255, 82, 82, 235)
    private val MID_COLOR = Color4b(255, 170, 74, 225)
    private val FAR_COLOR = Color4b(92, 210, 255, 210)

}
