package com.scrimmy.client.basefinding;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Consumer;

/** Correlates nearby updates in the same client tick using already delivered entities and block states. */
public final class NaturalUpdateContext {
    public record Change(BlockPos pos, BlockState before, BlockState after) {}

    private final Set<FallingBlockEntity> active = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Long2ObjectOpenHashMap<Block> starts = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Block> landings = new Long2ObjectOpenHashMap<>();
    private Long2ObjectOpenHashMap<Block> recentLandings = new Long2ObjectOpenHashMap<>();
    private Long2ObjectOpenHashMap<Block> removed = new Long2ObjectOpenHashMap<>();
    private final ArrayList<TreeRoot> roots = new ArrayList<>();
    private final ArrayList<Change> pending = new ArrayList<>();

    private record TreeRoot(BlockPos pos, Block log) {}

    public void loaded(FallingBlockEntity entity, boolean observing) {
        active.add(entity);
        if (observing) observeStart(entity.blockPosition(), entity.getBlockState().getBlock());
    }

    void observeStart(BlockPos pos, Block block) { starts.put(pos.asLong(), block); }

    void observeLanding(BlockPos pos, Block block) { addLanding(removed, pos, block); }

    public void treeRoot(BlockPos pos, BlockState log) {
        roots.add(new TreeRoot(pos.immutable(), log.getBlock()));
    }

    public static boolean needsContext(BlockState before, BlockState after) {
        return NaturalUpdateFilter.gravity(before) || NaturalUpdateFilter.gravity(after)
                || before.isAir() && (after.is(BlockTags.LOGS) || concrete(after.getBlock()));
    }

    public void unloaded(FallingBlockEntity entity, boolean observing) {
        active.remove(entity);
        if (observing) {
            observeLanding(entity.blockPosition(), entity.getBlockState().getBlock());
            if (!entity.getStartPos().equals(BlockPos.ZERO))
                observeStart(entity.getStartPos(), entity.getBlockState().getBlock());
        }
    }

    public void record(BlockPos pos, BlockState before, BlockState after) {
        pending.add(new Change(pos.immutable(), before, after));
    }

    public int flush(Consumer<Change> accept) {
        int filtered = 0;
        if (!pending.isEmpty()) {
            for (FallingBlockEntity entity : active) {
                Block block = entity.getBlockState().getBlock();
                if (!entity.getStartPos().equals(BlockPos.ZERO)) observeStart(entity.getStartPos(), block);
                addLanding(landings, entity.blockPosition(), block);
            }
            for (Change change : pending) {
                long pos = change.pos.asLong();
                Block placed = change.after.getBlock();
                Block landed = landings.get(pos);
                if (landed == null) landed = removed.get(pos);
                if (landed == null) landed = recentLandings.get(pos);
                if ((change.after.isAir() && matches(starts.get(pos), change.before.getBlock()))
                        || matches(landed, placed) || landed instanceof ConcretePowderBlock && concrete(placed)
                        || grewFromSapling(change, placed)) filtered++;
                else accept.accept(change);
            }
            pending.clear();
        }
        roots.clear();
        starts.clear();
        landings.clear();
        var expired = recentLandings;
        recentLandings = removed;
        removed = expired;
        removed.clear();
        return filtered;
    }

    private boolean grewFromSapling(Change change, Block log) {
        if (!change.before.isAir()) return false;
        for (TreeRoot root : roots) {
            int height = change.pos.getY() - root.pos.getY();
            if (log == root.log && height >= 0 && height <= 32
                    && Math.abs(change.pos.getX() - root.pos.getX()) <= 7
                    && Math.abs(change.pos.getZ() - root.pos.getZ()) <= 7) return true;
        }
        return false;
    }

    private static final class ConcreteBlocks {
        private static final Set<Block> ALL = Set.of(Blocks.WHITE_CONCRETE, Blocks.ORANGE_CONCRETE,
            Blocks.MAGENTA_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIME_CONCRETE,
            Blocks.PINK_CONCRETE, Blocks.GRAY_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.CYAN_CONCRETE,
            Blocks.PURPLE_CONCRETE, Blocks.BLUE_CONCRETE, Blocks.BROWN_CONCRETE, Blocks.GREEN_CONCRETE,
            Blocks.RED_CONCRETE, Blocks.BLACK_CONCRETE);
    }

    private static boolean concrete(Block block) { return ConcreteBlocks.ALL.contains(block); }

    private static void addLanding(Long2ObjectOpenHashMap<Block> positions, BlockPos pos, Block block) {
        positions.put(pos.asLong(), block);
        positions.put(pos.below().asLong(), block);
    }

    private static boolean matches(Block falling, Block changed) {
        return falling == changed || falling instanceof AnvilBlock && changed instanceof AnvilBlock;
    }

    public void clearPending() {
        pending.clear();
        roots.clear();
        starts.clear();
        landings.clear();
        recentLandings.clear();
        removed.clear();
    }

    public void clear() {
        clearPending();
        active.clear();
    }
}
