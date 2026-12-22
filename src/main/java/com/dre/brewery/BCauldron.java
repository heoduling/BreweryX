/*
 * BreweryX Bukkit-Plugin for an alternate brewing process
 * Copyright (C) 2024 The Brewery Team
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

package com.dre.brewery;

import com.dre.brewery.recipe.NativeRecipeIndex;
import com.dre.brewery.api.AutomaticBrewing;
import com.dre.brewery.integration.Hook;
import com.dre.brewery.integration.LandsHook;
import com.dre.brewery.utility.Logging;
import com.dre.brewery.api.NativeRecipes;
import com.dre.brewery.api.PublicBrewing.Order;
import com.dre.brewery.api.PersonalBrewing;
import com.dre.brewery.api.PublicBrewing;
import com.dre.brewery.api.PublicBrewing.Brewer;
import com.dre.brewery.api.events.IngedientAddEvent;
import com.dre.brewery.configuration.ConfigManager;
import com.dre.brewery.configuration.files.Config;
import com.dre.brewery.configuration.files.Lang;
import com.dre.brewery.recipe.BCauldronRecipe;
import com.dre.brewery.recipe.RecipeItem;
import com.dre.brewery.utility.BUtil;
import com.dre.brewery.utility.BukkitConstants;
import com.dre.brewery.utility.MaterialUtil;
import com.dre.brewery.utility.MinecraftVersion;
import com.dre.brewery.utility.Tuple;
import com.github.Anon8281.universalScheduler.scheduling.tasks.MyScheduledTask;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Effect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

@Getter
@Setter
public class BCauldron {

    private static final MinecraftVersion VERSION = BreweryPlugin.getMCVersion();
    private static final Config config = ConfigManager.getConfig(Config.class);
    private static final Lang lang = ConfigManager.getConfig(Lang.class);
    public static final int PARTICLEPAUSE = 15;
    private static final Set<UUID> plInteracted = ConcurrentHashMap.newKeySet();
    @Getter
    public static Map<Block, BCauldron> bcauldrons = new ConcurrentHashMap<>(); // All active cauldrons. Mapped to their block for fast retrieve

    private BIngredients ingredients = new BIngredients();
    private volatile PersonalRecipe.Batch personalBatch;
    @Getter(lombok.AccessLevel.NONE)
    @Setter(lombok.AccessLevel.NONE)
    private volatile Discovery discovery;
    private final Block block;
    private int state = 0;
    private boolean changed = false; // Not really needed anymore
    private BCauldronRecipe particleRecipe; // null if we haven't checked, empty if there is none
    private Color particleColor;
    private final Location particleLocation;
    private final UUID id;
    private MyScheduledTask foliaParticleTask;

    public BCauldron(Block block) {
        this.block = block;
        this.particleLocation = block.getLocation().add(0.5, 0.9, 0.5);
        this.id = UUID.randomUUID();
    }

    // loading from file
    public BCauldron(Block block, BIngredients ingredients, int state, UUID id) {
        this.block = block;
        this.state = state;
        this.ingredients = ingredients;
        particleLocation = block.getLocation().add(0.5, 0.9, 0.5);
        this.id = id;
    }

    /**
     * Updates this Cauldron, increasing the cook time and checking for Heatsource
     *
     * @return false if Cauldron needs to be removed
     */
    public boolean onUpdate() {
        // add a minute to cooking time
        if (!BUtil.isChunkLoaded(block)) {
            increaseState();
        } else {
            if (!MaterialUtil.isWaterCauldron(block.getType())) {
                // Catch any WorldEdit etc. removal
                return false;
            }
            // Check if fire still alive
            if (MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN))) {
                increaseState();
            }
        }
        return true;
    }

    /**
     * Will add a minute to the cooking time
     */
    public void increaseState() {
        if (personalBatch != null) {
            var recipe = personalBatch.link().find();
            if (recipe == null || !personalBatch.complete(recipe) || state >= recipe.cookingMinutes()) return;
        }
        state++;
        if (changed) {
            ingredients = ingredients.copy();
            changed = false;
        }
        particleColor = null;
    }

    // add an ingredient to the cauldron
    public void add(ItemStack ingredient, RecipeItem rItem) {
        if (ingredient == null || ingredient.getType() == Material.AIR) return;
        if (changed) {
            ingredients = ingredients.copy();
            changed = false;
        }

        particleRecipe = null;
        particleColor = null;
        // Direct additions without an attributable player cannot qualify for public discovery.
        discovery = null;
        ingredients.add(ingredient, rItem);
        block.getWorld().playEffect(block.getLocation(), Effect.EXTINGUISH, 0);
        if (state > 0) {
            state--;
        }
        if (config.isEnableCauldronParticles() && !config.isMinimalParticles()) {
            // Few little sparks and lots of water splashes. Offset by 0.2 in x and z
            block.getWorld().spawnParticle(BukkitConstants.INSTANT_EFFECT, particleLocation, 2, 0.2, 0, 0.2, new BukkitConstants.ParticleSpellWrapper().toInstance(Color.WHITE, 1f));
            block.getWorld().spawnParticle(BukkitConstants.SPLASH, particleLocation, 10, 0.2, 0, 0.2);
        }
    }


    // get cauldron by Block
    @Nullable
    public static BCauldron get(Block block) {
        return bcauldrons.get(block);
    }

    // get cauldron from block and add given ingredient
    private static boolean allowInteraction(Block block, Player player) {
        if (!Hook.LANDS.isEnabled() || LandsHook.LANDS.hasGeneralAccess(player, block.getLocation())) return true;
        Logging.msg(player, "&c当前区域未允许你使用酿酒锅，请联系领主检查通用交互权限。");
        return false;
    }

    // Calls the IngredientAddEvent and may be cancelled or changed
    public static boolean ingredientAdd(Block block, ItemStack ingredient, Player player) {
        if (ingredient == null || ingredient.isEmpty() || MaterialUtil.getFillLevel(block) == MaterialUtil.EMPTY) return false;
        if (!allowInteraction(block, player)) return false;
        BCauldron current = get(block);
        var service = PersonalRecipe.provider();
        if (current != null && current.personalBatch != null) {
            return addPersonal(block, current, ingredient, player, service, current.personalBatch.link().find());
        }
        boolean empty = current == null || (current.discovery == null && current.ingredients.getIngredientList().isEmpty());
        if (service != null && empty) {
            var recipe = service.selected(player.getUniqueId()).orElse(null);
            if (recipe != null) return addPersonal(block, current, ingredient, player, service, recipe);
        }

        RecipeItem nativeItem = BCauldronRecipe.acceptedMaterials.contains(ingredient.getType()) || ingredient.hasItemMeta()
            ? RecipeItem.getMatchingRecipeItem(ingredient, false) : null;
        var previous = current == null ? null : current.discovery;
        boolean exclusive = nativeItem == null || (previous != null && previous.publicOnly);
        var bridge = service instanceof PublicBrewing api ? api : null;
        var trail = empty && bridge != null ? new Discovery(brewer(player)) : previous;
        if (trail != null && !trail.brewer.id().equals(player.getUniqueId())) {
            // Mixed ordinary pots remain ordinary. Never take over a public-only pot.
            if (exclusive) return false;
            trail = null;
        }
        if (exclusive && (bridge == null || trail == null || !trail.accepts(bridge, ingredient)
            || !MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN)))) return false;

        var pot = current == null ? new BCauldron(block) : current;
        var event = new IngedientAddEvent(player, block, pot, ingredient.clone(),
            nativeItem != null ? nativeItem : RecipeItem.getMatchingRecipeItem(ingredient, true));
        int before = trail == null ? 0 : pot.ingredients.getIngredientsCount();
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled() || ingredient.isEmpty() || event.getIngredient() == null || event.getIngredient().isEmpty()
            || get(block) != current || pot.personalBatch != null || pot.discovery != previous
            || !MaterialUtil.isWaterCauldron(block.getType()) || MaterialUtil.getFillLevel(block) == MaterialUtil.EMPTY) return false;
        if (!allowInteraction(block, player)) return false;
        if (trail != null && (!event.willTakeItem() || !ingredient.isSimilar(event.getIngredient())
            || before != pot.ingredients.getIngredientsCount())) trail = null;

        int start = exclusive ? 0 : Math.max(0, pot.state - 1);
        var next = trail == null ? null : trail.add(ingredient, exclusive, start);
        if (exclusive) {
            if (next == null || PersonalRecipe.provider() != bridge || !next.accepts(bridge, next.counts())
                || !MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN))) return false;
            pot.state = 0;
            block.getWorld().playEffect(block.getLocation(), Effect.EXTINGUISH, 0);
        } else {
            pot.add(event.getIngredient(), event.getRecipeItem());
        }
        pot.discovery = next;
        if (current == null) {
            bcauldrons.put(block, pot);
            pot.startFoliaParticleTask();
        }
        return event.willTakeItem();
    }

    private static Brewer brewer(Player player) {
        return new Brewer(player.getUniqueId(), player.getName());
    }

    private static boolean addPersonal(Block block, @Nullable BCauldron current, ItemStack ingredient, Player player,
                                       PersonalBrewing service, PersonalBrewing.Recipe recipe) {
        if (recipe == null || service == null || !MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN))) return false;
        var previous = current == null ? null : current.personalBatch;
        var batch = previous == null ? new PersonalRecipe.Batch(recipe, service instanceof PublicBrewing ? brewer(player) : null) : previous;
        if (!batch.link().operator().equals(player.getUniqueId())) return false;
        var updated = batch.add(recipe, ingredient);
        if (updated == null) return false;

        BCauldron cauldron = current == null ? new BCauldron(block) : current;
        var event = new IngedientAddEvent(player, block, cauldron, ingredient.clone(),
            RecipeItem.getMatchingRecipeItem(ingredient, true));
        BreweryPlugin.getInstance().getServer().getPluginManager().callEvent(event);
        if (event.isCancelled() || !event.willTakeItem() || ingredient.isEmpty() || !ingredient.isSimilar(event.getIngredient())
            || get(block) != current || cauldron.personalBatch != previous
            || !MaterialUtil.isWaterCauldron(block.getType()) || MaterialUtil.getFillLevel(block) == MaterialUtil.EMPTY
            || !MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN))
            || PersonalRecipe.provider() != service || !allowInteraction(block, player)) return false;
        if (previous == null) {
            if (cauldron.discovery != null || !cauldron.ingredients.getIngredientList().isEmpty()) return false;
            boolean claimed = service instanceof PublicBrewing bridge
                ? bridge.claimSelected(batch.link().brewer(), batch.link().order())
                : service.claimSelection(player.getUniqueId(), recipe.orderId());
            if (!claimed) return false;
        }
        cauldron.personalBatch = updated;
        cauldron.state = 0;
        if (current == null) {
            bcauldrons.put(block, cauldron);
            cauldron.startFoliaParticleTask();
        }
        block.getWorld().playEffect(block.getLocation(), Effect.EXTINGUISH, 0);
        return true;
    }

    public @Nullable String serializeDiscovery() {
        var pending = discovery;
        return pending == null || personalBatch != null ? null : pending.serialize();
    }

    public void loadDiscovery(@Nullable String data) {
        discovery = data == null || personalBatch != null ? null : Discovery.parse(data);
    }

    public @Nullable UUID getFirstBrewerId() {
        var batch = personalBatch;
        var pending = discovery;
        if (batch != null) return batch.link().operator();
        return pending == null ? null : pending.brewer.id();
    }

    public @Nullable String serializePersonalBatch() {
        var batch = personalBatch;
        return batch == null ? null : batch.serialize();
    }

    public void loadPersonalBatch(@Nullable String data) {
        personalBatch = data == null ? null : PersonalRecipe.Batch.parse(data);
    }

    private @Nullable ItemStack bottlePersonal(Player player) {
        var batch = personalBatch;
        if (!batch.link().operator().equals(player.getUniqueId())) return null;
        var recipe = batch.link().find();
        if (recipe == null || !batch.complete(recipe) || state < recipe.cookingMinutes()) return null;
        var bottle = Brew.bottlePersonal(batch.link(), recipe, player);
        return bottle != null && recipe.equals(batch.link().find()) ? bottle : null;
    }

    // FILL listeners can change the held slot or replace the live stack behind the event.
    private record BottleSource(EquipmentSlot hand, int slot, ItemStack original) {
        boolean valid(PlayerInventory inventory) {
            if (inventory.getHeldItemSlot() != slot) return false;
            var current = hand == EquipmentSlot.OFF_HAND ? inventory.getItemInOffHand() : inventory.getItem(slot);
            return original.equals(current) && (original.getAmount() == 1 || inventory.firstEmpty() >= 0);
        }

        // Called on the interaction owner immediately after validation, before any world updates.
        void exchange(PlayerInventory inventory, ItemStack potion) {
            int empty = inventory.firstEmpty();
            ItemStack remainder = empty < 0 ? potion : original.getAmount() == 1 ? null : original.asQuantity(original.getAmount() - 1);
            if (hand == EquipmentSlot.OFF_HAND) inventory.setItemInOffHand(remainder);
            else inventory.setItem(slot, remainder);
            if (empty >= 0) inventory.setItem(empty, potion);
        }
    }

    private record Draw(ItemStack potion, @Nullable PersonalRecipe.Batch binding, int minutes, boolean selected) {
        Draw(ItemStack potion) {
            this(potion, null, 0, false);
        }
    }

    // Only a successful first draw fixes an automatic order. Prefixes never claim a selection.
    private @Nullable Draw firstBottle(Player player, Discovery pending) {
        var service = PersonalRecipe.provider();
        if (!(service instanceof PublicBrewing bridge)) {
            return pending.publicOnly ? null : new Draw(ingredients.cook(state, player));
        }
        if (bridge instanceof AutomaticBrewing auto) return automaticBottle(player, pending, auto);
        var index = bridge.publicRecipes();
        var counts = pending.counts();
        var order = index.unique(counts).orElse(null);
        if (order == null || (!pending.publicOnly && ingredients.hasNativeRoute(state))) {
            return pending.publicOnly ? null : new Draw(ingredients.cook(state, player));
        }
        if (!pending.brewer.id().equals(player.getUniqueId())) return null;
        int minutes = state - pending.start;
        var link = new PersonalRecipe.Link(order.author(), order.orderId(), pending.brewer);
        if (!bridge.canBindPublic(pending.brewer, order, minutes)) return null;
        var recipe = link.find();
        if (recipe == null || minutes < recipe.cookingMinutes()
            || !PublicBrewing.Index.counts(recipe.ingredients()).equals(counts)) return null;
        int water = MaterialUtil.getFillLevel(block);
        var bottle = Brew.bottlePersonal(link, recipe, player);
        if (bottle == null || discovery != pending || personalBatch != null || get(block) != this
            || state - pending.start != minutes || !MaterialUtil.isWaterCauldron(block.getType())
            || water == MaterialUtil.EMPTY || MaterialUtil.getFillLevel(block) != water
            || PersonalRecipe.provider() != bridge || bridge.publicRecipes() != index
            || !bridge.canBindPublic(pending.brewer, order, minutes)) return null;
        var binding = new PersonalRecipe.Batch(link, recipe.ingredients().stream().map(ItemStack::getAmount).toList());
        return new Draw(bottle, binding, recipe.cookingMinutes(), false);
    }

    private record Choice(AutomaticBrewing.Tier tier, Order order, boolean selected) {
        static final Choice NORMAL = new Choice(null, null, false);
    }

    // A null choice blocks the draw. Only NORMAL may invoke the original quality/failure path.
    private @Nullable Choice choose(Player player, Discovery pending, AutomaticBrewing service,
                                    Map<ItemStack, Integer> counts, boolean notify) {
        var access = service.access(pending.brewer.id()).orElse(null);
        if (access == null) return null;
        var match = access.match(counts).orElse(null);
        if (match == null) return pending.publicOnly ? null : Choice.NORMAL;
        var nativeResult = NativeRecipeIndex.INSTANCE.checkCounts(counts);
        if (nativeResult == NativeRecipes.Result.UNAVAILABLE) return null;
        if (nativeResult == NativeRecipes.Result.MATCH) {
            if (notify && access.published().hasExact(counts)) {
                NativeRecipeIndex.INSTANCE.reportConflict(access.published().unique(counts));
            }
            return pending.publicOnly ? null : Choice.NORMAL;
        }
        if (!pending.brewer.id().equals(player.getUniqueId())) return null;
        if (match.order().isPresent()) return new Choice(match.tier(), match.order().get(), false);

        var selected = service.selected(pending.brewer.id()).orElse(null);
        if (selected != null) {
            var order = new Order(selected.owner(), selected.orderId());
            if (access.index(match.tier()).contains(order, counts)
                && PublicBrewing.Index.counts(selected.ingredients()).equals(counts)) {
                return new Choice(match.tier(), order, true);
            }
        }
        if (notify) pending.prompt(player);
        return null;
    }

    private @Nullable Draw automaticBottle(Player player, Discovery pending, AutomaticBrewing service) {
        var counts = pending.counts();
        long version = NativeRecipeIndex.INSTANCE.revision();
        int minutes = state - pending.start;
        var choice = choose(player, pending, service, counts, true);
        if (choice == null) return null;
        Draw draw;
        PersonalBrewing.Recipe recipe = null;
        if (choice == Choice.NORMAL) {
            draw = new Draw(ingredients.cook(state, player));
        } else {
            var order = choice.order();
            var link = new PersonalRecipe.Link(order.author(), order.orderId(), pending.brewer);
            recipe = link.find();
            if (recipe == null || minutes < recipe.cookingMinutes()
                || !PublicBrewing.Index.counts(recipe.ingredients()).equals(counts)) return null;
            var bottle = Brew.bottlePersonal(link, recipe, player);
            var binding = new PersonalRecipe.Batch(link, recipe.ingredients().stream().map(ItemStack::getAmount).toList());
            draw = new Draw(bottle, binding, recipe.cookingMinutes(), choice.selected());
        }
        // FILL may have revoked access, switched providers, reloaded recipes or changed the pot.
        if (draw.potion() == null || discovery != pending || personalBatch != null || state - pending.start != minutes
            || service != PersonalRecipe.provider() || version != NativeRecipeIndex.INSTANCE.revision()
            || !choice.equals(choose(player, pending, service, counts, false))
            || (recipe != null && !recipe.equals(draw.binding().link().find()))) return null;
        return draw;
    }

    // Programmatic callers supply their own bottles. Only interactions spend an inventory item.
    public boolean fill(Player player, Block block) {
        return fill(player, block, null);
    }

    private boolean fill(Player player, Block block, @Nullable BottleSource source) {
        if (!player.hasPermission("brewery.cauldron.fill")) {
            lang.sendEntry(player, "Perms_NoCauldronFill");
            return true;
        }
        if (!this.block.equals(block) || !allowInteraction(block, player)) return false;
        if (source != null && !source.valid(player.getInventory())) return false;
        var batch = personalBatch;
        var pending = discovery;
        var provider = batch != null || pending != null ? PersonalRecipe.provider() : null;
        int before = state;
        var water = block.getBlockData();
        if (!(water instanceof Levelled level) || level.getLevel() <= 0) return false;
        Draw draw;
        if (batch != null) {
            draw = new Draw(bottlePersonal(player));
        } else if (pending != null) {
            draw = firstBottle(player, pending);
        } else {
            draw = new Draw(ingredients.cook(state, player));
        }
        if (draw == null || draw.potion() == null) return false;
        if ((source != null || batch != null || pending != null) && (get(block) != this || !this.block.equals(block)
            || personalBatch != batch || discovery != pending || !MaterialUtil.isWaterCauldron(block.getType())
            || !water.equals(block.getBlockData()))) return false;
        if ((batch != null || pending != null) && (provider != PersonalRecipe.provider() || before != state)) return false;
        if (!player.hasPermission("brewery.cauldron.fill") || !allowInteraction(block, player)
            || (source != null && (!player.isOnline() || !source.valid(player.getInventory())))) return false;
        // The selection is spent only after all event, inventory, pot and eligibility checks.
        if (draw.selected() && (!(provider instanceof AutomaticBrewing auto)
            || !auto.claimSelected(pending.brewer, draw.binding().link().order()))) return false;
        if (source != null) source.exchange(player.getInventory(), draw.potion());
        if (draw.binding() != null) {
            personalBatch = draw.binding();
            state = draw.minutes();
        }
        discovery = null;

        if (VERSION.isOrLater(MinecraftVersion.V1_13)) {
            BlockData data = block.getBlockData();
            if (!(data instanceof Levelled)) {
                remove(block);
                return false;
            }
            Levelled cauldron = ((Levelled) data);
            if (cauldron.getLevel() <= 0) {
                remove(block);
                return false;
            }

            // If the Water_Cauldron type exists and the cauldron is on last level
            if (MaterialUtil.WATER_CAULDRON != null && cauldron.getLevel() == 1) {
                // Empty Cauldron
                block.setType(Material.CAULDRON);
                remove(block);
            } else {
                cauldron.setLevel(cauldron.getLevel() - 1);

                // Update the new Level to the Block
                // We have to use the BlockData variable "data" here instead of the casted "cauldron"
                // otherwise < 1.13 crashes on plugin load for not finding the BlockData Class
                block.setBlockData(data);

                if (cauldron.getLevel() <= 0) {
                    remove(block);
                } else {
                    changed = true;
                }
            }

        } else {
            @SuppressWarnings("deprecation")
            byte data = block.getData();
            if (data > 3) {
                data = 3;
            } else if (data <= 0) {
                remove(block);
                return false;
            }
            data -= 1;
            MaterialUtil.setData(block, data);

            if (data == 0) {
                remove(block);
            } else {
                changed = true;
            }
        }
        if (VERSION.isOrLater(MinecraftVersion.V1_9)) {
            block.getWorld().playSound(block.getLocation(), Sound.ITEM_BOTTLE_FILL, 1f, 1f);
        }
        if (source == null) {
            if (personalBatch == null) {
                giveItem(player, draw.potion());
            } else {
                for (var remainder : player.getInventory().addItem(draw.potion()).values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), remainder);
                }
            }
        }
        return true;
    }

    // prints the current cooking time to the player
    public static void printTime(Player player, Block block) {
        if (!player.hasPermission("brewery.cauldron.time")) {
            lang.sendEntry(player, "Error_NoPermissions");
            return;
        }
        BCauldron bcauldron = get(block);
        if (bcauldron != null) {
            if (bcauldron.state > 1) {
                lang.sendEntry(player, "Player_CauldronInfo1", "" + bcauldron.state);
            } else {
                lang.sendEntry(player, "Player_CauldronInfo2");
            }
        }
    }

    public void cookEffect() {
        assert !VERSION.isFolia() || BreweryPlugin.getScheduler().isRegionThread(block.getLocation())
            : "cookEffect must run on owning region thread";
        if (BUtil.isChunkLoaded(block) && MaterialUtil.isCauldronHeatSource(block.getRelative(BlockFace.DOWN))) {
            Color color = getParticleColor();
            // Colorable spirally spell, 0 count enables color instead of the offset variables
            // Configurable RGB color. The last parameter seems to control the hue and motion, but I couldn't find
            // how exactly in the client code. 1025 seems to be the best for color brightness and upwards motion

            if (VERSION.isOrLater(MinecraftVersion.V1_21)) {
                block.getWorld().spawnParticle(BukkitConstants.ENTITY_EFFECT, getRandParticleLoc(), 0, color);
            } else {
                block.getWorld().spawnParticle(BukkitConstants.ENTITY_EFFECT, getRandParticleLoc(), 0,
                    ((double) color.getRed()) / 255.0,
                    ((double) color.getGreen()) / 255.0,
                    ((double) color.getBlue()) / 255.0,
                    1025.0);
            }

            if (config.isMinimalParticles()) {
                return;
            }

            if (ThreadLocalRandom.current().nextFloat() > 0.85f) {
                // Dark pixely smoke cloud at 0.4 random in x and z
                // 0 count enables direction, send to y = 1 with speed 0.09
                block.getWorld().spawnParticle(BukkitConstants.LARGE_SMOKE, getRandParticleLoc(), 0, 0, 1, 0, 0.09);
            }
            if (ThreadLocalRandom.current().nextFloat() > 0.2f) {
                // A Water Splash with 0.2 offset in x and z
                block.getWorld().spawnParticle(BukkitConstants.SPLASH, particleLocation, 1, 0.2, 0, 0.2);
            }

            if (VERSION.isOrLater(MinecraftVersion.V1_13) && ThreadLocalRandom.current().nextFloat() > 0.4f) {
                // Two hovering pixely dust clouds, a bit of offset and with DustOptions to give some color and size
                block.getWorld().spawnParticle(BukkitConstants.DUST, particleLocation, 2, 0.15, 0.2, 0.15, new Particle.DustOptions(color, 1.5f));
            }
        }
    }

    private Location getRandParticleLoc() {
        return new Location(particleLocation.getWorld(),
            particleLocation.getX() + (ThreadLocalRandom.current().nextDouble() * 0.8) - 0.4,
            particleLocation.getY(),
            particleLocation.getZ() + (ThreadLocalRandom.current().nextDouble() * 0.8) - 0.4);
    }

    /**
     * Get or calculate the particle color from the current best Cauldron Recipe
     * Also calculates the best Cauldron Recipe if not yet done
     *
     * @return the Particle Color, after potentially calculating it
     */
    @NotNull
    public Color getParticleColor() {
        if (state < 1) {
            return Color.fromRGB(153, 221, 255); // Bright Blue
        }
        if (particleColor != null) {
            return particleColor;
        }
        if (particleRecipe == null) {
            // Check for Cauldron Recipe
            particleRecipe = ingredients.getCauldronRecipe();
        }

        List<Tuple<Integer, Color>> colorList = null;
        if (particleRecipe != null) {
            colorList = particleRecipe.getParticleColor();
        }

        if (colorList == null || colorList.isEmpty()) {
            // No color List configured, or no recipe found
            colorList = new ArrayList<>(1);
            colorList.add(new Tuple<>(10, Color.fromRGB(77, 166, 255))); // Dark Aqua kind of Blue
        }
        int index = 0;
        while (index < colorList.size() - 1 && colorList.get(index).a() < state) {
            // Find the first index where the colorList Minute is higher than the state
            index++;
        }

        int minute = colorList.get(index).a();
        if (minute > state) {
            // going towards the minute
            int prevPos;
            Color prevColor;
            if (index > 0) {
                // has previous colours
                prevPos = colorList.get(index - 1).a();
                prevColor = colorList.get(index - 1).b();
            } else {
                prevPos = 0;
                prevColor = Color.fromRGB(153, 221, 255); // Bright Blue
            }

            particleColor = BUtil.weightedMixColor(prevColor, prevPos, state, colorList.get(index).b(), minute);
        } else if (minute == state) {
            // reached the minute
            particleColor = colorList.get(index).b();
        } else {
            // passed the last minute configured
            if (index > 0) {
                // We have more than one color, just use the last one
                particleColor = colorList.get(index).b();
            } else {
                // Only have one color, go towards a Gray
                Color nextColor = Color.fromRGB(138, 153, 168); // Dark Teal, Gray
                int nextPos = (int) (minute * 2.6f);

                if (nextPos <= state) {
                    // We are past the next color (Gray) as well, keep using it
                    particleColor = nextColor;
                } else {
                    particleColor = BUtil.weightedMixColor(colorList.get(index).b(), minute, state, nextColor, nextPos);
                }
            }
        }
        //P.p.log("RGB: " + particleColor.getRed() + "|" + particleColor.getGreen() + "|" + particleColor.getBlue());
        return particleColor;
    }

    public static void processCookEffects() {
        if (VERSION.isFolia()) return;
        if (!config.isEnableCauldronParticles()) return;
        if (bcauldrons.isEmpty()) {
            return;
        }
        final float chance = 1f / PARTICLEPAUSE;

        for (BCauldron cauldron : bcauldrons.values()) {
            if (ThreadLocalRandom.current().nextFloat() < chance) {
                BreweryPlugin.getScheduler().runTask(cauldron.block.getLocation(), cauldron::cookEffect);
            }
        }
    }

    private synchronized void startFoliaParticleTask() {
        if (!VERSION.isFolia()) {
            return;
        }
        if (!config.isEnableCauldronParticles()) {
            stopFoliaParticleTask();
            return;
        }
        if (foliaParticleTask != null && !foliaParticleTask.isCancelled()) {
            return;
        }
        long delay = ThreadLocalRandom.current().nextLong(1, PARTICLEPAUSE + 1L);
        foliaParticleTask = BreweryPlugin.getScheduler().runTaskTimer(block.getLocation(), () -> {
            if (config.isMinimalParticles() && ThreadLocalRandom.current().nextFloat() > 0.5f) {
                return;
            }
            cookEffect();
        }, delay, PARTICLEPAUSE);
    }

    private synchronized void stopFoliaParticleTask() {
        if (!VERSION.isFolia()) {
            return;
        }
        if (foliaParticleTask != null) {
            foliaParticleTask.cancel();
            foliaParticleTask = null;
        }
    }

    public static void startAllFoliaParticleTasks() {
        if (!VERSION.isFolia()) {
            return;
        }
        if (!config.isEnableCauldronParticles()) {
            stopAllFoliaParticleTasks();
            return;
        }
        for (BCauldron cauldron : bcauldrons.values()) {
            cauldron.startFoliaParticleTask();
        }
    }

    public static void stopAllFoliaParticleTasks() {
        if (!VERSION.isFolia()) {
            return;
        }
        for (BCauldron cauldron : bcauldrons.values()) {
            cauldron.stopFoliaParticleTask();
        }
    }

    static void clearInteractions() {
        plInteracted.clear();
    }

    private static void markInteraction(Player player) {
        UUID id = player.getUniqueId();
        if (!plInteracted.add(id)) return;
        Runnable clear = () -> plInteracted.remove(id);
        if (player.getScheduler().run(BreweryPlugin.getInstance(), task -> clear.run(), clear) == null) clear.run();
    }

    public static void clickCauldron(PlayerInteractEvent event) {
        Material materialInHand = event.getMaterial();
        ItemStack item = event.getItem();
        Player player = event.getPlayer();
        Block clickedBlock = event.getClickedBlock();
        assert clickedBlock != null;

        // The second hand can carry another valid ingredient (or a bottle). Never process it twice.
        if (event.getHand() == EquipmentSlot.OFF_HAND && plInteracted.remove(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        boolean reservedIngredient = player.isSneaking();
        if (!reservedIngredient && (materialInHand == Material.AIR || materialInHand == Material.BUCKET)) {
            return;

        } else if (!reservedIngredient && materialInHand == MaterialUtil.CLOCK) {
            printTime(player, clickedBlock);
            return;

            // fill a glass bottle with potion
        } else if (!reservedIngredient && materialInHand == Material.GLASS_BOTTLE) {
            BCauldron cauldron = get(clickedBlock);
            if (cauldron != null) {
                // Never fall through to vanilla water collection after a failed or cancelled draw.
                event.setCancelled(true);
                var hand = event.getHand();
                if (item == null || (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND)) return;
                if (hand == EquipmentSlot.HAND) markInteraction(player);
                var source = new BottleSource(hand, player.getInventory().getHeldItemSlot(), item.clone());
                cauldron.fill(player, clickedBlock, source);
            } else if (item != null && item.getAmount() > 1 && player.getInventory().firstEmpty() == -1) {
                event.setCancelled(true);
            }
            return;

            // Ignore Water Buckets
        } else if (!reservedIngredient && materialInHand == Material.WATER_BUCKET) {
            if (VERSION.isOrEarlier(MinecraftVersion.V1_9)) {
                // reset < 1.9 cauldron when refilling to prevent unlimited source of potions
                // We catch >=1.9 cases in the Cauldron Listener
                if (MaterialUtil.getFillLevel(clickedBlock) == 1) {
                    // will only remove when existing
                    BCauldron.remove(clickedBlock);
                }
            }
            return;
        }

        // Check if fire alive below cauldron when adding ingredients
        Block down = clickedBlock.getRelative(BlockFace.DOWN);
        if (MaterialUtil.isCauldronHeatSource(down)) {

            event.setCancelled(true);
            boolean handSwap = false;

            // Interact event is called twice!!!?? in 1.9, once for each hand.
            // Certain Items in Hand cause one of them to be cancelled or not called at all sometimes.
            // We mark if a player had the event for the main hand
            // If not, we handle the main hand in the event for the offhand
            if (VERSION.isOrLater(MinecraftVersion.V1_9)) {
                if (event.getHand() == EquipmentSlot.HAND) {
                    markInteraction(player);
                } else if (event.getHand() == EquipmentSlot.OFF_HAND) {
                    item = player.getInventory().getItemInMainHand();
                    if (item.getType() != Material.AIR) {
                        handSwap = true;
                    } else {
                        item = config.isUseOffhandForCauldron() ? event.getItem() : null;
                    }
                }
            }
            if (item == null) return;

            if (!player.hasPermission("brewery.cauldron.insert")) {
                lang.sendEntry(player, "Perms_NoCauldronInsert");
                return;
            }
            if (ingredientAdd(clickedBlock, item, player)) {
                boolean isBucket = item.getType().name().endsWith("_BUCKET");
                boolean isBottle = MaterialUtil.isBottle(item.getType());
                if (item.getAmount() > 1) {
                    item.setAmount(item.getAmount() - 1);

                    if (isBucket) {
                        giveItem(player, new ItemStack(Material.BUCKET));
                    } else if (isBottle) {
                        giveItem(player, new ItemStack(Material.GLASS_BOTTLE));
                    }
                } else {
                    if (isBucket) {
                        BUtil.setItemInHand(event, Material.BUCKET, handSwap);
                    } else if (isBottle) {
                        BUtil.setItemInHand(event, Material.GLASS_BOTTLE, handSwap);
                    } else {
                        item.setAmount(0);
                    }
                }
            }
        }
    }

    public static boolean isReservedPersonalIngredient(Block block, Player player, @Nullable ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        Material type = item.getType();
        if (type != Material.GLASS_BOTTLE && type != Material.CLOCK && type != Material.BUCKET
            && type != Material.WATER_BUCKET) return false;
        var current = get(block);
        if (current != null && current.personalBatch != null) {
            var batch = current.personalBatch;
            var recipe = batch.link().find();
            return recipe != null && batch.link().operator().equals(player.getUniqueId()) && batch.add(recipe, item) != null;
        }
        var service = PersonalRecipe.provider();
        if (service == null) return false;
        if (current != null && current.discovery != null) {
            return service instanceof PublicBrewing bridge && current.discovery.brewer.id().equals(player.getUniqueId())
                && current.discovery.accepts(bridge, item);
        }
        if (current != null && !current.ingredients.getIngredientList().isEmpty()) return false;
        var recipe = service.selected(player.getUniqueId()).orElse(null);
        if (recipe != null) return new PersonalRecipe.Batch(recipe, null).add(recipe, item) != null;
        return service instanceof PublicBrewing bridge && new Discovery(brewer(player)).accepts(bridge, item);
    }

    /**
     * Recalculate the Cauldron Particle Recipe
     */
    public static void reload() {
        if (!config.isEnableCauldronParticles()) {
            stopAllFoliaParticleTasks();
            return;
        }
        startAllFoliaParticleTasks();

        var scheduler = BreweryPlugin.getScheduler();
        for (BCauldron cauldron : bcauldrons.values()) {
            cauldron.particleRecipe = null;
            cauldron.particleColor = null;

            scheduler.execute(cauldron.block.getLocation(), () -> {
                if (BUtil.isChunkLoaded(cauldron.block) && MaterialUtil.isCauldronHeatSource(cauldron.block.getRelative(BlockFace.DOWN))) {
                    cauldron.getParticleColor();
                }
            });
        }
    }

    /**
     * reset to normal cauldron
     */
    public static boolean remove(Block block) {
        BCauldron removed = bcauldrons.remove(block);
        if (removed != null) {
            removed.stopFoliaParticleTask();
            return true;
        }
        return false;
    }

    /**
     * Are any Cauldrons in that World
     */
    public static boolean hasDataInWorld(World world) {
        return bcauldrons.keySet().stream().anyMatch(block -> block.getWorld().equals(world));
    }

    // unloads cauldrons that are in a unloading world
    // as they were written to file just before, this is safe to do
    public static void onUnload(World world) {
        List<Block> blocksToRemove = bcauldrons.keySet().stream()
            .filter(block -> block.getWorld().equals(world))
            .toList();
        blocksToRemove.forEach(BCauldron::remove);
    }

    /**
     * Unload all Cauldrons that have are in a unloaded World
     */
    public static void unloadWorlds() {
        List<World> worlds = BreweryPlugin.getInstance().getServer().getWorlds();
        List<Block> blocksToRemove = bcauldrons.keySet().stream()
            .filter(block -> !worlds.contains(block.getWorld()))
            .toList();
        blocksToRemove.forEach(BCauldron::remove);
    }

    public static void save(ConfigurationSection config, ConfigurationSection oldData) {
        BUtil.createWorldSections(config);

        if (!bcauldrons.isEmpty()) {
            int id = 0;
            for (BCauldron cauldron : bcauldrons.values()) {
                String worldName = cauldron.block.getWorld().getName();
                String prefix;

                if (worldName.startsWith("DXL_")) {
                    prefix = BUtil.getDxlName(worldName) + "." + id;
                } else {
                    prefix = cauldron.block.getWorld().getUID().toString() + "." + id;
                }

                config.set(prefix + ".block", cauldron.block.getX() + "/" + cauldron.block.getY() + "/" + cauldron.block.getZ());
                if (cauldron.state != 0) {
                    config.set(prefix + ".state", cauldron.state);
                }
                config.set(prefix + ".ingredients", cauldron.ingredients.serializeIngredients());
                config.set(prefix + ".personalBatch", cauldron.serializePersonalBatch());
                config.set(prefix + ".discovery", cauldron.serializeDiscovery());
                id++;
            }
        }
        // copy cauldrons that are not loaded
        if (oldData != null) {
            for (String uuid : oldData.getKeys(false)) {
                if (!config.contains(uuid)) {
                    config.set(uuid, oldData.get(uuid));
                }
            }
        }
    }

    // bukkit bug not updating the inventory while executing event, have to
    // schedule the give
    public static void giveItem(final Player player, final ItemStack item) {
        BreweryPlugin.getScheduler().runTaskLater(() -> player.getInventory().addItem(item), 1L);
    }

}
