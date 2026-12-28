/* acault - a LiquidBounce fork */
package net.ccbluex.liquidbounce.features.module.modules.acault.lagbreak

import net.ccbluex.liquidbounce.event.events.BlinkPacketEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.blink.BlinkManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.utils.combat.findEnemy
import net.ccbluex.liquidbounce.utils.entity.moving
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import net.minecraft.util.Mth
import net.minecraft.world.entity.LivingEntity
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Port of Rise's LagBreak (Lag Range).
 *
 * Delays outgoing packets (through [BlinkManager]) as long as a target is nearby and releases
 * them when we attack, take damage, get too far away or hit the lag tick limit.
 */
@Suppress("unused", "TooManyFunctions")
object ModuleLagBreak : ClientModule(
    "LagBreak",
    ModuleCategories.COMBAT,
    aliases = listOf("LagRange", "FakeLagRange")
) {

    private val maxLagTicks by int("MaxLagTicks", 9, 1..40, "ticks")
    private val range by float("Range", 10f, 8f..15f, "blocks")
    private val minimumRange by float("MinimumRange", 0f, 0f..3f, "blocks")
    private val dispatchOnAttack by boolean("DispatchOnAttack", true)
    private val dispatchOnHurtime by boolean("DispatchOnHurtime", false)
    private val teleportCooldown by int("TeleportCooldown", 2, 0..10, "ticks")

    private var blinkStartTick = 0
    private var pendingDispatch = false
    private var lagging = false
    private var ticksSinceTeleport = 0

    private val blinkTicks: Int
        get() = player.tickCount - blinkStartTick - 1

    override fun onEnabled() {
        mc.player?.let { blinkStartTick = it.tickCount }
        pendingDispatch = false
        lagging = false
        ticksSinceTeleport = teleportCooldown
    }

    override fun onDisabled() {
        pendingDispatch = false
        lagging = false
        if (BlinkManager.isLagging) {
            BlinkManager.flush(TransferOrigin.OUTGOING)
        }
    }

    /*
     * Runs on the client tick instead of PlayerNetworkMovementTickEvent: the latter only fires
     * while LocalPlayer.sendPosition() runs, so becoming a passenger (or dying/respawning)
     * would freeze the state machine and leave every outgoing packet queued forever (a
     * "ghost" state where we can neither hit nor be hit).
     */
    private val tickHandler = handler<GameTickEvent> {
        onTick()
    }

    private val worldChangeHandler = handler<WorldChangeEvent> {
        pendingDispatch = false
        lagging = false
        if (BlinkManager.isLagging) {
            BlinkManager.flush(TransferOrigin.OUTGOING)
        }
        mc.player?.let { blinkStartTick = it.tickCount }
    }

    private val blinkPacketHandler = handler<BlinkPacketEvent> { event ->
        if (event.origin == TransferOrigin.OUTGOING && lagging && event.packet != null) {
            event.action = BlinkManager.Action.QUEUE
        }
    }

    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin == TransferOrigin.INCOMING) {
            if (event.packet is ClientboundPlayerPositionPacket) {
                ticksSinceTeleport = 0
            }
        } else if (dispatchOnAttack && event.packet is ServerboundAttackPacket && blinkTicks > 0) {
            pendingDispatch = true
        }
    }

    private fun onTick() {
        if (mc.player == null || mc.level == null) {
            if (lagging || BlinkManager.isLagging) {
                BlinkManager.flush(TransferOrigin.OUTGOING)
            }
            lagging = false
            pendingDispatch = false
            return
        }

        if (ticksSinceTeleport < teleportCooldown) {
            ticksSinceTeleport++
        }

        val currentBlinkTicks = blinkTicks
        val target = findTarget()
        val distance = target?.let { player.distanceTo(it).toDouble() } ?: Double.MAX_VALUE

        if (shouldRelease(currentBlinkTicks, target, distance) || pendingDispatch) {
            dispatchBlink()
            return
        }

        lagging = currentBlinkTicks > 0
    }

    private fun shouldRelease(currentBlinkTicks: Int, target: LivingEntity?, distance: Double): Boolean {
        if (currentBlinkTicks >= maxLagTicks || ModuleScaffold.running) {
            return true
        }

        if (!player.moving || target == null) {
            return true
        }

        if (distance > range || ticksSinceTeleport < teleportCooldown) {
            return true
        }

        if (distance < minimumRange || (dispatchOnHurtime && player.hurtTime < 2)) {
            return true
        }

        if (!dispatchOnAttack) {
            val speed = hypot(player.deltaMovement.x, player.deltaMovement.z)
            if (distance <= 3.0 + speed / 2.0) {
                return true
            }

            val randomDelay = Random.nextInt(9, 16)
            if (currentBlinkTicks >= randomDelay && !isLookingAtPlayer(target, 12f, 20f)) {
                return true
            }
        }

        return false
    }

    private fun dispatchBlink() {
        if (BlinkManager.isLagging) {
            BlinkManager.flush(TransferOrigin.OUTGOING)
        }

        blinkStartTick = player.tickCount
        lagging = false
        pendingDispatch = false
    }

    private fun findTarget(): LivingEntity? = world.findEnemy(0f, range) as? LivingEntity

    private fun isLookingAtPlayer(entity: LivingEntity, horizontalTolerance: Float, verticalTolerance: Float): Boolean {
        val dx = player.x - entity.x
        val dz = player.z - entity.z
        val dy = player.eyePosition.y - entity.eyePosition.y

        val targetYaw = Math.toDegrees(atan2(dz, dx)).toFloat() - 90f
        val targetPitch = (-Math.toDegrees(atan2(dy, sqrt(dx * dx + dz * dz)))).toFloat()

        return abs(Mth.wrapDegrees(entity.yRot - targetYaw)) <= horizontalTolerance &&
            abs(Mth.wrapDegrees(entity.xRot - targetPitch)) <= verticalTolerance
    }

}
