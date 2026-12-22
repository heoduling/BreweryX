package com.dre.brewery.recipe;

import com.dre.brewery.BreweryPlugin;
import com.dre.brewery.api.NativeRecipes;
import com.dre.brewery.api.PublicBrewing.Order;
import com.dre.brewery.configuration.ConfigManager;
import com.dre.brewery.utility.ItemMetaCompat;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import com.dre.brewery.api.PublicBrewing.Index;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** Publish only finished definitions. Queries never visit the mutable recipe registries. */
public final class NativeRecipeIndex implements NativeRecipes {
    public static final NativeRecipeIndex INSTANCE = new NativeRecipeIndex();
    private record Snapshot(long version, Map<Integer, List<List<RecipeItem>>> recipes,
                            List<RecipeItem> custom, Set<Material> simple, Set<Material> accepted) {}
    private volatile Snapshot current;
    private long generation;
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    public void reportConflict(Optional<Order> order) {
        var id = order.map(o -> o.author() + "/" + o.orderId()).orElse("multiple public orders");
        if (warned.add(id)) BreweryPlugin.getInstance().getLogger()
            .warning("Native recipe takes priority over public order " + id);
    }

    private NativeRecipeIndex() {}

    public synchronized void invalidate() {
        current = null;
    }

    public synchronized void refreshIfReady() {
        if (current != null) publish();
    }

    public synchronized void publish() {
        current = null;
        if (!ConfigManager.recipesReady()) return;
        Map<Integer, List<List<RecipeItem>>> groups = new HashMap<>();
        for (var recipe : BRecipe.getAllRecipes()) {
            var requirements = recipe.getIngredients().stream().map(NativeRecipeIndex::freeze).toList();
            int count = requirements.stream().mapToInt(RecipeItem::getAmount).reduce(0, Math::addExact);
            groups.computeIfAbsent(count, ignored -> new ArrayList<>()).add(requirements);
        }
        groups.replaceAll((count, group) -> List.copyOf(group));
        warned.clear();
        current = new Snapshot(++generation, Map.copyOf(groups),
            BCauldronRecipe.acceptedCustom.stream().map(NativeRecipeIndex::freeze).toList(),
            Set.copyOf(BCauldronRecipe.acceptedSimple), Set.copyOf(BCauldronRecipe.acceptedMaterials));
    }

    private static RecipeItem freeze(RecipeItem item) {
        var copy = item.getMutableCopy();
        copy.makeImmutable();
        return copy;
    }

    @Override public long revision() {
        var snapshot = current;
        return snapshot == null ? 0 : snapshot.version;
    }

    @Override public Result check(List<ItemStack> samples) {
        if (samples == null || samples.isEmpty() || samples.size() > 576) return Result.UNAVAILABLE;
        try {
            return checkCounts(Index.counts(samples));
        } catch (IllegalArgumentException | NullPointerException | ArithmeticException invalid) {
            return Result.UNAVAILABLE;
        }
    }

    public Result checkCounts(Map<ItemStack, Integer> counts) {
        var snapshot = current;
        if (snapshot == null) return Result.UNAVAILABLE;
        try {
            boolean match = matches(snapshot, counts);
            if (snapshot != current) return Result.UNAVAILABLE;
            return match ? Result.MATCH : Result.CLEAR;
        } catch (RuntimeException | LinkageError unsupported) {
            // External item resolvers can disappear during a reload. Never authorize on failure.
            return Result.UNAVAILABLE;
        }
    }

    private static boolean matches(Snapshot snapshot, Map<ItemStack, Integer> counts) {
        int total = counts.values().stream().reduce(0, Math::addExact);
        var candidates = snapshot.recipes.get(total);
        if (candidates == null) return false;
        var samples = new ArrayList<Sample>();
        int[] amounts = new int[counts.size()];
        for (var entry : counts.entrySet()) {
            var stack = entry.getKey();
            if (!snapshot.accepted.contains(stack.getType()) && !stack.hasItemMeta()) return false;
            var item = RecipeItem.match(stack, false, snapshot.custom, snapshot.simple);
            if (item == null) return false;
            amounts[samples.size()] = entry.getValue();
            samples.add(new Sample(stack, item.toIngredient(stack)));
        }
        for (var needs : candidates) {
            if (assign(samples, amounts, needs)) return true;
        }
        return false;
    }

    private record Sample(ItemStack stack, Ingredient ingredient) {
        boolean matches(RecipeItem need) {
            // An ordinary simple ingredient may have discarded metadata. A formal model
            // constraint must still hold on the submitted sample (also for lore + model).
            if (need instanceof CustomItem custom && custom.hasCustomModelData()
                && !Integer.valueOf(custom.getCustomModelData()).equals(ItemMetaCompat.getCustomModelData(stack.getItemMeta()))) {
                return false;
            }
            return need.matches(ingredient);
        }
    }

    // Allocate whole stack capacities. Reverse edges let a more specific requirement displace
    // an earlier wildcard without using a unit twice or expanding stacks into hundreds of nodes.
    private static boolean assign(List<Sample> samples, int[] amounts, List<RecipeItem> needs) {
        if (needs.size() == 1) {
            for (Sample sample : samples) if (!sample.matches(needs.getFirst())) return false;
            return true; // group key already enforces the exact total
        }
        int n = amounts.length;
        int end = n + needs.size() + 1;
        int[][] capacity = new int[end + 1][end + 1];
        for (int i = 0; i < n; i++) capacity[0][1 + i] = amounts[i];
        for (int j = 0; j < needs.size(); j++) {
            var need = needs.get(j);
            int target = 1 + n + j;
            capacity[target][end] = need.getAmount();
            boolean possible = false;
            for (int i = 0; i < n; i++) {
                if (samples.get(i).matches(need)) {
                    capacity[1 + i][target] = amounts[i];
                    possible = true;
                }
            }
            if (!possible) return false;
        }
        int[] parent = new int[end + 1];
        int[] queue = new int[end + 1];
        while (true) {
            Arrays.fill(parent, -1);
            int tail = 1;
            for (int head = 0; head < tail && parent[end] == -1; head++) {
                int u = queue[head];
                for (int v = 1; v <= end; v++) {
                    if (capacity[u][v] <= 0 || parent[v] != -1) continue;
                    parent[v] = u;
                    queue[tail++] = v;
                }
            }
            if (parent[end] == -1) return Arrays.stream(capacity[0]).allMatch(left -> left == 0);
            int delta = Integer.MAX_VALUE;
            for (int v = end; v != 0; v = parent[v]) delta = Math.min(delta, capacity[parent[v]][v]);
            for (int v = end; v != 0; v = parent[v]) {
                capacity[parent[v]][v] -= delta;
                capacity[v][parent[v]] += delta;
            }
        }
    }
}
