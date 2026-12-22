package com.dre.brewery.api;

import java.util.List;
import org.bukkit.inventory.ItemStack;

/** BreweryX service. Check detached samples on their owning region, never on a database worker. */
public interface NativeRecipes {
    enum Result { MATCH, CLEAR, UNAVAILABLE }

    /** Exact formal ingredients, independent of cooking, quality, and cauldron display recipes.
     * Supply 1..576 nonempty stacks. Invalid samples or unresolved definitions return UNAVAILABLE. */
    Result check(List<ItemStack> samples);

    /** Thread-safe. Zero while unavailable. Recheck if service identity or revision changed. */
    long revision();
}
