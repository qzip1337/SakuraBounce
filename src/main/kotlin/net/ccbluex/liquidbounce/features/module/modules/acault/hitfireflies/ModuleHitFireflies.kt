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

package net.ccbluex.liquidbounce.features.module.modules.acault.hitfireflies

import net.ccbluex.liquidbounce.event.events.AttackEntityEvent
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.drawConvexPolygon
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.render.WorldToScreen
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * HitFireflies
 *
 * Every hit bursts a small swarm of round, glowing firefly lights out of the target. The lights fly away
 * from the body, flutter, twinkle and fade out. Purely visual, no gameplay influence.
 */
object ModuleHitFireflies : ClientModule(
    "HitFireflies",
    ModuleCategories.RENDER,
    aliases = listOf("HitSparkles", "Firefly")
) {

    private val color by color("Color", Color4b(190, 255, 140, 255))

    private val count by int("Count", 16, 1..50)

    private val lifetime by int("Lifetime", 26, 5..100, "ticks")

    private val spread by float("Spread", 0.15F, 0.0F..1.5F, "blocks")

    private val speed by float("Speed", 0.14F, 0.0F..0.40F, "b/t")

    private val rise by float("Rise", 0.012F, -0.05F..0.10F, "b/t")

    private val size by float("Size", 1.4F, 0.3F..4.0F)

    private val glow by int("Glow", 1, 0..3)

    private val twinkleSpeed by float("TwinkleSpeed", 1.2F, 0.1F..5.0F)

    private val maxDistance by float("MaxDistance", 24.0F, 4.0F..64.0F, "blocks")

    private val chance by float("Chance", 100.0F, 1.0F..100.0F, "%")

    private class Firefly(
        var position: Vec3,
        var previousPosition: Vec3,
        var velocity: Vec3,
        val flutterAxis: Vec3,
        val phase: Float,
        val scale: Float,
        val maxAge: Int,
    ) {

        var age: Int = 0

    }

    private val fireflies = ArrayList<Firefly>(256)

    override fun onEnabled() {
        fireflies.clear()
    }

    override fun onDisabled() {
        fireflies.clear()
    }

    @Suppress("unused")
    private val attackHandler = handler<AttackEntityEvent> { event ->
        if (random.nextFloat() * 100.0F > chance) {
            return@handler
        }

        val box = event.entity.boundingBox
        val center = box.center
        val radius = (box.xsize + box.zsize).toFloat() * 0.25F + 0.05F

        repeat(count) {
            // Pick a random point on the surface of the body and shoot the light straight away from it
            val direction = randomDirection()
            val origin = center.add(direction.scale((radius + spread).toDouble()))

            val velocity = direction.scale(
                (speed * (0.85 + random.nextDouble() * 0.9)).toDouble()
            ).add(
                (random.nextDouble() - 0.5) * 0.02,
                (random.nextDouble() - 0.5) * 0.02,
                (random.nextDouble() - 0.5) * 0.02
            )

            fireflies.add(
                Firefly(
                    position = origin,
                    previousPosition = origin,
                    velocity = velocity,
                    flutterAxis = perpendicular(direction),
                    phase = (random.nextDouble() * PI * 2.0).toFloat(),
                    scale = size * (0.7 + random.nextDouble() * 0.7).toFloat(),
                    maxAge = (lifetime * (0.75 + random.nextDouble() * 0.5)).toInt().coerceAtLeast(4)
                )
            )
        }

        while (fireflies.size > 512) {
            fireflies.removeAt(0)
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        val iterator = fireflies.listIterator()

        while (iterator.hasNext()) {
            val firefly = iterator.next()
            firefly.age++

            if (firefly.age >= firefly.maxAge) {
                iterator.remove()
                continue
            }

            firefly.previousPosition = firefly.position

            // Flutter: a small sideways wiggle so the light looks alive instead of flying in a straight line
            val flutter = sin(firefly.age * FLUTTER_FREQUENCY + firefly.phase) * FLUTTER_STRENGTH
            firefly.velocity = firefly.velocity.scale(0.955)
                .add(firefly.flutterAxis.scale(flutter.toDouble()))
                .add(0.0, rise.toDouble(), 0.0)
            firefly.position = firefly.position.add(firefly.velocity)
        }
    }

    @Suppress("unused")
    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (fireflies.isEmpty() || mc.level == null) {
            return@handler
        }

        val time = (player.tickCount + event.tickDelta).toFloat()
        val eye = player.position()

        for (firefly in fireflies) {
            val position = firefly.previousPosition.lerp(firefly.position, event.tickDelta.toDouble())

            val distance = eye.distanceTo(position).toFloat()

            if (distance > maxDistance) {
                continue
            }

            val screen = WorldToScreen.calculateScreenPos(position) ?: continue
            drawFirefly(event.context, screen.x, screen.y, firefly, time, distance.coerceAtLeast(1.0F))
        }
    }

    private fun drawFirefly(
        context: GuiGraphicsExtractor,
        x: Float,
        y: Float,
        firefly: Firefly,
        time: Float,
        distance: Float,
    ) {
        val life = 1.0F - firefly.age.toFloat() / firefly.maxAge.toFloat()
        val twinkle = 0.62F + 0.38F * sin(time * twinkleSpeed * 0.35F + firefly.phase)
        val radius = firefly.scale * 20.0F / distance

        if (radius < 0.35F) {
            return
        }

        val alpha = (life.coerceIn(0.0F, 1.0F) * twinkle * 255.0F).toInt().coerceIn(0, 255)

        if (alpha <= 3) {
            return
        }

        if (glow > 0) {
            val halo = radius * (1.6F + glow * 1.4F)
            drawDisc(context, x, y, halo, withAlpha(color.argb, (alpha * 0.10F).toInt()))
            drawDisc(context, x, y, radius * (1.55F + glow * 0.9F), withAlpha(color.argb, (alpha * 0.16F).toInt()))
            drawDisc(context, x, y, radius * (1.25F + glow * 0.45F), withAlpha(color.argb, (alpha * 0.26F).toInt()))
        }

        drawDisc(context, x, y, radius, withAlpha(color.argb, alpha))
        drawDisc(context, x, y, radius * 0.62F, withAlpha(whitened(color.argb, 0.45F), alpha))
    }

    /**
     * Solid circle drawn as an actual polygon, because the GUI circle shader takes an angle based LUT and
     * therefore cannot render a flat disc with one color.
     */
    private fun drawDisc(context: GuiGraphicsExtractor, x: Float, y: Float, radius: Float, argb: Int) {
        if (radius < 0.4F) {
            return
        }

        val segments = when {
            radius < 1.5F -> 6
            radius < 3.0F -> 10
            radius < 6.0F -> 14
            else -> 20
        }

        val points = FloatArray(segments * 2)
        for (index in 0 until segments) {
            val angle = index.toFloat() / segments * TWO_PI
            points[index * 2] = x + cos(angle) * radius
            points[index * 2 + 1] = y + sin(angle) * radius
        }

        context.drawConvexPolygon(x, y, points, segments, argb)
    }

    private fun whitened(argb: Int, amount: Float): Int {
        val red = blend((argb shr 16) and 0xFF, 255, amount)
        val green = blend((argb shr 8) and 0xFF, 255, amount)
        val blue = blend(argb and 0xFF, 255, amount)

        return (argb and 0xFF000000.toInt()) or (red shl 16) or (green shl 8) or blue
    }

    private fun withAlpha(argb: Int, alpha: Int): Int {
        return (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)
    }

    private fun blend(from: Int, to: Int, amount: Float): Int {
        return (from + (to - from) * amount).toInt().coerceIn(0, 255)
    }

    private fun randomDirection(): Vec3 {
        val y = random.nextDouble() * 2.0 - 1.0
        val horizontal = sqrt((1.0 - y * y).coerceAtLeast(0.0))
        val angle = random.nextDouble() * PI * 2.0

        return Vec3(horizontal * cos(angle), y, horizontal * sin(angle))
    }

    private fun perpendicular(direction: Vec3): Vec3 {
        val axis = if (abs(direction.y) > 0.9) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)

        return direction.cross(axis).normalize()
    }

    private val random: ThreadLocalRandom
        get() = ThreadLocalRandom.current()

    private const val FLUTTER_FREQUENCY = 0.55F

    private const val FLUTTER_STRENGTH = 0.006F

    private const val TWO_PI = 6.2831855F

}
