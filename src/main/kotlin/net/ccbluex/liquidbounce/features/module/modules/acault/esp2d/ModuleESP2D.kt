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
package net.ccbluex.liquidbounce.features.module.modules.acault.esp2d

import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.engine.type.Rect
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.entity.interpolateCurrentPosition
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import net.minecraft.client.CameraType
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.network.chat.Component
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EnderDragon
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.monster.Ghast
import net.minecraft.world.entity.monster.Monster
import net.minecraft.world.entity.monster.cubemob.Slime
import net.minecraft.world.entity.npc.villager.AbstractVillager
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB
import java.awt.Color
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random

/**
 * 2D entity overlay ported from EDNeko's ESP2D.
 *
 * Draws box/corner outlines, a health bar with its number, an armor bar, armor item icons with durability,
 * nametags and the held/dropped item name around tracked entities, all projected to the screen.
 */
@Suppress("TooManyFunctions")
object ModuleESP2D : ClientModule(
    "ESP2D",
    ModuleCategories.RENDER,
    aliases = listOf("2DESP", "EdnekoESP")
) {

    override val baseKey: String
        get() = "${ConfigSystem.KEY_PREFIX}.module.esp2d"

    private val outline by boolean("Outline", true)
    private val boxMode by enumChoice("Mode", BoxMode.BOX)
    private val healthBar by boolean("HealthBar", true)
    private val hpBarMode by enumChoice("HBarMode", HpBarMode.DOT)
    private val renderAbsorption by boolean("RenderAbsorption", true)
    private val armorBar by boolean("ArmorBar", true)
    private val armorBarMode by enumChoice("ABarMode", ArmorBarMode.TOTAL)
    private val healthNumber by boolean("HealthNumber", true)
    private val hpMode by enumChoice("HPMode", HpMode.HEALTH)
    private val itemArmorNumber by boolean("ItemArmorNumber", true)
    private val armorItems by boolean("ArmorItems", true)
    private val armorDurability by boolean("ArmorDurability", true)
    private val detailsHoverOnly by boolean("DetailsHoverOnly", false)
    private val tags by boolean("Tags", true)
    private val tagsBackground by boolean("TagsBackground", true)
    private val itemTags by boolean("ItemTags", true)
    private val outlineFont by boolean("OutlineFont", true)
    private val useClearName by boolean("UseClearName", false)
    private val localPlayer by boolean("LocalPlayer", true)
    private val droppedItems by boolean("DroppedItems", false)
    private val colorMode by enumChoice("ColorMode", ColorMode.CUSTOM)
    private val color by color("Color", Color4b.WHITE).visibleWhen {
        colorMode == ColorMode.CUSTOM || colorMode == ColorMode.FADE
    }
    private val fontScale by float("FontScale", 0.5f, 0f..1f)
    private val teamColor by boolean("Team", false)
    private val background by boolean("Background", true)
    private val backgroundColor by color("BackgroundColor", Color4b.BLACK).visibleWhen { background }

    private val decimalFormat = DecimalFormat("0.0", DecimalFormatSymbols(Locale.ROOT))

    private val textScale: Float
        get() = FontManager.FONT_RENDERER.scaleToVanillaFont * fontScale

    private val fontHeight: Float
        get() = mc.font.lineHeight * fontScale

    private val tagPanelColor = Color4b(-0x60000000)
    private val armorSlots = arrayOf(EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD)

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        val level = mc.level ?: return@handler
        val collected = collectEntities(level)
        if (collected.isEmpty()) {
            return@handler
        }

        val context = event.context
        for (index in collected.indices) {
            val entity = collected[index]
            if (entity.isRemoved || !entity.isAlive) {
                continue
            }
            renderEntity(context, entity, index, collected.size, event.tickDelta)
        }
    }

    private fun collectEntities(level: ClientLevel): List<Entity> {
        val player = mc.player
        val collected = ArrayList<Entity>()
        for (entity in level.entitiesForRendering()) {
            if (entity.isRemoved) {
                continue
            }
            if (entity === player) {
                if (localPlayer && mc.options.cameraType !== CameraType.FIRST_PERSON) {
                    collected += entity
                }
                continue
            }
            if (!entity.isAlive) {
                continue
            }
            val selected = when (entity) {
                is LivingEntity -> isTarget(entity)
                is ItemEntity -> droppedItems
                else -> false
            }
            if (selected) {
                collected += entity
            }
        }
        return collected
    }

    private fun isTarget(entity: LivingEntity): Boolean {
        if (entity.isInvisible) {
            return false
        }
        return when (entity) {
            is Player -> true
            is Monster, is AbstractVillager, is Slime, is Ghast, is EnderDragon -> true
            else -> false
        }
    }

    private fun renderEntity(
        context: GuiGraphicsExtractor,
        entity: Entity,
        index: Int,
        total: Int,
        tickDelta: Float
    ) {
        val position = entity.interpolateCurrentPosition(tickDelta)
        val halfWidth = entity.bbWidth / 1.5f
        val height = entity.bbHeight + if (entity.isShiftKeyDown()) -0.3f else 0.2f
        val box = AABB(
            position.x - halfWidth, position.y, position.z - halfWidth,
            position.x + halfWidth, position.y + height, position.z + halfWidth
        )
        val rect = WorldToScreen.calculateScreenRect(box) ?: return
        val (minX, minY, maxX, maxY) = rect
        if (minX.isNaN() || minY.isNaN() || maxX.isNaN() || maxY.isNaN()) {
            return
        }
        if (minX == maxX || minY == maxY) {
            return
        }

        val entityColor = getColor(entity, index, total)
        val hovering = isHovering(context, rect)

        if (outline) {
            drawOutline(context, rect, entityColor)
        }

        if (entity is LivingEntity) {
            if (healthBar && (entity.maxHealth <= 0f || entity.maxHealth.isNaN() || entity.health.isNaN())) {
                return
            }
            drawHealthBar(context, entity, rect, hovering)
            drawArmorBar(context, entity, rect)
            drawArmorItems(context, entity, rect, hovering)
            drawTags(context, entity, rect)
            drawItemTags(context, entity, rect)
        } else if (entity is ItemEntity) {
            drawItemDurability(context, entity, rect, hovering)
            drawItemTags(context, entity, rect)
        }
    }

    private fun getColor(entity: Entity, index: Int, total: Int): Color4b {
        if (entity !is LivingEntity) {
            return color
        }
        if (entity is Player && FriendManager.isFriend(entity)) {
            return Color4b.BLUE
        }
        if (teamColor) {
            val teamColor = entity.team?.color?.orElse(null)?.rgb()
            if (teamColor != null) {
                return Color4b.fullAlpha(teamColor)
            }
        }
        return when (colorMode) {
            ColorMode.CUSTOM -> color
            ColorMode.THEME -> Color4b.WHITE
            ColorMode.FADE -> fadeColor(color, index, total)
            ColorMode.RAINBOW -> Color4b(Color.HSBtoRGB((System.currentTimeMillis() % 3600L) / 3600f, 1f, 1f))
            ColorMode.RANDOM -> {
                val random = Random(entity.hashCode().toLong())
                Color4b(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            }
        }
    }

    private fun fadeColor(base: Color4b, index: Int, total: Int): Color4b {
        val hsb = Color.RGBtoHSB(base.r, base.g, base.b, null)
        val count = total.coerceAtLeast(1)
        val wave = abs((((System.currentTimeMillis() % 2000L) / 1000f + index.toFloat() / count * 2f) % 2f) - 1f)
        val brightness = (0.5f + 0.5f * wave) % 2f
        return Color4b(Color.HSBtoRGB(hsb[0], hsb[1], brightness))
    }

    private fun drawOutline(context: GuiGraphicsExtractor, rect: Rect, color: Color4b) {
        val (minX, minY, maxX, maxY) = rect
        if (boxMode == BoxMode.BOX) {
            context.drawQuad(minX - 1f, minY, minX + 0.5f, maxY + 0.5f, fillColor = Color4b.BLACK)
            context.drawQuad(minX - 1f, minY - 0.5f, maxX + 0.5f, minY + 1f, fillColor = Color4b.BLACK)
            context.drawQuad(maxX - 1f, minY, maxX + 0.5f, maxY + 0.5f, fillColor = Color4b.BLACK)
            context.drawQuad(minX - 1f, maxY - 1f, maxX + 0.5f, maxY + 0.5f, fillColor = Color4b.BLACK)

            context.drawQuad(minX - 0.5f, minY, minX, maxY, fillColor = color)
            context.drawQuad(minX, maxY - 0.5f, maxX, maxY, fillColor = color)
            context.drawQuad(minX - 0.5f, minY, maxX, minY + 0.5f, fillColor = color)
            context.drawQuad(maxX - 0.5f, minY, maxX, maxY, fillColor = color)
        } else {
            val quarter = (maxX - minX) / 4f
            context.drawQuad(minX - 1f, minY, minX + quarter, minY + 0.5f, fillColor = Color4b.BLACK)
            context.drawQuad(minX - 1f, maxY, minX + quarter, maxY - 0.5f, fillColor = Color4b.BLACK)
            context.drawQuad(maxX + 0.5f - quarter, minY, maxX + 0.5f, minY + 0.5f, fillColor = Color4b.BLACK)
            context.drawQuad(maxX + 0.5f - quarter, maxY, maxX + 0.5f, maxY - 0.5f, fillColor = Color4b.BLACK)

            context.drawQuad(minX, minY, minX + quarter, minY + 0.5f, fillColor = color)
            context.drawQuad(minX, maxY - 0.5f, minX + quarter, maxY, fillColor = color)
            context.drawQuad(maxX - quarter, minY, maxX, minY + 0.5f, fillColor = color)
            context.drawQuad(maxX - quarter, maxY - 0.5f, maxX, maxY, fillColor = color)
        }
    }

    private fun drawHealthBar(
        context: GuiGraphicsExtractor,
        entity: LivingEntity,
        rect: Rect,
        hovering: Boolean
    ) {
        if (!healthBar) {
            return
        }
        val (minX, minY, _, maxY) = rect
        val maxHp = entity.maxHealth
        var hp = entity.health
        if (hp > maxHp) {
            hp = maxHp
        }
        val ratio = hp / maxHp
        val fullHeight = maxY - minY
        val barHeight = fullHeight * ratio
        val healthColor = healthColor(hp, maxHp)

        if (hpBarMode == HpBarMode.DOT && fullHeight >= 60f) {
            val segment = (fullHeight + 0.5f) / 10f
            val unit = maxHp / 10f
            for (k in 0 until 10) {
                val segmentHp = (hp - k * unit).coerceIn(0f, unit) / unit
                val segHeight = (fullHeight / 10f - 0.5f) * segmentHp
                context.drawQuad(
                    minX - 3f, maxY - segment * k,
                    minX - 2f, maxY - segment * k - segHeight,
                    fillColor = healthColor
                )
            }
        } else {
            context.drawQuad(minX - 3f, maxY, minX - 2f, maxY - barHeight, fillColor = healthColor)
            drawAbsorptionBar(context, entity, minX, maxY, fullHeight)
        }

        if (healthNumber && (!detailsHoverOnly || entity === mc.player || hovering)) {
            val text = if (hpMode == HpMode.HEALTH) {
                "${decimalFormat.format(entity.health.toDouble())} HP"
            } else {
                "${(ratio * 100f).toInt()}%"
            }
            val component = Component.literal(text)
            drawText(context, component, minX - 4f - textWidth(component),
                (maxY - barHeight) - fontHeight / 2f, Color4b.WHITE)
        }
    }

    private fun drawAbsorptionBar(
        context: GuiGraphicsExtractor,
        entity: LivingEntity,
        minX: Float,
        maxY: Float,
        fullHeight: Float
    ) {
        val absorption = entity.absorptionAmount
        if (!renderAbsorption || absorption <= 0f) {
            return
        }
        val absorptionColor = Color4b.fullAlpha(MobEffects.ABSORPTION.value().color)
        val absorptionHeight = fullHeight / 6f * absorption / 2f
        context.drawQuad(minX - 3f, maxY, minX - 2f, maxY - absorptionHeight, fillColor = absorptionColor)
    }

    private fun drawArmorBar(context: GuiGraphicsExtractor, entity: LivingEntity, rect: Rect) {
        if (!armorBar) {
            return
        }
        val (minX, minY, maxX, maxY) = rect
        val cyan = Color4b(0, 255, 255)
        if (armorBarMode == ArmorBarMode.ITEMS) {
            val slotHeight = (maxY - minY) / 4f + 0.25f
            for (slot in 4 downTo 1) {
                val stack = entity.getItemBySlot(armorSlots[slot - 1])
                if (stack.isEmpty) {
                    continue
                }
                context.drawQuad(
                    maxX + 1.5f, maxY + 0.5f - slotHeight * slot,
                    maxX + 3.5f, maxY + 0.5f - slotHeight * (slot - 1),
                    fillColor = backgroundColor
                )
                val maxDamage = stack.maxDamage
                if (maxDamage <= 0) {
                    continue
                }
                val durabilityRatio = itemDurability(stack).toFloat() / maxDamage
                context.drawQuad(
                    maxX + 2f, maxY + 0.5f - slotHeight * (slot - 1) - 0.25f,
                    maxX + 3f, maxY + 0.5f - slotHeight * (slot - 1) - 0.25f - (slotHeight - 0.25f) * durabilityRatio,
                    fillColor = cyan
                )
            }
        } else {
            val armorValue = entity.armorValue.toFloat()
            val armorHeight = (maxY - minY) * armorValue / 20f
            context.drawQuad(maxX + 1.5f, minY - 0.5f, maxX + 3.5f, maxY + 0.5f, fillColor = backgroundColor)
            if (armorValue > 0f) {
                context.drawQuad(maxX + 2f, maxY, maxX + 3f, maxY - armorHeight, fillColor = cyan)
            }
        }
    }

    private fun drawItemDurability(
        context: GuiGraphicsExtractor,
        entity: ItemEntity,
        rect: Rect,
        hovering: Boolean
    ) {
        if (!itemArmorNumber) {
            return
        }
        val stack = entity.item
        if (stack.isEmpty || !stack.isDamageableItem) {
            return
        }
        val maxDamage = stack.maxDamage
        if (maxDamage <= 0) {
            return
        }
        val (_, minY, maxX, maxY) = rect
        val currentDurability = maxDamage - stack.damageValue
        val height = (maxY - minY) * (currentDurability.toFloat() / maxDamage)
        context.drawQuad(maxX + 1.5f, minY - 0.5f, maxX + 3.5f, maxY + 0.5f, fillColor = backgroundColor)
        context.drawQuad(maxX + 2f, maxY, maxX + 3f, maxY - height, fillColor = Color4b(0, 255, 255))

        if (!detailsHoverOnly || stack === mc.player?.mainHandItem || hovering) {
            drawText(
                context, Component.literal(currentDurability.toString()),
                maxX + 4f, (maxY - height) - fontHeight / 2f, Color4b.WHITE
            )
        }
    }

    private fun drawArmorItems(
        context: GuiGraphicsExtractor,
        entity: LivingEntity,
        rect: Rect,
        hovering: Boolean
    ) {
        if (!armorItems) {
            return
        }
        if (detailsHoverOnly && entity !== mc.player && !hovering) {
            return
        }
        val (_, minY, maxX, maxY) = rect
        val yDist = (maxY - minY) / 4f
        for (slot in 4 downTo 1) {
            val stack = entity.getItemBySlot(armorSlots[slot - 1])
            if (stack.isEmpty) {
                continue
            }
            val x = maxX + 4f
            val y = minY + yDist * (4 - slot) + yDist / 2f - 5f
            drawItemIcon(context, stack, x, y)
            if (armorDurability) {
                val component = Component.literal(itemDurability(stack).toString())
                drawText(context, component, x + 4.5f - textWidth(component) / 2f, y + 9f, Color4b.WHITE)
            }
        }
    }

    private fun drawTags(context: GuiGraphicsExtractor, entity: LivingEntity, rect: Rect) {
        if (!tags) {
            return
        }
        val (minX, minY, maxX, _) = rect
        val centerX = minX + (maxX - minX) / 2f
        val name = if (useClearName) entity.name else entity.displayName
        val width = textWidth(name)
        if (tagsBackground) {
            context.drawQuad(
                centerX - (width / 2f + 2f * fontScale), minY - 1f - (fontHeight + 2f * fontScale),
                centerX + (width / 2f + 2f * fontScale), minY - 1f + 2f * fontScale,
                fillColor = tagPanelColor
            )
        }
        drawText(context, name, centerX - width / 2f, minY - 1f - fontHeight, Color4b.WHITE)
    }

    private fun drawItemTags(context: GuiGraphicsExtractor, entity: Entity, rect: Rect) {
        if (!itemTags) {
            return
        }
        val stack: ItemStack = when (entity) {
            is LivingEntity -> entity.mainHandItem
            is ItemEntity -> entity.item
            else -> return
        }
        if (stack.isEmpty) {
            return
        }
        val (minX, _, maxX, maxY) = rect
        val centerX = minX + (maxX - minX) / 2f
        val itemName: Component = stack.displayName
        val width = textWidth(itemName)
        if (tagsBackground) {
            context.drawQuad(
                centerX - (width / 2f + 2f * fontScale), maxY + 1f - 2f * fontScale,
                centerX + (width / 2f + 2f * fontScale), maxY + 1f + (fontHeight + 2f * fontScale),
                fillColor = tagPanelColor
            )
        }
        drawText(context, itemName, centerX - width / 2f, maxY + 1f, Color4b.WHITE)
    }

    private fun drawText(
        context: GuiGraphicsExtractor,
        text: Component,
        x: Float,
        y: Float,
        color: Color4b
    ) {
        val renderer = FontManager.FONT_RENDERER
        val scale = textScale
        if (outlineFont) {
            val outlineText = Component.literal(text.string)
            renderer.draw(context, outlineText, x - fontScale, y, Color4b.BLACK, scale = scale)
            renderer.draw(context, outlineText, x + fontScale, y, Color4b.BLACK, scale = scale)
            renderer.draw(context, outlineText, x, y - fontScale, Color4b.BLACK, scale = scale)
            renderer.draw(context, outlineText, x, y + fontScale, Color4b.BLACK, scale = scale)
            renderer.draw(context, text, x, y, color, scale = scale)
        } else {
            renderer.draw(context, text, x, y, color, shadow = true, scale = scale)
        }
    }

    private fun drawItemIcon(context: GuiGraphicsExtractor, stack: ItemStack, x: Float, y: Float) {
        context.pose().withPush {
            translate(x, y)
            scale(0.5f, 0.5f)
            context.item(stack, 0, 0)
            context.itemDecorations(mc.font, stack, 0, 0)
        }
    }

    private fun textWidth(text: Component): Float =
        FontManager.FONT_RENDERER.getStringWidth(text, textScale)

    private fun isHovering(context: GuiGraphicsExtractor, rect: Rect): Boolean =
        context.guiWidth() / 2f in rect.x1..rect.x2 && context.guiHeight() / 2f in rect.y1..rect.y2

    private fun healthColor(health: Float, maxHealth: Float): Color4b {
        val ratio = health / maxHealth
        val red = (1f - ratio).coerceIn(0f, 1f)
        val green = ratio.coerceIn(0f, 1f)
        return Color4b((red * 255f).toInt(), (green * 255f).toInt(), 0)
    }

    private fun itemDurability(stack: ItemStack): Int = stack.maxDamage - stack.damageValue

    private enum class BoxMode(override val tag: String) : Tagged {
        BOX("Box"),
        CORNERS("Corners")
    }

    private enum class HpBarMode(override val tag: String) : Tagged {
        DOT("Dot"),
        LINE("Line")
    }

    private enum class ArmorBarMode(override val tag: String) : Tagged {
        TOTAL("Total"),
        ITEMS("Items")
    }

    private enum class HpMode(override val tag: String) : Tagged {
        HEALTH("Health"),
        PERCENT("Percent")
    }

    private enum class ColorMode(override val tag: String) : Tagged {
        CUSTOM("Custom"),
        THEME("Theme"),
        FADE("Fade"),
        RAINBOW("Rainbow"),
        RANDOM("Random")
    }

}
