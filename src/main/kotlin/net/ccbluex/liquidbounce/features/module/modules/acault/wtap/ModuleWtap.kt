/*
 * acault - a LiquidBounce fork
 */

package net.ccbluex.liquidbounce.features.module.modules.acault.wtap

import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.world.effect.MobEffects

/**
 * WTap - port of OpenMyau's Wtap: after attacking while sprinting, briefly releases the
 * forward key to reset sprint (W-tap) so the knockback is dealt with the sprint bonus again.
 */
object ModuleWtap : ClientModule("WTap", ModuleCategories.COMBAT, aliases = listOf("Wtap")) {

    private val delay by float("Delay", 5.5f, 0f..10f, "ticks")
    private val duration by float("Duration", 1.5f, 1f..5f, "ticks")

    private var active = false
    private var stopForward = false
    private var delayTicks = 0f
    private var durationTicks = 0f
    private var lastAttackTime = 0L

    override fun onEnabled() {
        reset()
        lastAttackTime = 0L
    }

    override fun onDisabled() {
        reset()
    }

    private fun reset() {
        active = false
        stopForward = false
        delayTicks = 0f
        durationTicks = 0f
    }

    @Suppress("unused")
    private val attackHandler = handler<AttackEntityEvent> {
        val player = mc.player ?: return@handler
        if (!enabled || active) return@handler
        if (!player.isSprinting) return@handler
        if (System.currentTimeMillis() - lastAttackTime < ATTACK_COOLDOWN_MS) return@handler

        lastAttackTime = System.currentTimeMillis()
        active = true
        stopForward = false
        delayTicks = delay
        durationTicks = duration
    }

    @Suppress("unused")
    private val inputHandler = handler<MovementInputEvent> { event ->
        if (!active) return@handler

        if (!stopForward && !canTrigger(event.directionalInput)) {
            reset()
            return@handler
        }

        if (delayTicks > 0f) {
            delayTicks -= 1f
            return@handler
        }

        if (durationTicks > 0f) {
            durationTicks -= 1f
            stopForward = true
            val input = event.directionalInput
            event.directionalInput = DirectionalInput(
                forwards = false,
                backwards = input.backwards,
                left = input.left,
                right = input.right,
            )
        }

        if (durationTicks <= 0f) {
            active = false
        }
    }

    private fun canTrigger(input: DirectionalInput): Boolean {
        val player = mc.player ?: return false
        if (!input.forwards) return false
        if (player.horizontalCollision) return false
        if (player.foodData.foodLevel <= 6 && !player.abilities.mayfly) return false
        if (player.isSprinting) return true
        if (player.isUsingItem) return false
        if (player.hasEffect(MobEffects.BLINDNESS)) return false
        return mc.options.keySprint.isDown
    }
}

private const val ATTACK_COOLDOWN_MS = 500L
