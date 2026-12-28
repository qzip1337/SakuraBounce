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
package net.ccbluex.liquidbounce.features.module.modules.acault.music

import net.ccbluex.liquidbounce.integration.backend.BrowserBackendManager
import net.ccbluex.liquidbounce.integration.backend.browser.Browser
import net.ccbluex.liquidbounce.integration.backend.isBrowserDisabled
import net.ccbluex.liquidbounce.integration.screen.ScreenManager
import net.ccbluex.liquidbounce.integration.theme.ThemeManager
import net.ccbluex.liquidbounce.utils.client.mc

/**
 * Keeps a hidden theme document alive for the whole game session.
 *
 * The ClickGUI is rendered by a browser that is destroyed as soon as the screen closes, taking the audio element
 * with it. Music therefore has to live in a document that is never torn down: this host loads the `#/music` route
 * (which only runs the playback logic and draws nothing) with `visible = false`, so songs keep playing on the title
 * screen, in the pause menu and while a world is loading.
 */
object MusicPlayerHost {

    private const val ROUTE = "music"

    private var browser: Browser? = null

    @Volatile
    private var requested = false

    val isRunning: Boolean
        get() = browser != null

    /**
     * Safe to call from any thread (the REST handlers do); the browser itself is created on the client thread.
     */
    fun ensureStarted() {
        if (browser != null || requested) {
            return
        }

        if (isBrowserDisabled || !BrowserBackendManager.isInitialized) {
            return
        }

        requested = true

        mc.execute {
            if (browser == null) {
                create()
            }
        }
    }

    private fun create() {
        val backend = BrowserBackendManager.backend ?: return
        val theme = ThemeManager.theme ?: ThemeManager.includedTheme ?: return

        val created = runCatching {
            backend.createBrowser(
                theme.getUrl(ROUTE),
                settings = ScreenManager.browserSettings
            )
        }.getOrNull() ?: return

        created.visible = false
        browser = created
    }

    fun reload() {
        browser?.reload()
    }

    fun stop() {
        browser?.close()
        browser = null
        MusicState.clear()
    }

}
