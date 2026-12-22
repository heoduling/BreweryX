package com.dre.brewery.api;

import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/**
 * Optional extension. Register the same instance under PersonalBrewing.class.
 * All calls are on Folia region threads. Use concurrent in-memory snapshots, never storage I/O.
 * Recipe.owner is always the author. Brewer is captured at the first accepted ingredient.
 */
public interface PublicBrewing extends PersonalBrewing {
    record Brewer(UUID id, String name) {}
    record Order(UUID author, String orderId) {}

    /** Publish a new immutable snapshot on approval/visibility changes. Return the same instance until then. */
    Index publicRecipes();

    /** Atomically check current authorization and consume the matching explicit selection. */
    boolean claimSelected(Brewer brewer, Order order);

    /** Check current publication/approval and operator policy at first fill. No side effects. */
    boolean canBindPublic(Brewer brewer, Order order, int cookingMinutes);

    /** Resolve an approved, already-bound order, independent of current sharing. Supply the signed lore. */
    Optional<Recipe> findBound(Brewer brewer, Order order);

    /**
     * Only include approved, currently public orders. Stack amount is counted separately from item identity.
     * Exact collisions, including recipes differing only in later processing, are never tie-broken.
     */
    final class Index {
        private final Map<Map<ItemStack, Integer>, Optional<Order>> exact = new HashMap<>();
        private final Map<Order, Map<ItemStack, Integer>> byOrder = new HashMap<>();
        private final Map<ItemStack, Map<Integer, BitSet>> byItem = new HashMap<>();

        public Index(Collection<Recipe> published) {
            int slot = 0;
            for (Recipe recipe : published) {
                var amounts = counts(recipe.ingredients());
                if (amounts.isEmpty()) throw new IllegalArgumentException("Empty public recipe");
                var order = new Order(recipe.owner(), recipe.orderId());
                var previous = byOrder.putIfAbsent(order, amounts);
                if (previous != null) {
                    if (!previous.equals(amounts)) throw new IllegalArgumentException("Inconsistent order ingredients");
                    continue;
                }
                exact.merge(amounts, Optional.of(order), (left, right) -> Optional.empty());
                for (var entry : amounts.entrySet()) {
                    byItem.computeIfAbsent(entry.getKey(), ignored -> new HashMap<>())
                        .computeIfAbsent(entry.getValue(), ignored -> new BitSet()).set(slot);
                }
                slot++;
            }
        }

        public static Map<ItemStack, Integer> counts(List<ItemStack> ingredients) {
            var counts = new HashMap<ItemStack, Integer>();
            for (ItemStack stack : ingredients) {
                if (stack.isEmpty()) throw new IllegalArgumentException("Empty ingredient");
                counts.merge(stack.asOne(), stack.getAmount(), Math::addExact);
            }
            return counts;
        }

        /** Keys are one-item snapshots. No recipe enumeration or match hints on the player path. */
        public boolean accepts(Map<ItemStack, Integer> amounts) {
            BitSet possible = null;
            for (var entry : amounts.entrySet()) {
                var byCount = byItem.get(entry.getKey());
                if (byCount == null) return false;
                var enough = new BitSet();
                for (var option : byCount.entrySet()) {
                    if (option.getKey() >= entry.getValue()) enough.or(option.getValue());
                }
                if (possible == null) possible = enough;
                else possible.and(enough);
                if (possible.isEmpty()) return false;
            }
            return possible != null;
        }

        /** True for a full match, even when several orders collide. */
        public boolean hasExact(Map<ItemStack, Integer> amounts) {
            return exact.containsKey(amounts);
        }

        public boolean contains(Order order, Map<ItemStack, Integer> amounts) {
            return amounts.equals(byOrder.get(order));
        }

        public Optional<Order> unique(Map<ItemStack, Integer> amounts) {
            return exact.getOrDefault(amounts, Optional.empty());
        }
    }
}
