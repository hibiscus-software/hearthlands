/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.Noise;

/**
 * Vanilla's large ore veins (copper in granite up high, iron in tuff deep
 * down), ported from the overworld noise router and {@code OreVeinRule} of
 * 26.3. It uses the world's own vein noises and positional random, which
 * {@link RandomState} derives from the seed exactly as for a vanilla world,
 * and interpolates them over the same 4 x 8 x 4 cells in the same float
 * steps, so veins land where vanilla puts them on the same seed.
 */
final class OreVeins {
    private static final int CELL_XZ = 4;
    private static final int CELL_Y = 8;
    // Vein Y ranges: copper [0, 50), iron [-60, -8). The interpolated noises cover whole cells around both.
    private static final int COPPER_MIN = 0;
    private static final int COPPER_MAX = 50;
    private static final int IRON_MIN = -60;
    private static final int IRON_MAX = -8;
    private static final int NOISE_MIN = Math.floorDiv(IRON_MIN, CELL_Y) * CELL_Y;
    private static final int NOISE_MAX = (Math.floorDiv(COPPER_MAX, CELL_Y) + 1) * CELL_Y;
    private static final float RAW_ORE_CHANCE = 0.02F;

    private static final BlockState COPPER_ORE = Blocks.COPPER_ORE.defaultBlockState();
    private static final BlockState RAW_COPPER = Blocks.RAW_COPPER_BLOCK.defaultBlockState();
    private static final BlockState GRANITE = Blocks.GRANITE.defaultBlockState();
    private static final BlockState IRON_ORE = Blocks.DEEPSLATE_IRON_ORE.defaultBlockState();
    private static final BlockState RAW_IRON = Blocks.RAW_IRON_BLOCK.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();

    private final Noise toggle;
    private final Noise veinA;
    private final Noise veinB;
    private final Noise gap;
    private final PositionalRandomFactory random;

    OreVeins(RandomState state) {
        this.toggle = state.getOrCreateNoise(Noises.ORE_VEININESS);
        this.veinA = state.getOrCreateNoise(Noises.ORE_VEIN_A);
        this.veinB = state.getOrCreateNoise(Noises.ORE_VEIN_B);
        this.gap = state.getOrCreateNoise(Noises.ORE_GAP);
        this.random = state.getOrCreateRandomFactory(Identifier.withDefaultNamespace("ore"));
    }

    /** Lowest and highest Y a vein can reach. */
    static int minY() {
        return IRON_MIN;
    }

    static int maxY() {
        return COPPER_MAX - 1;
    }

    /** The interpolated vein noises of one chunk, from its cell corners. */
    Chunk chunk(int x0, int z0) {
        return new Chunk(x0, z0);
    }

    final class Chunk {
        private final int x0;
        private final int z0;
        private final int cy0;
        private final int ny;
        /** Corner values, [cornerX][cornerZ][cornerY]. */
        private final float[][][] toggleCorners;
        private final float[][][] aCorners;
        private final float[][][] bCorners;

        Chunk(int x0, int z0) {
            this.x0 = x0;
            this.z0 = z0;
            this.cy0 = Math.floorDiv(IRON_MIN, CELL_Y);
            int cy1 = Math.floorDiv(COPPER_MAX - 1, CELL_Y) + 1;
            this.ny = cy1 - this.cy0 + 1;
            int nx = 16 / CELL_XZ + 1;
            this.toggleCorners = new float[nx][nx][this.ny];
            this.aCorners = new float[nx][nx][this.ny];
            this.bCorners = new float[nx][nx][this.ny];
            for (int i = 0; i < nx; i++) {
                for (int k = 0; k < nx; k++) {
                    int bx = x0 + i * CELL_XZ;
                    int bz = z0 + k * CELL_XZ;
                    for (int j = 0; j < this.ny; j++) {
                        int by = (this.cy0 + j) * CELL_Y;
                        boolean in = by >= NOISE_MIN && by < NOISE_MAX + 1;
                        this.toggleCorners[i][k][j] = in ? OreVeins.this.toggle.get(bx * 1.5, by * 1.5, bz * 1.5) : 0.0F;
                        this.aCorners[i][k][j] = in ? OreVeins.this.veinA.get(bx * 4.0, by * 4.0, bz * 4.0) : 1.0F;
                        this.bCorners[i][k][j] = in ? OreVeins.this.veinB.get(bx * 4.0, by * 4.0, bz * 4.0) : 1.0F;
                    }
                }
            }
        }

