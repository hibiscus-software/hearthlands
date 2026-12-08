/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;

import javax.imageio.ImageIO;

import software.hibiscus.hearthlands.terrain.AquaticPlants;
import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.LandPlantKind;
import software.hibiscus.hearthlands.terrain.LandPlants;
import software.hibiscus.hearthlands.terrain.OakTrees;
import software.hibiscus.hearthlands.terrain.Erratics;
import software.hibiscus.hearthlands.terrain.ForestFloor;
import software.hibiscus.hearthlands.terrain.Trails;
import software.hibiscus.hearthlands.terrain.trees.TreeKind;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;
import software.hibiscus.hearthlands.terrain.PlantKind;
import software.hibiscus.hearthlands.terrain.ContourMetrics;
import software.hibiscus.hearthlands.terrain.SurfaceKind;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.WaterType;

/**
 * Headless terrain preview. Writes two PNGs:
 * <ul>
 *   <li>{@code terrain_*.png}: hillshaded heightmap, water colored by type,
 *       surface materials tinted, and the riparian biome (judged per 4x4
 *       column, as in game) drawn in a deeper green</li>
 *   <li>{@code floor_*.png} (one block per pixel only): leaf litter, twigs,
 *       acorns and fungi, with trunks and fairy rings marked</li>
 *   <li>{@code rivers_*.png}: the river field, its zero contour and the sign of
 *       its curvature</li>
 *   <li>{@code contours_*.png}: a line on every boundary between land columns
 *       of different height, to judge how natural the 1-block ledges look</li>
 * </ul>
 * Arguments: seed, centerX, centerZ, size (pixels), scale (blocks per pixel), output directory.
 */
public final class TerrainPreview {
    private static final int TILE = 128;
    /** Matches the default riparian_distance of the Hearthlands biome source. */
    private static final double RIPARIAN_DISTANCE = 8.0;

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
        int[] landY = new int[size * size];
        byte[] water = new byte[size * size];
        byte[] surface = new byte[size * size];
        byte[] depth = new byte[size * size];
        AtomicLongArray counts = new AtomicLongArray(WaterType.values().length);
        byte[] plant = new byte[size * size];
        byte[] floor = new byte[size * size];
        LandPlants plants = new LandPlants(new AquaticPlants(sampler));

        int tiles = (size + TILE - 1) / TILE;
        IntStream.range(0, tiles * tiles).parallel().forEach(t -> {
            int tx = (t % tiles) * TILE;
            int tz = (t / tiles) * TILE;
            int w = Math.min(TILE, size - tx);
            int d = Math.min(TILE, size - tz);
            // Sample the tile at full resolution (area sampling shares neighborhoods) and pick every scale-th column.
            int bw = (w - 1) * scale + 1;
            ColumnSample[] area = sampler.sampleArea(x0 + tx * scale, z0 + tz * scale, bw, (d - 1) * scale + 1);
            LandPlants.Decoration tilePlants = scale == 1 ? plants.decorate(x0 + tx, z0 + tz, w, d) : null;
            for (int dz = 0; dz < d; dz++) {
                for (int dx = 0; dx < w; dx++) {
                    ColumnSample s = area[dz * scale * bw + dx * scale];
                    int i = (tz + dz) * size + tx + dx;
                    surfaceY[i] = s.surfaceY();
                    landY[i] = s.hasWater() ? ContourMetrics.WATER : s.height();
                    water[i] = (byte) s.waterType().ordinal();
                    surface[i] = (byte) s.surface().ordinal();
                    depth[i] = (byte) (s.hasWater() ? Math.min(127, s.waterLevel() - s.height()) : 0);
                    counts.incrementAndGet(s.waterType().ordinal());
                    AquaticPlants.Plant p = tilePlants != null ? tilePlants.aquatic()[dz * w + dx] : null;
                    LandPlants.Plant l = tilePlants != null ? tilePlants.land()[dz * w + dx] : null;
                    plant[i] = (byte) (p != null ? p.kind().ordinal() + 1 : l != null ? LAND + l.kind().ordinal() : 0);
                }
            }
            if (tilePlants != null) {
                ForestFloor.Floor f = plants.forestFloor().decorate(x0 + tx, z0 + tz, w, d, tilePlants.columns(), tilePlants.stride(w), tilePlants.margin());
                for (int k = 0; k < w * d; k++) {
                    ForestFloor.Scatter sc = f.ground()[k];
                    if (sc != null) {
                        floor[(tz + k / w) * size + tx + k % w] = (byte) (sc.kind().ordinal() + 1);
                    }
                }
                for (ForestFloor.Scatter sc : f.brackets()) {
                    floor[(sc.z() - z0) * size + sc.x() - x0] = (byte) (sc.kind().ordinal() + 1);
                }
            }
        });

