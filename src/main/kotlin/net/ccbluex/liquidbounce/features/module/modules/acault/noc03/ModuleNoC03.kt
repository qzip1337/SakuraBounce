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
package net.ccbluex.liquidbounce.features.module.modules.acault.noc03

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.PlayerMovementTickEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.common.ServerboundPongPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.util.Mth

/**
 * NoC03 - movement packet freeze.
 *
 * While enabled, every outgoing C03 (movement) packet is held back and the local player movement
 * tick is skipped, so the player neither walks nor falls - without touching the game timer.
 * Once the module is disabled every held packet is released immediately, because a delayed replay
 * would be rejected by the server's movement simulation.
 *
 * Looking around while frozen desyncs the server's view of our rotation (Grim's Hitboxes check
 * casts a ray with a stale yaw), so once the view turns further than [neckThreshold] degrees past
 * the last released rotation, a few held packets are let through early.
 */
object ModuleNoC03 : ClientModule(
    "NoC03", ModuleCategories.CUSTOM,
    aliases = listOf("NoMovement", "FreezeMovement")
) {

    /**
     * Also freeze the player locally. When disabled the player keeps moving locally and only the
     * server is held back (Blink style, falling is possible again).
     */
    private val freezeClient by boolean("FreezeClient", true)

    private val maxQueue by int("MaxQueue", 4096, 64..16384)
    private val notify by boolean("Notify", true)

    /**
     * Some anticheats compare every ping challenge with the pong replies (ACA's
     * `PacketAnalysis.parts.DuplicatePong`), so a second reply for the same id gets flagged.
     */
    private val pongGuard by boolean("PongGuard", true)

    /**
     * Keep our rendered head in sync with the camera while the aiStep is skipped, otherwise the
     * head model stays where it was and the body turns under it (the "twisted neck" look).
     */
    private val headSync by boolean("HeadSync", true)

    /**
     * Hold rotation packets too. Off by default: a stale server rotation makes Grim's Hitboxes
     * check cast its ray with an outdated yaw, which fails at random while attacking.
     */
    private val holdRotation by boolean("HoldRotation", false)

    /**
     * Release a few held packets whenever the view turns further than this past the last released
     * rotation, so the server never ends up with a completely stale yaw.
     */
    private val neckGuard by boolean("NeckGuard", true)
    private val neckThreshold by int("NeckThreshold", 30, 5..90, "°")
    private val neckBurst by int("NeckBurst", 3, 1..10, "packets")

    private val debug by boolean("Debug", false)

    private val queue = ArrayDeque<ServerboundMovePlayerPacket>()
    private var overflowed = false
    private var lastReleasedYaw = 0f

    /** Pong id -> tick it was answered at, used to drop repeated replies. */
    private val recentPongs = HashMap<Int, Int>()
    private var pingCounter = 0L
    private var pongCounter = 0L
    private var blockedPongs = 0L
    private var releasedByNeckGuard = 0L
    private var pendingRelease = 0
    private var debugBudgetTick = 0
    private var debugBudget = 0

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = EventPriorityConvention.FIRST_PRIORITY) { event ->
        val packet = event.packet

        if (event.origin == TransferOrigin.INCOMING) {
            if (packet is ClientboundPingPacket) {
                pingCounter++
                if (debug) {
                    debugChat("ping #$pingCounter id=${packet.id}")
                }
            }
            return@handler
        }

        if (event.origin != TransferOrigin.OUTGOING) {
            return@handler
        }

        if (packet is ServerboundPongPacket) {
            pongCounter++

            if (pongGuard) {
                val now = player.tickCount

                if (recentPongs.isNotEmpty()) {
                    recentPongs.entries.removeIf { it.value < now - PONG_GUARD_TICKS }
                }

                if (recentPongs.containsKey(packet.id)) {
                    event.cancelEvent()
                    blockedPongs++
                    if (debug) {
                        debugChat("blocked repeated pong id=${packet.id} (total $blockedPongs)")
                    }
                    return@handler
                }

                recentPongs[packet.id] = now
            }

            if (debug) {
                debugChat("pong #$pongCounter id=${packet.id}")
            }
            return@handler
        }

        if (packet !is ServerboundMovePlayerPacket) {
            return@handler
        }

        val lookOnly = packet is ServerboundMovePlayerPacket.Rot ||
            packet is ServerboundMovePlayerPacket.StatusOnly

        // Fresh server rotation is required for Grim's Hitboxes check.
        if (!holdRotation && lookOnly) {
            return@handler
        }

        event.cancelEvent()

        if (queue.size >= maxQueue) {
            if (!overflowed) {
                overflowed = true
                notifyBlocked("Queue is full ($maxQueue packets), oldest entries are kept.")
            }
            return@handler
        }

        queue.addLast(packet)
    }

    /**
     * Skips `LocalPlayer#aiStep` entirely: no input handling, no gravity, no movement, no position
     * packet. Head rotation is updated manually because `Player#aiStep` normally does that.
     */
    @Suppress("unused")
    private val movementTickHandler = handler<PlayerMovementTickEvent> { event ->
        if (!freezeClient) {
            return@handler
        }

        val movement = player.deltaMovement
        movement.x = 0.0
        movement.y = 0.0
        movement.z = 0.0

        if (player.isSprinting) {
            player.isSprinting = false
        }

        if (headSync) {
            player.yHeadRot = player.yRot
        }

        event.cancelEvent()
    }

    /**
     * Lets a few held packets out when the view turned too far since the last release. The server
     * then sees the intermediate rotations instead of one huge jump at the end of the freeze.
     */
    @Suppress("unused")
    private val neckGuardHandler = handler<GameTickEvent> {
        if (!freezeClient || !neckGuard || !holdRotation || queue.isEmpty()) {
            return@handler
        }

        if (Mth.abs(Mth.wrapDegrees(player.yRot - lastReleasedYaw)) >= neckThreshold) {
            lastReleasedYaw = player.yRot
            pendingRelease = neckBurst

            if (debug) {
                debugChat("neck guard scheduled $neckBurst packet(s)")
            }
        }

        // One packet per tick keeps Grim's TickTimer happy (max. one flying packet per tick).
        if (pendingRelease > 0) {
            release(1)
            pendingRelease--
            releasedByNeckGuard++
        }
    }

    private fun release(count: Int) {
        repeat(minOf(count, queue.size)) {
            network.send(queue.removeFirst())
        }
    }

    override fun onEnabled() {
        queue.clear()
        recentPongs.clear()
        overflowed = false
        lastReleasedYaw = player.yRot
        releasedByNeckGuard = 0L
        pendingRelease = 0
        pingCounter = 0L
        pongCounter = 0L
        blockedPongs = 0L

        if (notify) {
            chat(Component.literal("[NoC03] Holding every movement packet until disabled."))
        }
    }

    override fun onDisabled() {
        val held = queue.size
        queue.clear()
        recentPongs.clear()
        overflowed = false

        if (held == 0 || !freezeClient) {
            return
        }

        // The queue must never be dumped: the server disconnects with "invalid player movement" as
        // soon as two position packets arrive within the same server tick, and a burst of them also
        // trips Grim's Timer/TickTimer checks. Only the newest state matters, so the whole queue
        // collapses into a single packet at the current position.
        network.send(
            ServerboundMovePlayerPacket.PosRot(
                player.position(),
                player.yRot,
                player.xRot,
                player.onGround(),
                player.horizontalCollision,
            ),
        )

        if (notify) {
            chat(Component.literal("[NoC03] Released the final movement packet ($held held)."))
        }
    }

    private fun debugChat(message: String) {
        val now = player.tickCount

        if (now - debugBudgetTick > 20) {
            debugBudgetTick = now
            debugBudget = DEBUG_LOGS_PER_SECOND
        }

        if (debugBudget <= 0) {
            return
        }

        debugBudget--
        chat(Component.literal("[NoC03] $message"))
    }

    private fun notifyBlocked(message: String) {
        if (notify) {
            chat(Component.literal("[NoC03] $message"))
        }
    }

    private const val PONG_GUARD_TICKS = 200
    private const val DEBUG_LOGS_PER_SECOND = 20

}