        /**
         * Trilinear interpolation the way vanilla fills a cell: along Z, then
         * X, then stepping up Y by a fixed increment from the cell's bottom.
         */
        private float interpolate(float[][][] c, int x, int y, int z) {
            int lx = x - this.x0;
            int lz = z - this.z0;
            int i = lx / CELL_XZ;
            int k = lz / CELL_XZ;
            int j = Math.floorDiv(y, CELL_Y) - this.cy0;
            float alphaZ = (lz % CELL_XZ) * (1.0F / CELL_XZ);
            float alphaX = (lx % CELL_XZ) * (1.0F / CELL_XZ);
            float v00 = Mth.lerp(alphaZ, c[i][k][j], c[i][k + 1][j]);
            float v01 = Mth.lerp(alphaZ, c[i][k][j + 1], c[i][k + 1][j + 1]);
            float v10 = Mth.lerp(alphaZ, c[i + 1][k][j], c[i + 1][k + 1][j]);
            float v11 = Mth.lerp(alphaZ, c[i + 1][k][j + 1], c[i + 1][k + 1][j + 1]);
            float bottom = Mth.lerp(alphaX, v00, v10);
            float top = Mth.lerp(alphaX, v01, v11);
            float step = (top - bottom) * (1.0F / CELL_Y);
            float value = bottom;
            for (int s = Math.floorMod(y, CELL_Y); s > 0; s--) {
                value += step;
            }
            return value;
        }

        /** The vein block at a stone or deepslate position, or null to keep the rock. */
        BlockState at(int x, int y, int z) {
            boolean copper = y >= COPPER_MIN && y < COPPER_MAX;
            boolean iron = y >= IRON_MIN && y < IRON_MAX;
            if (!copper && !iron) {
                return null;
            }
            float toggle = this.interpolate(this.toggleCorners, x, y, z);
            float mask;
            if (toggle >= -0.4F && toggle < 0.4F) {
                mask = -1.0F;
            } else {
                float a = Math.abs(this.interpolate(this.aCorners, x, y, z));
                float b = Math.abs(this.interpolate(this.bCorners, x, y, z));
                mask = 0.08F - Math.max(a, b);
            }
            if (mask < 0.0F) {
                return null;
            }
            float fy = y;
            float veininess = copper ? toggle : -toggle;
            float edge = copper ? Math.min(COPPER_MAX - fy, fy - COPPER_MIN) : Math.min(IRON_MAX - fy, fy - IRON_MIN);
            float roundoff = clampedMap(edge, 0.0F, 20.0F, -0.2F, 0.0F);
            float density = veininess - 0.4F + roundoff >= 0.0F ? 0.7F : -1.0F;
            if (density <= 0.0F) {
                return null;
            }
            RandomSource random = OreVeins.this.random.at(x, y, z);
            if (random.nextFloat() > density) {
                return null;
            }
            float richness = clampedMap(Math.abs(toggle), 0.4F, 0.6F, 0.1F, 0.3F);
            if (random.nextFloat() < richness && -0.3F - OreVeins.this.gap.get(x, y, z) < 0.0F) {
                boolean raw = random.nextFloat() < RAW_ORE_CHANCE;
                return copper ? (raw ? RAW_COPPER : COPPER_ORE) : (raw ? RAW_IRON : IRON_ORE);
            }
            return copper ? GRANITE : TUFF;
        }
    }

    /** Vanilla's {@code clampedMap}: a clamp, then a multiply and an add, all in float. */
    private static float clampedMap(float value, float fromMin, float fromMax, float toMin, float toMax) {
        float factor = (toMax - toMin) / (fromMax - fromMin);
        float offset = toMin - fromMin * factor;
        float clamped = Mth.clamp(value, fromMin, fromMax);
        return clamped * factor + offset;
    }
}
