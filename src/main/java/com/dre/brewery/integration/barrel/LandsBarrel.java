/*
 * BreweryX Bukkit-Plugin for an alternate brewing process
 * Copyright (C) 2024-2025 The Brewery Team
 *
 * This file is part of BreweryX.
 *
 * BreweryX is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * BreweryX is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with BreweryX. If not, see <http://www.gnu.org/licenses/gpl-3.0.html>.
 */

package com.dre.brewery.integration.barrel;

import com.dre.brewery.api.events.barrel.BarrelAccessEvent;
import com.dre.brewery.integration.LandsHook;
import com.dre.brewery.integration.Hook;
import com.dre.brewery.utility.Logging;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

public class LandsBarrel {
    public static boolean checkAccess(BarrelAccessEvent event) {
        return denial(event.getPlayer(), event.getSpigot()) == null;
    }

    // One anchor for large barrels (fence) and small barrels (sign), regardless of the clicked part.
    public static String denial(Player player, Block spigot) {
        if (!Hook.LANDS.isEnabled()) return null;
        var location = spigot.getLocation();
        if (!LandsHook.LANDS.hasGeneralAccess(player, location)) {
            return "&c当前区域未允许你进行通用交互，无法使用酿酒桶。";
        }
        if (!LandsHook.LANDS.hasBarrelAccess(player, location)) {
            return "&c当前区域未允许你使用酿酒桶，请联系领主检查木桶权限。";
        }
        return null;
    }

    public static boolean allow(Player player, Block spigot) {
        String reason = denial(player, spigot);
        if (reason == null) return true;
        Logging.msg(player, reason);
        return false;
    }
}
