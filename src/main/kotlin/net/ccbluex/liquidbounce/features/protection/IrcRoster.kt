package net.ccbluex.liquidbounce.features.protection

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import net.ccbluex.liquidbounce.features.module.modules.acault.irc.ModuleIrc
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player

/**
 * Keeps track of the players that announced themselves over the acault IRC channel.
 *
 * Everyone running this client announces their Minecraft name to the channel, so the roster is a
 * cheap "who is friendly" list: those names get a blue tag and cannot be attacked.
 */
object IrcRoster {
    private const val ENTRY_TTL = 70_000L

    private val tag = Component.literal("IRC Player ").withStyle(ChatFormatting.GREEN)
    private val members = ConcurrentHashMap<String, Long>()

    /**
     * Remembers [name] and returns true when it was not part of the roster before.
     */
    fun report(name: String): Boolean {
        val normalized = name.trim()

        if (normalized.isEmpty() || normalized.length > 16) {
            return false
        }

        val previous = members.put(normalized.lowercase(Locale.ROOT), System.currentTimeMillis())
        return previous == null
    }

    fun isMember(name: String?): Boolean {
        // Turning the module off must make everyone attackable again immediately.
        if (!ModuleIrc.running) {
            return false
        }

        if (name.isNullOrBlank()) {
            return false
        }

        val lastSeen = members[name.lowercase(Locale.ROOT)] ?: return false

        if (System.currentTimeMillis() - lastSeen > ENTRY_TTL) {
            members.remove(name.lowercase(Locale.ROOT))
            return false
        }

        return true
    }

    fun isMember(entity: Entity?): Boolean {
        return entity is Player && isMember(entity.gameProfile.name)
    }

    fun decorate(displayName: Component, name: String?): Component {
        if (!isMember(name)) {
            return displayName
        }

        return Component.empty().append(tag).append(displayName)
    }

    fun decorate(displayName: Component, entity: Entity?): Component {
        return decorate(displayName, (entity as? Player)?.gameProfile?.name)
    }

    fun prune() {
        val now = System.currentTimeMillis()
        members.entries.removeIf { now - it.value > ENTRY_TTL }
    }

    fun clear() {
        members.clear()
    }

    fun size(): Int = members.size
}
