/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;

import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.SurfaceKind;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.WaterType;

/**
 * Headless terrain preview. Writes two PNGs:
 * <ul>
 *   <li>{@code terrain_*.png}: hillshaded heightmap, water colored by type,
 *       point bars and cut banks tinted</li>
 *   <li>{@code rivers_*.png}: the river field, its zero contour and the sign of
 *       its curvature</li>
 * </ul>
 * Arguments: seed, centerX, centerZ, size (pixels), scale (blocks per pixel), output directory.
 */
public final class TerrainPreview {
    private static final int TILE = 128;

    private TerrainPreview() {
    }

    public static void main(String[] args) throws IOException {
        long seed = Long.parseLong(args[0]);
        int centerX = Integer.parseInt(args[1]);
        int centerZ = Integer.parseInt(args[2]);
        int size = Integer.parseInt(args[3]);
        int scale = Math.max(1, Integer.parseInt(args[4]));
        File outDir = new File(args.length > 5 ? args[5] : "build/terrain-preview");
        outDir.mkdirs();

        TerrainSampler sampler = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        int x0 = centerX - size * scale / 2;
        int z0 = centerZ - size * scale / 2;
        long start = System.nanoTime();

        int[] surfaceY = new int[size * size];
        byte[] water = new byte[size * size];
        byte[] surface = new byte[size * size];
        byte[] depth = new byte[size * size];
        AtomicLongArray counts = new AtomicLongArray(WaterType.values().length);

        int tiles = (size + TILE - 1) / TILE;
        IntStream.range(0, tiles * tiles).parallel().forEach(t -> {
            int tx = (t % tiles) * TILE;
            int tz = (t / tiles) * TILE;
            int w = Math.min(TILE, size - tx);
            int d = Math.min(TILE, size - tz);
            // Sample the tile at full resolution (area sampling shares neighborhoods) and pick every scale-th column.
            int bw = (w - 1) * scale + 1;
            ColumnSample[] area = sampler.sampleArea(x0 + tx * scale, z0 + tz * scale, bw, (d - 1) * scale + 1);
            for (int dz = 0; dz < d; dz++) {
                for (int dx = 0; dx < w; dx++) {
                    ColumnSample s = area[dz * scale * bw + dx * scale];
                    int i = (tz + dz) * size + tx + dx;
                    surfaceY[i] = s.surfaceY();
                    water[i] = (byte) s.waterType().ordinal();
                    surface[i] = (byte) s.surface().ordinal();
                    depth[i] = (byte) (s.hasWater() ? Math.min(127, s.waterLevel() - s.height()) : 0);
                    counts.incrementAndGet(s.waterType().ordinal());
                }
            }
        });

        BufferedImage terrain = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        IntStream.range(0, size).parallel().forEach(z -> {
            for (int x = 0; x < size; x++) {
                int i = z * size + x;
                terrain.setRGB(x, z, terrainColor(surfaceY, water, surface, depth, size, x, z, scale, i));
            }
        });
        String name = seed + "_" + centerX + "_" + centerZ;
        File terrainFile = new File(outDir, "terrain_" + name + ".png");
        ImageIO.write(terrain, "png", terrainFile);

        BufferedImage rivers = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        IntStream.range(0, size).parallel().forEach(z -> {
            for (int x = 0; x < size; x++) {
                rivers.setRGB(x, z, riverColor(sampler, x0 + x * scale, z0 + z * scale));
            }
        });
        File riversFile = new File(outDir, "rivers_" + name + ".png");
        ImageIO.write(rivers, "png", riversFile);

        int x1 = x0 + size * scale;
        int z1 = z0 + size * scale;
        List<double[]> oxbows = sampler.oxbowsIn(x0, z0, x1, z1);
        List<double[]> ponds = sampler.pondsIn(x0, z0, x1, z1);
        System.out.printf("Rendered %dx%d at %d blocks/pixel, area x=[%d,%d) z=[%d,%d) in %.1fs%n",
            size, size, scale, x0, x1, z0, z1, (System.nanoTime() - start) / 1.0e9);
        for (WaterType type : WaterType.values()) {
            System.out.printf("  %-6s %6.2f%%%n", type, 100.0 * counts.get(type.ordinal()) / ((double) size * size));
        }
        System.out.println("  oxbows: " + oxbows.size() + ", kettle ponds: " + ponds.size());
        oxbows.stream().limit(8).forEach(o -> System.out.printf("    oxbow at %d %d%n", Math.round(o[0]), Math.round(o[1])));
        System.out.println("Wrote " + terrainFile.getAbsolutePath());
        System.out.println("Wrote " + riversFile.getAbsolutePath());
    }

