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

import com.dre.brewery.utility.BUtil;
import com.dre.brewery.utility.BoundingBox;
import com.dre.brewery.utility.MinecraftVersion;
import com.google.common.collect.ImmutableMap;
import lombok.Getter;
import lombok.Setter;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.BlockVector;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * The Blocks that make up a Barrel in the World
 */
@Getter
@Setter
public abstract class BarrelBody {

    protected Block spigot;
    protected final BoundingBox bounds;
    protected byte signoffset;

    private static final Map<BlockVector, BarrelPart> UNTRANSFORMED_SMALL_BARREL_PART_MAP = Map.of(
        new BlockVector(1, 0, 0), BarrelPart.BOTTOM_RIGHT,
        new BlockVector(1, 0, 1), BarrelPart.BOTTOM_LEFT,
        new BlockVector(1, 1, 0), BarrelPart.TOP_RIGHT,
        new BlockVector(1, 1, 1), BarrelPart.TOP_LEFT,
        new BlockVector(2, 0, 0), BarrelPart.BOTTOM_RIGHT,
        new BlockVector(2, 0, 1), BarrelPart.BOTTOM_LEFT,
        new BlockVector(2, 1, 0), BarrelPart.TOP_RIGHT,
        new BlockVector(2, 1, 1), BarrelPart.TOP_LEFT
    );

    private static final Map<BlockVector, BarrelPart> UNTRANSFORMED_LARGE_BARREL_PART_MAP = new ImmutableMap.Builder<BlockVector, BarrelPart>()
        .put(new BlockVector(1, 0, -1), BarrelPart.BOTTOM_RIGHT)
        .put(new BlockVector(1, 0, 1), BarrelPart.BOTTOM_LEFT)
        .put(new BlockVector(1, 0, 0), BarrelPart.BLOCK)
        .put(new BlockVector(1, 1, 1), BarrelPart.BLOCK)
        .put(new BlockVector(1, 1, -1), BarrelPart.BLOCK)
        .put(new BlockVector(1, 2, -1), BarrelPart.TOP_RIGHT)
        .put(new BlockVector(1, 2, 1), BarrelPart.TOP_LEFT)
        .put(new BlockVector(1, 2, 0), BarrelPart.BLOCK)
        .put(new BlockVector(1, 1, 0), BarrelPart.BLOCK)
        .put(new BlockVector(2, 0, -1), BarrelPart.BOTTOM_RIGHT)
        .put(new BlockVector(2, 0, 1), BarrelPart.BOTTOM_LEFT)
        .put(new BlockVector(2, 0, 0), BarrelPart.BLOCK)
        .put(new BlockVector(2, 1, 1), BarrelPart.BLOCK)
        .put(new BlockVector(2, 1, -1), BarrelPart.BLOCK)
        .put(new BlockVector(2, 2, -1), BarrelPart.TOP_RIGHT)
        .put(new BlockVector(2, 2, 1), BarrelPart.TOP_LEFT)
        .put(new BlockVector(2, 2, 0), BarrelPart.BLOCK)
        .put(new BlockVector(3, 0, -1), BarrelPart.BOTTOM_RIGHT)
        .put(new BlockVector(3, 0, 1), BarrelPart.BOTTOM_LEFT)
        .put(new BlockVector(3, 0, 0), BarrelPart.BLOCK)
        .put(new BlockVector(3, 1, 1), BarrelPart.BLOCK)
        .put(new BlockVector(3, 1, -1), BarrelPart.BLOCK)
        .put(new BlockVector(3, 2, -1), BarrelPart.TOP_RIGHT)
        .put(new BlockVector(3, 2, 1), BarrelPart.TOP_LEFT)
        .put(new BlockVector(3, 2, 0), BarrelPart.BLOCK)
        .put(new BlockVector(4, 0, -1), BarrelPart.BOTTOM_RIGHT)
        .put(new BlockVector(4, 0, 1), BarrelPart.BOTTOM_LEFT)
        .put(new BlockVector(4, 0, 0), BarrelPart.BLOCK)
        .put(new BlockVector(4, 1, 1), BarrelPart.BLOCK)
        .put(new BlockVector(4, 1, -1), BarrelPart.BLOCK)
        .put(new BlockVector(4, 2, -1), BarrelPart.TOP_RIGHT)
        .put(new BlockVector(4, 2, 1), BarrelPart.TOP_LEFT)
        .put(new BlockVector(4, 2, 0), BarrelPart.BLOCK)
        .put(new BlockVector(4, 1, 0), BarrelPart.BLOCK)
        .build();

