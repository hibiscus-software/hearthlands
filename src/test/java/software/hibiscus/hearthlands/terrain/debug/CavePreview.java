/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.imageio.ImageIO;

import software.hibiscus.hearthlands.terrain.CaveEntrances;
import software.hibiscus.hearthlands.terrain.CaveSampler;
import software.hibiscus.hearthlands.terrain.ColumnSample;
import software.hibiscus.hearthlands.terrain.TerrainSampler;
import software.hibiscus.hearthlands.terrain.TerrainSettings;
import software.hibiscus.hearthlands.terrain.caves.CaveTag;

/**
 * Headless cave preview. For an area centred on {@code (x, z)} writes:
 * <ul>
 * <li>{@code caves_slice_y<Y>.png}: horizontal slices at Y 30, 0 and -40, caves coloured by tag;</li>
 * <li>{@code caves_section_x.png} and {@code caves_section_z.png}: vertical sections through the centre along X and Z
 * (Y stretched twice), showing the ground, the water and every cave level;</li>
 * <li>{@code caves_surface.png}: the shaded surface with entrances marked by type (green sinkhole, yellow
 * hillside opening, red collapse window) and the network faintly drawn under it.</li>
 * </ul>
 * Arguments: seed, centreX, centreZ, size, output directory.
 */
public final class CavePreview {
    private static final int[] SLICES = {30, 0, -40};
    private static final int SECTION_MIN = -64;
    private static final int SECTION_MAX = 120;

    private CavePreview() {
    }

    public static void main(String[] args) throws Exception {
        long seed = Long.parseLong(args[0]);
        int cx = Integer.parseInt(args[1]);
        int cz = Integer.parseInt(args[2]);
        int size = Integer.parseInt(args[3]);
        File out = new File(args[4]);
        out.mkdirs();
        TerrainSampler terrain = new TerrainSampler(seed, TerrainSettings.DEFAULT);
        CaveSampler caves = terrain.caves();
        int x0 = Math.floorDiv(cx - size / 2, 16) * 16;
        int z0 = Math.floorDiv(cz - size / 2, 16) * 16;
        int chunks = size / 16;
        int threads = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        long start = System.nanoTime();

        // Slices and the surface, one chunk at a time.
        int[][] slice = new int[SLICES.length][size * size];
        int[] heights = new int[size * size];
        int[] water = new int[size * size];
        byte[] stone = new byte[size * size];
        int[] network = new int[size * size];
        List<Future<?>> jobs = new ArrayList<>();
        for (int cj = 0; cj < chunks; cj++) {
            for (int ci = 0; ci < chunks; ci++) {
                int bx = x0 + ci * 16;
                int bz = z0 + cj * 16;
                jobs.add(pool.submit(() -> {
                    ColumnSample[] columns = terrain.sampleArea(bx, bz, 16, 16);
                    CaveSampler.Volume v = caves.sample(bx, bz, 16, 16, -58, 60);
                    for (int dz = 0; dz < 16; dz++) {
                        for (int dx = 0; dx < 16; dx++) {
                            int i = (bz - z0 + dz) * size + (bx - x0 + dx);
                            ColumnSample c = columns[dz * 16 + dx];
                            heights[i] = c.height();
                            water[i] = c.hasWater() ? c.waterLevel() : Integer.MIN_VALUE;
                            stone[i] = (byte) (c.surface().name().equals("CAVE_STONE") ? 1 : 0);
                            for (int s = 0; s < SLICES.length; s++) {
                                int y = SLICES[s];
                                slice[s][i] = y > c.height() ? (c.hasWater() && y <= c.waterLevel() ? -2 : -1) : v.at(bx + dx, y, bz + dz);
                            }
                            // Which level has open cave in this column (bit per level), for the surface map.
                            int bits = 0;
                            for (int y = -58; y <= 60; y++) {
                                if (CaveTag.open(v.at(bx + dx, y, bz + dz))) {
                                    bits |= y >= 5 ? 1 : y >= -25 ? 2 : 4;
                                }
                            }
                            network[i] = bits;
                        }
                    }
                }));
            }
        }
        for (Future<?> f : jobs) {
            f.get();
        }
        for (int s = 0; s < SLICES.length; s++) {
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
            for (int i = 0; i < size * size; i++) {
                img.setRGB(i % size, i / size, sliceColor(slice[s][i]));
            }
            label(img, "seed " + seed + "  Y " + SLICES[s] + "  x " + x0 + ".." + (x0 + size) + "  z " + z0 + ".." + (z0 + size));
            ImageIO.write(img, "png", new File(out, "caves_slice_y" + SLICES[s] + ".png"));
        }
        writeSurface(out, terrain, x0, z0, size, heights, water, stone, network);

        // Sections through the centre.
        writeSection(out, "x", terrain, caves, pool, x0, cz, size, true);
        writeSection(out, "z", terrain, caves, pool, z0, cx, size, false);
        pool.shutdown();
        System.out.printf("Rendered %d x %d around (%d, %d) in %.1f s%n", size, size, cx, cz, (System.nanoTime() - start) / 1e9);
    }

    private static int sliceColor(int tag) {
        return switch (tag) {
            case -1 -> 0xCFE3F0;
            case -2 -> 0x3F76E4;
            case CaveTag.SOLID -> 0x2A2A2E;
            case CaveTag.BREAKDOWN -> 0x8A6E4B;
            case CaveTag.TUNNEL -> 0xE8A33C;
            case CaveTag.CANYON -> 0xD9534F;
            case CaveTag.CAVERN -> 0xF2E6C9;
            case CaveTag.SHAFT -> 0xC452D9;
            case CaveTag.ENTRANCE -> 0x34D1C4;
            case CaveTag.WATER -> 0x2B6CF0;
            case CaveTag.LAVA -> 0xFF4E00;
            default -> 0xFF00FF;
        };
    }

