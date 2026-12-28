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
package net.ccbluex.liquidbounce.features.module.modules.acault.southsideblink

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.scaffold2.ModuleScaffold2
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.PrimedTnt
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.arrow.AbstractArrow
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.random.Random

/**
 * Southside Blink
 *
 * Holds every outgoing packet in per tick buckets and releases them bucket by bucket instead of
 * instantly, which moves the server side position a few ticks behind the client. On top of that it
 * watches for arrows, thrown projectiles, primed TNT and nearby players - if any of them can hit
 * the position that is still queued on the server, buckets are released early so the server knows
 * where we really are before the projectile lands.
 *
 * Ported from SouthsideNextGen (dev.southside.module.impl.player.Blink).
 */
@Suppress("TooManyFunctions")
object ModuleSouthsideBlink : ClientModule("SouthsideBlink", ModuleCategories.CUSTOM) {

    private val maxPackets by int("MaxPackets", 20, 1..MAX_BLINK_TICKS, "ticks")

    private val showStatus by boolean("ShowStatus", true)

    private val slowRelease by boolean("SlowRelease", false)

    private val ignoreKeepAlive by boolean("IgnoreKeepAlive", false)

    private val antiAim by boolean("AntiAim", true)

    private val arrows by boolean("Arrow", true)

    private val projectiles by boolean("Projectile", true)

    private val tnt by boolean("TNT", true)

    private val players by boolean("Player", true)

    private val playerRange by float("PlayerRange", 4f, 1f..25f, "blocks")

    private val tntRange by float("TntRange", 6f, 1f..30f, "blocks")

    private val releasePerTick by int("ReleasePerTick", 4, 1..50, "buckets")

    private val particles by boolean("Particles", true)

    private val mode = modes(this, "Mode", 0) {
        arrayOf(SouthsideBlinkMode(it, "Blink", false), SouthsideBlinkMode(it, "BlinkFly", true))
    }

    private val flyInstantPlace by boolean("FlyInstantPlace", false)
    private val flyWarmup by int("FlyWarmup", 10, 0..40, "ticks")

    private val offhandSwap by boolean("OffhandSwap", false)

    private val offhandSwapInterval by int("OffhandSwapInterval", 20, 4..100, "ticks")

    private val offhandSwapHold by int("OffhandSwapHold", 2, 1..20, "ticks")

    private val scaffoldType = modes(this, "ScaffoldType", 0) {
        arrayOf(BlinkScaffoldType(it, "Scaffold", false), BlinkScaffoldType(it, "Scaffold2", true))
    }

    private val buckets = ArrayDeque<MutableList<Packet<*>>>()

    private val realPos = ArrayList<Vec3>()

    private var ticks = 0

    private var flyActive = false

    private var releasing = false

    private var releasedPackets = 0

    private var offhandSwapped = false

    private var offhandNextTick = 0

    init {
        buckets.addLast(ArrayList())
    }

    override fun onEnabled() {
        if (mc.player == null) {
            return
        }

        reset()

        if (isFlying()) {
            startFly()
        }
    }