    public BarrelBody(Block spigot, byte signoffset) {
        this(spigot, signoffset, null);
    }

    public BarrelBody(Block spigot, byte signoffset, @Nullable BoundingBox bounds) {
        this.spigot = spigot;
        this.signoffset = signoffset;
        this.bounds = bounds == null ? new BoundingBox(0, 0, 0, 0, 0, 0) : bounds;
    }

    /**
     * If the Sign of a Large Barrel gets destroyed, set signOffset to 0
     */
    public void destroySign() {
        signoffset = 0;
    }


    /**
     * direction of the barrel from the spigot
     */
    public static @Nullable BarrelFacing getDirection(Block spigot) {
        if (!readable(spigot)) return null;
        return inspect(spigot, BarrelAsset.isBarrelAsset(BarrelAsset.SIGN, spigot.getType()), null).direction();
    }

    public BarrelWoodType getWood() {
        BarrelFacing direction = savedDirection();
        if (direction == null) direction = getDirection(spigot);
        if (direction == null) return BarrelWoodType.ANY;
        Block wood = spigot.getRelative(direction.getFace());
        return readable(wood) ? BarrelWoodType.fromMaterial(wood.getType()) : BarrelWoodType.ANY;
    }

    /**
     * Returns true if this Block is part of this Barrel
     *
     * @param block the block to check
     * @return true if the given block is part of this Barrel
     */
    public boolean hasBlock(Block block) {
        if (block != null) {
            if (spigot.equals(block)) {
                return true;
            }
            if (spigot.getWorld().equals(block.getWorld())) {
                return bounds != null && bounds.contains(block.getX(), block.getY(), block.getZ());
            }
        }
        return false;
    }

    /**
     * Returns true if the Offset of the clicked Sign matches the Barrel.
     * <p>This prevents adding another sign to the barrel and clicking that.
     */
    public boolean isSignOfBarrel(byte offset) {
        return offset == 0 || signoffset == 0 || signoffset == offset;
    }

    /**
     * returns the Sign of a large barrel, the spigot if there is none
     */
    public Block getSignOfSpigot() {
        if (signoffset != 0) {
            if (BarrelAsset.isBarrelAsset(BarrelAsset.SIGN, spigot.getType())) {
                return spigot;
            }

            Block relative = spigot.getRelative(0, signoffset, 0);
            if (BarrelAsset.isBarrelAsset(BarrelAsset.SIGN, relative.getType())) {
                return relative;
            } else {
                signoffset = 0;
            }
        }
        return spigot;
    }

    /**
     * returns the fence above/below a block, itself if there is none
     */
    public static Block getSpigotOfSign(Block block) {

        int y = -2;
        while (y <= 1) {
            // Fence and Netherfence
            Block relative = block.getRelative(0, y, 0);
            if (BarrelAsset.isBarrelAsset(BarrelAsset.FENCE, relative.getType())) {
                return relative;
            }
            y++;
        }
        return block;
    }

    public abstract void remove(@Nullable Block broken, @Nullable Player breaker, boolean dropItems);

    /**
     * Regenerate the Barrel Bounds.
     *
     * @return true if successful, false if Barrel was broken and should be removed.
     */
    public abstract boolean regenerateBounds();

    // A missing result is inconclusive, never evidence of a broken barrel.
    protected record Inspection(@Nullable BarrelFacing direction, @Nullable Block broken, String reason) {
        boolean valid() { return direction != null; }
    }

    private static boolean readable(Block block) {
        return BUtil.isChunkLoaded(block)
            && (!MinecraftVersion.isFolia() || Bukkit.isOwnedByCurrentRegion(block.getLocation()));
    }

    private static BoundingBox footprint(Block tap, BarrelFacing facing, boolean small) {
        BarrelFacing side = facing.rotate90degrees();
        int x = tap.getX(), y = tap.getY(), z = tap.getZ();
        int left = small ? 0 : -1;
        int length = small ? 2 : 4;
        return new BoundingBox(x + facing.getDx() + left * side.getDx(), y,
            z + facing.getDz() + left * side.getDz(),
            x + length * facing.getDx() + side.getDx(), y + (small ? 1 : 2),
            z + length * facing.getDz() + side.getDz());
    }

