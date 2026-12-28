/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.viapacketfix

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.phys.Vec3
import kotlin.math.sqrt

/**
 * Fixes block placement / rotation desync that shows up when the server is a different
 * protocol version than the client (e.g. ViaFabricPlus letting a 26.3 client join a 1.21 server).
 *
 * This is a rewrite of GP.Pro's module of the same name. The original cancels incoming position
 * packets during jumps and while standing on non-full blocks - which permanently desyncs the
 * client from the server and is exactly what makes simulation based anticheats flag you.
 * Instead of fighting the server we only:
 *  - drop placements the server would reject anyway (out of interaction range, ghost blocks), and
 *  - make sure the rotation the server knows about actually matches the block we interact with,
 *    at most once per tick.
 */
object ModuleViaPacketFix : ClientModule("ViaPacketFix", ModuleCategories.CUSTOM) {

    private val placeTimingFix by boolean("PlaceTimingFix", true)
    private val reachTolerance by float("ReachTolerance", 0.25f, 0f..2f, "blocks")
    private val rotationSync by boolean("RotationSync", true)
    private val syncThreshold by float("SyncThreshold", 4f, 1f..40f, "°")
    private val notifySetback by boolean("NotifySetback", false)
    private val debug by boolean("Debug", false)

    private var lastSyncTick = Int.MIN_VALUE
    private var rejectedPlacements = 0
    private var syncedRotations = 0
    private var setbacks = 0
    private var lastSetbackNotice = 0L

    @Suppress("unused")
    private val outgoingHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING || event.isCancelled) return@handler

        val packet = event.packet as? ServerboundUseItemOnPacket ?: return@handler
        val player = mc.player ?: return@handler

        val hit = packet.hitResult()
        val eye = player.eyePosition
        val allowedReach = player.blockInteractionRange() + reachTolerance

        if (placeTimingFix && hit.location.distanceToSqr(eye) > allowedReach * allowedReach) {
            event.cancelEvent()
            rejectedPlacements++
            debugMessage(
                "dropped placement at ${format(sqrt(hit.location.distanceToSqr(eye)))} blocks " +
                    "(allowed ${format(allowedReach)})"
            )
            return@handler
        }

        if (rotationSync) {
            syncRotation(hit.location, eye)
        }
    }

    /**
     * Sends exactly one rotation packet per tick when the rotation the server currently knows
     * about does not point at the block we are interacting with. Without this the server either
     * rejects the placement or flags it as an impossible interaction.
     */
    private fun syncRotation(target: Vec3, eye: Vec3) {
        val player = mc.player ?: return

        // another module is already driving our rotation - it will sync on its own
        if (RotationManager.currentRotation != null) return
        if (lastSyncTick == player.tickCount) return

        val required = Rotation.lookingAt(target, eye)
        val delta = RotationManager.serverRotation.rotationDeltaLengthTo(required)
        if (delta <= syncThreshold) return

        sendPacketSilently(
            ServerboundMovePlayerPacket.Rot(
                required.yaw,
                required.pitch,
                player.onGround(),
                player.horizontalCollision
            )
        )
        lastSyncTick = player.tickCount
        syncedRotations++
        debugMessage("rotation synced by ${format(delta.toDouble())}°")
    }

    @Suppress("unused")
    private val incomingHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) return@handler
        if (event.packet !is ClientboundPlayerPositionPacket) return@handler

        setbacks++
        if (!notifySetback) return@handler

        val now = System.currentTimeMillis()
        if (now - lastSetbackNotice < 5_000L) return@handler

        lastSetbackNotice = now
        chat("§9[ViaPacketFix] §7server corrected your position $setbacks time(s)", this)
    }

    override fun onDisabled() {
        lastSyncTick = Int.MIN_VALUE
        rejectedPlacements = 0
        syncedRotations = 0
        setbacks = 0
    }

    private fun debugMessage(message: String) {
        if (debug) {
            chat("§9[ViaPacketFix] §7$message", this)
        }
    }

    private fun format(value: Double): String = "%.2f".format(value)
}
