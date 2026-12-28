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
package net.ccbluex.liquidbounce.features.module.modules.acault.notifications2

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.font.FontRenderer
import net.ccbluex.liquidbounce.render.engine.font.HorizontalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.util.Util

/**
 * OneConfig-style notification cards, drawn by the game instead of the web HUD.
 *
 * The metrics of the original (OneConfig / Southside) card are 314 wide, 8 radius, a 32 icon,
 * a 16 semibold title and a 12 regular wrapping message, stacked with 16 between cards and sliding
 * in from the right edge over 250ms with an ease-in-out-quad curve.
 */
object ModuleNotifications2 : ClientModule(
    "Notifications2.0", ModuleCategories.CUSTOM,
    aliases = listOf("Notifications2", "OneConfigNotifications")
) {

    private val scale by float("Scale", 1.0f, 0.5f..2.0f, "x")
    private val duration by int("Duration", 50, 10..300, "ticks")
    private val maxVisible by int("MaxVisible", 5, 1..10)
    private val position by enumChoice("Position", CardPosition.BOTTOM_RIGHT)

    private var nextId = 0
    private val cards = ArrayList<Card>()

    @Suppress("unused")
    private val notificationHandler = handler<NotificationEvent> { event ->
        cards.add(0, Card(nextId++, event.title, event.message, event.severity, Util.getMillis()))

        if (cards.size > maxVisible) {
            cards.subList(maxVisible, cards.size).clear()
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        val context = event.context
        val s = scale
        val renderer = FontManager.FONT_RENDERER
        val lifetime = duration * 50L
        val now = Util.getMillis()

        cards.removeIf { now - it.created > lifetime + EXIT_TIME_MS }

        if (cards.isEmpty()) {
            return@handler
        }

        val cardWidth = CARD_WIDTH * s
        val titleScale = TITLE_PX * s / renderer.height
        val messageScale = MESSAGE_PX * s / renderer.height

        var stack = 16f * s

        for (card in cards) {
            val lines = wrap(card.message, renderer, (cardWidth - 80f * s), messageScale)
            val height = cardHeight(lines.size, s)

            val y = when (position) {
                CardPosition.BOTTOM_RIGHT, CardPosition.BOTTOM_LEFT -> context.guiHeight() - stack - height
                CardPosition.TOP_RIGHT, CardPosition.TOP_LEFT -> stack
            }

            val slide = slideOffset(card, now, lifetime, s)
            val baseX = if (position == CardPosition.BOTTOM_LEFT || position == CardPosition.TOP_LEFT) {
                16f * s
            } else {
                context.guiWidth() - 16f * s - cardWidth
            }
            val x = baseX + slide

            drawCard(context, card, x, y, cardWidth, height, s, titleScale, messageScale, lines)

            stack += height + 16f * s
        }
    }

    private fun drawCard(
        context: GuiGraphicsExtractor,
        card: Card,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        s: Float,
        titleScale: Float,
        messageScale: Float,
        lines: List<String>
    ) {
        val renderer = FontManager.FONT_RENDERER
        val radius = RADIUS * s

        context.drawRoundedRect(x, y, x + width, y + height, radius, CARD_SURFACE)

        val iconSize = ICON_SIZE * s
        val iconX = x + PADDING * s
        val iconY = y + (height - iconSize) / 2f
        context.drawRoundedRect(iconX, iconY, iconX + iconSize, iconY + iconSize, 6f * s, iconColor(card.severity))

        val glyph = glyph(card.severity)
        val glyphWidth = renderer.getStringWidth(Component.literal(glyph), 1f)
        renderer.draw(
            context,
            Component.literal(glyph),
            iconX + iconSize / 2f - glyphWidth / 2f,
            iconY + iconSize / 2f - renderer.height / 2f,
            Color4b(255, 255, 255, 240),
            scale = 1.35f * s,
            horizontalAnchor = HorizontalAnchor.START
        )

        val textX = x + 64f * s
        renderer.draw(
            context,
            Component.literal(card.title),
            textX,
            y + PADDING * s,
            TITLE_COLOR,
            scale = titleScale,
            horizontalAnchor = HorizontalAnchor.START
        )

        val lineHeight = MESSAGE_PX * 1.4f * s
        lines.forEachIndexed { index, line ->
            renderer.draw(
                context,
                Component.literal(line),
                textX,
                y + PADDING * s + TITLE_PX * 1.5f * s + index * lineHeight,
                MESSAGE_COLOR,
                scale = messageScale,
                horizontalAnchor = HorizontalAnchor.START
            )
        }
    }

    private fun wrap(
        message: String,
        renderer: FontRenderer,
        maxWidth: Float,
        textScale: Float
    ): List<String> {
        val lines = ArrayList<String>()
        val builder = StringBuilder()

        for (word in message.split(' ')) {
            val candidate = if (builder.isEmpty()) word else "$builder $word"

            if (renderer.getStringWidth(Component.literal(candidate), textScale) <= maxWidth) {
                builder.setLength(0)
                builder.append(candidate)
                continue
            }

            if (builder.isNotEmpty()) {
                lines.add(builder.toString())
                builder.setLength(0)
            }

            builder.append(word)
        }

        if (builder.isNotEmpty()) {
            lines.add(builder.toString())
        }

        return lines.take(MAX_LINES)
    }

    private fun cardHeight(lines: Int, s: Float): Float {
        val text = PADDING * s + TITLE_PX * 1.5f * s + lines * MESSAGE_PX * 1.4f * s + PADDING * s
        return maxOf(MIN_HEIGHT * s, text)
    }

    private fun slideOffset(card: Card, now: Long, lifetime: Long, s: Float): Float {
        val age = now - card.created
        val travel = SLIDE_DISTANCE * s

        return when {
            age < SLIDE_TIME_MS -> travel * (1f - easeInOutQuad(age.toFloat() / SLIDE_TIME_MS))
            age > lifetime -> {
                val exitProgress = ((age - lifetime).toFloat() / EXIT_TIME_MS).coerceIn(0f, 1f)
                travel * easeInOutQuad(exitProgress)
            }
            else -> 0f
        }
    }

    private fun easeInOutQuad(t: Float): Float {
        val p = t.coerceIn(0f, 1f)
        return if (p < 0.5f) 2f * p * p else 1f - (-2f * p + 2f) * (-2f * p + 2f) / 2f
    }

    private fun iconColor(severity: NotificationEvent.Severity): Color4b = when (severity) {
        NotificationEvent.Severity.SUCCESS, NotificationEvent.Severity.ENABLED -> SUCCESS_COLOR
        NotificationEvent.Severity.ERROR, NotificationEvent.Severity.DISABLED -> ERROR_COLOR
        NotificationEvent.Severity.INFO -> INFO_COLOR
    }

    private fun glyph(severity: NotificationEvent.Severity): String = when (severity) {
        NotificationEvent.Severity.SUCCESS, NotificationEvent.Severity.ENABLED -> "+"
        NotificationEvent.Severity.ERROR, NotificationEvent.Severity.DISABLED -> "!"
        NotificationEvent.Severity.INFO -> "i"
    }

    override fun onDisabled() {
        cards.clear()
    }

    private data class Card(
        val id: Int,
        val title: String,
        val message: String,
        val severity: NotificationEvent.Severity,
        val created: Long
    )

    private enum class CardPosition(override val tag: String) : Tagged {
        BOTTOM_RIGHT("BottomRight"),
        BOTTOM_LEFT("BottomLeft"),
        TOP_RIGHT("TopRight"),
        TOP_LEFT("TopLeft")
    }

    private const val CARD_WIDTH = 314f
    private const val MIN_HEIGHT = 68f
    private const val RADIUS = 8f
    private const val PADDING = 16f
    private const val ICON_SIZE = 32f
    private const val TITLE_PX = 16f
    private const val MESSAGE_PX = 12f
    private const val MAX_LINES = 3
    private const val SLIDE_DISTANCE = 330f
    private const val SLIDE_TIME_MS = 250L
    private const val EXIT_TIME_MS = 250L

    private val CARD_SURFACE = Color4b(27, 27, 31, 235)
    private val TITLE_COLOR = Color4b(255, 255, 255, 225)
    private val MESSAGE_COLOR = Color4b(255, 255, 255, 150)
    private val SUCCESS_COLOR = Color4b(47, 156, 69, 255)
    private val ERROR_COLOR = Color4b(125, 33, 24, 255)
    private val INFO_COLOR = Color4b(60, 90, 160, 255)
}