    // Volume alone does not establish orientation. Match both corners relative to this tap.
    protected @Nullable BarrelFacing savedDirection() {
        if (bounds.isBad()) return null;
        boolean small = bounds.volume() == 8;
        for (BarrelFacing facing : BarrelFacing.values()) {
            BoundingBox expected = footprint(spigot, facing, small);
            if (bounds.getMin().equals(expected.getMin()) && bounds.getMax().equals(expected.getMax())) return facing;
        }
        return null;
    }

    protected Inspection inspectBody(boolean small) {
        BarrelFacing saved = savedDirection();
        if (saved != null && small != (bounds.volume() == 8)) saved = null;
        Inspection result = inspect(spigot, small, saved);
        if (result.valid() && saved == null) {
            BoundingBox box = footprint(spigot, result.direction(), small);
            bounds.setMin(box.getMin());
            bounds.setMax(box.getMax());
        }
        return result;
    }

    private static Inspection inspect(Block tap, boolean small, @Nullable BarrelFacing saved) {
        if (!readable(tap)) return new Inspection(null, null, "tap-unavailable");
        if (!BarrelAsset.isBarrelAsset(small ? BarrelAsset.SIGN : BarrelAsset.FENCE, tap.getType())) {
            return new Inspection(null, tap, "missing-tap");
        }
        // A registered barrel cannot rotate just because another wall is nearby.
        if (saved != null) return validate(tap, saved, small);
        Inspection match = null;
        boolean incomplete = false;
        for (BarrelFacing facing : BarrelFacing.values()) {
            Block first = tap.getRelative(facing.getFace());
            if (!readable(first)) {
                incomplete = true;
                continue;
            }
            if (!BarrelAsset.isBarrelAsset(small ? BarrelAsset.STAIRS : BarrelAsset.PLANKS, first.getType())) continue;
            Inspection candidate = validate(tap, facing, small);
            if (candidate.valid()) {
                if (match != null) return new Inspection(null, null, "multiple-complete-bodies");
                match = candidate;
            } else if (candidate.broken() == null) {
                incomplete = true;
            }
        }
        if (incomplete) return new Inspection(null, null, "candidate-unavailable");
        return match == null ? new Inspection(null, null, "no-confirmed-direction") : match;
    }

    private static Inspection validate(Block tap, BarrelFacing direction, boolean small) {
        // Both structures span at most two chunks per axis. Check all touched chunks
        // before reading any part or declaring damage, without loading adjacent chunks.
        BoundingBox box = footprint(tap, direction, small);
        for (int cx = box.getMin().x() >> 4; cx <= (box.getMax().x() >> 4); cx++) {
            for (int cz = box.getMin().z() >> 4; cz <= (box.getMax().z() >> 4); cz++) {
                if (!readable(tap.getWorld().getBlockAt(cx << 4, tap.getY(), cz << 4))) {
                    return new Inspection(null, null, "body-unavailable");
                }
            }
        }
        BarrelWoodType woodType = BarrelWoodType.fromMaterial(tap.getRelative(direction.getFace()).getType());
        BarrelFacing side = direction.rotate90degrees();
        var parts = small ? UNTRANSFORMED_SMALL_BARREL_PART_MAP : UNTRANSFORMED_LARGE_BARREL_PART_MAP;
        for (Map.Entry<BlockVector, BarrelPart> entry : parts.entrySet()) {
            BlockVector pos = entry.getKey();
            Block block = tap.getRelative(direction.getDx() * pos.getBlockX() + side.getDx() * pos.getBlockZ(),
                pos.getBlockY(), direction.getDz() * pos.getBlockX() + side.getDz() * pos.getBlockZ());
            if (!entry.getValue().matches(woodType, block.getBlockData(), direction)) {
                return new Inspection(null, block, "part-mismatch-" + direction);
            }
        }
        return new Inspection(direction, null, "complete");
    }

    protected String neighborTypes() {
        StringBuilder out = new StringBuilder();
        for (BarrelFacing facing : BarrelFacing.values()) {
            Block next = spigot.getRelative(facing.getFace());
            out.append(facing).append('=').append(readable(next) ? next.getType() : "unavailable").append(' ');
        }
        return out.toString();
    }

    /** Only confirmed damage returns a block. Never force-load neighboring chunks. */
    public Block getBrokenBlock(boolean force) {
        if (!readable(spigot)) return null;
        return inspectBody(BarrelAsset.isBarrelAsset(BarrelAsset.SIGN, spigot.getType())).broken();
    }

    public Block checkSBarrel() {
        return inspectBody(true).broken();
    }

    public Block checkLBarrel() {
        return inspectBody(false).broken();
    }
}