    private static int terrainColor(int[] surfaceY, byte[] water, byte[] surface, byte[] depth, int size, int x, int z, int scale, int i) {
        int xl = surfaceY[z * size + Math.max(0, x - 1)];
        int xr = surfaceY[z * size + Math.min(size - 1, x + 1)];
        int zu = surfaceY[Math.max(0, z - 1) * size + x];
        int zd = surfaceY[Math.min(size - 1, z + 1) * size + x];
        double dx = (xr - xl) / (2.0 * scale) * 2.5;
        double dz = (zd - zu) / (2.0 * scale) * 2.5;
        // Light from the north-west, 45 degrees up.
        double nx = -dx;
        double ny = 1.0;
        double nz = -dz;
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
        double shade = (nx * -0.5 + ny * 0.7071 + nz * -0.5) / len;
        shade = Math.max(0.35, Math.min(1.2, shade / 0.7071));

        WaterType type = WaterType.values()[water[i]];
        if (type != WaterType.NONE) {
            int base = switch (type) {
                case RIVER -> 0x2A5FD0;
                case CREEK -> 0x46B4F0;
                case OXBOW -> 0x1F9C8C;
                case POND -> 0x3A3AB8;
                default -> 0x0000FF;
            };
            double f = 1.0 - Math.min(4, depth[i]) * 0.09;
            return scaleColor(base, f);
        }
        SurfaceKind kind = SurfaceKind.values()[surface[i]];
        int base = switch (kind) {
            case SAND_BAR -> 0xF0D878;
            case GRAVEL_BAR -> 0xB8B8B8;
            case CUT_BANK -> 0xC0502A;
            case MUD -> 0x6B5238;
            case CLAY -> 0x9FA6C2;
            case SAND -> 0xE8DCA0;
            default -> heightColor(surfaceY[i]);
        };
        return scaleColor(base, shade);
    }

    private static int heightColor(int y) {
        double t = Math.max(0.0, Math.min(1.0, (y - 62) / 30.0));
        int r = (int) (70 + t * 120);
        int g = (int) (130 + t * 70);
        int b = (int) (50 + t * 70);
        return (r << 16) | (g << 8) | b;
    }

    private static int riverColor(TerrainSampler sampler, int x, int z) {
        TerrainSampler.ChannelInfo river = sampler.riverInfo(x, z);
        TerrainSampler.ChannelInfo creek = sampler.creekInfo(x, z);
        double d = Math.abs(river.distance());
        if (d < river.width() * 0.5) {
            return 0xFFFFFF;
        }
        if (creek.width() >= 1.2 && Math.abs(creek.distance()) < creek.width() * 0.5) {
            return 0x9A9A9A;
        }
        // Curvature sign: orange where it is positive, violet where negative; brighter near the channel.
        double near = Math.max(0.15, 1.0 - d / 160.0);
        int base = river.curvature() > 0.0 ? 0xFF8C1A : 0x9A4DFF;
        // Faint contour bands of the field value.
        double band = Math.abs(river.value() * 20.0 - Math.round(river.value() * 20.0));
        double f = near * (band < 0.04 ? 0.6 : 1.0);
        // Outside of a bend near the channel is drawn darker.
        if (d < river.width() * 0.5 + 6.0 && river.outside()) {
            f *= 0.55;
        }
        return scaleColor(base, f);
    }

    private static int scaleColor(int rgb, double f) {
        int r = (int) Math.max(0, Math.min(255, ((rgb >> 16) & 0xFF) * f));
        int g = (int) Math.max(0, Math.min(255, ((rgb >> 8) & 0xFF) * f));
        int b = (int) Math.max(0, Math.min(255, (rgb & 0xFF) * f));
        return (r << 16) | (g << 8) | b;
    }
}
