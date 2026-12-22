package com.dre.brewery.api;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** Optional capability on the existing PersonalBrewing registration. All lookups are memory-only. */
public interface AutomaticBrewing extends PublicBrewing {
    /** One coherent view of approved orders the opener can brew now. Empty means unavailable, not no rights. */
    Optional<Access> access(UUID opener);

    enum Tier { OWNED, GRANTED, PUBLIC }

    /** An empty order means a collision in THIS tier. Never fall through to a lower tier. */
    record Match(Tier tier, Optional<Order> order) {}

    /** Reuse immutable indexes. Do not rebuild them on the interaction thread. */
    record Access(Index owned, Index granted, Index published) {
        public Access {
            Objects.requireNonNull(owned);
            Objects.requireNonNull(granted);
            Objects.requireNonNull(published);
        }

        public boolean accepts(Map<ItemStack, Integer> counts) {
            return owned.accepts(counts) || granted.accepts(counts) || published.accepts(counts);
        }

        public Optional<Match> match(Map<ItemStack, Integer> counts) {
            if (owned.hasExact(counts)) return Optional.of(new Match(Tier.OWNED, owned.unique(counts)));
            if (granted.hasExact(counts)) return Optional.of(new Match(Tier.GRANTED, granted.unique(counts)));
            if (published.hasExact(counts)) return Optional.of(new Match(Tier.PUBLIC, published.unique(counts)));
            return Optional.empty();
        }

        public Index index(Tier tier) {
            return switch (tier) {
                case OWNED -> owned;
                case GRANTED -> granted;
                case PUBLIC -> published;
            };
        }
    }
}
