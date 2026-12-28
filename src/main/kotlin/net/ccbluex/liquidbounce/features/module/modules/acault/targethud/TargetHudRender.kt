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

import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.font.HorizontalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Cuts the text down to [maxWidth] pixels, appending an ellipsis when something had to be removed.
 */
internal fun Component.fitTo(maxWidth: Float, pixels: Float): Component {
    if (hudTextWidth(this, pixels) <= maxWidth) {
        return this
    }

    val plain = this.string
    var end = plain.length

    while (end > 0) {
        val candidate = plain.substring(0, end).trimEnd() + "\u2026"
        if (hudTextWidth(Component.literal(candidate), pixels) <= maxWidth) {
            return Component.literal(candidate)
        }
        end--
    }

    return Component.literal("\u2026")
}

private val hudFont
    get() = HudFont.renderer

/**
 * Draws [text] with the client's own font renderer, sized to [pixels] GUI pixels.
 */
@Suppress("LongParameterList")
internal fun GuiGraphicsExtractor.hudText(
    text: Component,
    x: Float,
    y: Float,
    pixels: Float,
    color: Color4b,
    anchor: HorizontalAnchor? = null,
) {
    val renderer = hudFont
    val scale = pixels / renderer.height

    renderer.draw(this, text, x, y, color, true, scale, anchor)
}

internal fun hudTextWidth(text: Component, pixels: Float): Float {
    val renderer = hudFont
    return renderer.getStringWidth(text, pixels / renderer.height)
}

internal fun GuiGraphicsExtractor.hudBar(x: Float, y: Float, w: Float, h: Float, data: TargetHudData) {
    if (w <= 0f || h <= 0f) {
        return
    }

    drawRoundedRect(x, y, x + w, y + h, h / 2f, data.trackColor)

    val healthWidth = w * data.healthFraction
    if (healthWidth > h * 0.5f) {
        drawRoundedRect(x, y, x + healthWidth.coerceAtLeast(h), y + h, h / 2f, data.barColor)
    }

    val absorptionWidth = w * data.absorptionFraction
    if (absorptionWidth > h * 0.5f) {
        drawRoundedRect(x, y, x + absorptionWidth.coerceAtLeast(h), y + h, h / 2f, TargetHudData.HEART_COLOR)
    }
}

private val HEART_SHAPE = arrayOf(
    "0110110",
    "1111111",
    "1111111",
    "0111110",
    "0011100",
    "0001000",
)

internal fun GuiGraphicsExtractor.hudHeart(x: Float, y: Float, size: Float, color: Color4b) {
    val unit = size / 7f
    val argb = color.argb

    HEART_SHAPE.forEachIndexed { row, pattern ->
        var column = 0
        while (column < pattern.length) {
            if (pattern[column] == '0') {
                column++
                continue
            }

            val start = column
            while (column < pattern.length && pattern[column] == '1') {
                column++
            }

            fill(
                (x + start * unit).roundToInt(),
                (y + row * unit).roundToInt(),
                (x + column * unit).roundToInt(),
                (y + (row + 1) * unit).roundToInt(),
                argb,
            )
        }
    }
}

internal fun GuiGraphicsExtractor.hudHead(
    skin: Identifier?,
    x: Float,
    y: Float,
    size: Float,
    corner: Float,
    background: Color4b,
) {
    drawRoundedRect(x, y, x + size, y + size, corner, background)

    if (skin != null) {
        val block = size / 8f
        pose().withPush {
            translate(x, y)
            scale(block, block)
            blit(RenderPipelines.GUI_TEXTURED, skin, 0, 0, 8f, 8f, 8, 8, 64, 64)
            blit(RenderPipelines.GUI_TEXTURED, skin, 0, 0, 40f, 8f, 8, 8, 64, 64)
        }

        // The face texture is a square, so the corners have to be painted over with the chip
        // background again, otherwise the skin sticks out of the rounded frame.
        hudRoundCorners(x, y, size, corner, background)
    }

    drawRoundedRect(
        x1 = x,
        y1 = y,
        x2 = x + size,
        y2 = y + size,
        radius = corner,
        fillColor = null,
        fillBottomColor = null,
        outlineColor = Color4b(255, 255, 255, 70),
        outlineWidth = 1f,
    )
}

/**
 * Fills the area between a rounded corner and the square corner with [color].
 */
private fun GuiGraphicsExtractor.hudRoundCorners(
    x: Float,
    y: Float,
    size: Float,
    corner: Float,
    color: Color4b,
) {
    val steps = corner.toInt().coerceAtLeast(1)

    for (index in 0 until steps) {
        val distance = corner - (index + 0.5f)

        if (distance <= 0f) {
            continue
        }

        val inset = corner - sqrt((corner * corner - distance * distance).coerceAtLeast(0f))

        if (inset <= 0.01f) {
            continue
        }

        val top = y + index

        drawQuad(x, top, x + inset, top + 1f, color, null)
        drawQuad(x + size - inset, top, x + size, top + 1f, color, null)

        val bottom = y + size - 1f - index

        drawQuad(x, bottom, x + inset, bottom + 1f, color, null)
        drawQuad(x + size - inset, bottom, x + size, bottom + 1f, color, null)
    }
}

internal fun GuiGraphicsExtractor.hudArmorRow(
    data: TargetHudData,
    x: Float,
    y: Float,
    itemSize: Float,
    gap: Float,
) {
    data.armor.forEachIndexed { index, stack ->
        val itemX = x + index * (itemSize + gap)
        drawItemSlot(stack, itemX, itemY = y, itemSize)
    }
}

internal fun GuiGraphicsExtractor.hudArmorDurability(
    data: TargetHudData,
    x: Float,
    y: Float,
    itemSize: Float,
    gap: Float,
) {
    data.armor.forEachIndexed { index, stack ->
        val fraction = durabilityFraction(stack)
        val itemX = x + index * (itemSize + gap)

        drawRoundedRect(itemX, y, itemX + itemSize, y + 2f, 1f, Color4b(255, 255, 255, 34))

        if (fraction > 0f) {
            val color = when {
                fraction >= 0.5f -> Color4b(64, 132, 255)
                fraction >= 0.25f -> Color4b(255, 196, 74)
                else -> Color4b(255, 84, 84)
            }
            drawRoundedRect(itemX, y, itemX + (itemSize * fraction).coerceAtLeast(1f), y + 2f, 1f, color)
        }
    }
}

internal fun durabilityFraction(stack: ItemStack): Float {
    if (stack.isEmpty || !stack.isDamageableItem || stack.maxDamage <= 0) {
        return 0f
    }

    return ((stack.maxDamage - stack.damageValue).toFloat() / stack.maxDamage).coerceIn(0f, 1f)
}

private fun GuiGraphicsExtractor.drawItemSlot(stack: ItemStack, itemX: Float, itemY: Float, itemSize: Float) {
    if (stack.isEmpty) {
        drawRoundedRect(itemX, itemY, itemX + itemSize, itemY + itemSize, 2f, TargetHudData.EMPTY_SLOT_COLOR)
        return
    }

    pose().withPush {
        translate(itemX, itemY)
        scale(itemSize / 16f, itemSize / 16f)
        item(stack, 0, 0)
    }
}
