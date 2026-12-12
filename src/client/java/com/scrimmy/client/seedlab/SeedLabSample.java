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
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

record SeedLabSample(ChunkPos pos, int[] surface, BitSet blocks) {
    static final int COLUMNS = 16;
    static final int MIN_Y = -64;
    static final int MAX_Y = 319;
    static final int WIDTH = 16;
    static final int HEIGHT = MAX_Y - MIN_Y + 1;
    private static final Predicate<BlockState> AIR = BlockState::isAir;
    private static final Predicate<BlockState> SOLID = BlockState::blocksMotion;
    private static final Predicate<BlockState> NON_AIR = AIR.negate();
    private static final Predicate<BlockState> NON_SOLID = SOLID.negate();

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
        var cursor = new BlockPos.MutableBlockPos();
        for (int column = 0; column < COLUMNS; column++) {
            int blockColumn = sampledColumn(column);
            int x = pos.getBlockX(blockColumn % WIDTH);
            int z = pos.getBlockZ(blockColumn / WIDTH);
            // WORLD_SURFACE_WG and WORLD_SURFACE have the same non-air predicate.
            // A pending local break can lower the live heightmap, so start at the world top in that case.
            int top = pending == null && chunk.hasPrimedHeightmap(type) ? chunk.getHeight(type, x, z) : MAX_Y;
            while (top >= MIN_Y && !countsAsSurface(block(chunk, cursor.set(x, top, z), pending), ignoredSurface)) top--;
            surface[column] = top;
        }

        BitSet blocks = captureBlocks(chunk.getSections(), expected ? SOLID : AIR, expected ? NON_SOLID : NON_AIR);
        if (pending != null) {
            var entries = pending.long2ObjectEntrySet().fastIterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                long packed = entry.getLongKey();
                int x = BlockPos.getX(packed) - pos.getMinBlockX();
                int y = BlockPos.getY(packed);
                int z = BlockPos.getZ(packed) - pos.getMinBlockZ();
                if (x >= 0 && x < WIDTH && z >= 0 && z < WIDTH && y >= MIN_Y && y <= MAX_Y) {
                    var verified = (SeedLabPredictionAccess.VerifiedState) entry.getValue();
                    blocks.set(index(x, y, z), verified.scrimmy$blockState().isAir());
                }
            }
        }
        return new SeedLabSample(pos, surface, blocks);
    }

    private static BitSet captureBlocks(LevelChunkSection[] sections, Predicate<BlockState> predicate,
                                        Predicate<BlockState> other) {
        BitSet blocks = new BitSet(WIDTH * WIDTH * HEIGHT);
        for (int section = 0; section < sections.length; section++) {
            LevelChunkSection states = sections[section];
            if (!states.maybeHas(predicate)) continue;
            boolean uniform = !states.maybeHas(other);
            int sectionY = section * WIDTH;
            for (int z = 0; z < WIDTH; z++) {
                for (int x = 0; x < WIDTH; x++) {
                    int start = (z * WIDTH + x) * HEIGHT + sectionY;
                    if (uniform) {
                        blocks.set(start, start + WIDTH);
                    } else {
                        for (int y = 0; y < WIDTH; y++) {
                            if (predicate.test(states.getBlockState(x, y, z))) blocks.set(start + y);
                        }
                    }
                }
            }
        }
        return blocks;
    }

    static int sampledColumn(int column) {
        return (2 + (column / 4) * 4) * WIDTH + 2 + (column % 4) * 4;
    }

    static int index(int x, int y, int z) {
        return (z * WIDTH + x) * HEIGHT + y - MIN_Y;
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
}
