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

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.render.AbstractFontRenderer
import net.ccbluex.liquidbounce.render.FontManager

/**
 * A selectable type face for the target HUD.
 */
internal class HudFontMode(
    name: String,
    private val faceName: String,
    override val parent: ModeValueGroup<*>,
) : Mode(name) {

    val renderer: AbstractFontRenderer
        get() = FontManager.fontFace(faceName)?.renderer ?: FontManager.FONT_RENDERER

}

/**
 * Currently active font of the target HUD, so that the drawing helpers do not have to carry it around.
 */
internal object HudFont {

    var mode: HudFontMode? = null

    val renderer: AbstractFontRenderer
        get() = mode?.renderer ?: FontManager.FONT_RENDERER

}
