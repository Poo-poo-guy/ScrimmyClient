package com.scrimmy.client.mixin;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NoiseBasedChunkGenerator.class)
public interface SeedLabNoiseGeneratorAccess {
    @Invoker("doCreateBiomes")
    void scrimmy$createBiomes(Blender blender, RandomState state, StructureManager structures, ChunkAccess chunk);

    @Invoker("doFill")
    ChunkAccess scrimmy$fillNoise(Blender blender, StructureManager structures, RandomState state,
                                ChunkAccess chunk, int minCellY, int cellCountY);

    @Invoker("createNoiseChunk")
    NoiseChunk scrimmy$createNoiseChunk(ChunkAccess chunk, StructureManager structures, Blender blender, RandomState state);
}
