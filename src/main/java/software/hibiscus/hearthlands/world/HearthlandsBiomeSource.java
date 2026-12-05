/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import software.hibiscus.hearthlands.terrain.TerrainSampler;

/**
 * Plains everywhere, with a riparian variant on the ground within
 * {@code riparian_distance} blocks of any water. The client blends grass
 * colors across biomes, so the lusher riparian color fades in toward the
 * water.
 *
 * <p>A biome source is not told the world seed, so the Hearthlands chunk
 * generator binds its seeded {@link TerrainSampler} here. Chunk biomes are
 * always filled by the generator after binding, so they never depend on
 * when this is called. Lookups made before any chunk is generated (such as
 * the first spawn search) see plains.
 */
public final class HearthlandsBiomeSource extends BiomeSource {
    public static final double DEFAULT_RIPARIAN_DISTANCE = 8.0;

    public static final MapCodec<HearthlandsBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
        i -> i.group(
                Biome.CODEC.fieldOf("plains").forGetter(s -> s.plains),
                Biome.CODEC.fieldOf("riparian").forGetter(s -> s.riparian),
                Codec.doubleRange(0.0, 64.0)
                    .optionalFieldOf("riparian_distance")
                    .xmap(d -> d.orElse(DEFAULT_RIPARIAN_DISTANCE), Optional::of)
                    .forGetter(s -> s.riparianDistance)
            )
            .apply(i, HearthlandsBiomeSource::new)
    );

    private final Holder<Biome> plains;
    private final Holder<Biome> riparian;
    private final double riparianDistance;
    private volatile Supplier<@Nullable TerrainSampler> sampler = () -> null;

    public HearthlandsBiomeSource(Holder<Biome> plains, Holder<Biome> riparian, double riparianDistance) {
        this.plains = plains;
        this.riparian = riparian;
        this.riparianDistance = riparianDistance;
    }

    /** Called by the chunk generator that owns this biome source. */
    void bind(Supplier<@Nullable TerrainSampler> sampler) {
        this.sampler = sampler;
    }

    /** Biome of a quart column (4x4 blocks), judged at its center. */
    Holder<Biome> biomeAt(@Nullable TerrainSampler sampler, int quartX, int quartZ) {
        if (sampler == null) {
            return this.plains;
        }
        int x = QuartPos.toBlock(quartX) + 2;
        int z = QuartPos.toBlock(quartZ) + 2;
        return sampler.nearWater(x, z, this.riparianDistance) ? this.riparian : this.plains;
    }

    @Override
    protected MapCodec<HearthlandsBiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.of(this.plains, this.riparian);
    }

    @Override
    public BiomeResolver createResolver(Climate.Sampler climateSampler) {
        TerrainSampler terrain = this.sampler.get();
        return (quartX, quartY, quartZ) -> this.biomeAt(terrain, quartX, quartZ);
    }
}
