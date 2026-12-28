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
package net.ccbluex.liquidbounce.features.module.modules.acault.killtaunt

import net.ccbluex.liquidbounce.event.events.ChatReceiveEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.minecraft.network.chat.Component

/**
 * `&#RRGGBB` and variants (MineCrypt and friends wrote those into the text before the client
 * received a component).
 */
private val COLOUR_HEX_REGEX = Regex("&#[0-9A-Fa-f]{6}")

/**
 * `§a`, `§x`, `&c`, … a single colour / format code. Applied repeatedly, which takes care of hex
 * sequences written as single codes (`§x§F§F§0§0§0§0`). `x` is part of the class, otherwise the
 * marker of a hex colour would survive as a stray letter inside the name.
 */
private val COLOUR_CODE_REGEX = Regex("[§&][0-9A-Fa-fK-ORk-orXx]")

/**
 * Zero width spaces and byte order marks - team plugins like to hide those inside display names.
 */
private val INVISIBLE_REGEX = Regex("""[\u200B-\u200D\uFEFF]""")

private val WHITESPACE_REGEX = Regex("""\s+""")

/**
 * A Minecraft name: letters, digits and underscore.
 */
private val NAME_REGEX = Regex("""^[A-Za-z0-9_]{1,16}$""")

/**
 * KillTaunt - sends a taunt into the chat after killing someone.
 *
 * Kills are recognised from kill announcements in the chat only. Colour codes (including hex
 * colours), invisible characters and whitespace are removed before matching, so the same pattern
 * matches `A 击杀了 B`, `A击杀了B` and `§6A§r 击杀了 §eB`.
 */
@Suppress("TooManyFunctions")
object ModuleKillTaunt : ClientModule("KillTaunt", ModuleCategories.CUSTOM) {

    private const val SUFFIX = " --acault"

    private const val MAX_CHARS = 256

    private const val NAME_PLACEHOLDER = "{name}"

    private const val PLAYER_PLACEHOLDER = "@player"

    private const val KILLER_TOKEN = "{killer}"

    private const val VICTIM_TOKEN = "{victim}"

    private const val TOKEN_LENGTH = 8

    /**
     * Characters a name consists of. Used for the placeholder at the end of a pattern, so trailing
     * words ("射杀", "using [Sword]") are not swallowed into the name.
     */
    private const val NAME_PATTERN = "[A-Za-z0-9_]{1,16}"

    /**
     * Always active, no matter what the user configured. Covers the common kill announcements,
     * active and passive voice, Chinese and English.
     */
    private val builtinPatterns = listOf(
        "$KILLER_TOKEN 击杀了 $VICTIM_TOKEN",
        "$KILLER_TOKEN 杀死了 $VICTIM_TOKEN",
        "$KILLER_TOKEN 击败了 $VICTIM_TOKEN",
        "$KILLER_TOKEN 干掉了 $VICTIM_TOKEN",
        "$VICTIM_TOKEN 被 $KILLER_TOKEN 击杀",
        "$VICTIM_TOKEN 被 $KILLER_TOKEN 杀死",
        "$VICTIM_TOKEN 被 $KILLER_TOKEN 击败",
        "$VICTIM_TOKEN 被 $KILLER_TOKEN 干掉",
        "$KILLER_TOKEN 被 $VICTIM_TOKEN",
        "$KILLER_TOKEN killed $VICTIM_TOKEN using",
        "$KILLER_TOKEN killed $VICTIM_TOKEN",
        "$VICTIM_TOKEN was killed by $KILLER_TOKEN",
        "$VICTIM_TOKEN was slain by $KILLER_TOKEN",
    )

    private val messages by textList("Messages", mutableListOf(
        "gg",
        "ez",
        "sit down @player",
        "no hands?",
        "get good",
    ))

    /**
     * Extra chat lines which announce a kill. `{killer}` and `{victim}` are replaced by wildcards.
     */
    private val chatPatterns by textList("ChatPatterns", mutableListOf(
        "$KILLER_TOKEN 击杀了 $VICTIM_TOKEN",
        "$VICTIM_TOKEN 被 $KILLER_TOKEN 击杀",
        "$KILLER_TOKEN killed $VICTIM_TOKEN",
    ))

    private val cooldown by int("Cooldown", 1500, 0..10000, "ms")

    private val oncePerPlayer by boolean("OncePerPlayer", true)

    private val chatDetection by boolean("ChatDetection", true)

    private val debug by boolean("Debug", false)

    private val taunted = HashSet<String>()

    private var lastTaunt = 0L

    private val chatHandler = handler<ChatReceiveEvent> { event ->
        if (!chatDetection) {
            return@handler
        }

        val normalised = normalise(event.textData.string)

        val victim = findChatVictim(normalised)

        if (victim == null) {
            debugMessage("no pattern matched: '$normalised'")
            return@handler
        }

        debugMessage("chat says we killed $victim")

        if (taunt(victim)) {
            debugMessage("taunted $victim")
        }
    }

    /**
     * Removes colour codes, hex colours and invisible characters, collapses whitespace.
     */
    private fun normalise(raw: String): String = raw
        .replace(COLOUR_HEX_REGEX, "")
        .replace(COLOUR_CODE_REGEX, "")
        .replace(INVISIBLE_REGEX, "")
        .replace(WHITESPACE_REGEX, " ")
        .trim()

