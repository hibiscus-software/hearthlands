/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import java.util.List;
import java.util.Optional;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockIgnoreProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;
import software.hibiscus.hearthlands.Hearthlands;
import software.hibiscus.hearthlands.terrain.OakTrees;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;

/**
 * Places the trees {@link OakTrees} picks, after the plants. Each chunk places
 * its own part of every tree that reaches into it, clipped to the chunk, so a
 * tree comes out whole whichever chunk generates first.
 */
final class TreePlacer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int FLAGS = Block.UPDATE_CLIENTS;
    private static final Rotation[] ROTATIONS = {
        Rotation.NONE, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_180, Rotation.COUNTERCLOCKWISE_90
    };
    /**
     * Mushrooms on fallen trees pop off at once in 26.3 (they check sky light,
     * not the light level), so they are left out; the moss stays.
     */
    private static final BlockIgnoreProcessor SKIPPED = new BlockIgnoreProcessor(
        List.of(Blocks.AIR, Blocks.STRUCTURE_VOID, Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM)
    );

    private TreePlacer() {
    }

    static void place(WorldGenLevel level, OakTrees trees, int x0, int z0) {
        int x1 = x0 + 15;
        int z1 = z0 + 15;
        BoundingBox chunk = new BoundingBox(x0, level.getMinY(), z0, x1, level.getMaxY(), z1);
        for (OakTrees.Tree tree : trees.treesNear(x0, z0, x1, z1)) {
            place(level, tree, chunk);
        }
    }

    private static void place(WorldGenLevel level, OakTrees.Tree tree, BoundingBox chunk) {
        TreeTemplate template = tree.template();
        Optional<StructureTemplate> structure = level.getLevel().getStructureTemplateManager()
            .get(Identifier.fromNamespaceAndPath(Hearthlands.MODID, template.path()));
        if (structure.isEmpty()) {
            LOGGER.warn("Missing tree template {}", template.path());
            return;
        }
        int[] a = template.anchor();
        BlockPos origin = new BlockPos(
            tree.x() - OakTrees.transformX(a[0], a[2], tree.rotation(), tree.mirror()),
            tree.y() - a[1],
            tree.z() - OakTrees.transformZ(a[0], a[2], tree.rotation(), tree.mirror())
        );
        StructurePlaceSettings settings = new StructurePlaceSettings()
            .setRotation(ROTATIONS[tree.rotation() & 3])
            .setMirror(tree.mirror() ? Mirror.LEFT_RIGHT : Mirror.NONE)
            .setBoundingBox(chunk)
            .setKnownShape(true)
            .setIgnoreEntities(true)
            .setLiquidSettings(LiquidSettings.IGNORE_WATERLOGGING)
            .addProcessor(SKIPPED);
        RandomSource random = RandomSource.create((long) tree.x() * 341873128712L ^ (long) tree.z() * 132897987541L);
        structure.get().placeInWorld(level, origin, origin, settings, random, FLAGS);
        clearAround(level, tree, chunk);
    }

    /** Plants above or below a tree block that can no longer stand there go. */
    private static void clearAround(WorldGenLevel level, OakTrees.Tree tree, BoundingBox chunk) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int[] c : tree.template().cells()) {
            int x = tree.worldX(c[0], c[2]);
            int z = tree.worldZ(c[0], c[2]);
            if (x < chunk.minX() || x > chunk.maxX() || z < chunk.minZ() || z > chunk.maxZ()) {
                continue;
            }
            int y = tree.y() + c[1];
            clear(level, pos.set(x, y + 1, z));
            clear(level, pos.set(x, y - 1, z));
        }
    }

    private static void clear(WorldGenLevel level, BlockPos.MutableBlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof VegetationBlock) && !(state.getBlock() instanceof DoublePlantBlock)) {
            return;
        }
        if (Block.updateFromNeighbourShapes(state, level, pos).isAir()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }
}
