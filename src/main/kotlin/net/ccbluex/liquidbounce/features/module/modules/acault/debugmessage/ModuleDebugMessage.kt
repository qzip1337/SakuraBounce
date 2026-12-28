package net.ccbluex.liquidbounce.features.module.modules.acault.debugmessage

import java.util.Locale
import kotlin.math.abs
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.phys.Vec3

/**
 * Prints what the server is doing to us: setbacks, forced rotations, damage that does not add up.
 *
 * Ported from the Quarter client ("DebugMessage") and rewritten for the 26.3 API.
 */
object ModuleDebugMessage : ClientModule("DebugMessage", ModuleCategories.CUSTOM), MinecraftShortcuts {
    private val flags by boolean("Flags", true)
    private val backtrack by boolean("Backtrack", true)
    private val damage by boolean("Damage", true)
    private val debug by boolean("Debug", false)

    private var lastPosition: Vec3? = null
    private var lastHealth = -1f
    private var lastHealthTick = -100
    private var tick = 0

    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        when (val packet = event.packet) {
            is ClientboundPlayerPositionPacket -> handlePositionPacket(packet)

            is ClientboundSetHealthPacket -> handleHealthPacket(packet.health)
        }
    }

    private val tickHandler = handler<GameTickEvent> {
        tick++
        lastPosition = player.position()

        if (lastHealth < 0f) {
            lastHealth = player.health
        }
    }

    override fun onDisabled() {
        lastPosition = null
        lastHealth = -1f
        lastHealthTick = -100
    }

    private fun handlePositionPacket(packet: ClientboundPlayerPositionPacket) {
        val previous = lastPosition ?: player.position()

        if (backtrack) {
            val target = Vec3(packet.change.position.x, packet.change.position.y, packet.change.position.z)
            val distance = previous.distanceTo(target)

            if (distance > 0.05) {
                // The server moved us back — everything we sent since the last ack was rejected.
                val coords = "${format(target.x)}, ${format(target.y)}, ${format(target.z)}"
                chat(Component.literal("§9[Debug] §7Backtrack §f${format(distance)} §7m §8(server $coords)"))
            }
        }

        if (flags) {
            val yawDelta = Math.abs(Mth.wrapDegrees(player.yRot - packet.change.yRot))
            val pitchDelta = Math.abs(player.xRot - packet.change.xRot)

            if (yawDelta > 30f || pitchDelta > 30f) {
                val turned = "${format(yawDelta.toDouble())}° / ${format(pitchDelta.toDouble())}°"
                chat(Component.literal("§9[Debug] §7强制转头 §f$turned"))
            }
        }

        if (debug) {
            chat(Component.literal("§8[Debug] position packet id=${packet.id}"))
        }
    }

    private fun handleHealthPacket(health: Float) {
        if (!damage || lastHealth < 0f) {
            lastHealth = health
            return
        }

        val delta = lastHealth - health

        if (delta > 0.001f) {
            val expected = expectedDamage()
            val tickDelta = tick - lastHealthTick

            if (expected > 0.001f && abs(expected - delta) > 0.5f) {
                val shown = "${format(delta.toDouble())} / ${format(expected.toDouble())}"
                chat(Component.literal("§9[Debug] §7伤害不一致：服务器 §f$shown"))
            } else if (debug) {
                chat(Component.literal("§8[Debug] damage ${format(delta.toDouble())} tickDelta=$tickDelta"))
            }

            lastHealthTick = tick
        }

        lastHealth = health
    }

    /**
     * Rough local estimate of the damage we should have taken from the mob that hit us last.
     */
    private fun expectedDamage(): Float {
        val attacker = player.lastHurtByMob ?: return 0f
        val attribute = attacker.getAttribute(Attributes.ATTACK_DAMAGE)
            ?: return 0f
        val raw = attribute.value.toFloat()

        val armour = player.armorValue
        val toughness = player.getAttributeValue(Attributes.ARMOR_TOUGHNESS)

        // Vanilla 1.21 armour formula, good enough for a sanity check.
        val reduced = raw * (1f - (armour.coerceAtMost(20) / 25f))
        return (reduced - toughness.toFloat() * 0.04f).coerceAtLeast(0f)
    }

    private fun format(value: Double): String = String.format(Locale.ROOT, "%.2f", value)
}
