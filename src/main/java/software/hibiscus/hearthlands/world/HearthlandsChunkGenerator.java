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
import net.minecraft.world.level.WorldGenLevel;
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

import software.hibiscus.hearthlands.terrain.AquaticPlants;
import software.hibiscus.hearthlands.terrain.CaveSampler;
import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.Erratics;
import software.hibiscus.hearthlands.terrain.LandPlants;
import software.hibiscus.hearthlands.terrain.StepRole;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;

/**
 * Hearthlands overworld generator. All terrain math lives in
 * {@link TerrainSampler}; this class only asks it about columns and places
 * blocks. It does not use vanilla's noise router, aquifers or carvers: caves
 * come from {@link CaveSampler} and are cut while the chunk is filled.
 */
public final class HearthlandsChunkGenerator extends ChunkGenerator {
    public static final MapCodec<HearthlandsChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(
        i -> i.group(
                BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
                TerrainSettingsCodec.CODEC.fieldOf("settings").orElse(TerrainSettings.DEFAULT).forGetter(g -> g.settings)
            )
            .apply(i, i.stable(HearthlandsChunkGenerator::new))
    );

    private record Seeded(TerrainSampler sampler, ColumnPalette palette, LandPlants plants) {
    }

    private final TerrainSettings settings;
    /** The sampler for the current world seed; replaced only if the seed changes. */
    private final AtomicReference<Seeded> seeded = new AtomicReference<>();
    /** Vanilla's ore veins for the current {@link RandomState}. */
    private final AtomicReference<VeinSource> veins = new AtomicReference<>();

