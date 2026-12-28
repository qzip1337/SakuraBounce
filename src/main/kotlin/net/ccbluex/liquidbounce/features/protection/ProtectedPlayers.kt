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
package net.ccbluex.liquidbounce.features.protection

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player

/**
 * Built-in, purely local protection of a single player.
 *
 * The player is shown with an extra title in front of their name and can never be attacked
 * by this client, no matter which module (KillAura, AutoClicker, ...) tries to do so.
 */
object ProtectedPlayers {

    const val PROTECTED_NAME = "wlr_good"

    const val TITLE = "acaultDev"

    fun isProtected(name: String?): Boolean =
        name != null && name.equals(PROTECTED_NAME, ignoreCase = true)

    fun isProtected(entity: Entity?): Boolean =
        entity is Player && isProtected(entity.gameProfile.name)

    /**
     * Prepends the title to the given display name when the owner of [name] is protected.
     */
    fun decorate(displayName: Component, name: String?): Component =
        if (isProtected(name)) title().append(displayName) else displayName

    /**
     * Prepends the title to the given display name when [entity] is protected.
     */
    fun decorate(displayName: Component, entity: Entity?): Component =
        if (isProtected(entity)) title().append(displayName) else displayName

    fun title(): MutableComponent =
        Component.literal("[$TITLE] ").withStyle(ChatFormatting.RED, ChatFormatting.BOLD)

}
