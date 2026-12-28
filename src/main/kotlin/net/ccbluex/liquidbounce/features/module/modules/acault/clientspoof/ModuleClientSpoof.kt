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

package net.ccbluex.liquidbounce.features.module.modules.acault.clientspoof

import net.ccbluex.liquidbounce.config.types.group.Mode
import net.ccbluex.liquidbounce.config.types.group.ModeValueGroup
import net.ccbluex.liquidbounce.event.events.PacketEvent
import net.ccbluex.liquidbounce.event.events.TransferOrigin
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.network.sendPacketSilently
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.BrandPayload

/**
 * ClientSpoof
 *
 * Hides which client, mod loader and game version we are actually using.
 *
 * The server only learns these facts from three places, and all of them are faked here:
 * - the `minecraft:brand` payload, where vanilla says "vanilla", Fabric says "fabric" and Forge says "forge"
 * - the protocol version in the handshake, which the server (and ViaVersion) uses to pick a game version
 * - the mod channel registrations, which reveal every mod that talks to the server
 */
object ModuleClientSpoof : ClientModule("ClientSpoof", ModuleCategories.CUSTOM) {

    private val spoofBrand by boolean("SpoofBrand", true)
    private val hideChannels by boolean("HideChannels", true)

    private val brand = modes(this, "Brand", 0) { parent ->
        arrayOf<Mode>(
            BrandMode(parent, "Vanilla", "vanilla"),
            BrandMode(parent, "Fabric", "fabric"),
            BrandMode(parent, "Forge", "forge"),
            BrandMode(parent, "NeoForge", "neoforge"),
            BrandMode(parent, "Lunar", "lunarclient:v2.21.33-2612"),
            BrandMode(parent, "Badlion", "badlion"),
            BrandMode(parent, "Custom", ""),
        )
    }

    private val customBrand by text("CustomBrand", "vanilla")

    private val spoofProtocol by boolean("SpoofProtocol", false)

    private val version = modes(this, "Version", 0) { parent ->
        arrayOf<Mode>(
            VersionMode(parent, "Current", -1),
            VersionMode(parent, "1.21.4", 769),
            VersionMode(parent, "1.21.1", 767),
            VersionMode(parent, "1.20.4", 765),
            VersionMode(parent, "1.20.1", 763),
            VersionMode(parent, "1.19.4", 762),
            VersionMode(parent, "1.18.2", 758),
            VersionMode(parent, "1.17.1", 756),
            VersionMode(parent, "1.16.5", 754),
            VersionMode(parent, "1.15.2", 578),
            VersionMode(parent, "1.14.4", 498),
            VersionMode(parent, "1.13.2", 404),
            VersionMode(parent, "1.12.2", 340),
            VersionMode(parent, "1.11.2", 316),
            VersionMode(parent, "1.10.2", 210),
            VersionMode(parent, "1.9.4", 110),
            VersionMode(parent, "1.8.9", 47),
        )
    }

    /**
     * @return the brand the server should see
     */
    @JvmStatic
    fun brandName(): String {
        val mode = brand.activeMode as BrandMode
        return mode.value.ifEmpty { customBrand }
    }

    /**
     * @return the protocol version that should be written into the handshake
     */
    @JvmStatic
    fun spoofedProtocol(original: Int): Int {
        if (!running || !spoofProtocol) {
            return original
        }

        val protocol = (version.activeMode as VersionMode).protocol
        return if (protocol < 0) SharedConstants.getProtocolVersion() else protocol
    }

    @Suppress("unused")
    private val packetHandler = handler<PacketEvent> { event ->
        if (event.origin != TransferOrigin.OUTGOING) return@handler

        val payload = (event.packet as? ServerboundCustomPayloadPacket)?.payload() ?: return@handler

        if (payload is BrandPayload) {
            if (!spoofBrand) return@handler

            val spoofed = brandName()
            if (payload.brand() == spoofed) return@handler

            // Resend instead of rewriting the payload in place, the packet is a record.
            event.cancelEvent()
            sendPacketSilently(ServerboundCustomPayloadPacket(BrandPayload(spoofed)))
            return@handler
        }

        if (hideChannels && isModChannel(payload.type().id().namespace, payload.type().id().path)) {
            event.cancelEvent()
        }
    }

    private fun isModChannel(namespace: String, path: String): Boolean {
        // Vanilla only ever registers its own channels, everything else is a mod or the client itself
        return namespace != "minecraft" || path == "register" || path == "unregister"
    }

    private class BrandMode(parent: ModeValueGroup<*>, name: String, val value: String) : Mode(name) {
        override val parent: ModeValueGroup<*> get() = parent
    }

    private class VersionMode(parent: ModeValueGroup<*>, name: String, val protocol: Int) : Mode(name) {
        override val parent: ModeValueGroup<*> get() = parent
    }

}
