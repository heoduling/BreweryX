package com.dre.brewery;

import com.dre.brewery.api.AutomaticBrewing;
import com.dre.brewery.api.PublicBrewing;
import com.dre.brewery.api.PublicBrewing.Brewer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Detached snapshots. The ordinary ingredient list may have discarded components or merged variants. */
final class Discovery {
    private record Sample(ItemStack one, String encoded, int count) {}

    final Brewer brewer;
    final boolean publicOnly;
    final int start;
    private final List<Sample> samples;
    private boolean prompted;

    void prompt(org.bukkit.entity.Player player) {
        if (prompted) return;
        prompted = true;
        player.sendActionBar(net.kyori.adventure.text.Component.text("同料配方有多份，请在「我的配方」指定后再来取酒。"));
    }

    Discovery(Brewer brewer) {
        this(brewer, false, 0, List.of());
    }

    private Discovery(Brewer brewer, boolean publicOnly, int start, List<Sample> samples) {
        this.brewer = brewer;
        this.publicOnly = publicOnly;
        this.start = start;
        this.samples = List.copyOf(samples);
    }

    Map<ItemStack, Integer> counts() {
        var result = new HashMap<ItemStack, Integer>();
        for (Sample sample : samples) result.put(sample.one, sample.count);
        return result;
    }

    boolean accepts(PublicBrewing service, ItemStack item) {
        var next = counts();
        next.merge(item.asOne(), 1, Integer::sum);
        return accepts(service, next);
    }

    boolean accepts(PublicBrewing service, Map<ItemStack, Integer> next) {
        if (service instanceof AutomaticBrewing auto) {
            return auto.access(brewer.id()).map(view -> view.accepts(next)).orElse(false);
        }
        return service.publicRecipes().accepts(next);
    }

    // Same sample limits as BreweryLabels. A larger ordinary pot stays ordinary.
    @Nullable Discovery add(ItemStack item, boolean exclusive, int start) {
        var next = new ArrayList<>(samples);
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            if (!sample.one.isSimilar(item)) continue;
            if (sample.count >= 576) return null;
            next.set(i, new Sample(sample.one, sample.encoded, sample.count + 1));
            return new Discovery(brewer, exclusive, start, next);
        }
        if (samples.size() >= 9) return null;
        var one = item.asOne();
        byte[] data = one.serializeAsBytes();
        if (data.length > 16 * 1024) return null;
        next.add(new Sample(one, Base64.getEncoder().encodeToString(data), 1));
        return new Discovery(brewer, exclusive, start, next);
    }

    // No live ItemStack access from the storage worker. No aggregate writeUTF limit.
    String serialize() {
        var out = new StringBuilder(encodeBrewer(brewer)).append(';').append(publicOnly).append(';').append(start);
        for (var sample : samples) out.append(';').append(sample.count).append('@').append(sample.encoded);
        return out.toString();
    }

    static Discovery parse(String value) {
        var parts = value.split(";");
        var samples = new ArrayList<Sample>();
        for (int i = 3; i < parts.length; i++) {
            var pair = parts[i].split("@", 2);
            var item = ItemStack.deserializeBytes(Base64.getDecoder().decode(pair[1]));
            samples.add(new Sample(item.asOne(), pair[1], Integer.parseInt(pair[0])));
        }
        return new Discovery(decodeBrewer(parts[0]), Boolean.parseBoolean(parts[1]), Integer.parseInt(parts[2]), samples);
    }

    static String encodeBrewer(Brewer brewer) {
        return brewer.id() + ":" + Base64.getEncoder().encodeToString(brewer.name().getBytes(StandardCharsets.UTF_8));
    }

    static Brewer decodeBrewer(String value) {
        return new Brewer(java.util.UUID.fromString(value.substring(0, 36)),
            new String(Base64.getDecoder().decode(value.substring(37)), StandardCharsets.UTF_8));
    }
}
