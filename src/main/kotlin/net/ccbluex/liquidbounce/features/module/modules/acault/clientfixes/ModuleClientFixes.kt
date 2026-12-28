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
package net.ccbluex.liquidbounce.features.module.modules.acault.clientfixes

import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.chat
import net.ccbluex.liquidbounce.utils.client.network
import net.ccbluex.liquidbounce.utils.client.player
import net.ccbluex.liquidbounce.utils.client.world
import net.ccbluex.liquidbounce.utils.kotlin.EventPriorityConvention.FIRST_PRIORITY
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.network.protocol.game.ClientboundGameEventPacket
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket
import net.minecraft.network.protocol.game.ClientboundPlayerAbilitiesPacket
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket
import net.minecraft.network.protocol.game.ClientboundSetTimePacket
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.phys.Vec3
import java.net.URI
import java.net.URISyntaxException

/**
 * Drops incoming packets that carry impossible values, the way EDNeko's ClientFixes does on 1.8.
 *
 * A malicious or broken server can freeze or crash the client by sending absurd entity positions, particle
 * counts, explosion sizes and so on. Everything here is a pure sanity check: normal server traffic is never
 * affected.
 */
@Suppress("TooManyFunctions")
object ModuleClientFixes : ClientModule(
    "ClientFixes",
    ModuleCategories.MISC,
    aliases = listOf("AntiCrash", "PacketFix")
) {

    private val resourcePack by boolean("ResourcePack", true)
    private val openScreen by boolean("OpenScreen", true)
    private val entityVelocity by boolean("EntityVelocity", true)
    private val particles by boolean("Particles", true)
    private val playerPosition by boolean("PlayerPosition", true)
    private val updateHealth by boolean("UpdateHealth", true)
    private val playerAbilities by boolean("PlayerAbilities", true)
    private val changeGameState by boolean("ChangeGameState", true)
    private val heldItemChange by boolean("HeldItemChange", true)
    private val camera by boolean("Camera", true)
    private val takeItem by boolean("TakeItem", true)
    private val moveEntity by boolean("MoveEntity", true)
    private val explosion by boolean("Explosion", true)
    private val chatPacket by boolean("Chat", true)
    private val spawnEntity by boolean("SpawnEntity", true)
    private val entityStatus by boolean("EntityStatus", true)
    private val destroyEntities by boolean("DestroyEntities", true)
    private val timeUpdate by boolean("TimeUpdate", true)
    private val experienceOrb by boolean("ExperienceOrb", true)
    private val debug by boolean("DebugMessage", true)

    private var lastGuardian = 0L
    private var lastExplosion = 0L
    private var lastExperience = 0L
    private var lastArrow = 0L
    private var invalidExperience = 0

    override fun onEnabled() {
        lastGuardian = 0L
        lastExplosion = 0L
        lastExperience = 0L
        lastArrow = 0L
        invalidExperience = 0
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent>(priority = FIRST_PRIORITY) { event ->
        if (event.origin != TransferOrigin.INCOMING || event.isCancelled) {
            return@handler
        }

        when (val packet = event.packet) {
            is ClientboundResourcePackPushPacket -> if (resourcePack) checkResourcePack(event, packet)
            is ClientboundOpenScreenPacket -> if (openScreen) checkOpenScreen(event, packet)
            is ClientboundSetEntityMotionPacket -> if (entityVelocity) checkEntityVelocity(event, packet)
            is ClientboundLevelParticlesPacket -> if (particles) checkParticles(event, packet)
            is ClientboundPlayerPositionPacket -> if (playerPosition) checkPlayerPosition(event, packet)
            is ClientboundSetHealthPacket -> if (updateHealth) checkUpdateHealth(event, packet)
            is ClientboundPlayerAbilitiesPacket -> if (playerAbilities) checkAbilities(event, packet)
            is ClientboundGameEventPacket -> if (changeGameState) checkGameState(event, packet)
            is ClientboundSetHeldSlotPacket -> if (heldItemChange) checkHeldSlot(event, packet)
            is ClientboundSetCameraPacket -> if (camera) checkCamera(event, packet)
            is ClientboundTakeItemEntityPacket -> if (takeItem) checkTakeItem(event, packet)
            is ClientboundMoveEntityPacket -> if (moveEntity) checkMoveEntity(event, packet)
            is ClientboundExplodePacket -> if (explosion) checkExplosion(event, packet)
            is ClientboundSystemChatPacket -> if (chatPacket) checkChat(event, packet)
            is ClientboundAddEntityPacket -> checkAddEntity(event, packet)
            is ClientboundEntityEventPacket -> if (entityStatus) checkEntityStatus(event, packet)
            is ClientboundRemoveEntitiesPacket -> if (destroyEntities) checkDestroyEntities(event, packet)
            is ClientboundSetTimePacket -> if (timeUpdate) checkTime(event, packet)
            else -> {}
        }
    }

    private fun checkResourcePack(event: PacketEvent, packet: ClientboundResourcePackPushPacket) {
        if (isValidResourcePackUrl(packet.url())) {
            return
        }

        event.cancelEvent()
        network.send(
            ServerboundResourcePackPacket(packet.id(), ServerboundResourcePackPacket.Action.FAILED_DOWNLOAD)
        )
        debugMessage("Invalid resource pack packet.")
    }

    private fun isValidResourcePackUrl(url: String): Boolean {
        return try {
            when (URI(url).scheme?.lowercase()) {
                "http", "https" -> true
                "level" -> !url.contains("..") && url.endsWith("/resources.zip")
                else -> false
            }
        } catch (_: URISyntaxException) {
            false
        }
    }

    private fun checkOpenScreen(event: PacketEvent, packet: ClientboundOpenScreenPacket) {
        val validId = packet.containerId in 0..255
        val validTitle = packet.title.string.length <= MAX_CHAT_LENGTH

        if (!validId || !validTitle) {
            reject(event, "Invalid open screen packet.")
        }
    }

    private fun checkEntityVelocity(event: PacketEvent, packet: ClientboundSetEntityMotionPacket) {
        if (packet.id() != player.id) {
            return
        }

        if (isNotValidMovement(packet.movement(), MAX_ENTITY_VELOCITY)) {
            reject(event, "Invalid entity velocity packet.")
        }
    }

    private fun checkParticles(event: PacketEvent, packet: ClientboundLevelParticlesPacket) {
        if (isInvalidParticles(packet)) {
            reject(event, "Invalid particles packet.")
        }
    }

    private fun isInvalidParticles(packet: ClientboundLevelParticlesPacket): Boolean {
        if (isNotValidPosition(packet.x(), packet.y(), packet.z())) {
            return true
        }

        if (isNotValidPosition(packet.xDist().toDouble(), packet.yDist().toDouble(), packet.zDist().toDouble())) {
            return true
        }

        if (isNotValid(packet.xMaxSpeed(), MAX_PARTICLE_SPEED) ||
            isNotValid(packet.yMaxSpeed(), MAX_PARTICLE_SPEED) ||
            isNotValid(packet.zMaxSpeed(), MAX_PARTICLE_SPEED)
        ) {
            return true
        }

        return isNotValid(packet.count().toDouble(), MAX_PARTICLE_COUNT)
    }

    private fun checkPlayerPosition(event: PacketEvent, packet: ClientboundPlayerPositionPacket) {
        val change = packet.change()
        val position = change.position()

        if (!isNotValidPosition(position.x, position.y, position.z) &&
            !isNotValid(change.yRot(), MAX_YAW) &&
            !isNotValid(change.xRot(), MAX_PITCH)
        ) {
            return
        }

        reject(event, "Invalid player pos look packet.")
    }

    private fun checkUpdateHealth(event: PacketEvent, packet: ClientboundSetHealthPacket) {
        val healthLimit = player.maxHealth + MAX_HEALTH_OVERHEAD

        if (!isNotValid(packet.health.toDouble(), healthLimit) &&
            !isNotValid(packet.food.toDouble(), MAX_FOOD) &&
            !isNotValid(packet.saturation.toDouble(), MAX_SATURATION)
        ) {
            return
        }

        reject(event, "Invalid update health packet.")
    }

    private fun checkAbilities(event: PacketEvent, packet: ClientboundPlayerAbilitiesPacket) {
        if (!isNotValid(packet.flyingSpeed.toDouble(), MAX_FLY_SPEED) &&
            !isNotValid(packet.walkingSpeed.toDouble(), MAX_WALK_SPEED)
        ) {
            return
        }

        reject(event, "Invalid player abilities packet.")
    }

    private fun checkGameState(event: PacketEvent, packet: ClientboundGameEventPacket) {
        when (packet.event) {
            ClientboundGameEventPacket.DEMO_EVENT -> reject(event, "Invalid change game state packet.")

            ClientboundGameEventPacket.RAIN_LEVEL_CHANGE,
            ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE -> {
                if (packet.param >= 100f) {
                    reject(event, "Invalid change game state packet.")
                }
            }

            ClientboundGameEventPacket.GUARDIAN_ELDER_EFFECT -> {
                val now = System.currentTimeMillis()
                if (now - lastGuardian < 5L) {
                    reject(event, "Invalid change game state packet.")
                }
                lastGuardian = now
            }

            else -> {}
        }
    }

    private fun checkHeldSlot(event: PacketEvent, packet: ClientboundSetHeldSlotPacket) {
        if (packet.slot() !in 0..8) {
            reject(event, "Invalid held item change packet.")
        }
    }

    private fun checkCamera(event: PacketEvent, packet: ClientboundSetCameraPacket) {
        val entity = packet.getEntity(world) ?: return

        if (entity === player && !player.isSpectator) {
            reject(event, "Invalid camera packet.")
        }
    }

    private fun checkTakeItem(event: PacketEvent, packet: ClientboundTakeItemEntityPacket) {
        val item = world.getEntity(packet.itemId) as? ItemEntity ?: return

        if (item.name.string.length > MAX_ITEM_NAME) {
            reject(event, "Invalid collect item packet.")
        }
    }

    private fun checkMoveEntity(event: PacketEvent, packet: ClientboundMoveEntityPacket) {
        val entity = packet.getEntity(world) ?: return

        val box = entity.boundingBox
        val volume = (box.maxX - box.minX) * (box.maxY - box.minY) * (box.maxZ - box.minZ)

        if (!volume.isFinite() || isNotValid(volume, MAX_ENTITY_VOLUME)) {
            reject(event, "Invalid entity packet.")
        }
    }

    private fun checkExplosion(event: PacketEvent, packet: ClientboundExplodePacket) {
        val invalid = isInvalidExplosion(packet) || System.currentTimeMillis() - lastExplosion <= 1L

        if (invalid) {
            reject(event, "Invalid explosion packet.")
            return
        }

        lastExplosion = System.currentTimeMillis()
    }

    private fun isInvalidExplosion(packet: ClientboundExplodePacket): Boolean {
        val center = packet.center()

        if (isNotValidPosition(center.x, center.y, center.z)) {
            return true
        }

        if (isNotValid(packet.radius().toDouble(), MAX_EXPLOSION_RADIUS)) {
            return true
        }

        if (isNotValid(packet.blockCount().toDouble(), MAX_EXPLOSION_BLOCKS)) {
            return true
        }

        val knockback = packet.playerKnockback()
        return knockback.isPresent && isNotValidMovement(knockback.get(), MAX_EXPLOSION_KNOCKBACK)
    }

    private fun checkChat(event: PacketEvent, packet: ClientboundSystemChatPacket) {
        if (packet.content().string.length > MAX_CHAT_LENGTH) {
            reject(event, "Invalid chat packet.")
        }
    }

    private fun checkAddEntity(event: PacketEvent, packet: ClientboundAddEntityPacket) {
        if (packet.type == EntityTypes.EXPERIENCE_ORB && experienceOrb) {
            checkExperienceOrb(event)
        }

        if (!spawnEntity) {
            return
        }

        if (isInvalidSpawn(packet)) {
            reject(event, "Invalid spawn entity packet.")
            return
        }

        if (packet.type == EntityTypes.ARROW) {
            checkArrow(event)
        }
    }

    private fun isInvalidSpawn(packet: ClientboundAddEntityPacket): Boolean {
        if (isNotValidPosition(packet.x, packet.y, packet.z)) {
            return true
        }

        if (isNotValid(packet.yRot.toDouble(), MAX_SPAWN_ROTATION) ||
            isNotValid(packet.xRot.toDouble(), MAX_SPAWN_ROTATION)
        ) {
            return true
        }

        return isNotValidMovement(packet.movement, MAX_SPAWN_SPEED)
    }

    private fun checkArrow(event: PacketEvent) {
        val now = System.currentTimeMillis()

        if (now - lastArrow < 20L) {
            reject(event, "Invalid arrow packet.")
        }

        lastArrow = now
    }

    private fun checkExperienceOrb(event: PacketEvent) {
        val now = System.currentTimeMillis()

        if (now - lastExperience <= 1L) {
            invalidExperience++
            if (invalidExperience >= 2) {
                reject(event, "Invalid experience orb packet.")
            }
        } else {
            invalidExperience = 0
        }

        lastExperience = now
    }

    private fun checkEntityStatus(event: PacketEvent, packet: ClientboundEntityEventPacket) {
        if (packet.eventId.toInt() != 3) {
            return
        }

        val entity = packet.getEntity(world) ?: return

        if (entity === player) {
            reject(event, "Invalid entity status packet.")
        }
    }

    private fun checkDestroyEntities(event: PacketEvent, packet: ClientboundRemoveEntitiesPacket) {
        if (packet.entityIds().toIntArray().none { it == player.id }) {
            return
        }

        reject(event, "Invalid destroy entities packet.")
    }

    private fun checkTime(event: PacketEvent, packet: ClientboundSetTimePacket) {
        var invalid = isNotValid(packet.gameTime(), Long.MAX_VALUE - 1L)

        for (state in packet.clockUpdates().values) {
            invalid = invalid || isNotValid(state.totalTicks(), Long.MAX_VALUE - 1L)
            invalid = invalid || !state.partialTick().isFinite() || !state.rate().isFinite()
        }

        if (invalid) {
            reject(event, "Invalid time update packet.")
        }
    }

    private fun reject(event: PacketEvent, message: String) {
        event.cancelEvent()
        debugMessage(message)
    }

    private fun debugMessage(message: String) {
        if (!debug) {
            return
        }

        chat("§4[ClientFixes] §e$message")
    }

    private fun isNotValidMovement(movement: Vec3, limit: Double): Boolean {
        return isNotValid(movement.x, limit) || isNotValid(movement.y, limit) || isNotValid(movement.z, limit)
    }

    private fun isNotValidPosition(x: Double, y: Double, z: Double): Boolean {
        return isNotValid(x, MAX_POSITION) || isNotValid(y, MAX_POSITION) || isNotValid(z, MAX_POSITION)
    }

    private fun isNotValid(value: Double, limit: Double): Boolean {
        return !value.isFinite() || value > limit || value < -limit
    }

    private fun isNotValid(value: Float, limit: Double): Boolean {
        return isNotValid(value.toDouble(), limit)
    }

    private fun isNotValid(value: Long, limit: Long): Boolean {
        return value > limit || value < -limit
    }

    private const val MAX_POSITION = 30_000_000.0

    /** 31201 in the 1.8 packet's 1/8000 blocks-per-tick units. */
    private const val MAX_ENTITY_VELOCITY = 31201.0 / 8000.0
    private const val MAX_SPAWN_SPEED = 32767.0 / 8000.0

    private const val MAX_PARTICLE_SPEED = 3000.0
    private const val MAX_PARTICLE_COUNT = 1200.0
    private const val MAX_HEALTH_OVERHEAD = 1000.0
    private const val MAX_FOOD = 100_000.0
    private const val MAX_SATURATION = 512.0
    private const val MAX_FLY_SPEED = 1.0
    private const val MAX_WALK_SPEED = 2.0
    private const val MAX_YAW = 10800.0
    private const val MAX_PITCH = 360.0
    private const val MAX_ENTITY_VOLUME = 1000.0
    private const val MAX_EXPLOSION_RADIUS = 100.0
    private const val MAX_EXPLOSION_KNOCKBACK = 8.0
    private const val MAX_EXPLOSION_BLOCKS = 3000.0
    private const val MAX_CHAT_LENGTH = 2048
    private const val MAX_SPAWN_ROTATION = 10800.0
    private const val MAX_ITEM_NAME = 512
}
