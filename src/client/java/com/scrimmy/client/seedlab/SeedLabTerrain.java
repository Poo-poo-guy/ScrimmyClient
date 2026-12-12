package com.scrimmy.client.seedlab;

import com.mojang.serialization.Lifecycle;
import com.scrimmy.client.mixin.SeedLabCarverConfigurationAccess;
import com.scrimmy.client.mixin.SeedLabNoiseGeneratorAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldGenerationContext;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Worker-owned vanilla worldgen. Only compact samples are cached. */
final class SeedLabTerrain {
    private static final Blender NO_BLENDING = Blender.empty();
    private static final int CARVER_RADIUS = 8;
    private static final int CACHE_SIZE = 128;
    // Biome definitions reference placed/configured features even though SeedLab stops before decoration.
    private static final Set<ResourceKey<?>> TERRAIN_KEYS = Set.of(Registries.BIOME, Registries.CONFIGURED_CARVER,
            Registries.CONFIGURED_FEATURE, Registries.PLACED_FEATURE, Registries.PROCESSOR_LIST,
            Registries.NOISE, Registries.DENSITY_FUNCTION,
            Registries.NOISE_SETTINGS, Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
    private static final List<RegistryDataLoader.RegistryData<?>> TERRAIN_REGISTRIES =
            RegistryDataLoader.WORLDGEN_REGISTRIES.stream()
                    .filter(data -> TERRAIN_KEYS.contains(data.key()))
                    .toList();

    private final RegistryAccess registries;
    private final NoiseBasedChunkGenerator generator;
    private final SeedLabNoiseGeneratorAccess generatorAccess;
    private final NoiseGeneratorSettings settings;
    private final Registry<Biome> biomes;
    private final Set<Block> ignoredSurface;
    private final LevelHeightAccessor height;
    private final PalettedContainerFactory palettes;
    private final WorldGenerationContext surfaceContext;
    private final LinkedHashMap<Long, SeedLabSample> cache = new LinkedHashMap<>(CACHE_SIZE, 0.75f, true);
    private RandomState state;
    private BiomeManager.NoiseBiomeSource noiseBiomes;
    private BiomeManager biomeManager;
    private StructureManager noStructures;
    private long seed;

    SeedLabTerrain() {
        // A read-only view avoids re-freezing Fabric's live static registries.
        var builtins = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        try (var vanilla = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(ServerPacksSource.createVanillaPackSource()))) {
            // A private block lookup resolves pack tags even when the Fabric client has no live tags.
            var blocks = new MappedRegistry<Block>(Registries.BLOCK, Lifecycle.stable());
            BuiltInRegistries.BLOCK.listElements().forEach(block ->
                    blocks.register(block.key(), block.value(), RegistrationInfo.BUILT_IN));
            TagLoader.loadTagsForRegistry(vanilla, blocks);
            var taggedBlocks = blocks.freeze();
            ignoredSurface = SeedLabSample.surfacePlants(taggedBlocks);
            var lookups = Stream.concat(builtins.listRegistries().filter(registry -> !registry.key().equals(Registries.BLOCK)),
                    Stream.of(taggedBlocks)).toList();
            registries = RegistryDataLoader.load(vanilla, lookups, TERRAIN_REGISTRIES);
        }
        // Named sets test membership against the passed holder's tags. Vanilla carvers pass the
        // live block holder, so use a direct set of those holders resolved from the private pack.
        for (var carver : registries.lookupOrThrow(Registries.CONFIGURED_CARVER)) {
            var configuration = carver.config();
            ((SeedLabCarverConfigurationAccess) configuration).scrimmy$replaceable(HolderSet.direct(
                    configuration.replaceable.stream().map(block -> BuiltInRegistries.BLOCK.wrapAsHolder(block.value())).toList()));
        }
        // These are the two Overworld entries referenced by the vanilla "normal" world preset.
        var biomesPreset = registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                .getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        var noiseSettings = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        generator = new NoiseBasedChunkGenerator(MultiNoiseBiomeSource.createFromPreset(biomesPreset), noiseSettings);
        generatorAccess = (SeedLabNoiseGeneratorAccess) (Object) generator;
        settings = generator.generatorSettings().value();
        biomes = registries.lookupOrThrow(Registries.BIOME);
        height = LevelHeightAccessor.create(generator.getMinY(), generator.getGenDepth());
        palettes = PalettedContainerFactory.create(registries);
        surfaceContext = new WorldGenerationContext(generator, height);
    }

