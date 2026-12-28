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
package net.ccbluex.liquidbounce.features.module.modules.acault.targethud.style

import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.TargetHudData
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.fitTo
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudArmorDurability
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudArmorRow
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudBar
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudHead
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudText
import net.ccbluex.liquidbounce.features.module.modules.acault.targethud.hudTextWidth
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * Compact target HUD: head on the left, the complete name on top, one health bar and the armour row below.
 */
internal object StyleCompact {

    const val HEIGHT: Float = 36f

    private const val HEAD_X = 3f
    private const val HEAD_Y = 3f
    private const val HEAD_SIZE = 24f
    private const val NAME_X = 33f
    private const val NAME_SIZE = 10.5f
    private const val RIGHT_PADDING = 6f
    private const val MIN_WIDTH = 112f
    private const val MAX_WIDTH = 300f

    private const val ITEM_SIZE = 10f
    private const val ITEM_GAP = 5.5f

    private val HEAD_BORDER = Color4b(240, 72, 72, 200)

    /**
     * Width needed so that the name of the target can be displayed completely.
     */
    fun measure(data: TargetHudData): Float {
        val nameWidth = hudTextWidth(data.name, NAME_SIZE)
        return (NAME_X + nameWidth + RIGHT_PADDING).coerceIn(MIN_WIDTH, MAX_WIDTH)
    }

    fun draw(ctx: GuiGraphicsExtractor, data: TargetHudData, width: Float) {
        ctx.drawRoundedRect(0f, 0f, width, HEIGHT, 6f, data.panelColor, data.panelBottomColor)

        ctx.hudHead(data.skin, HEAD_X, HEAD_Y, HEAD_SIZE, 5.5f, Color4b(22, 24, 30, 225))
        ctx.drawRoundedRect(
            x1 = HEAD_X,
            y1 = HEAD_Y,
            x2 = HEAD_X + HEAD_SIZE,
            y2 = HEAD_Y + HEAD_SIZE,
            radius = 6f,
            fillColor = null,
            fillBottomColor = null,
            outlineColor = HEAD_BORDER,
            outlineWidth = 1.3f,
        )

        val name = data.name.fitTo(width - NAME_X - RIGHT_PADDING, NAME_SIZE)
        ctx.hudText(name, NAME_X, 3f, NAME_SIZE, data.textColor)

        ctx.hudBar(NAME_X, 15f, width - NAME_X - RIGHT_PADDING, 5f, data)

        ctx.hudArmorRow(data, NAME_X, 21.5f, ITEM_SIZE, ITEM_GAP)
        ctx.hudArmorDurability(data, NAME_X, 33f, ITEM_SIZE, ITEM_GAP)
    }

}
