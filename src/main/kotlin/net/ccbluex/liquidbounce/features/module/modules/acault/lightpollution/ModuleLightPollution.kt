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

package net.ccbluex.liquidbounce.features.module.modules.acault.lightpollution

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * LightPollution
 *
 * Snow particles for the sky that look more like real snowflakes than the vanilla ones: every flake is a
 * six armed star with a soft glow around it, they fall slowly and twinkle. This is a purely visual module.
 */
object ModuleLightPollution : ClientModule("LightPollution", ModuleCategories.RENDER) {

    private val amount by int("Amount", 90, 10..400)

    private val range by float("Range", 30.0F, 8.0F..80.0F, "blocks")

    private val height by float("Height", 20.0F, 4.0F..64.0F, "blocks")

    private val size by float("Size", 1.4F, 0.4F..4.0F)

    private val fallSpeed by float("FallSpeed", 0.06F, 0.01F..0.5F, "b/t")

    private val drift by float("Drift", 0.02F, 0.0F..0.2F, "b/t")

    private val twinkleSpeed by float("TwinkleSpeed", 1.0F, 0.1F..5.0F)

    private val spinSpeed by float("SpinSpeed", 0.5F, 0.0F..3.0F)

    private val glow by int("Glow", 2, 0..4)

    private val blueTint by float("BlueTint", 0.35F, 0.0F..1.0F)

    private class Flake(
        var position: Vec3,
        var scale: Float,
        var phase: Float,
        var rotation: Float,
        var fall: Float,
    )

    private val flakes = ArrayList<Flake>(400)

    override fun onEnabled() {
        flakes.clear()
    }

    override fun onDisabled() {
        flakes.clear()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val level = mc.level

        if (level == null) {
            flakes.clear()
            return@handler
        }

        if (flakes.size != amount) {
            flakes.clear()
        }

        while (flakes.size < amount) {
            flakes.add(spawnFlake(above = true))
        }

        val iterator = flakes.listIterator()

        while (iterator.hasNext()) {
            val flake = iterator.next()
            val next = flake.position.add(
                (random.nextDouble() - 0.5) * drift * 2.0,
                -flake.fall.toDouble(),
                (random.nextDouble() - 0.5) * drift * 2.0
            )

            flake.rotation += flake.phase
            flake.position = next

            val relative = next.subtract(player.position())

            if (relative.y < -10.0 || sqrt(relative.x * relative.x + relative.z * relative.z) > range * 1.6) {
                iterator.remove()
            }
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (flakes.isEmpty() || mc.level == null) {
            return@handler
        }

        val context = event.context
        val time = (player.tickCount + event.tickDelta).toFloat()

        for (flake in flakes) {
            drawFlake(context, flake, time)
        }
    }

    private fun spawnFlake(above: Boolean): Flake {
        val radius = range * sqrt(random.nextDouble())
        val angle = random.nextDouble() * PI * 2.0
        val x = player.x + cos(angle) * radius
        val z = player.z + sin(angle) * radius
        val y = if (above) {
            player.y + height.toDouble() * (0.4 + random.nextDouble() * 0.6)
        } else {
            player.y + height.toDouble() * random.nextDouble()
        }

        return Flake(
            position = Vec3(x, y, z),
            scale = size * (0.55 + random.nextDouble() * 0.9).toFloat(),
            phase = (random.nextDouble() * PI * 2.0).toFloat(),
            rotation = (random.nextDouble() * 360.0).toFloat(),
            fall = fallSpeed * (0.6 + random.nextDouble() * 0.8).toFloat()
        )
    }

    private fun drawFlake(context: GuiGraphicsExtractor, flake: Flake, time: Float) {
        val screen = WorldToScreen.calculateScreenPos(flake.position) ?: return

        val distance = player.position().distanceTo(flake.position)
        val scale = flake.scale * 26.0F / distance.toFloat().coerceAtLeast(2.0F)

        if (scale < 0.35F) {
            return
        }

        val twinkle = 0.6F + 0.4F * sin(time * twinkleSpeed * 0.35F + flake.phase)
        val glowCount = (glow * 4).toInt()
        val alpha = ((1.0F - (distance / (range * 1.6)).toFloat().coerceIn(0.0F, 0.85F)) * 255.0F *
            twinkle).toInt().coerceIn(0, 255)

        if (alpha <= 3) {
            return
        }

        if (glowCount > 0) {
            drawGlow(context, screen.x, screen.y, scale, alpha, glowCount)
        }

        drawArms(context, screen.x, screen.y, scale, alpha, flake.rotation * spinSpeed)
    }

    private fun drawGlow(
        context: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        scale: Float,
        alpha: Int,
        glowCount: Int,
    ) {
        val centerX = x.toInt()
        val centerY = y.toInt()
        val outer = (scale * 4.5F).toInt().coerceAtLeast(2)

        for (layer in glowCount downTo 1) {
            val fraction = layer.toFloat() / glowCount
            val spread = (outer * fraction).toInt().coerceAtLeast(1)
            // Outer layers are dimmer, the innermost layer is the brightest part of the halo.
            val layerAlpha = (alpha * (1.0F - fraction) * 0.28F).toInt().coerceIn(0, 255)

            if (layerAlpha <= 2) {
                continue
            }

            context.fill(
                centerX - spread, centerY - spread,
                centerX + spread, centerY + spread,
                withAlpha(0xFFFFFFFF.toInt(), layerAlpha)
            )
        }
    }

    private fun drawArms(
        context: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        scale: Float,
        alpha: Int,
        rotation: Float,
    ) {
        val pose = context.pose()
        val length = (scale * 3.2F).coerceAtLeast(1.5F)
        val thickness = (scale * 0.45F).coerceAtLeast(0.8F)

        pose.pushMatrix()
        pose.translate(x, y)
        pose.rotate(rotation * 0.02F)

        for (arm in 0 until 6) {
            pose.pushMatrix()
            pose.rotate((arm * 60.0F) * (PI.toFloat() / 180.0F))
            context.fill(
                (length * 0.08F).toInt(), (-thickness).toInt(),
                (length * 0.08F).toInt() + length.toInt().coerceAtLeast(1), thickness.toInt().coerceAtLeast(1),
                withAlpha(0xFFFFFFFF.toInt(), alpha)
            )
            pose.popMatrix()
        }

        pose.popMatrix()
    }

    private fun withAlpha(color: Int, alpha: Int): Int {
        val red = (color shr 16 and 0xFF)
        val green = (color shr 8 and 0xFF)
        val blue = color and 0xFF
        val tinted = if (blueTint <= 0.0F) {
            color
        } else {
            val tintedRed = (red * (1.0F - blueTint * 0.3F)).toInt().coerceIn(0, 255)
            val tintedGreen = (green * (1.0F - blueTint * 0.12F)).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (tintedRed shl 16) or (tintedGreen shl 8) or blue
        }

        return (alpha shl 24) or (tinted and 0x00FFFFFF)
    }

    private val random: ThreadLocalRandom
        get() = ThreadLocalRandom.current()

}