    private record VeinSource(RandomState state, OreVeins veins) {
    }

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
        return this.seeded(randomState.seed());
    }

    private Seeded seeded(long seed) {
        Seeded current = this.seeded.get();
        if (current == null || current.sampler().seed() != seed) {
            TerrainSampler sampler = new TerrainSampler(seed, this.settings);
            current = new Seeded(sampler, new ColumnPalette(seed, this.settings), new LandPlants(new AquaticPlants(sampler)));
            this.seeded.set(current);
        }
        return current;
    }

    private @Nullable OreVeins veins(RandomState randomState) {
        if (!this.settings.caves().oreVeins()) {
            return null;
        }
        VeinSource current = this.veins.get();
        if (current == null || current.state() != randomState) {
            current = new VeinSource(randomState, new OreVeins(randomState));
            this.veins.set(current);
        }
        return current.veins();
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
            this.fill(chunk, s, this.veins(randomState));
            return chunk;
        }, Util.backgroundExecutor().forName("buildTerrain"));
    }

    /** Erratic blocks by {@link Erratics.Material} ordinal. */
    private static final BlockState[] ERRATIC_BLOCKS = {
        Blocks.STONE.defaultBlockState(), Blocks.COBBLESTONE.defaultBlockState(), Blocks.ANDESITE.defaultBlockState(),
        Blocks.MOSSY_COBBLESTONE.defaultBlockState()
    };

    private void fill(ChunkAccess chunk, Seeded s, @Nullable OreVeins veins) {
        ChunkPos pos = chunk.getPos();
        int x0 = pos.getMinBlockX();
        int z0 = pos.getMinBlockZ();
        ColumnSample[] area = s.sampler().sampleArea(x0, z0, 16, 16);

        LevelHeightAccessor heightAccessor = chunk.getHeightAccessorForGeneration();
        int minY = Math.max(heightAccessor.getMinY(), this.settings.minY());
        int maxY = heightAccessor.getMaxY();
        int top = minY;
        for (ColumnSample c : area) {
            top = Math.max(top, ColumnPalette.topY(c));
        }
        // Erratics: the parts of every boulder that overlaps this chunk, cut to the chunk.
        List<int[]> boulders = new ArrayList<>();
        Erratics erratics = s.sampler().features().erratics();
        for (Erratics.Erratic e : erratics.in(x0, z0, x0 + 15, z0 + 15)) {
            erratics.blocks(e, (x, z) -> x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16
                ? area[(z - z0) * 16 + x - x0].height() : s.sampler().sample(x, z).height(), (x, y, z, m) -> {
                if (x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16 && y >= minY && y < maxY) {
                    boulders.add(new int[] {x - x0, y, z - z0, m.ordinal()});
                }
            });
        }
        for (int[] b : boulders) {
            top = Math.max(top, b[1]);
        }
        top = Math.min(top, maxY);
        CaveSampler.Volume caves = s.sampler().caves().sample(x0, z0, 16, 16, minY, top);
        OreVeins.Chunk veinChunk = veins == null ? null : veins.chunk(x0, z0);
        int veinMin = Math.max(minY, OreVeins.minY());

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
                    ColumnSample column = area[dz * 16 + dx];
                    int x = x0 + dx;
                    int z = z0 + dz;
                    int columnTop = Math.min(ColumnPalette.topY(column), maxY);
                    byte below = CaveTag.SOLID;
                    for (int y = minY; y <= columnTop; y++) {
                        byte tag = caves.at(x, y, z);
                        BlockState state = s.palette().stateAt(column, x, y, z, tag, below);
                        below = tag;
                        if (state.isAir()) {
                            continue;
                        }
                        if (veinChunk != null && y >= veinMin && y <= OreVeins.maxY()
                            && (state == ColumnPalette.STONE || state == ColumnPalette.DEEPSLATE)) {
                            BlockState vein = veinChunk.at(x, y, z);
                            if (vein != null) {
                                state = vein;
                            }
                        }
                        chunk.getSection(chunk.getSectionIndex(y)).setBlockState(dx, SectionPos.sectionRelative(y), dz, state, false);
                        if (CaveTag.fluid(tag) && y <= column.height()) {
                            // Pools are sealed and still; the ticks prove it rather than leave a leak for a player to find.
                            chunk.markPosForPostProcessing(mutable.set(x, y, z));
                        }
                        oceanFloor.update(dx, y, dz, state);
                        worldSurface.update(dx, y, dz, state);
                    }
                    if (column.step() != StepRole.NONE) {
                        this.markStep(chunk, column, mutable.set(x, 0, z));
                    }
                }
            }
            for (int[] b : boulders) {
                BlockState state = ERRATIC_BLOCKS[b[3]];
                chunk.getSection(chunk.getSectionIndex(b[1])).setBlockState(b[0], SectionPos.sectionRelative(b[1]), b[2], state, false);
                oceanFloor.update(b[0], b[1], b[2], state);
                worldSurface.update(b[0], b[1], b[2], state);
            }
        } finally {
            for (LevelChunkSection section : sections) {
                section.release();
            }
        }
    }

    /** Vanilla decoration, then the aquatic, waterside and meadow plants, then the trees, then the forest floor. */
    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager) {
        super.applyBiomeDecoration(level, chunk, structureManager);
        ChunkPos pos = chunk.getPos();
        LandPlants plants = this.seeded(level.getSeed()).plants();
        LandPlants.Decoration decoration = PlantPlacer.place(level, plants, pos.getMinBlockX(), pos.getMinBlockZ());
        TreePlacer.place(level, plants.trees(), pos.getMinBlockX(), pos.getMinBlockZ());
        FloorPlacer.place(level, plants.forestFloor().decorate(
            pos.getMinBlockX(), pos.getMinBlockZ(), 16, 16, decoration.columns(), decoration.stride(16), decoration.margin()
        ));
    }

    /**
     * Water is placed already settled, so it needs no fluid ticks. Steps get
     * them anyway: if the water there were not stable, it would move in the
     * first ticks rather than whenever a player happens to touch it.
     */
    private void markStep(ChunkAccess chunk, ColumnSample column, BlockPos.MutableBlockPos pos) {
        for (int y = column.height() + 1; y <= column.surfaceY(); y++) {
            chunk.markPosForPostProcessing(pos.setY(y));
        }
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor heightAccessor, RandomState randomState) {
        Seeded s = this.seeded(randomState);
        ColumnSample column = s.sampler().sample(x, z);
        int minY = Math.max(heightAccessor.getMinY(), this.settings.minY());
        int top = Math.min(ColumnPalette.topY(column), heightAccessor.getMaxY());
        // The roof and bed seals keep caves well under every surface except at an entrance's throat.
        CaveSampler.Volume caves = s.sampler().caves().entrances().near(x, z, 2.0)
            ? s.sampler().caves().sample(x, z, 1, 1, minY, top) : null;
        for (int y = top; y >= minY; y--) {
            BlockState state = caves == null ? s.palette().stateAt(column, x, y, z)
                : s.palette().stateAt(column, x, y, z, caves.at(x, y, z), caves.at(x, y - 1, z));
            if (type.isOpaque().test(state)) {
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
        int top = Math.min(ColumnPalette.topY(column), heightAccessor.getMaxY());
        CaveSampler.Volume caves = s.sampler().caves().sample(x, z, 1, 1, Math.max(minY, this.settings.minY()), top);
        BlockState[] states = new BlockState[heightAccessor.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = minY + i;
            states[i] = y < this.settings.minY() ? Blocks.AIR.defaultBlockState()
                : s.palette().stateAt(column, x, y, z, caves.at(x, y, z), caves.at(x, y - 1, z));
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
