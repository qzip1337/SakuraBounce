/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.autodistance

import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Keeps a minimum distance to the KillAura target: walking backwards when the target gets too
 * close and blocking forward movement while we are inside the comfort zone.
 */
object ModuleAutoDistance : ClientModule("AutoDistance", ModuleCategories.COMBAT) {

    private val minDistance by float("MinDistance", 8f, 0.5f..16f, "blocks")
    private val rotate by boolean("Rotate", true)
    private val voidSafe by boolean("VoidSafe", true)

    private var retreating = false
    private var forwardLocked = false

    @Suppress("unused")
    private val movementHandler = handler<MovementInputEvent> { event ->
        val player = mc.player ?: return@handler
        val target = resolveTarget(player) ?: run {
            reset()
            return@handler
        }

        val deltaX = target.x - player.x
        val deltaZ = target.z - player.z
        val distance = sqrt(deltaX * deltaX + deltaZ * deltaZ)
        val input = event.directionalInput

        if (distance < minDistance) {
            retreating = true
        }

        if (retreating) {
            if (distance >= minDistance + 0.15) {
                retreating = false
            } else {
                if (!voidSafe || safeToRetreat(player, deltaX, deltaZ)) {
                    if (rotate) {
                        face(player, deltaX, deltaZ)
                    }

                    event.directionalInput = DirectionalInput(false, true, input.left, input.right)
                    return@handler
                }

                event.directionalInput = DirectionalInput(false, input.backwards, input.left, input.right)
                return@handler
            }
        }

        if (distance <= minDistance + 0.4) {
            forwardLocked = true
        } else if (distance > minDistance + 0.8) {
            forwardLocked = false
        }

        if (forwardLocked) {
            event.directionalInput = DirectionalInput(false, input.backwards, input.left, input.right)
        }
    }

    private fun resolveTarget(player: LocalPlayer) = if (ModuleKillAura.running) {
        ModuleKillAura.targetTracker.target?.takeIf { it.isAlive && it != player }
    } else {
        null
    }

    private fun reset() {
        retreating = false
        forwardLocked = false
    }

    override fun onDisabled() = reset()

    /**
     * Only retreat if there is actually ground behind us - stopping at the edge of the void is
     * better than walking into it.
     */
    private fun safeToRetreat(player: LocalPlayer, deltaX: Double, deltaZ: Double): Boolean {
        val distance = sqrt(deltaX * deltaX + deltaZ * deltaZ)
        if (distance < 1.0E-4) return false

        val x = player.x - deltaX / distance * 0.8
        val z = player.z - deltaZ / distance * 0.8
        val level = player.level()

        val feet = BlockPos.containing(x, player.y - 0.2, z)
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty) return true

        val below = feet.below()
        return !level.getBlockState(below).getCollisionShape(level, below).isEmpty
    }

    private fun face(player: LocalPlayer, deltaX: Double, deltaZ: Double) {
        player.setYRot((Math.toDegrees(atan2(deltaZ, deltaX)) - 90.0).toFloat())
    }
}
