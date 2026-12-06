/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.client;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.DynamicBlockStateModel;
import net.neoforged.neoforge.client.model.block.CustomUnbakedBlockStateModel;

/**
 * A block model that tiles one large texture over a square of blocks: it
 * holds {@code size * size} models, one per tile, and each block uses the
 * tile at its x and z modulo the size, so neighbouring blocks always line up.
 * Models are listed row by row, north to south, each row west to east.
 */
public final class TiledBlockModel implements DynamicBlockStateModel {
    private final int size;
    private final List<BlockStateModel> tiles;
    @BakedQuad.MaterialFlags
    private final int materialFlags;

    private TiledBlockModel(int size, List<BlockStateModel> tiles) {
        this.size = size;
        this.tiles = tiles;
        int flags = 0;
        for (BlockStateModel tile : tiles) {
            flags |= tile.materialFlags();
        }
        this.materialFlags = flags;
    }

    private BlockStateModel tile(BlockPos pos) {
        return this.tiles.get(Mth.positiveModulo(pos.getZ(), this.size) * this.size + Mth.positiveModulo(pos.getX(), this.size));
    }

    @Override
    public @Nullable Object createGeometryKey(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
        return this.tile(pos).createGeometryKey(level, pos, state, random);
    }

    @Override
    public void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
        this.tile(pos).collectParts(level, pos, state, random, parts);
    }

    @Override
    public Material.Baked particleMaterial() {
        return this.tiles.getFirst().particleMaterial();
    }

    @Override
    public Material.Baked particleMaterial(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return this.tile(pos).particleMaterial(level, pos, state);
    }

    @Override
    @BakedQuad.MaterialFlags
    public int materialFlags() {
        return this.materialFlags;
    }

    @Override
    @BakedQuad.MaterialFlags
    public int materialFlags(BlockAndTintGetter level, BlockPos pos, BlockState state) {
        return this.tile(pos).materialFlags(level, pos, state);
    }

    /** The blockstate form: {@code {"type": "hearthlands:tiled", "size": 4, "models": [...]}}. */
    public record Unbaked(int size, List<BlockStateModel.Unbaked> models) implements CustomUnbakedBlockStateModel {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.<Unbaked>mapCodec(instance -> instance.group(
            Codec.intRange(1, 16).fieldOf("size").forGetter(Unbaked::size),
            BlockStateModel.Unbaked.CODEC.listOf(1, 256).fieldOf("models").forGetter(Unbaked::models)
        ).apply(instance, Unbaked::new)).validate(u -> u.models().size() == u.size() * u.size()
            ? DataResult.success(u)
            : DataResult.error(() -> "A tiled model of size " + u.size() + " needs " + u.size() * u.size() + " models, not " + u.models().size()));

        @Override
        public BlockStateModel bake(ModelBaker baker) {
            return new TiledBlockModel(this.size, this.models.stream().map(m -> m.bake(baker)).toList());
        }

        @Override
        public void resolveDependencies(Resolver resolver) {
            for (BlockStateModel.Unbaked model : this.models) {
                model.resolveDependencies(resolver);
            }
        }

        @Override
        public MapCodec<? extends CustomUnbakedBlockStateModel> codec() {
            return MAP_CODEC;
        }
    }
}
