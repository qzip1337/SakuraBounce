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
package net.ccbluex.liquidbounce.features.module.modules.acault.automace

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.misc.FriendManager
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.protection.IrcRoster
import net.ccbluex.liquidbounce.features.protection.ProtectedPlayers
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationsValueGroup
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.inventory.ArmorItemSlot
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.InventoryAction
import net.ccbluex.liquidbounce.utils.inventory.ItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.client.chat
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.monster.Enemy
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.world.inventory.ContainerInput
import kotlin.math.hypot

/**
 * Portable port of EHLiquidBounce's AutoMace.
 *
 * Equips an elytra, flies above the target, dives onto it and swings the mace on the way down.
 * Everything is done with regular attacks and firework boosts, no teleport or packet abuse.
 */
@Suppress("TooManyFunctions")
object ModuleAutoMace : ClientModule(
    "AutoMace",
    ModuleCategories.VANILLA,
    aliases = listOf("AutoMaceSlam", "MaceSlam", "MaceAura")
) {

    private val targetRange by float("TargetRange", 48f, 8f..128f, "m")
    private val attackRange by float("AttackRange", 3f, 1f..4f, "m")
    private val minFallDistance by float("MinFallDistance", 1.2f, 0f..10f, "m")
    private val cooldown by int("Cooldown", 2, 0..40, "ticks")
    private val rotate by boolean("Rotate", true)
    private val rotations = tree(RotationsValueGroup(this, combatSpecific = true))
    private val swingMode by enumChoice("SwingMode", SwingMode.DO_NOT_HIDE)
    private val mode by enumChoice("Mode", Mode.LAWFUL)
    private val diveFirework by boolean("DiveFirework", true)
    private val multiAttack by boolean("MultiAttack", true)
    private val multiAttackTargets by int("MultiAttackTargets", 3, 1..8, "targets")

    private val autoElytra by boolean("AutoElytra", true)
    private val restoreChestplate by boolean("RestoreChestplate", true)
    private val autoFirework by boolean("AutoFirework", true)
    private val fireworkBoost by boolean("FireworkBoost", false)
    private val windBurstChain by boolean("WindBurstChain", true)
    private val fireworkCooldown by int("FireworkCooldown", 12, 2..60, "ticks")
    private val autoSwitchMace by boolean("AutoSwitchMace", true)
    private val fastSwap by boolean("FastSwap", true)
    private val debug by boolean("Debug", false)

    private val isViolence: Boolean
        get() = mode == Mode.VIOLENCE

    private var attackCooldown = 0
    private var fireworkTicks = 0
    private var fireworkFlight = 0
    private var swapCooldown = 0
    private var takeoffCooldown = 0
    private var idleTicks = 0
    private var strikeMode = false
    private var strikeTicks = 0
    private var climbing = false
    private var windBurstBoost = false
    private var recovery = false
    private var recoveryStartY = 0.0
    private var lastTarget: LivingEntity? = null

    private var pendingElytra: HotbarItemSlot? = null
    private var pendingChestplate: HotbarItemSlot? = null
    private var swapStage = 0
    private var jumpRequested = false

    override fun onEnabled() {
        resetState()
        if (mc.player == null) return
        if (Slots.Hotbar.findSlot(Items.MACE) == null) {
            chat("搂7[AutoMace] 搂cNo mace in the hotbar.")
        }
    }

    override fun onDisabled() {
        resetState()
    }

    @Suppress("unused")
    private val jumpHandler = handler<MovementInputEvent> { event ->
        if (jumpRequested) {
            event.jump = true
            jumpRequested = false
        }
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (attackCooldown > 0) attackCooldown--
        if (fireworkTicks > 0) fireworkTicks--
        if (fireworkFlight > 0) fireworkFlight--
        if (swapCooldown > 0) swapCooldown--
        if (takeoffCooldown > 0) takeoffCooldown--
        handleInventory()

        val target = findTarget()
        if (recovery && handleRecovery(target)) return@handler

        if (target == null) {
            idleTicks++
            lastTarget = null
            strikeMode = false
            if (autoElytra && !player.onGround() && chestIsElytra()) {
                if (!player.isFallFlying) takeOff(false)
            } else {
                climbing = false
                if (idleTicks > 100 && restoreChestplate && chestIsElytra()) {
                    requestChestplate()
                }
            }
            return@handler
        }

        idleTicks = 0
        if (target !== lastTarget) {
            lastTarget = target
            climbing = false
            strikeMode = false
        }

        if (strikeMode) {
            handleStrike(target)
            return@handler
        }

        if (autoElytra && !prepareElytra()) return@handler
        if (autoElytra && !player.isFallFlying) {
            takeOff(false)
            return@handler
        }
        if (!ensureMace()) return@handler

        val targetCenterY = target.y + target.bbHeight * 0.5
        val playerCenterY = player.y + player.bbHeight * 0.5
        val horizontal = hypot(target.x - player.x, target.z - player.z)
        val rotation = Rotation.lookingAt(
            Vec3(target.x, targetCenterY, target.z),
            player.eyePosition
        )

        if (!climbing && playerCenterY < targetCenterY + 5.0) climbing = true

        if (autoElytra && player.isFallFlying) {
            if (fireworkBoost && !climbing && playerCenterY >= targetCenterY + 3.0 &&
                horizontal > attackRange + 1.0 && fireworkFlight == 0
            ) {
                val dive = Rotation(rotation.yaw, autoClimbPitch())
                if (rotate) aim(dive, target)
                if (useFirework(dive)) {
                    fireworkFlight = 32
                    fireworkTicks = 3
                    return@handler
                }
            }

            if (windBurstChain && windBurstBoost && (!isViolence || player.y <= target.y + 2.0)) {
                val boost = Rotation(rotation.yaw, autoWindBurstPitch())
                if (rotate) aim(boost, target)
                if (fireworkTicks == 0 && autoFirework && useFirework(boost)) {
                    fireworkTicks = fireworkCooldown
                }
                windBurstBoost = false
                return@handler
            }

            if (climbing && autoFirework && playerCenterY < targetCenterY + 3.0) {
                val climb = Rotation(rotation.yaw, autoClimbPitch())
                if (rotate) aim(climb, target)
                if (fireworkTicks == 0 && useFirework(climb)) {
                    fireworkTicks = fireworkCooldown
                }
                return@handler
            }
            climbing = false
        }

        if (rotate) aim(rotation, target)

        if (shouldDiveFirework(target, horizontal)) {
            val dive = Rotation(rotation.yaw, autoClimbPitch())
            if (rotate) aim(dive, target)
            if (useFirework(dive)) {
                fireworkTicks = fireworkCooldown.coerceAtMost(8)
                return@handler
            }
        }

        if (shouldStartStrike(target, horizontal)) {
            startStrike()
        } else if ((!autoElytra || !player.isFallFlying) && canAttackNow(target) && attackCooldown == 0) {
            performAttack(target)
        }
    }

    private fun autoClimbPitch() = -30f

    private fun autoWindBurstPitch() = -15f

    private fun chestIsElytra() = ArmorItemSlot.CHEST.itemStack.item === Items.ELYTRA

    private fun reachSq(): Double {
        val reach = attackRange + 0.1
        return reach * reach
    }

    private fun strikeStartDistanceSq(): Double {
        val distance = attackRange + 1.0
        return distance * distance
    }

    private fun boxedDistanceSq(target: LivingEntity) =
        player.boundingBox.distanceToSqr(target.boundingBox)

    private fun canDiveFirework(): Boolean {
        if (!isViolence || !diveFirework || !autoFirework || !autoElytra) return false
        if (fireworkTicks != 0 || climbing || !player.isFallFlying) return false
        return player.deltaMovement.y < -0.05
    }

    private fun shouldDiveFirework(target: LivingEntity, horizontal: Double): Boolean {
        if (!canDiveFirework()) return false
        if (player.y <= target.y + 2.0) return false
        return horizontal > attackRange + 1.0 && horizontal <= 24.0
    }

    private fun shouldStartStrike(target: LivingEntity, horizontal: Double): Boolean {
        if (!autoElytra || !player.isFallFlying) return false
        if (player.y <= target.y + 1.0) return false
        if (horizontal > attackRange + 1.0) return false
        return boxedDistanceSq(target) <= strikeStartDistanceSq()
    }

    private fun findTarget(): LivingEntity? {
        findTarget(true)?.let { return it }
        return findTarget(false)
    }

    @Suppress("LoopWithTooManyJumpStatements")
    private fun findTarget(combatOnly: Boolean): LivingEntity? {
        var best: LivingEntity? = null
        var bestDistance = Double.MAX_VALUE
        val maxDistanceSq = targetRange.toDouble() * targetRange

        for (entity in world.entitiesForRendering()) {
            if (entity !is LivingEntity || entity === player) continue
            if (!entity.isAlive) continue
            if (combatOnly && entity !is Player && entity !is Enemy) continue
            if (!isValidTarget(entity)) continue

            val distance = player.distanceToSqr(entity)
            if (distance > maxDistanceSq || distance >= bestDistance) continue

            best = entity
            bestDistance = distance
        }

        return best
    }

    private fun isValidTarget(entity: LivingEntity): Boolean {
        if (entity.isSpectator || entity.isDeadOrDying) return false
        if (entity is Player) {
            if (FriendManager.isFriend(entity)) return false
            if (ProtectedPlayers.isProtected(entity)) return false
            if (IrcRoster.isMember(entity)) return false
        }
        return true
    }

    private fun ensureMace(): Boolean {
        if (player.mainHandItem.item === Items.MACE) return true
        if (!autoSwitchMace) return false

        val slot = Slots.Hotbar.findSlot(Items.MACE) ?: return false
        SilentHotbar.selectSlotSilently(this, slot, 4)
        return SilentHotbar.serversideSlot === slot.hotbarIndex
    }

    private fun aim(rotation: Rotation, target: LivingEntity) {
        RotationManager.setRotationTarget(
            rotations.toRotationTarget(rotation, target, false),
            Priority.IMPORTANT_FOR_USAGE_2,
            this
        )
    }

    private fun canAttackNow(target: LivingEntity): Boolean {
        if (player.onGround()) return false
        if (player.isFallFlying || chestIsElytra()) return false
        if (player.fallDistance < minFallDistance) return false
        if (target.boundingBox.distanceToSqr(player.eyePosition) > reachSq()) return false
        return player.hasLineOfSight(target)
    }

    private fun performAttack(target: LivingEntity) {
        attackEntity(target, swingMode, keepSprint = true)
        attackCooldown = cooldown

        if (isViolence && multiAttack) {
            attackNearbyTargets(target)
        }

        if (autoElytra) {
            recovery = true
            recoveryStartY = player.y
            climbing = true
            strikeMode = false
            swapCooldown = 0
            takeoffCooldown = 0
            fireworkTicks = 0
            fireworkFlight = 0
            windBurstBoost = false
        }
    }

    private fun attackNearbyTargets(primary: LivingEntity) {
        val extra = (multiAttackTargets - 1).coerceAtLeast(0)
        if (extra == 0) return

        val candidates = world.entitiesForRendering()
            .asSequence()
            .filterIsInstance<LivingEntity>()
            .filter { it !== player && it !== primary && it.isAlive && isValidTarget(it) }
            .filter { eyeDistanceSq(it) <= reachSq() && player.hasLineOfSight(it) }
            .sortedBy { eyeDistanceSq(it) }
            .take(extra)
            .toList()

        for (entity in candidates) {
            attackEntity(entity, swingMode, keepSprint = true)
            attackCooldown = cooldown
        }
    }

    private fun eyeDistanceSq(target: LivingEntity): Double {
        val center = Vec3(target.x, target.y + target.bbHeight * 0.5, target.z)
        return player.eyePosition.distanceToSqr(center)
    }

    private fun startStrike() {
        strikeMode = true
        strikeTicks = 0
        requestArmorSwap()
    }

    private fun handleStrike(target: LivingEntity) {
        strikeTicks++
        if (strikeTicks > 12) {
            strikeMode = false
            swapCooldown = 0
            return
        }

        if (chestIsElytra()) {
            if (swapCooldown == 0) requestArmorSwap()
            if (rotate) aim(rotationTo(target), target)
            return
        }

        if (!ensureMace()) return

        val rotation = rotationTo(target)
        if (rotate) aim(rotation, target)

        if (player.onGround() && !canAttackNow(target)) {
            strikeMode = false
            return
        }

        if (attackCooldown == 0 && canAttackNow(target)) {
            performAttack(target)
            strikeMode = false
        }
    }

    private fun rotationTo(target: LivingEntity): Rotation {
        val center = Vec3(target.x, target.y + target.bbHeight * 0.5, target.z)
        return Rotation.lookingAt(center, player.eyePosition)
    }

    private fun prepareElytra(): Boolean {
        if (chestIsElytra()) {
            pendingElytra = null
            return true
        }

        val source = Slots.Hotbar.findSlot(Items.ELYTRA) ?: run {
            pendingElytra = null
            return true
        }

        pendingElytra = source
        return false
    }

    private fun requestChestplate() {
        val source = Slots.Hotbar.findSlot { stack ->
            stack.item !== Items.AIR && stack.item !== Items.MACE && stack.item !== Items.ELYTRA
                && stack.item.components().has(DataComponents.EQUIPPABLE)
        }
        pendingChestplate = source
    }

    private fun requestArmorSwap() {
        val chestplate = Slots.Hotbar.findSlot { stack ->
            stack.item !== Items.AIR && stack.item !== Items.MACE && stack.item !== Items.ELYTRA
        }
        if (chestplate != null) {
            pendingChestplate = chestplate
            pendingElytra = null
        } else {
            pendingChestplate = null
            pendingElytra = null
        }
    }

    /**
     * Moves a hotbar item into the chest slot using two silent container clicks.
     *
     * Stage 0 picks up whatever is currently worn, swaps it with the hotbar slot and leaves the
     * wanted item in the cursor. Stage 1 puts it into the chest slot.
     */
    @Suppress("CognitiveComplexMethod")
    private fun handleInventory() {
        if (swapCooldown > 0) return

        val elytraSource = pendingElytra
        val chestplateSource = pendingChestplate

        if (elytraSource != null && !chestIsElytra()) {
            when (swapStage) {
                0 -> {
                    if (clickSlot(ArmorItemSlot.CHEST) && clickSlot(elytraSource)) {
                        swapStage = 1
                        if (!fastSwap) swapCooldown = 2 else swapCooldown = 0
                    }
                }

                1 -> {
                    if (clickSlot(ArmorItemSlot.CHEST)) {
                        swapStage = 0
                        pendingElytra = null
                        swapCooldown = 2
                    }
                }
            }
            return
        }

        if (chestplateSource != null && chestIsElytra()) {
            when (swapStage) {
                0 -> {
                    if (clickSlot(ArmorItemSlot.CHEST) && clickSlot(chestplateSource)) {
                        swapStage = 1
                        swapCooldown = if (fastSwap) 0 else 2
                    }
                }

                1 -> {
                    if (clickSlot(ArmorItemSlot.CHEST)) {
                        swapStage = 0
                        pendingChestplate = null
                        swapCooldown = 2
                    }
                }
            }
        }
    }

    private fun clickSlot(slot: ItemSlot): Boolean =
        InventoryAction.Click(null, slot, 0, ContainerInput.PICKUP).performAction()

    private fun takeOff(force: Boolean) {
        if (takeoffCooldown > 0) return

        if (player.onGround()) {
            jumpRequested = true
            takeoffCooldown = 6
            return
        }

        if (player.isInWater || player.isInLava) return
        if (!force && player.deltaMovement.y > -0.02) {
            takeoffCooldown = 2
            return
        }

        player.startFallFlying()
        network.send(ServerboundPlayerCommandPacket(player, ServerboundPlayerCommandPacket.Action.START_FALL_FLYING))
        takeoffCooldown = 6
    }

    private fun handleRecovery(target: LivingEntity?): Boolean {
        if (!autoElytra) {
            recovery = false
            windBurstBoost = false
            return false
        }

        if (!prepareElytra()) return true

        if (!player.isFallFlying) {
            takeOff(true)
            return true
        }

        val baseY = target?.y ?: recoveryStartY
        if (player.y >= baseY + 3.0) {
            recovery = false
            windBurstBoost = false
            climbing = false
            return false
        }

        val yaw = if (target != null) rotationTo(target).yaw else player.yRot
        val climb = Rotation(yaw, autoClimbPitch())
        if (rotate && target != null) aim(climb, target)

        if (autoFirework && fireworkTicks == 0) {
            val slot = Slots.OffhandWithHotbar.findSlot(Items.FIREWORK_ROCKET)
            if (slot != null) {
                useHotbarSlotOrOffhand(slot, 1, climb.yaw, climb.pitch)
                fireworkTicks = fireworkCooldown
            }
        }

        return true
    }

    private fun useFirework(rotation: Rotation): Boolean {
        val slot = Slots.OffhandWithHotbar.findSlot(Items.FIREWORK_ROCKET) ?: return false
        useHotbarSlotOrOffhand(slot, 1, rotation.yaw, rotation.pitch)
        return true
    }

    private fun resetState() {
        attackCooldown = 0
        fireworkTicks = 0
        fireworkFlight = 0
        swapCooldown = 0
        takeoffCooldown = 0
        idleTicks = 0
        strikeMode = false
        strikeTicks = 0
        climbing = false
        windBurstBoost = false
        recovery = false
        recoveryStartY = 0.0
        lastTarget = null
        pendingElytra = null
        pendingChestplate = null
        swapStage = 0
        jumpRequested = false
    }

    private enum class Mode(override val tag: String) : Tagged {
        LAWFUL("Lawful"),
        VIOLENCE("Violence");
    }
}