    override fun onDisabled() {
        flushAll()

        if (isFlying()) {
            stopFly()
        }
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (releasing || event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        val packet = event.packet

        if (ignoreKeepAlive && packet is ServerboundKeepAlivePacket) {
            return@handler
        }

        // The first ticks run completely normally, so the scaffold can start placing blocks before
        // the server stops seeing the player move.
        if (isFlying() && ticks < flyWarmup) {
            return@handler
        }

        // Our own offhand cycling has to reach the server instantly, otherwise both swaps would be
        // released in the same bucket and look like a single duplicated action.
        if (isFlying() && packet is ServerboundPlayerActionPacket &&
            packet.action == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND
        ) {
            return@handler
        }

        // BlinkFly is literally "normal Blink with the scaffold on", so only placements can be
        // exempted - without that, telly bridging puts blocks the server never receives.
        if (isFlying() && flyInstantPlace &&
            (packet is ServerboundUseItemOnPacket || packet is ServerboundPlayerActionPacket)
        ) {
            return@handler
        }

        if (buckets.isEmpty()) {
            buckets.addLast(ArrayList())
        }

        buckets.last().add(packet)
        event.cancelEvent()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val localizedPlayer = player

        ticks++

        handleOffhandSwap()

        if (isFlying() && ticks < flyWarmup) {
            return@handler
        }

        buckets.addLast(ArrayList())
        realPos.add(localizedPlayer.position())

        if (buckets.size >= maxPackets || slowRelease && ticks % SLOW_RELEASE_INTERVAL == 0) {
            poll()
        }

        if (!antiAim) {
            emitTrail()
            return@handler
        }

        // Never dump the whole queue in a single tick - a burst like that is what gets you set back.
        var released = 0

        while (buckets.size >= ANTIAIM_MIN_BUCKETS && released < releasePerTick && isDangerousNearby()) {
            poll()
            released++
        }

        emitTrail()
    }

    /**
     * Marks the position the server still has with flame particles.
     *
     * A visible clone used to be spawned there, but a real player entity that overlaps with the
     * local player pushes it around - that is where the mysterious "blink gives speed" came from.
     */
    private fun emitTrail() {
        if (!particles) {
            return
        }

        val level = mc.level ?: return
        val position = realPos.firstOrNull() ?: return

        repeat(PARTICLES_PER_TICK) {
            level.addParticle(
                ParticleTypes.FLAME,
                position.x + Random.nextDouble(-0.35, 0.35),
                position.y + Random.nextDouble(0.1, 1.8),
                position.z + Random.nextDouble(-0.35, 0.35),
                0.0,
                0.01,
                0.0,
            )
        }
    }

    private fun isFlying(): Boolean = mode.activeMode.fly

    private fun activeScaffold(): ClientModule = if (scaffoldType.activeMode.scaffold2) {
        ModuleScaffold2
    } else {
        ModuleScaffold
    }

    /**
     * BlinkFly borrows a scaffold: it places the blocks that keep the player up while blink makes
     * sure the server does not see a single step of the trip.
     */
    private fun startFly() {
        activeScaffold().enabled = true
        flyActive = true

        chat(Component.literal("[BlinkFly] 脚手架已开启"))
    }

    private fun stopFly() {
        if (!flyActive) {
            return
        }

        flyActive = false

        // Blink would be pointless without the scaffold, so both always go down together.
        activeScaffold().enabled = false
    }

    /**
     * Shows how many ticks are currently held back, so the delay is actually verifiable in game.
     */
    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!showStatus) {
            return@handler
        }

        val context = event.context
        val held = buckets.size
        val seconds = String.format(Locale.ROOT, "%.2f", held / TICKS_PER_SECOND)

        val text = "Blink ${held}t (${seconds}s)"
        val width = mc.font.width(text)

