/*
 * This file is part of acault (https://github.com/acault)
 *
 * acault is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * acault is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with acault. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module.modules.acault

import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperBlockLava
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperBlockTNT
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperBlockWater
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperLandingWater
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperPunchFire
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperPutOutFire
import net.ccbluex.liquidbounce.features.module.modules.acault.helper.HelperVoidScaffold

/**
 * Helper module
 *
 * A collection of small survival helpers: blocking explosions with a wall, putting yourself out
 * when burning, sealing nearby liquid sources and escaping void falls.
 */
object ModuleHelper : ClientModule("Helper", ModuleCategories.CUSTOM) {

    init {
        tree(HelperBlockTNT)
        tree(HelperPutOutFire)
        tree(HelperPunchFire)
        tree(HelperLandingWater)
        tree(HelperBlockLava)
        tree(HelperBlockWater)
        tree(HelperVoidScaffold)
    }

}
