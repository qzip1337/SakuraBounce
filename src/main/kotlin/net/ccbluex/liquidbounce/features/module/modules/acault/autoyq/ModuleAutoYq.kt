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
package net.ccbluex.liquidbounce.features.module.modules.acault.autoyq

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.network

/**
 * AutoYq - periodically runs /yq (or any other configured command).
 *
 * On many servers `/yq` invites other players into a sub server, so spamming it in a fixed
 * interval helps to fill that sub server.
 */
object ModuleAutoYq : ClientModule("AutoYq", ModuleCategories.CUSTOM) {

    private val interval by int("Interval", 10, 1..600, "s")

    private val command by text("Command", "yq")

    /**
     * Do not shoot the command immediately after joining a server.
     */
    private val firstDelay by int("FirstDelay", 3, 0..60, "s")

    private var nextSendAt = 0L

    private val tickHandler = handler<GameTickEvent> {
        if (mc.connection == null) {
            nextSendAt = 0L
            return@handler
        }

        val now = System.currentTimeMillis()

        if (nextSendAt == 0L) {
            nextSendAt = now + firstDelay * 1000L
            return@handler
        }

        if (now < nextSendAt) {
            return@handler
        }

        nextSendAt = now + interval * 1000L

        val text = command.trim().removePrefix("/")

        if (text.isEmpty()) {
            return@handler
        }

        network.sendCommand(text)
    }

    override fun onEnabled() {
        nextSendAt = 0L
    }

    override fun onDisabled() {
        nextSendAt = 0L
    }

}