        // Riparian biome, one lookup per 4x4 block column like the chunk generator.
        boolean[] riparian = new boolean[size * size];
        IntStream.range(0, size).parallel().forEach(z -> {
            int wz = z0 + z * scale;
            for (int x = 0; x < size; x++) {
                int wx = x0 + x * scale;
                riparian[z * size + x] = sampler.nearWater(Math.floorDiv(wx, 4) * 4 + 2, Math.floorDiv(wz, 4) * 4 + 2, RIPARIAN_DISTANCE);
            }
        });

        BufferedImage terrain = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        IntStream.range(0, size).parallel().forEach(z -> {
            for (int x = 0; x < size; x++) {
                int i = z * size + x;
                terrain.setRGB(x, z, terrainColor(surfaceY, water, surface, depth, riparian, size, x, z, scale, i));
            }
        });
        String name = seed + "_" + centerX + "_" + centerZ;
        File terrainFile = new File(outDir, "terrain_" + name + ".png");
        ImageIO.write(terrain, "png", terrainFile);

        // Plants: the terrain with a coloured dot per plant, and a legend.
        File plantsFile = new File(outDir, "plants_" + name + ".png");
        if (scale == 1) {
            BufferedImage withPlants = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
            withPlants.setData(terrain.getData());
            for (int i = 0; i < size * size; i++) {
                if (plant[i] != 0) {
                    withPlants.setRGB(i % size, i / size, plant[i] >= LAND ? LAND_COLORS[plant[i] - LAND] : PLANT_COLORS[plant[i] - 1]);
                }
            }
            java.awt.Graphics2D g = withPlants.createGraphics();
            g.setColor(new java.awt.Color(255, 255, 255, 220));
            g.fillRect(4, 4, 340, 14 * LandPlantKind.values().length + 8);
            g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 11));
            for (PlantKind kind : PlantKind.values()) {
                int y = 10 + 14 * kind.ordinal();
                g.setColor(new java.awt.Color(PLANT_COLORS[kind.ordinal()]));
                g.fillRect(10, y, 10, 10);
                g.setColor(java.awt.Color.BLACK);
                g.drawString(kind.name().toLowerCase(java.util.Locale.ROOT), 26, y + 9);
            }
            for (LandPlantKind kind : LandPlantKind.values()) {
                int y = 10 + 14 * kind.ordinal();
                g.setColor(new java.awt.Color(LAND_COLORS[kind.ordinal()]));
                g.fillRect(180, y, 10, 10);
                g.setColor(java.awt.Color.BLACK);
                g.drawString(kind.name().toLowerCase(java.util.Locale.ROOT), 196, y + 9);
            }
            g.dispose();
            ImageIO.write(withPlants, "png", plantsFile);
        }

        File floorFile = new File(outDir, "floor_" + name + ".png");
        String floorCounts = scale == 1 ? floor(plants, terrain, floor, x0, z0, size, floorFile) : null;

        // Features: the terrain with tree crowns, erratics and trail lines over it, and a legend.
        File featuresFile = new File(outDir, "features_" + name + ".png");
        String featureCounts = features(sampler, plants, terrain, x0, z0, size, scale, featuresFile);

        BufferedImage rivers = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        IntStream.range(0, size).parallel().forEach(z -> {
            for (int x = 0; x < size; x++) {
                rivers.setRGB(x, z, riverColor(sampler, x0 + x * scale, z0 + z * scale));
            }
        });
        File riversFile = new File(outDir, "rivers_" + name + ".png");
        ImageIO.write(rivers, "png", riversFile);

        BufferedImage contours = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        IntStream.range(0, size).parallel().forEach(z -> {
            for (int x = 0; x < size; x++) {
                contours.setRGB(x, z, contourColor(landY, size, x, z));
            }
        });
        File contoursFile = new File(outDir, "contours_" + name + ".png");
        ImageIO.write(contours, "png", contoursFile);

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
        if (scale == 1) {
            int m = Math.min(1024, size);
            int off = (size - m) / 2;
            int[] middle = ContourMetrics.middle(landY, size, m);
            ColumnSample[] columns = new ColumnSample[m * m];
            for (int z = 0; z < m; z++) {
                for (int x = 0; x < m; x++) {
                    int i = (z + off) * size + x + off;
                    WaterType type = WaterType.values()[water[i]];
                    columns[z * m + x] = new ColumnSample(landY[i], type == WaterType.NONE ? ColumnSample.NO_WATER : surfaceY[i], type, SurfaceKind.values()[surface[i]]);
                }
            }
            System.out.println("  middle " + m + " x " + m + ":");
            System.out.println("    small closed contours (< 40 blocks, away from water): " + ContourMetrics.smallPatches(middle, m, m, 40));
            System.out.println("    ledge raggedness: " + ContourMetrics.raggedness(middle, m, m));
            System.out.printf("    roughness (mean |laplacian| on land): %.4f%n", ContourMetrics.roughness(middle, m, m));
            System.out.println("    isolated surface blocks on land: " + ContourMetrics.isolatedSurfaces(columns, m, m));
            System.out.printf("    single-block bumps and pits: %.3f%% of land%n", ContourMetrics.specklePercent(middle, m, m));
            int mx0 = x0 + off;
            int mz0 = z0 + off;
            long[] stats = new long[4];
            int parts = (m + TILE - 1) / TILE;
            IntStream.range(0, parts * parts).parallel().mapToObj(t -> {
                int tx = (t % parts) * TILE;
                int tz = (t / parts) * TILE;
                return sampler.resolveStats(mx0 + tx, mz0 + tz, Math.min(TILE, m - tx), Math.min(TILE, m - tz));
            }).forEachOrdered(r -> {
                stats[0] += r.land();
                stats[1] += r.despeckled();
                stats[2] += r.limited();
                stats[3] += r.contained();
            });
            System.out.printf("    resolve pass: despeckle moved %d (%.3f%%), slope limiter moved %d (%.3f%%), containment raised %d (%.3f%%) of %d land columns%n",
                stats[1], 100.0 * stats[1] / stats[0], stats[2], 100.0 * stats[2] / stats[0], stats[3], 100.0 * stats[3] / stats[0], stats[0]);
        }
        System.out.println("Wrote " + terrainFile.getAbsolutePath());
        if (scale == 1) {
            System.out.println("Wrote " + plantsFile.getAbsolutePath());
        }
        System.out.println(featureCounts);
        System.out.println("Wrote " + featuresFile.getAbsolutePath());
        if (floorCounts != null) {
            System.out.println(floorCounts);
            System.out.println("Wrote " + floorFile.getAbsolutePath());
        }
        System.out.println("Wrote " + contoursFile.getAbsolutePath());
        System.out.println("Wrote " + riversFile.getAbsolutePath());
    }

    /** Crown colours by tree kind, in {@link TreeKind} order. */
    private static final int[] TREE_COLORS = {
        0x1E5A12, // field oak
        0x3E8E2E, // white oak
        0x2A6A5A, // bur oak
        0x9AD060, // young oak
        0x8A6A50, // dead oak
        0x5A3A20, // fallen oak
    };

    private static final int TRAIL_COLOR = 0xD08A30;
    private static final int[] ERRATIC_COLORS = {0xF4F4F4, 0xE0E0E0, 0xB0B0B0, 0x707070};

    /** Draws trees, erratics and trails over the terrain; returns a summary line. */
    private static String features(TerrainSampler sampler, LandPlants plants, BufferedImage terrain, int x0, int z0, int size, int scale, File out)
        throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        img.setData(terrain.getData());
        int x1 = x0 + size * scale - 1;
        int z1 = z0 + size * scale - 1;
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        // Trails as lines (the surface already shows them at full scale).
        List<Trails.Trail> trails = sampler.features().trails().trailsIn(x0, z0, x1, z1);
        g.setColor(new java.awt.Color(TRAIL_COLOR));
        g.setStroke(new java.awt.BasicStroke(scale == 1 ? 1.0f : 1.5f));
        int toWater = 0;
        for (Trails.Trail t : trails) {
            toWater += t.endsAtWater() ? 1 : 0;
            for (int k = 1; k < t.xs().length; k++) {
                g.drawLine((t.xs()[k - 1] - x0) / scale, (t.zs()[k - 1] - z0) / scale, (t.xs()[k] - x0) / scale, (t.zs()[k] - z0) / scale);
            }
        }
        // Erratics as discs, lighter for smaller ones.
        List<Erratics.Erratic> erratics = sampler.features().erratics().in(x0, z0, x1, z1);
        for (Erratics.Erratic e : erratics) {
            double r = Math.max(1.0, e.radius() / scale);
            g.setColor(new java.awt.Color(ERRATIC_COLORS[e.size().ordinal()]));
            g.fill(new java.awt.geom.Ellipse2D.Double((e.x() - x0) / scale - r, (e.z() - z0) / scale - r, 2 * r, 2 * r));
            g.setColor(java.awt.Color.BLACK);
            g.draw(new java.awt.geom.Ellipse2D.Double((e.x() - x0) / scale - r, (e.z() - z0) / scale - r, 2 * r, 2 * r));
        }
        g.dispose();
        // Tree crowns, one pixel per crown column, trunks darker.
        Map<TreeKind, Integer> counts = new EnumMap<>(TreeKind.class);
        for (OakTrees.Tree t : plants.trees().treesNear(x0, z0, x1, z1)) {
            if (t.x() >= x0 && t.x() <= x1 && t.z() >= z0 && t.z() <= z1) {
                counts.merge(t.kind(), 1, Integer::sum);
            }
            TreeTemplate tt = t.template();
            int color = TREE_COLORS[t.kind().ordinal()];
            for (int dz = tt.minDz(); dz <= tt.maxDz(); dz++) {
                for (int dx = tt.minDx(); dx <= tt.maxDx(); dx++) {
                    if (tt.crownAt(dx, dz)) {
                        int px = Math.floorDiv(t.worldX(dx, dz) - x0, scale);
                        int pz = Math.floorDiv(t.worldZ(dx, dz) - z0, scale);
                        if (px >= 0 && pz >= 0 && px < size && pz < size) {
                            img.setRGB(px, pz, color);
                        }
                    }
                }
            }
            for (int[] c : tt.trunk()) {
                int px = Math.floorDiv(t.worldX(c[0], c[1]) - x0, scale);
                int pz = Math.floorDiv(t.worldZ(c[0], c[1]) - z0, scale);
                if (px >= 0 && pz >= 0 && px < size && pz < size) {
                    img.setRGB(px, pz, scaleColor(color, 0.45));
                }
            }
        }
        // Legend.
        g = img.createGraphics();
        g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 11));
        String[] labels = new String[TreeKind.values().length + 6 + 5];
        int[] colors = new int[labels.length];
        int n = 0;
        for (TreeKind kind : TreeKind.values()) {
            labels[n] = kind.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " (" + counts.getOrDefault(kind, 0) + ")";
            colors[n++] = TREE_COLORS[kind.ordinal()];
        }
        String[] sizes = {"tiny", "small", "medium", "large"};
        for (int k = 0; k < 4; k++) {
            labels[n] = sizes[k] + " erratic";
            colors[n++] = ERRATIC_COLORS[k];
        }
        labels[n] = "trail (" + trails.size() + ", " + toWater + " to water)";
        colors[n++] = TRAIL_COLOR;
        labels[n] = "trail edge";
        colors[n++] = 0xB09070;
        labels[n] = "rock patch: cobblestone";
        colors[n++] = 0x8C8C8C;
        labels[n] = "rock patch: andesite";
        colors[n++] = 0x9C9C98;
        labels[n] = "rock patch: mossy cobblestone";
        colors[n++] = 0x6E7E5E;
        labels[n] = "moss patch: moss";
        colors[n++] = 0x5A8A2A;
        labels[n] = "patch grass";
        colors[n++] = 0xA0A070;
        g.setColor(new java.awt.Color(255, 255, 255, 220));
        g.fillRect(4, 4, 220, 14 * n + 8);
        for (int k = 0; k < n; k++) {
            int y = 10 + 14 * k;
            g.setColor(new java.awt.Color(colors[k]));
            g.fillRect(10, y, 10, 10);
            g.setColor(java.awt.Color.BLACK);
            g.drawRect(10, y, 10, 10);
            g.drawString(labels[k], 26, y + 9);
        }
        g.dispose();
        ImageIO.write(img, "png", out);
        return "  trees " + counts + ", erratics " + erratics.size() + ", trails " + trails.size() + " (" + toWater + " to water)";
    }

    /** Forest floor colours, in {@link ForestFloor.Kind} order. */
    private static final int[] FLOOR_COLORS = {
        0xC07A2A, // leaf litter
        0x5A3A1A, // twigs
        0x8A6A10, // acorns
        0xFFFFFF, // field mushroom
        0xE8E0C0, // puffball
        0x9040C0, // shaggy ink cap
        0xF0B020, // honey fungus
        0xFF3030, // bracket fungus
    };

    /** Draws the forest floor over the terrain, one block per pixel; returns a summary line. */
    private static String floor(LandPlants plants, BufferedImage terrain, byte[] floor, int x0, int z0, int size, File out) throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        img.setData(terrain.getData());
        int x1 = x0 + size - 1;
        int z1 = z0 + size - 1;
        for (OakTrees.Tree t : plants.trees().treesNear(x0, z0, x1, z1)) {
            for (int[] c : t.template().trunk()) {
                int px = t.worldX(c[0], c[1]) - x0;
                int pz = t.worldZ(c[0], c[1]) - z0;
                if (px >= 0 && pz >= 0 && px < size && pz < size) {
                    img.setRGB(px, pz, 0x2A1A0A);
                }
            }
        }
        long[] counts = new long[ForestFloor.Kind.values().length];
        for (int i = 0; i < size * size; i++) {
            if (floor[i] != 0) {
                counts[floor[i] - 1]++;
                img.setRGB(i % size, i / size, FLOOR_COLORS[floor[i] - 1]);
            }
        }
        java.awt.Graphics2D g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        List<double[]> rings = plants.forestFloor().fairyRingsIn(x0, z0, x1, z1);
        g.setColor(new java.awt.Color(0xFF00FF));
        for (double[] r : rings) {
            double rr = r[2] + 3;
            g.draw(new java.awt.geom.Ellipse2D.Double(r[0] - x0 - rr, r[1] - z0 - rr, 2 * rr, 2 * rr));
        }
        g.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 11));
        ForestFloor.Kind[] kinds = ForestFloor.Kind.values();
        int n = kinds.length + 2;
        g.setColor(new java.awt.Color(255, 255, 255, 220));
        g.fillRect(4, 4, 220, 14 * n + 8);
        StringBuilder summary = new StringBuilder("  floor");
        for (int k = 0; k < n; k++) {
            int y = 10 + 14 * k;
            int color = k < kinds.length ? FLOOR_COLORS[k] : k == kinds.length ? 0x2A1A0A : 0xFF00FF;
            String label = k < kinds.length ? kinds[k].name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') + " (" + counts[k] + ")"
                : k == kinds.length ? "trunk" : "fairy ring (" + rings.size() + ")";
            if (k < kinds.length) {
                summary.append(k == 0 ? " " : ", ").append(label);
            }
            g.setColor(new java.awt.Color(color));
            g.fillRect(10, y, 10, 10);
            g.setColor(java.awt.Color.BLACK);
            g.drawRect(10, y, 10, 10);
            g.drawString(label, 26, y + 9);
        }
        g.dispose();
        ImageIO.write(img, "png", out);
        return summary.append(", fairy rings ").append(rings.size()).toString();
    }

    /** Plant codes from this value on are land plants, in {@link LandPlantKind} order. */
    private static final int LAND = 64;

    /**
     * Land plant dot colours, in {@link LandPlantKind} order. Grasses are muted
     * greens so the flower and shrub colours stand out.
     */
    private static final int[] LAND_COLORS = {
        0x6E9A4A, // ryegrass
        0x86A85C, // fescue
        0xB8B070, // foxtail
        0x4C7A5A, // sedge tuft
        0x3E8E3E, // clover patch
        0x5C6FA0, // bluestem
        0xA88A50, // switchgrass
        0xF2C200, // tall goldenrod
        0xF4F0E0, // queen anne's lace
        0x6F9CFF, // chicory
        0xD880B0, // milkweed
        0xFF8AD0, // pink wild lupine
        0x8040E0, // purple wild lupine
        0xE03050, // red wild lupine
        0xE8E8FF, // white wild lupine
        0xFFB000, // black-eyed susan
        0xC050C0, // purple coneflower
        0xD03020, // red coneflower
        0xA070FF, // aster
        0xFFFFFF, // white yarrow
        0xFFF060, // yellow yarrow
        0xC02060, // red yarrow
        0xFF4080, // red clover
        0xFFE600, // buttercup
        0xFAFAF0, // daisy patch
        0x202020, // blackthorn
        0xE05070, // wild rose briar
        0xFFE0F0, // flowering hawthorn
        0xA01010, // fruiting hawthorn
        0x7A5020, // hazel shrub
        0x3A1050, // elderberry shrub
    };

    /** Plant dot colours, in {@link PlantKind} order. */
    private static final int[] PLANT_COLORS = {
        0x7A4A1E, // cattails
        0xB0623A, // bulrush
        0xE8D27A, // common reed
        0x7A4DE0, // pickerelweed
        0xF2F2F2, // arrowhead
        0xFFD400, // marsh marigold
        0x26E07A, // watercress
        0xFFFFFF, // white water lily
        0xFF7EC8, // pink water lily
        0xB04DFF, // purple water lily
        0x9CFF3A, // duckweed
        0x4E8F2E, // floating pondweed
        0x00A86B, // eelgrass
        0x1E5E3A, // hornwort
        0x36C9A0, // waterweed
        0x5A6E4A, // algae covered stones
        0x8A6E00, // freshwater kelp
    };

    private static int terrainColor(int[] surfaceY, byte[] water, byte[] surface, byte[] depth, boolean[] riparian, int size, int x, int z, int scale, int i) {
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
            case SAND_BAR, SAND -> 0xE0CC78;
            case WET_SAND -> 0xC2AE66;
            case PEBBLY_SAND -> 0xB4A27E;
            case GRASSY_MUD -> 0x5C6A3A;
            case GRAVEL_BAR, GRAVEL -> 0xA8A8A8;
            case RIVER_PEBBLES -> 0x8E8A84;
            case GRANITE -> 0xB07462;
            case CUT_BANK -> 0xC0502A;
            case MUD -> 0x5E4A36;
            case COARSE_DIRT -> 0x7A5C40;
            case SILT -> 0x8C8270;
            case CLAY -> 0x9FA6C2;
            case WET_TURF -> 0x4E7A34;
            case SPARSE_GRASS -> blend(heightColor(surfaceY[i]), 0x9A9A5A, 0.35);
            case TRAIL_COARSE_DIRT -> 0x8A6A48;
            case TRAIL_ROOTED_DIRT -> 0x9A7656;
            case TRAIL_GRANITE -> 0xA8806E;
            case TRAIL_EDGE -> blend(heightColor(surfaceY[i]), 0x8A6A48, 0.4);
            case ROCK_COBBLESTONE -> 0x8C8C8C;
            case ROCK_ANDESITE -> 0x9C9C98;
            case ROCK_MOSSY_COBBLESTONE -> 0x6E7E5E;
            case ROCK_MOSS -> 0x5A8A2A;
            case PATCH_GRASS, PATCH_SPARSE_GRASS -> blend(heightColor(surfaceY[i]), 0xA0A070, 0.3);
            case CAVE_STONE -> 0x6E6E6E;
            default -> riparian[i] ? blend(heightColor(surfaceY[i]), 0x3F8A2A, 0.35) : heightColor(surfaceY[i]);
        };
        return scaleColor(base, shade);
    }

    private static int contourColor(int[] landY, int size, int x, int z) {
        int h = landY[z * size + x];
        if (h == ContourMetrics.WATER) {
            return 0x5C8FD6;
        }
        int r = x + 1 < size ? landY[z * size + x + 1] : h;
        int d = z + 1 < size ? landY[(z + 1) * size + x] : h;
        boolean edge = (r != ContourMetrics.WATER && r != h) || (d != ContourMetrics.WATER && d != h);
        if (edge) {
            return 0x202020;
        }
        // Pale height tint so the line pattern stays readable.
        double t = Math.max(0.0, Math.min(1.0, (h - 60) / 36.0));
        return scaleColor(0xF4F0E6, 1.0 - 0.25 * t);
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

    private static int blend(int a, int b, double t) {
        int r = (int) (((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = (int) (((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = (int) ((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static int scaleColor(int rgb, double f) {
        int r = (int) Math.max(0, Math.min(255, ((rgb >> 16) & 0xFF) * f));
        int g = (int) Math.max(0, Math.min(255, ((rgb >> 8) & 0xFF) * f));
        int b = (int) Math.max(0, Math.min(255, (rgb & 0xFF) * f));
        return (r << 16) | (g << 8) | b;
    }
}