        context.text(
            mc.font, text,
            context.guiWidth() / 2 - width / 2, context.guiHeight() / 2 + 40,
            0xFFFFFF, true
        )
    }

    /**
     * Cycles the main hand into the offhand and back, so the server keeps seeing small inventory
     * activity while the movement packets are held back.
     */
    private fun handleOffhandSwap() {
        if (!isFlying() || !offhandSwap) {
            offhandSwapped = false
            offhandNextTick = 0
            return
        }

        if (offhandNextTick == 0) {
            offhandNextTick = ticks + offhandSwapInterval
            return
        }

        if (ticks < offhandNextTick) {
            return
        }

        swapOffhand()

        offhandSwapped = !offhandSwapped
        offhandNextTick = ticks + (if (offhandSwapped) offhandSwapHold else offhandSwapInterval)
    }

    private fun swapOffhand() {
        val connection = mc.player?.connection ?: return

        connection.send(
            ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                BlockPos.ZERO,
                Direction.DOWN,
            ),
        )
    }

    private fun reset() {
        buckets.clear()
        buckets.addLast(ArrayList())
        realPos.clear()
        ticks = 0
        releasedPackets = 0
        offhandSwapped = false
        offhandNextTick = 0

        mc.player?.let { realPos.add(it.position()) }
    }

    private fun flushAll() {
        while (buckets.isNotEmpty()) {
            poll()
        }

        reset()
    }

    private fun poll() {
        val bucket = buckets.removeFirstOrNull() ?: return

        releasing = true

        try {
            for (packet in bucket) {
                sendPacketSilently(packet)
                releasedPackets++
            }
        } finally {
            releasing = false
        }

        if (realPos.isNotEmpty()) {
            realPos.removeAt(0)
        }
    }

    private fun isDangerousNearby(): Boolean {
        val level = mc.level ?: return false

        if (realPos.isEmpty()) {
            return false
        }

        for (entity in level.entitiesForRendering()) {
            if (isDangerous(entity)) {
                return true
            }
        }

        return false
    }

    private fun isDangerous(entity: Entity): Boolean {
        val origin = realPos.firstOrNull() ?: return false

        return when (entity) {
            is AbstractArrow -> arrows && isProjectileThreat(entity, ARROW_SIZE, ARROW_GRAVITY)
            is Snowball -> projectiles && isProjectileThreat(entity, THROWABLE_SIZE, THROWABLE_GRAVITY)
            is ThrownEgg -> projectiles && isProjectileThreat(entity, THROWABLE_SIZE, THROWABLE_GRAVITY)
            is PrimedTnt -> tnt && entity.fuse <= TNT_FUSE &&
                entity.distanceToSqr(origin) <= tntRange * tntRange
            // Our own clone is a player entity as well - it must never count as a threat, otherwise
            // the queue is drained down to the minimum every tick and blink does nothing at all.
            is Player -> players && entity !== mc.player &&
                entity.distanceToSqr(origin) <= playerRange * playerRange
            else -> false
        }
    }

    /**
     * Simulates the projectile along the positions that are still queued on the server and checks
     * whether its bounding box would ever touch the player box of one of those positions.
     */
    private fun isProjectileThreat(entity: Entity, size: Double, gravity: Double): Boolean {
        val level = mc.level ?: return false

        var x = entity.x
        var y = entity.y
        var z = entity.z

        var motionX = entity.deltaMovement.x
        var motionY = entity.deltaMovement.y
        var motionZ = entity.deltaMovement.z

        val queued = realPos.size.coerceAtMost(MAX_PREDICTION_TICKS)

        for (index in 0 until queued) {
            val position = realPos.getOrNull(index) ?: return false

            if (level.getBlockState(BlockPos.containing(x, y, z)).isSolid()) {
                return false
            }

            val projectileBox = AABB(x - size, y - size, z - size, x + size, y + size, z + size)
            val playerBox = AABB(
                position.x - PLAYER_WIDTH, position.y - PLAYER_HEIGHT, position.z - PLAYER_WIDTH,
                position.x + PLAYER_WIDTH, position.y + PLAYER_HEIGHT, position.z + PLAYER_WIDTH
            )

            if (projectileBox.intersects(playerBox)) {
                return true
            }

            x += motionX
            y += motionY
            z += motionZ

            if (level.getBlockState(BlockPos.containing(x, y, z)).liquid()) {
                motionX *= LIQUID_SLOWDOWN
                motionY *= LIQUID_SLOWDOWN
                motionZ *= LIQUID_SLOWDOWN
            } else {
                motionX *= AIR_SLOWDOWN
                motionY *= AIR_SLOWDOWN
                motionZ *= AIR_SLOWDOWN
            }

            motionY -= gravity
        }

        return false
    }

    private const val SLOW_RELEASE_INTERVAL = 10

    private const val TICKS_PER_SECOND = 20f

    /**
     * 2.5 seconds of blinking - longer windows almost always end up in a server side setback.
     */
    private const val MAX_BLINK_TICKS = 50

    private const val ANTIAIM_MIN_BUCKETS = 3

    private const val PARTICLES_PER_TICK = 6

    private const val MAX_PREDICTION_TICKS = 40

    private const val ARROW_SIZE = 1.2

    private const val ARROW_GRAVITY = 0.05

    private const val THROWABLE_SIZE = 0.25

    private const val THROWABLE_GRAVITY = 1.2

    private const val TNT_FUSE = 10

    private const val PLAYER_WIDTH = 0.6

    private const val PLAYER_HEIGHT = 2.2

    private const val LIQUID_SLOWDOWN = 0.6

    private const val AIR_SLOWDOWN = 0.99
}

/**
 * Blink can be used in two ways: the plain one that just delays everything, and the fly one
 * that borrows a scaffold and finishes as soon as the player jumps.
 */
class SouthsideBlinkMode(
    override val parent: ModeValueGroup<*>,
    name: String,
    val fly: Boolean,
) : Mode(name)

class BlinkScaffoldType(
    override val parent: ModeValueGroup<*>,
    name: String,
    val scaffold2: Boolean,
) : Mode(name)
