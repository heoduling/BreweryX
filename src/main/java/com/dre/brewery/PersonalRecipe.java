package com.dre.brewery;

import com.dre.brewery.api.PersonalBrewing;
import com.dre.brewery.api.PublicBrewing;
import com.dre.brewery.api.PublicBrewing.Brewer;
import com.dre.brewery.api.PublicBrewing.Order;
import com.dre.brewery.api.PersonalBrewing.Recipe;
import com.dre.brewery.api.events.brew.BrewModifyEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

final class PersonalRecipe {
    private static final NamespacedKey KEY = new NamespacedKey("breweryx", "personal_recipe");

    private static final NamespacedKey BREWER = new NamespacedKey("breweryx", "personal_brewer");

    static @Nullable PersonalBrewing provider() {
        var registration = Bukkit.getServicesManager().getRegistration(PersonalBrewing.class);
        return registration != null && registration.getPlugin().isEnabled() ? registration.getProvider() : null;
    }

    record Link(UUID owner, String orderId, @Nullable Brewer brewer) {
        UUID operator() {
            return brewer == null ? owner : brewer.id();
        }

        Order order() {
            return new Order(owner, orderId);
        }

        @Nullable Recipe find() {
            var service = provider();
            if (service == null) return null;
            Recipe recipe;
            if (brewer == null) {
                recipe = service.find(owner, orderId).orElse(null);
            } else {
                if (!(service instanceof PublicBrewing bridge)) return null;
                recipe = bridge.findBound(brewer, order()).orElse(null);
            }
            return recipe != null && owner.equals(recipe.owner()) && orderId.equals(recipe.orderId()) ? recipe : null;
        }

        static Link parse(String value, @Nullable String brewer) {
            return new Link(UUID.fromString(value.substring(0, 36)), value.substring(37),
                brewer == null ? null : Discovery.decodeBrewer(brewer));
        }

        String serialize() {
            return owner + "/" + orderId;
        }

        void write(PotionMeta meta) {
            var data = meta.getPersistentDataContainer();
            data.set(KEY, PersistentDataType.STRING, serialize());
            if (brewer != null) data.set(BREWER, PersistentDataType.STRING, Discovery.encodeBrewer(brewer));
        }
    }

    record Batch(Link link, List<Integer> amounts) {
        Batch(Recipe recipe, @Nullable Brewer brewer) {
            this(new Link(recipe.owner(), recipe.orderId(), brewer), Collections.nCopies(recipe.ingredients().size(), 0));
        }

        @Nullable Batch add(Recipe recipe, ItemStack ingredient) {
            if (amounts.size() != recipe.ingredients().size()) return null;
            for (int i = 0; i < amounts.size(); i++) {
                ItemStack sample = recipe.ingredients().get(i);
                if (amounts.get(i) < sample.getAmount() && sample.isSimilar(ingredient)) {
                    var next = new ArrayList<>(amounts);
                    next.set(i, next.get(i) + 1);
                    return new Batch(link, List.copyOf(next));
                }
            }
            return null;
        }

        boolean complete(Recipe recipe) {
            if (amounts.size() != recipe.ingredients().size() || amounts.isEmpty()) return false;
            for (int i = 0; i < amounts.size(); i++) {
                if (amounts.get(i) != recipe.ingredients().get(i).getAmount()) return false;
            }
            return true;
        }

        String serialize() {
            return amounts.stream().map(String::valueOf).collect(Collectors.joining(",")) + ";"
                + (link.brewer == null ? "" : Discovery.encodeBrewer(link.brewer) + ";") + link.serialize();
        }

        static Batch parse(String value) {
            String[] parts = value.split(";", 2);
            String stored = parts[1];
            int end = stored.charAt(36) == ':' ? stored.indexOf(';') : -1;
            var link = Link.parse(stored.substring(end + 1), end < 0 ? null : stored.substring(0, end));
            return new Batch(link, Arrays.stream(parts[0].split(",")).map(Integer::valueOf).toList());
        }
    }

    static @Nullable Link read(PotionMeta meta) {
        String value = meta.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        return value == null ? null : Link.parse(value, meta.getPersistentDataContainer().get(BREWER, PersistentDataType.STRING));
    }

    static boolean ready(Brew brew, Recipe recipe) {
        return brew.getDistillRuns() >= recipe.distillRuns() && brew.getAgeTime() >= recipe.agingDays();
    }

    static boolean write(Brew brew, Recipe recipe, ItemStack item, PotionMeta meta,
                         BrewModifyEvent.Type stage, @Nullable Player player) {
        if (stage == BrewModifyEvent.Type.SEAL) {
            meta.displayName(recipe.title());
            meta.lore(recipe.lore());
            meta.setEnchantmentGlintOverride(recipe.glint());
            recipe.effects().forEach(effect -> meta.addCustomEffect(effect, true));
        } else {
            meta.displayName(text("定制酒 · 未封酒", NamedTextColor.WHITE));
            meta.lore(null);
        }
        var event = new BrewModifyEvent(brew, meta, stage, player);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        brew.save(meta);
        item.setItemMeta(meta);
        return true;
    }

    static Component text(String value, NamedTextColor color) {
        return Component.text(value, color).decoration(TextDecoration.ITALIC, false);
    }
}
