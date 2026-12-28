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
package net.ccbluex.liquidbounce.features.module.modules.acault.tntwarning

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.item.PrimedTnt

/**
 * Shows a red vignette when a primed TNT is close to the player.
 */
object ModuleTNTWarning : ClientModule("TNTWarning", ModuleCategories.RENDER) {

    private val range by float("Range", 8f, 1f..16f, "blocks")
    private val thickness by int("Thickness", 24, 8..80, "px")
    private val alpha by int("Alpha", 140, 20..255)

    private var nearestTNT: PrimedTnt? = null

    override fun onDisabled() {
        nearestTNT = null
        super.onDisabled()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val level = player.level() as? ClientLevel ?: return@handler
        val maxDistanceSquared = (range * range).toDouble()

        var nearest: PrimedTnt? = null
        var nearestDistanceSquared = maxDistanceSquared

        for (entity in level.entitiesForRendering()) {
            if (entity !is PrimedTnt || entity.fuse <= 0) {
                continue
            }

            val distanceSquared = entity.distanceToSqr(player)
            if (distanceSquared <= nearestDistanceSquared) {
                nearest = entity
                nearestDistanceSquared = distanceSquared
            }
        }

        nearestTNT = nearest
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        val tnt = nearestTNT ?: return@handler

        if (!tnt.isAlive || tnt.fuse <= 0) {
            return@handler
        }

        val width = event.context.guiWidth().toFloat()
        val height = event.context.guiHeight().toFloat()

        val danger = (1.0 - tnt.distanceToSqr(player) / (range * range).toDouble()).coerceIn(0.0, 1.0).toFloat()
        val bands = 4

        for (index in 0 until bands) {
            val factor = 1.0f - index.toFloat() / bands
            val bandThickness = thickness.toFloat() * factor / bands
            val brightness = (alpha * danger * factor).toInt().coerceIn(1, 255)

            val color = Color4b(255, 32, 32, brightness).argb

            val offsetTop = thickness.toFloat() * index / bands
            val offsetBottom = height - thickness.toFloat() * index / bands - bandThickness
            val offsetLeft = thickness.toFloat() * index / bands
            val offsetRight = width - thickness.toFloat() * index / bands - bandThickness

            // Top and bottom
            drawBand(event.context, color, 0f, offsetTop, width, offsetTop + bandThickness)
            drawBand(event.context, color, 0f, offsetBottom, width, offsetBottom + bandThickness)

            // Left and right
            drawBand(event.context, color, offsetLeft, 0f, offsetLeft + bandThickness, height)
            drawBand(event.context, color, offsetRight, 0f, offsetRight + bandThickness, height)
        }
    }

    private fun drawBand(
        context: GuiGraphicsExtractor,
        color: Int,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float
    ) {
        context.fill(
            x1.toInt(),
            y1.toInt(),
            x2.toInt(),
            y2.toInt(),
            color
        )
    }

}
