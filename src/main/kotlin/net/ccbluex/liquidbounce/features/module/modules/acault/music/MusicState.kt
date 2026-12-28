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
package net.ccbluex.liquidbounce.features.module.modules.acault.music

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Playback snapshot shared between the persistent music host document and every other theme document.
 *
 * The theme is rendered in multiple independent browser documents, so a Svelte store is not visible across them.
 * The host document owns the audio element, publishes its player state here and polls [drainCommands] for orders
 * coming from the ClickGUI panel.
 */
object MusicState {

    @Volatile
    var title: String = ""

    @Volatile
    var artists: String = ""

    @Volatile
    var trackId: Long = 0L

    @Volatile
    var line: String = ""

    @Volatile
    var translation: String = ""

    @Volatile
    var following: List<String> = emptyList()

    @Volatile
    var playing: Boolean = false

    @Volatile
    var position: Long = 0L

    @Volatile
    var duration: Long = 0L

    @Volatile
    var index: Int = -1

    @Volatile
    var queue: String = "[]"

    @Volatile
    var volume: Float = 0.6F

    @Volatile
    var showTranslation: Boolean = true

    /**
     * Timestamp of the last snapshot published by the host document, used to detect a dead host.
     */
    @Volatile
    var lastPublish: Long = 0L

    private val commands = ConcurrentLinkedQueue<String>()

    fun enqueueCommand(command: String) {
        if (commands.size >= MAX_QUEUED_COMMANDS) {
            commands.poll()
        }

        commands.add(command)
    }

    fun drainCommands(): List<String> {
        if (commands.isEmpty()) {
            return emptyList()
        }

        val drained = ArrayList<String>()

        while (true) {
            val command = commands.poll() ?: break
            drained.add(command)
        }

        return drained
    }

    fun clear() {
        title = ""
        artists = ""
        trackId = 0L
        line = ""
        translation = ""
        following = emptyList()
        playing = false
        position = 0L
        duration = 0L
        index = -1
        queue = "[]"
        lastPublish = 0L
        commands.clear()
    }

    private const val MAX_QUEUED_COMMANDS = 32

}