    Set<Block> ignoredSurface() {
        return ignoredSurface;
    }

    void useSeed(long nextSeed) {
        if (state != null && seed == nextSeed) return;
        var next = RandomState.create(settings, registries.lookupOrThrow(Registries.NOISE), nextSeed);
        state = next;
        seed = nextSeed;
        cache.clear();
        noiseBiomes = (x, y, z) -> generator.getBiomeSource().getNoiseBiome(x, y, z, next.sampler());
        biomeManager = new BiomeManager(noiseBiomes, BiomeManager.obfuscateSeed(nextSeed));
        // Beardifier only asks for structure starts. There is no level or structure checker here.
        noStructures = new StructureManager(null, new WorldOptions(nextSeed, false, false), null) {
            @Override public List<StructureStart> startsForStructure(ChunkPos pos, Predicate<Structure> filter) {
                return List.of();
            }
        };
    }

    Result expected(ChunkPos pos) {
        checkInterrupted();
        var cached = cache.get(pos.toLong());
        if (cached != null) return new Result(cached, 0);

        long started = System.nanoTime();
        var chunk = new ProtoChunk(pos, UpgradeData.EMPTY, height, palettes, null);
        generatorAccess.scrimmy$createBiomes(NO_BLENDING, state, noStructures, chunk);
        chunk.setPersistedStatus(ChunkStatus.BIOMES);
        var noise = settings.noiseSettings().clampToHeightAccessor(chunk.getHeightAccessorForGeneration());
        int cellHeight = noise.getCellHeight();
        generatorAccess.scrimmy$fillNoise(NO_BLENDING, noStructures, state, chunk,
                Math.floorDiv(noise.minY(), cellHeight), Math.floorDiv(noise.height(), cellHeight));
        checkInterrupted();
        chunk.setPersistedStatus(ChunkStatus.NOISE);
        generator.buildSurface(chunk, surfaceContext, state, noStructures, biomeManager, biomes, NO_BLENDING);
        chunk.setPersistedStatus(ChunkStatus.SURFACE);
        carve(chunk);
        var sample = SeedLabSample.expected(chunk);
        long nanos = System.nanoTime() - started;
        cache.put(pos.toLong(), sample);
        if (cache.size() > CACHE_SIZE) cache.pollFirstEntry();
        return new Result(sample, nanos);
    }

    private void carve(ProtoChunk chunk) {
        var pos = chunk.getPos();
        var noise = chunk.getOrCreateNoiseChunk(c -> generatorAccess.scrimmy$createNoiseChunk(c, noStructures, NO_BLENDING, state));
        var context = new CarvingContext(generator, registries, height, noise, state, settings.surfaceRule());
        var random = new WorldgenRandom(new LegacyRandomSource(0));
        var mask = chunk.getOrCreateCarvingMask();
        Function<BlockPos, Holder<Biome>> biomeLookup = biomeManager::getBiome;
        // Vanilla chooses carvers from each origin biome at quart Y=0, then carves only the target.
        for (int x = pos.x - CARVER_RADIUS; x <= pos.x + CARVER_RADIUS; x++) {
            checkInterrupted();
            for (int z = pos.z - CARVER_RADIUS; z <= pos.z + CARVER_RADIUS; z++) {
                var biome = noiseBiomes.getNoiseBiome(QuartPos.fromSection(x), 0, QuartPos.fromSection(z));
                int index = 0;
                for (var entry : generator.getBiomeGenerationSettings(biome).getCarvers()) {
                    var carver = entry.value();
                    random.setLargeFeatureSeed(seed + index++, x, z);
                    if (carver.isStartChunk(random))
                        carver.carve(context, chunk, biomeLookup, random, noise.aquifer(), new ChunkPos(x, z), mask);
                }
            }
        }
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
    }

    record Result(SeedLabSample sample, long generationNanos) {}
}
