package com.scrimmy.client.seedlab;

import com.scrimmy.client.mixin.SeedLabPredictionAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

record SeedLabSample(ChunkPos pos, int[] surface, BitSet testedBlocks) {
    static final int COLUMNS = 16;
    static final int MIN_Y = -64;
    static final int MAX_Y = 319;
    private static final int Y_STEP = 2;
    private static final int UNDER_SURFACE = 4;
    private static final int VERTICAL_SAMPLES = (MAX_Y - MIN_Y + 1) / Y_STEP;

    static Set<Block> surfacePlants(Registry<Block> blocks) {
        var plants = new HashSet<>(Set.of(Blocks.MANGROVE_ROOTS, Blocks.MUDDY_MANGROVE_ROOTS, Blocks.BEE_NEST,
                Blocks.CACTUS, Blocks.BAMBOO, Blocks.PUMPKIN, Blocks.MELON,
                Blocks.BROWN_MUSHROOM_BLOCK, Blocks.RED_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM));
        for (var tag : List.of(BlockTags.LOGS, BlockTags.LEAVES, BlockTags.WART_BLOCKS))
            blocks.getOrThrow(tag).stream().map(Holder::value).forEach(plants::add);
        return Set.copyOf(plants);
    }

    static SeedLabSample expected(ProtoChunk chunk) {
        return capture(chunk, Heightmap.Types.WORLD_SURFACE_WG, null, Set.of(), true);
    }

    static SeedLabSample actual(ClientLevel level, LevelChunk chunk, Set<Block> ignoredSurface) {
        var handler = ((SeedLabPredictionAccess) level).scrimmy$predictions();
        var pending = ((SeedLabPredictionAccess.Handler) handler).scrimmy$verifiedStates();
        return capture(chunk, Heightmap.Types.WORLD_SURFACE, pending.isEmpty() ? null : pending, ignoredSurface, false);
    }

    private static SeedLabSample capture(ChunkAccess chunk, Heightmap.Types type,
                                         Long2ObjectOpenHashMap<?> pending, Set<Block> ignoredSurface, boolean expected) {
        var pos = chunk.getPos();
        var surface = new int[COLUMNS];
        var testedBlocks = new BitSet(COLUMNS * VERTICAL_SAMPLES);
        var cursor = new BlockPos.MutableBlockPos();
        for (int column = 0; column < COLUMNS; column++) {
            int x = pos.getBlockX(2 + (column % 4) * 4);
            int z = pos.getBlockZ(2 + (column / 4) * 4);
            // WORLD_SURFACE_WG and WORLD_SURFACE have the same non-air predicate.
            // A pending local break can lower the live heightmap, so start at the world top in that case.
            int top = pending == null && chunk.hasPrimedHeightmap(type) ? chunk.getHeight(type, x, z) : MAX_Y;
            while (top >= MIN_Y && !countsAsSurface(block(chunk, cursor.set(x, top, z), pending), ignoredSurface)) top--;
            surface[column] = top;
            int limit = expected ? top - UNDER_SURFACE : MAX_Y;
            for (int y = MIN_Y; y <= limit; y += Y_STEP) {
                var state = block(chunk, cursor.set(x, y, z), pending);
                if (expected ? state.blocksMotion() : state.isAir())
                    testedBlocks.set(column * VERTICAL_SAMPLES + (y - MIN_Y) / Y_STEP);
            }
        }
        return new SeedLabSample(pos, surface, testedBlocks);
    }

    private static BlockState block(ChunkAccess chunk, BlockPos pos, Long2ObjectOpenHashMap<?> pending) {
        if (pending != null) {
            var verified = (SeedLabPredictionAccess.VerifiedState) pending.get(pos.asLong());
            if (verified != null) return verified.scrimmy$blockState();
        }
        return chunk.getBlockState(pos);
    }

    private static boolean countsAsSurface(BlockState state, Set<Block> ignoredSurface) {
        return (state.blocksMotion() || !state.getFluidState().isEmpty()) && !ignoredSurface.contains(state.getBlock());
    }

    int surfaceMatches(SeedLabSample actual) {
        int matches = 0;
        for (int column = 0; column < COLUMNS; column++) {
            if (surface[column] == actual.surface[column]) matches++;
        }
        return matches;
    }

    int cavities(SeedLabSample actual) {
        int count = 0;
        for (int index = testedBlocks.nextSetBit(0); index >= 0; index = testedBlocks.nextSetBit(index + 1)) {
            if (actual.testedBlocks.get(index)) count++;
        }
        return count;
    }
}
