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
package net.ccbluex.liquidbounce.features.module.modules.acault.fakeplayer

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.text.codePointsToString
import net.minecraft.network.chat.Style
import net.minecraft.util.FormattedCharSequence
import net.minecraft.util.FormattedCharSink

/**
 * Replaces the displayed name of every player with a custom text.
 *
 * The substitution happens on the formatted text that is handed to the font renderer, so it covers nametags,
 * the tab list, chat messages, the scoreboard and every other place that draws foreign (server provided) text,
 * while the real name is still used for friends, the roster and every packet.
 */
object ModuleFakePlayer : ClientModule(
    "FakePlayer",
    ModuleCategories.CUSTOM,
    aliases = listOf("FakeNames", "NameFaker")
) {

    private val text by text("Text", "Fake")
    private val numbered by boolean("Numbered", true)
    private val applyToSelf by boolean("ApplyToSelf", false)
    private val debug by boolean("Debug", false)

    private var names: List<Pair<String, String>> = emptyList()
    private var lastSignature = ""

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        rebuild()
    }

    override fun onEnabled() {
        rebuild()
        super.onEnabled()
    }

    override fun onDisabled() {
        names = emptyList()
        lastSignature = ""
        super.onDisabled()
    }

    /**
     * Applies the fake names to [original]. Returns the very same sequence when nothing has to be replaced, so
     * the render path stays allocation free while the module is off.
     */
    fun wrap(original: FormattedCharSequence): FormattedCharSequence {
        if (!running || names.isEmpty()) {
            return original
        }

        val plain = original.codePointsToString()
        val matches = findMatches(plain)

        if (matches.isEmpty()) {
            return original
        }

        return FakeNameSequence(original, matches)
    }

    private fun rebuild() {
        if (!running) {
            return
        }

        val collected = LinkedHashSet<String>()

        for (entry in network.onlinePlayers) {
            val name = entry.profile.name

            if (name.isNotBlank()) {
                collected += name
            }
        }

        for (other in world.players()) {
            // Skip ourselves, the local player can not be faked through the network player list
            if (other === player) {
                continue
            }

            val name = other.gameProfile.name

            if (!name.isNullOrBlank()) {
                collected += name
            }
        }

        if (applyToSelf) {
            player.gameProfile.name?.let { collected += it }
        }

        val sorted = collected.sortedByDescending { it.length }
        val signature = "${text}|$numbered|${sorted.joinToString(",")}"

        if (signature == lastSignature) {
            return
        }

        lastSignature = signature
        names = sorted.mapIndexed { index, name ->
            name to if (numbered) "$text${index + 1}" else text
        }

        if (debug) {
            chat("[FakePlayer] ${names.size} names mapped to '$text'")
        }
    }

    private fun findMatches(plain: String): List<FakeNameMatch> {
        val matches = ArrayList<FakeNameMatch>()
        var index = 0

        while (index < plain.length) {
            val hit = names.firstOrNull { (name, _) -> plain.startsWith(name, index) }

            if (hit == null) {
                index++
                continue
            }

            matches += FakeNameMatch(index, index + hit.first.length - 1, hit.second)
            index += hit.first.length
        }

        return matches
    }

}

private data class FakeNameMatch(val start: Int, val end: Int, val replacement: String)

/**
 * Streams [original] and substitutes every [FakeNameMatch] with its replacement text while keeping the style of
 * the character that started the match.
 */
private class FakeNameSequence(
    private val original: FormattedCharSequence,
    private val matches: List<FakeNameMatch>
) : FormattedCharSequence, FormattedCharSink {

    private var sourceIndex = 0
    private var outputIndex = 0
    private var matchIndex = 0
    private var substitutedUntil = -1
    private lateinit var sink: FormattedCharSink

    override fun accept(output: FormattedCharSink): Boolean {
        sourceIndex = 0
        outputIndex = 0
        matchIndex = 0
        substitutedUntil = -1
        sink = output

        return original.accept(this)
    }

    override fun accept(index: Int, style: Style, codePoint: Int): Boolean {
        val charCount = Character.charCount(codePoint)

        if (sourceIndex <= substitutedUntil) {
            sourceIndex += charCount
            return true
        }

        var match = matches.getOrNull(matchIndex)

        while (match != null && sourceIndex > match.end) {
            matchIndex++
            match = matches.getOrNull(matchIndex)
        }

        if (match != null && sourceIndex == match.start) {
            substitutedUntil = match.end
            matchIndex++

            var nameIndex = 0

            while (nameIndex < match.replacement.length) {
                val nameCodePoint = match.replacement.codePointAt(nameIndex)
                val nameCharCount = Character.charCount(nameCodePoint)

                if (!sink.accept(outputIndex, style, nameCodePoint)) {
                    return false
                }

                outputIndex += nameCharCount
                nameIndex += nameCharCount
            }

            sourceIndex += charCount
            return true
        }

        if (!sink.accept(outputIndex, style, codePoint)) {
            return false
        }

        outputIndex += charCount
        sourceIndex += charCount

        return true
    }

}
