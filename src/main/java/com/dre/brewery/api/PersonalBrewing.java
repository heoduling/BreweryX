package com.dre.brewery.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/**
 * API owned by BreweryX. Only ship this API after the native brewing engine can use it.
 * Look up the service for each operation and keep only values, never the provider, in a batch.
 */
public interface PersonalBrewing {
    /** Registered by BreweryX only after the cauldron, distiller and barrel are connected. */
    interface Engine {
        boolean isReady();
    }

    /** Inspects a player's explicit selection without consuming it. */
    Optional<Recipe> selected(UUID owner);

    /** Consumes that selection after the cauldron and first real ingredient have been validated. */
    boolean claimSelection(UUID owner, String orderId);

    /** Resolves the active definition for a batch or bottle already linked to the order. */
    Optional<Recipe> find(UUID owner, String orderId);

    record Recipe(UUID owner, String orderId, List<ItemStack> ingredients, int cookingMinutes,
                  int distillRuns, int agingDays, String barrel, Component title,
                  List<Component> lore, List<PotionEffect> effects, boolean glint) {
        public Recipe {
            ingredients = ingredients.stream().map(ItemStack::clone).toList();
            lore = List.copyOf(lore);
            effects = List.copyOf(effects);
        }
    }
}