    /**
     * Returns the victim of a kill announcement in which we are the killer, or null.
     *
     * Two attempts per pattern:
     *  1. on the readable text (spaces kept), so `A 被 B 射杀` yields `B`
     *  2. on the fully compacted text, for servers that do not separate the words at all
     */
    private fun findChatVictim(text: String): String? {
        val compact = text.replace(" ", "")

        for (pattern in (builtinPatterns + chatPatterns).distinct()) {
            val readable = namesOf(compileSpacedPattern(pattern)?.find(text))
            if (isValidKill(readable)) {
                return readable.second
            }

            val squeezed = namesOf(compileCompactPattern(pattern)?.find(compact))
            if (isValidKill(squeezed)) {
                return squeezed.second
            }
        }

        return null
    }

    private fun namesOf(match: MatchResult?): Pair<String, String> {
        if (match == null) {
            return "" to ""
        }

        return (match.groups["killer"]?.value ?: "") to (match.groups["victim"]?.value ?: "")
    }

    private fun isValidKill(names: Pair<String, String>): Boolean {
        val (killer, victim) = names
        val self = player.gameProfile.name

        return NAME_REGEX.matches(victim) &&
            !victim.equals(self, ignoreCase = true) &&
            killer.contains(self, ignoreCase = true)
    }

    /**
     * Compiles a pattern against readable text: literals tolerate arbitrary whitespace between
     * their characters, placeholders capture a single word.
     */
    private fun compileSpacedPattern(pattern: String): Regex? = compilePattern(
        pattern = pattern,
        literal = ::spacedLiteral,
        killer = "(?<killer>\\S+?)",
        victimAtEnd = "(?<victim>\\S+)",
    )

    /**
     * Compiles a pattern against whitespace-free text. The placeholder at the end of the pattern is
     * followed by an arbitrary suffix, so `A 被 B 射杀` still counts as `A 被 B`.
     */
    private fun compileCompactPattern(pattern: String): Regex? = compilePattern(
        pattern = pattern,
        literal = { text -> Regex.escape(text.replace(" ", "")) },
        killer = "(?<killer>.+?)",
        victimAtEnd = "(?<victim>$NAME_PATTERN).*",
        victimElsewhere = "(?<victim>.+?)",
    )

    /**
     * A literal that matches no matter how many spaces the server put between its characters.
     *
     * Empty parts are kept on purpose: they become the `\s*` at the beginning and the end, which is
     * what makes `A 被 B` match when the line has spaces around the verb.
     */
    private fun spacedLiteral(literal: String): String = literal
        .split(" ")
        .joinToString("\\s*") { part -> Regex.escape(part) }

    @Suppress("LongParameterList")
    private fun compilePattern(
        pattern: String,
        literal: (String) -> String,
        killer: String,
        victimAtEnd: String,
        victimElsewhere: String = victimAtEnd,
    ): Regex? {
        if (!pattern.contains(KILLER_TOKEN) || !pattern.contains(VICTIM_TOKEN)) {
            return null
        }

        val builder = StringBuilder()
        var index = 0

        while (index < pattern.length) {
            val killerAt = pattern.indexOf(KILLER_TOKEN, index)
            val victimAt = pattern.indexOf(VICTIM_TOKEN, index)
            val next = listOf(killerAt, victimAt).filter { it >= 0 }.minOrNull() ?: break

            val trailing = pattern.substring(next + TOKEN_LENGTH).isEmpty()

            builder.append(literal(pattern.substring(index, next)))
            builder.append(
                when {
                    next == killerAt && trailing -> "(?<killer>$NAME_PATTERN).*"
                    next == killerAt -> killer
                    trailing -> victimAtEnd
                    else -> victimElsewhere
                }
            )
            index = next + TOKEN_LENGTH
        }

        builder.append(literal(pattern.substring(index)))

        return runCatching { Regex(builder.toString(), RegexOption.IGNORE_CASE) }.getOrNull()
    }

    private fun taunt(victimName: String): Boolean {
        if (oncePerPlayer && !taunted.add(victimName.lowercase())) {
            debugMessage("$victimName already taunted")
            return false
        }

        val now = System.currentTimeMillis()
        if (now - lastTaunt < cooldown) {
            debugMessage("cooldown active, skipped")
            return false
        }

        val template = messages.randomOrNull() ?: return false

        val text = template
            .replace(NAME_PLACEHOLDER, victimName)
            .replace(PLAYER_PLACEHOLDER, victimName) + SUFFIX

        if (text.length > MAX_CHARS) {
            debugMessage("message too long, skipped")
            return false
        }

        lastTaunt = now

        return runCatching {
            network.sendChat(text)
        }.onFailure {
            debugMessage("failed to send chat: ${it.message}")
        }.isSuccess
    }

    private fun debugMessage(message: String) {
        if (!debug) {
            return
        }

        chat(Component.literal("[KillTaunt] $message"))
    }

    override fun onDisabled() {
        taunted.clear()
        lastTaunt = 0L
    }

}
