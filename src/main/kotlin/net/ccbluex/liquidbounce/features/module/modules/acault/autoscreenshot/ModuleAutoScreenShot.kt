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
package net.ccbluex.liquidbounce.features.module.modules.acault.autoscreenshot

import net.ccbluex.liquidbounce.config.ConfigSystem.rootFolder
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.minecraft.client.Screenshot
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import java.io.File

/**
 * Takes a screenshot when the server announces a win (or any configured keyword).
 */
object ModuleAutoScreenShot : ClientModule("AutoScreenShot", ModuleCategories.MISC) {

    private val delay by int("Delay", 20, 0..100, "ticks")

    private val keywords by textList(
        "Keywords",
        mutableListOf("胜利", "Victory", "Won the game", "你赢了")
    )

    private var pendingTicks = -1

    override fun onEnabled() {
        pendingTicks = -1
        super.onEnabled()
    }

    override fun onDisabled() {
        pendingTicks = -1
        super.onDisabled()
    }

    @Suppress("unused")
    private val chatHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        val packet = event.packet as? ClientboundSystemChatPacket ?: return@handler
        val message = packet.content().string

        if (keywords.any { keyword -> message.contains(keyword, ignoreCase = true) }) {
            pendingTicks = delay
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (pendingTicks < 0) {
            return@handler
        }

        if (pendingTicks > 0) {
            pendingTicks--
            return@handler
        }

        pendingTicks = -1
        takeScreenshot()
    }

    private fun takeScreenshot() {
        val directory = File(rootFolder, "screenshot").apply { mkdirs() }
        val target = mc.gameRenderer?.mainRenderTarget() ?: return

        Screenshot.grab(directory, target) { message -> chat(message) }
    }

}