    private static void writeSurface(File out, TerrainSampler terrain, int x0, int z0, int size, int[] heights, int[] water, byte[] stone, int[] network)
        throws IOException {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int i = z * size + x;
                int h = heights[i];
                int hx = heights[z * size + Math.min(size - 1, x + 1)];
                int hz = heights[Math.min(size - 1, z + 1) * size + x];
                double shade = 1.0 + 0.12 * ((h - hx) + (h - hz));
                int base;
                if (water[i] != Integer.MIN_VALUE) {
                    base = 0x3F76E4;
                } else if (stone[i] != 0) {
                    base = 0x8C8C8C;
                } else {
                    double t = Math.max(0.0, Math.min(1.0, (h - 60) / 35.0));
                    base = mix(0x7FB24E, 0xD8C98A, t);
                }
                int c = scale(base, shade);
                int bits = network[i];
                if ((bits & 4) != 0) {
                    c = mix(c, 0xFF5A36, 0.18);
                }
                if ((bits & 2) != 0) {
                    c = mix(c, 0xFFB347, 0.22);
                }
                if ((bits & 1) != 0) {
                    c = mix(c, 0xFFFFFF, 0.3);
                }
                img.setRGB(x, z, c);
            }
        }
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setStroke(new BasicStroke(3.0f));
        for (CaveEntrances.Entrance e : terrain.caves().entrances().in(x0, z0, x0 + size - 1, z0 + size - 1)) {
            Color color = switch (e.type()) {
                case SINKHOLE -> new Color(0x00C853);
                case HILLSIDE -> new Color(0xFFD600);
                case COLLAPSE -> new Color(0xFF1744);
            };
            g.setColor(color);
            int px = (int) Math.round(e.x()) - x0;
            int pz = (int) Math.round(e.z()) - z0;
            g.drawOval(px - 14, pz - 14, 28, 28);
            g.drawLine(px - 20, pz, px - 15, pz);
            g.drawLine(px + 15, pz, px + 20, pz);
        }
        g.dispose();
        label(img, "surface; entrances: green sinkhole, yellow hillside, red collapse; tint: white upper, orange middle, red deep level");
        ImageIO.write(img, "png", new File(out, "caves_surface.png"));
    }

    private static void writeSection(File out, String name, TerrainSampler terrain, CaveSampler caves, ExecutorService pool, int from, int at, int size,
                                     boolean alongX) throws Exception {
        int rows = (SECTION_MAX - SECTION_MIN + 1) * 2;
        BufferedImage img = new BufferedImage(size, rows, BufferedImage.TYPE_INT_RGB);
        List<Future<?>> jobs = new ArrayList<>();
        for (int k = 0; k < size; k += 16) {
            int start = from + k;
            int offset = k;
            jobs.add(pool.submit(() -> {
                int w = alongX ? 16 : 1;
                int d = alongX ? 1 : 16;
                int bx = alongX ? start : at;
                int bz = alongX ? at : start;
                ColumnSample[] columns = terrain.sampleArea(bx, bz, w, d);
                CaveSampler.Volume v = caves.sample(bx, bz, w, d, SECTION_MIN, SECTION_MAX);
                for (int j = 0; j < 16; j++) {
                    int x = alongX ? bx + j : bx;
                    int z = alongX ? bz : bz + j;
                    ColumnSample c = columns[j];
                    for (int y = SECTION_MIN; y <= SECTION_MAX; y++) {
                        int color;
                        if (y > c.height()) {
                            color = c.hasWater() && y <= c.waterLevel() ? 0x3F76E4 : 0xCFE3F0;
                        } else {
                            byte t = v.at(x, y, z);
                            if (t == CaveTag.SOLID) {
                                color = y < 0 ? 0x34343C : c.height() - y < 4 ? 0x6B4F2E : 0x5A5A60;
                            } else {
                                color = sliceColor(t);
                            }
                        }
                        int row = (SECTION_MAX - y) * 2;
                        synchronized (img) {
                            img.setRGB(offset + j, row, color);
                            img.setRGB(offset + j, row + 1, color);
                        }
                    }
                }
            }));
        }
        for (Future<?> f : jobs) {
            f.get();
        }
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(255, 255, 255, 60));
        for (int y : new int[] {45, 10, -15, -20, -55}) {
            int row = (SECTION_MAX - y) * 2;
            g.drawLine(0, row, size, row);
        }
        g.dispose();
        label(img, "section along " + name + " at " + (alongX ? "z" : "x") + " = " + at + ", Y " + SECTION_MIN + ".." + SECTION_MAX
            + " (x2); lines at Y 45, 10, -15, -20, -55");
        ImageIO.write(img, "png", new File(out, "caves_section_" + name + ".png"));
    }

    private static void label(BufferedImage img, String text) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
        g.setColor(new Color(0, 0, 0, 160));
        g.fillRect(0, 0, g.getFontMetrics().stringWidth(text) + 12, 22);
        g.setColor(Color.WHITE);
        g.drawString(text, 6, 16);
        g.dispose();
    }

    private static int mix(int a, int b, double t) {
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int gg = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bb = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (gg << 8) | bb;
    }

    private static int scale(int c, double f) {
        int r = (int) Math.max(0, Math.min(255, ((c >> 16) & 255) * f));
        int g = (int) Math.max(0, Math.min(255, ((c >> 8) & 255) * f));
        int b = (int) Math.max(0, Math.min(255, (c & 255) * f));
        return (r << 16) | (g << 8) | b;
    }
}
