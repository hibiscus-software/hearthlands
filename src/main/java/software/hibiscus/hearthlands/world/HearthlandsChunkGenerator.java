/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;

/**
 * Hearthlands overworld generator. All terrain math lives in
 * {@link TerrainSampler}; this class only asks it about columns and places
 * blocks. It does not use vanilla's noise router, aquifers or carvers.
 */
public final class HearthlandsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<HearthlandsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        i -> i.group(
                BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
                TerrainSettingsCodec.CODEC.fieldOf("settings").orElse(TerrainSettings.DEFAULT).forGetter(g -> g.settings)
            )
            .apply(i, i.stable(HearthlandsChunkGenerator::new))
    );

    private record Seeded(TerrainSampler sampler, ColumnPalette palette) {
    }

    private final TerrainSettings settings;
    /** The sampler for the current world seed; replaced only if the seed changes. */
    private final AtomicReference<Seeded> seeded = new AtomicReference<>();

    public HearthlandsChunkGenerator(BiomeSource biomeSource, TerrainSettings settings) {
        super(biomeSource);
        this.settings = settings;
        if (biomeSource instanceof HearthlandsBiomeSource hearthlands) {
            hearthlands.bind(() -> {
                Seeded current = this.seeded.get();
                return current == null ? null : current.sampler();
            });
        }
    }

    public TerrainSettings settings() {
        return this.settings;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @SuppressWarnings("deprecation")
    private Seeded seeded(RandomState randomState) {
        long seed = randomState.seed();
        Seeded current = this.seeded.get();
        if (current == null || current.sampler().seed() != seed) {
            current = new Seeded(new TerrainSampler(seed, this.settings), new ColumnPalette(seed, this.settings));
            this.seeded.set(current);
        }
        return current;
    }

    /**
     * Fills a chunk's biomes from the terrain sampler, one lookup per 4x4
     * column (biomes do not change with height here).
     */
    @Override
    public CompletableFuture<ChunkAccess> createBiomes(RandomState randomState, Blender blender, StructureManager structureManager, ChunkAccess chunk) {
        if (!(this.biomeSource instanceof HearthlandsBiomeSource source)) {
            return super.createBiomes(randomState, blender, structureManager, chunk);
        }
        Seeded s = this.seeded(randomState);
        return CompletableFuture.supplyAsync(() -> {
            ChunkPos pos = chunk.getPos();
            int quartX0 = QuartPos.fromBlock(pos.getMinBlockX());
            int quartZ0 = QuartPos.fromBlock(pos.getMinBlockZ());
            List<Holder<Biome>> columns = new ArrayList<>(16);
            for (int dz = 0; dz < 4; dz++) {
                for (int dx = 0; dx < 4; dx++) {
                    columns.add(source.biomeAt(s.sampler(), quartX0 + dx, quartZ0 + dz));
                }
            }
            chunk.fillBiomesFromNoise((quartX, quartY, quartZ) -> {
                int dx = quartX - quartX0;
                int dz = quartZ - quartZ0;
                return dx >= 0 && dx < 4 && dz >= 0 && dz < 4 ? columns.get(dz * 4 + dx) : source.biomeAt(s.sampler(), quartX, quartZ);
            });
            return chunk;
        }, Util.backgroundExecutor().forName("createBiomes"));
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(
        ChunkAccess chunk,
        Blender blender,
        RandomState randomState,
        StructureManager structureManager,
        BiomeManager biomeManager,
        @Nullable WorldGenRegion carverBiomeRegion,
        Set<Holder<Biome>> possibleBiomes
    ) {
        Seeded s = this.seeded(randomState);
        return CompletableFuture.supplyAsync(() -> {
            this.fill(chunk, s);
            return chunk;
        }, Util.backgroundExecutor().forName("buildTerrain"));
    }

    private void fill(ChunkAccess chunk, Seeded s) {
        ChunkPos pos = chunk.getPos();
        int x0 = pos.getMinBlockX();
        int z0 = pos.getMinBlockZ();
        // One column of border so water steps toward neighboring chunks can be found.
        ColumnSample[] area = s.sampler().sampleArea(x0 - 1, z0 - 1, 18, 18);

        LevelHeightAccessor heightAccessor = chunk.getHeightAccessorForGeneration();
        int minY = Math.max(heightAccessor.getMinY(), this.settings.minY());
        int maxY = heightAccessor.getMaxY();
        int top = minY;
        for (ColumnSample c : area) {
            top = Math.max(top, ColumnPalette.topY(c));
        }
        top = Math.min(top, maxY);

        Set<LevelChunkSection> sections = new HashSet<>();
        for (int i = chunk.getSectionIndex(top); i >= chunk.getSectionIndex(minY); i--) {
            LevelChunkSection section = chunk.getSection(i);
            section.acquire();
            sections.add(section);
        }
        try {
            Heightmap oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
            Heightmap worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
            BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos();
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    ColumnSample column = area[(dz + 1) * 18 + dx + 1];
                    int x = x0 + dx;
                    int z = z0 + dz;
                    int columnTop = Math.min(ColumnPalette.topY(column), maxY);
                    for (int y = minY; y <= columnTop; y++) {
                        BlockState state = s.palette().stateAt(column, x, y, z);
                        if (state.isAir()) {
                            continue;
                        }
                        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(dx, SectionPos.sectionRelative(y), dz, state, false);
                        oceanFloor.update(dx, y, dz, state);
                        worldSurface.update(dx, y, dz, state);
                    }
                    if (column.hasWater()) {
                        this.markCascades(chunk, area, dx, dz, column, mutable.set(x, 0, z));
                    }
                }
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /**
     * Water is placed as still source blocks. Only where a reach steps down
     * into a lower one does it need a fluid tick, so it can cascade.
     */
    private void markCascades(ChunkAccess chunk, ColumnSample[] area, int dx, int dz, ColumnSample column, BlockPos.MutableBlockPos pos) {
        int lowest = column.waterLevel();
        int[][] sides = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] side : sides) {
            ColumnSample n = area[(dz + 1 + side[1]) * 18 + dx + 1 + side[0]];
            if (n.hasWater() && n.waterLevel() < lowest) {
                lowest = n.waterLevel();
            }
        }
        for (int y = lowest + 1; y <= column.waterLevel(); y++) {
            chunk.markPosForPostProcessing(pos.setY(y));
        }
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor, RandomState randomState) {
        Seeded s = this.seeded(randomState);
        ColumnSample column = s.sampler().sample(x, z);
        int minY = Math.max(heightAccessor.getMinY(), this.settings.minY());
        for (int y = Math.min(ColumnPalette.topY(column), heightAccessor.getMaxY()); y >= minY; y--) {
            if (type.isOpaque().test(s.palette().stateAt(column, x, y, z))) {
                return y + 1;
            }
        }
        return heightAccessor.getMinY();
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor heightAccessor, RandomState randomState) {
        Seeded s = this.seeded(randomState);
        ColumnSample column = s.sampler().sample(x, z);
        int minY = heightAccessor.getMinY();
        BlockState[] states = new BlockState[heightAccessor.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = minY + i;
            states[i] = y < this.settings.minY() ? Blocks.AIR.defaultBlockState() : s.palette().stateAt(column, x, y, z);
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> result, RandomState randomState, BlockPos feetPos, SamplerContext samplerContext) {
        ColumnSample c = this.seeded(randomState).sampler().sample(feetPos.getX(), feetPos.getZ());
        result.add(
            "Hearthlands: top " + c.height() + " " + c.surface()
                + (c.hasWater() ? " | " + c.waterType() + " at " + c.waterLevel() : "")
        );
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion worldGenRegion) {
        ChunkPos center = worldGenRegion.getCenter();
        BlockPos sourcePos = center.getWorldPosition().atY(worldGenRegion.getMaxY());
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(worldGenRegion.getSeed(), center.getMinBlockX(), center.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(worldGenRegion, sourcePos, center, random);
    }

    @Override
    public int getGenDepth() {
        return this.settings.height();
    }

    @Override
    public int getSeaLevel() {
        return this.settings.seaLevel();
    }

    @Override
    public int getMinY() {
        return this.settings.minY();
    }
}
