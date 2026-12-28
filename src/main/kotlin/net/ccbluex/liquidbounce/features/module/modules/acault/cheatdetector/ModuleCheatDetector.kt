package net.ccbluex.liquidbounce.features.module.modules.acault.cheatdetector

import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.client.chat
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.tags.ItemTags
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemUseAnimation
import net.minecraft.world.phys.Vec3

/**
 * Watches the players around us and reports movement / combat behaviour that only cheats produce.
 *
 * Ported from the Quarter client ("CheatDetector") and rewritten for the 26.3 API.
 */
object ModuleCheatDetector : ClientModule("CheatDetector", ModuleCategories.CUSTOM) {
    private val alerts by boolean("Alerts", true)
    private val alertCooldown by int("AlertCooldown", 1_200, 0..10_000, "ms")
    private val ignoreMembers by boolean("IgnoreMembers", true)
    private val debug by boolean("Debug", false)

    private val players = HashMap<UUID, PlayerData>()
    private val lastAlert = HashMap<String, Long>()

    private val tickHandler = handler<GameTickEvent> {
        val world = mc.level ?: run {
            players.clear()
            return@handler
        }

        val tracked = world.players().filter { it !== player }
        players.keys.retainAll(tracked.mapTo(HashSet()) { it.uuid })

        for (entity in tracked) {
            players.getOrPut(entity.uuid) { PlayerData(this, entity) }.update()
        }
    }

    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.INCOMING) {
            return@handler
        }

        val motion = event.packet as? ClientboundSetEntityMotionPacket ?: return@handler
        val target = players.values.firstOrNull { it.entity.id == motion.id() } ?: return@handler
        target.onVelocityPacket(motion.movement())
    }

    override fun onDisabled() {
        players.clear()
        lastAlert.clear()
    }

    @Suppress("unused")
    internal fun report(data: PlayerData, check: String, type: String) {
        val name = data.entity.gameProfile.name
        val key = "$name|$check|$type"
        val now = System.currentTimeMillis()

        if (now - (lastAlert[key] ?: 0L) < alertCooldown) {
            return
        }

        lastAlert[key] = now

        if (debug) {
            chat(Component.literal("§7[CheatDetector] §f$key"))
        }

        if (!alerts) {
            return
        }

        chat(Component.literal("§c[CheatDetector] §e$name §7failed §c$check §7($type)"))
    }

    /**
     * Everything we know about one remote player, sampled once per tick.
     */
    internal class PlayerData(private val module: ModuleCheatDetector, val entity: Player) {
        val name: String = entity.gameProfile.name

        private var lastPos: Vec3 = entity.position()
        private var velocity: Vec3 = Vec3.ZERO

        var horizontalSpeed = 0.0
            private set
        var deltaY = 0.0
            private set

        var onGround = false
            private set
        private var airTicks = 0
        private var riseTicks = 0
        private var ticksExisted = 0
        private var usingItemTicks = 0
        private var hurtTicks = 0
        private var lastHurtTime = 0
        private var ticksSinceHurt = 999

        private var speedBuffer = 0.0
        private var flightBuffer = 0.0
        private var towerBuffer = 0.0
        private var autoBlockABuffer = 0.0
        private var autoBlockBBuffer = 0.0
        private var velocityBuffer = 0.0

        fun update() {
            if (ignoreMembers && (IrcRoster.isMember(entity) || ProtectedPlayers.isProtected(entity))) {
                reset()
                return
            }

            val current = entity.position()
            val delta = current.subtract(lastPos)
            lastPos = current

            horizontalSpeed = Math.hypot(delta.x, delta.z)
            deltaY = delta.y
            onGround = entity.onGround()
            ticksExisted++

            if (onGround) {
                airTicks = 0
            } else {
                airTicks++
            }

            riseTicks = if (deltaY > 0.02) riseTicks + 1 else 0

            if (entity.isUsingItem) usingItemTicks++ else usingItemTicks = 0

            hurtTicks = entity.hurtTime
            if (hurtTicks > lastHurtTime) {
                ticksSinceHurt = 0
            } else {
                ticksSinceHurt++
            }
            lastHurtTime = hurtTicks

            if (ticksExisted > 20) {
                checkSpeed()
                checkFlight()
                checkTower()
                checkAutoBlock()
                checkVelocity()
            }

            velocity = velocity.scale(0.6)
        }

        private fun reset() {
            lastPos = entity.position()
            speedBuffer = 0.0
            flightBuffer = 0.0
            towerBuffer = 0.0
            autoBlockABuffer = 0.0
            autoBlockBBuffer = 0.0
            velocityBuffer = 0.0
        }

        fun onVelocityPacket(motion: Vec3) {
            velocity = motion
        }

        private fun checkSpeed() {
            // Ground sprint is 0.286 blocks per tick; potions, ice, slime and vehicles are legit sources.
            val limit = when {
                entity.isInWater || entity.isInLava -> return
                entity.vehicle != null -> return
                entity.hasEffect(MobEffects.SPEED) -> 0.62
                else -> 0.44
            }

            if (!onGround || airTicks > 2) {
                speedBuffer = (speedBuffer - 0.05).coerceAtLeast(0.0)
                return
            }

            if (horizontalSpeed > limit) {
                speedBuffer += 1.0
                if (speedBuffer >= 3.0) {
                    module.report(this, "Speed", "Limit")
                    speedBuffer = 0.0
                }
            } else {
                speedBuffer = (speedBuffer - 0.2).coerceAtLeast(0.0)
            }
        }

        private fun checkFlight() {
            if (entity.isFallFlying || entity.isInWater || entity.isInLava || entity.isPassenger) {
                flightBuffer = (flightBuffer - 0.2).coerceAtLeast(0.0)
                return
            }

            if (airTicks > 10 && deltaY > -0.01 && horizontalSpeed > 0.0) {
                flightBuffer += 1.0
                if (flightBuffer >= 3.0) {
                    module.report(this, "Flight", "Prediction")
                    flightBuffer = 0.0
                }
            } else {
                flightBuffer = (flightBuffer - 0.1).coerceAtLeast(0.0)
            }
        }

        private fun checkTower() {
            // Rising for many ticks without a jump impulse is the classic scaffold/tower signature.
            if (riseTicks > 6 && airTicks > 1) {
                towerBuffer += 1.0
                if (towerBuffer >= 4.0) {
                    module.report(this, "Tower", "Scaffold")
                    towerBuffer = 0.0
                    riseTicks = 0
                }
            } else {
                towerBuffer = (towerBuffer - 0.25).coerceAtLeast(0.0)
            }
        }

        private fun checkAutoBlock() {
            val held = entity.mainHandItem
            if (held.isEmpty || !entity.isUsingItem) {
                autoBlockABuffer = (autoBlockABuffer - 0.1).coerceAtLeast(0.0)
                autoBlockBBuffer = 0.0
                return
            }

            val animation = held.useAnimation
            val allowedTicks = when {
                animation == ItemUseAnimation.BLOCK -> 4
                held.`is`(ItemTags.SWORDS) -> 1
                animation == ItemUseAnimation.EAT -> 1
                animation == ItemUseAnimation.DRINK -> 1
                else -> 1
            }

            if (usingItemTicks > allowedTicks) {
                autoBlockABuffer += 1.0
                if (autoBlockABuffer > 2.0) {
                    module.report(this, "AutoBlock", "A")
                    autoBlockABuffer = 0.0
                }
            } else {
                autoBlockABuffer = (autoBlockABuffer - 0.1).coerceAtLeast(0.0)
            }

            if (usingItemTicks > 1 && entity.isSprinting && held.`is`(ItemTags.SWORDS)) {
                autoBlockBBuffer += 1.0
                if (autoBlockBBuffer >= 4.0) {
                    module.report(this, "AutoBlock", "B")
                    autoBlockBBuffer = 0.0
                }
            }
        }

        private fun checkVelocity() {
            if (ticksSinceHurt > 6 || ticksSinceHurt == 0) {
                return
            }

            val knocked = velocity.horizontalDistance() > 0.05 || abs(velocity.y) > 0.05

            if (knocked && horizontalSpeed < 0.06 && onGround) {
                velocityBuffer += 1.0
                if (velocityBuffer >= 2.0) {
                    module.report(this, "Velocity", "Cancel")
                    velocityBuffer = 0.0
                }
            } else {
                velocityBuffer = (velocityBuffer - 0.2).coerceAtLeast(0.0)
            }
        }
    }

    @Suppress("unused")
    private fun format(value: Double): String = String.format(Locale.ROOT, "%.2f", value)
}
