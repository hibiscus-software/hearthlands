/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.debug;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Reads a saved world's region files and reports, over a square of chunks:
 * block counts per Y, underground air per Y (air under each column's top
 * solid block), and the cross-section of passages at every cave floor block
 * (clear height above it, and the narrower of its X and Z air runs).
 * Usage: {@code WorldScan <region dir> <out dir> <chunkX0> <chunkZ0> <chunks>}.
 * Writes {@code blocks_per_y.csv}, {@code air_per_y.csv} and {@code passages.csv}.
 */
public final class WorldScan {
    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    public static void main(String[] args) throws Exception {
        Path regions = Path.of(args[0]);
        Path out = Path.of(args[1]);
        int cx0 = Integer.parseInt(args[2]);
        int cz0 = Integer.parseInt(args[3]);
        int n = Integer.parseInt(args[4]);
        Files.createDirectories(out);

        Map<String, AtomicLongArray> blocks = new ConcurrentHashMap<>();
        AtomicLongArray air = new AtomicLongArray(HEIGHT);
        AtomicLongArray solidBelowTop = new AtomicLongArray(HEIGHT);
        AtomicLongArray heights = new AtomicLongArray(HEIGHT + 1);
        AtomicLongArray widths = new AtomicLongArray(HEIGHT + 1);
        AtomicLong chunks = new AtomicLong();
        // Neighbouring chunks are needed for the horizontal runs: load the square plus a border, in rows of regions.
        Map<Long, short[][]> loaded = new ConcurrentHashMap<>();
        Map<Long, String[]> palettes = new ConcurrentHashMap<>();
        Map<Long, int[]> tops = new ConcurrentHashMap<>();
        List<long[]> wanted = new ArrayList<>();
        for (int cz = cz0 - 1; cz <= cz0 + n; cz++) {
            for (int cx = cx0 - 1; cx <= cx0 + n; cx++) {
                wanted.add(new long[] {cx, cz});
            }
        }
        Map<Long, List<long[]>> byRegion = new HashMap<>();
        for (long[] c : wanted) {
            byRegion.computeIfAbsent(key(Math.floorDiv((int) c[0], 32), Math.floorDiv((int) c[1], 32)), k -> new ArrayList<>()).add(c);
        }
        byRegion.entrySet().parallelStream().forEach(e -> {
            int rx = (int) (e.getKey() >> 32);
            int rz = (int) (long) e.getKey();
            Path file = regions.resolve("r." + rx + "." + rz + ".mca");
            if (!Files.exists(file)) {
                return;
            }
            try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
                for (long[] c : e.getValue()) {
                    Chunk chunk = readChunk(raf, (int) c[0], (int) c[1]);
                    if (chunk != null) {
                        loaded.put(key((int) c[0], (int) c[1]), chunk.ids);
                        palettes.put(key((int) c[0], (int) c[1]), chunk.names);
                        tops.put(key((int) c[0], (int) c[1]), chunk.tops);
                    }
                }
            } catch (IOException ex) {
                throw new RuntimeException(ex);
            }
        });

        IntStream.range(0, n * n).parallel().forEach(k -> {
            int cx = cx0 + k % n;
            int cz = cz0 + k / n;
            short[][] ids = loaded.get(key(cx, cz));
            if (ids == null) {
                return;
            }
            chunks.incrementAndGet();
            String[] names = palettes.get(key(cx, cz));
            Map<String, long[]> local = new HashMap<>();
            for (int col = 0; col < 256; col++) {
                int x = col & 15;
                int z = col >> 4;
                short[] column = ids[col];
                // The ground, from the saved heightmap: leaves and plants do not count, so canopies are not caves.
                int top = tops.get(key(cx, cz))[col] - 1;
                for (int y = 0; y < HEIGHT; y++) {
                    String name = names[column[y]];
                    local.computeIfAbsent(name, s -> new long[HEIGHT])[y]++;
                    if (y < top) {
                        if (isAir(name)) {
                            air.incrementAndGet(y);
                        } else {
                            solidBelowTop.incrementAndGet(y);
                        }
                    }
                    // A cave floor block: air on rock, under the top solid block of the column.
                    if (y > 0 && y < top - 1 && isAir(name) && !isAir(names[column[y - 1]]) && !isFluid(names[column[y - 1]])) {
                        int h = 0;
                        while (y + h < top && isAir(names[column[y + h]])) {
                            h++;
                        }
                        int wx = run(loaded, palettes, cx, cz, x, y, z, 1, 0) + run(loaded, palettes, cx, cz, x, y, z, -1, 0) + 1;
                        int wz = run(loaded, palettes, cx, cz, x, y, z, 0, 1) + run(loaded, palettes, cx, cz, x, y, z, 0, -1) + 1;
                        heights.incrementAndGet(Math.min(h, HEIGHT));
                        widths.incrementAndGet(Math.min(Math.min(wx, wz), HEIGHT));
                    }
                }
            }
            for (Map.Entry<String, long[]> e : local.entrySet()) {
                AtomicLongArray a = blocks.computeIfAbsent(e.getKey(), s -> new AtomicLongArray(HEIGHT));
                for (int y = 0; y < HEIGHT; y++) {
                    if (e.getValue()[y] != 0) {
                        a.addAndGet(y, e.getValue()[y]);
                    }
                }
            }
        });

        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve("blocks_per_y.csv")))) {
            TreeMap<String, AtomicLongArray> sorted = new TreeMap<>(blocks);
            w.println("y," + String.join(",", sorted.keySet()));
            for (int y = 0; y < HEIGHT; y++) {
                StringBuilder b = new StringBuilder().append(MIN_Y + y);
                for (AtomicLongArray a : sorted.values()) {
                    b.append(',').append(a.get(y));
                }
                w.println(b);
            }
        }
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve("air_per_y.csv")))) {
            w.println("y,air,solid");
            for (int y = 0; y < HEIGHT; y++) {
                w.println((MIN_Y + y) + "," + air.get(y) + "," + solidBelowTop.get(y));
            }
        }
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out.resolve("passages.csv")))) {
            w.println("size,height_count,width_count");
            for (int i = 0; i <= HEIGHT; i++) {
                if (heights.get(i) != 0 || widths.get(i) != 0) {
                    w.println(i + "," + heights.get(i) + "," + widths.get(i));
                }
            }
        }
        System.out.println("chunks " + chunks.get() + " floor cells " + sum(heights));
        System.out.println("passage height " + stats(heights) + "   width " + stats(widths));
    }

    private static long sum(AtomicLongArray a) {
        long s = 0;
        for (int i = 0; i < a.length(); i++) {
            s += a.get(i);
        }
        return s;
    }

    /** "mean m, p10 a, p50 b, p90 c" of a histogram. */
    static String stats(AtomicLongArray a) {
        long total = sum(a);
        if (total == 0) {
            return "none";
        }
        double mean = 0;
        for (int i = 0; i < a.length(); i++) {
            mean += (double) i * a.get(i);
        }
        mean /= total;
        return String.format("mean %.1f, p10 %d, p50 %d, p90 %d", mean, pct(a, total, 0.1), pct(a, total, 0.5), pct(a, total, 0.9));
    }

    private static int pct(AtomicLongArray a, long total, double q) {
        long seen = 0;
        for (int i = 0; i < a.length(); i++) {
            seen += a.get(i);
            if (seen >= q * total) {
                return i;
            }
        }
        return a.length() - 1;
    }

    /** Air blocks in a row from a cell, not counting it, up to 64. */
    private static int run(Map<Long, short[][]> loaded, Map<Long, String[]> palettes, int cx, int cz, int x, int y, int z, int sx, int sz) {
        int count = 0;
        int wx = cx * 16 + x;
        int wz = cz * 16 + z;
        for (int i = 1; i <= 64; i++) {
            int px = wx + sx * i;
            int pz = wz + sz * i;
            long k = key(Math.floorDiv(px, 16), Math.floorDiv(pz, 16));
            short[][] ids = loaded.get(k);
            if (ids == null) {
                break;
            }
            if (!isAir(palettes.get(k)[ids[(Math.floorMod(pz, 16) << 4) | Math.floorMod(px, 16)][y]])) {
                break;
            }
            count++;
        }
        return count;
    }

    private static boolean isAir(String name) {
        return name.equals("minecraft:air") || name.equals("minecraft:cave_air");
    }

    private static boolean isFluid(String name) {
        return name.equals("minecraft:water") || name.equals("minecraft:lava");
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /**
     * A chunk's blocks as palette indices per column, [z * 16 + x][y], the
     * chunk-wide palette, and per column the index above the highest block of
     * the {@code MOTION_BLOCKING_NO_LEAVES} heightmap.
     */
    private record Chunk(short[][] ids, String[] names, int[] tops) {
    }

    private static Chunk readChunk(RandomAccessFile raf, int cx, int cz) throws IOException {
        int index = (Math.floorMod(cx, 32) + Math.floorMod(cz, 32) * 32) * 4;
        raf.seek(index);
        int offset = raf.readInt();
        int sector = offset >>> 8;
        if (sector == 0) {
            return null;
        }
        raf.seek(sector * 4096L);
        int length = raf.readInt();
        int compression = raf.readByte();
        byte[] data = new byte[length - 1];
        raf.readFully(data);
        DataInputStream in = new DataInputStream(switch (compression) {
            case 1 -> new GZIPInputStream(new ByteArrayInputStream(data));
            case 2 -> new InflaterInputStream(new ByteArrayInputStream(data));
            default -> new ByteArrayInputStream(data);
        });
        in.readByte();
        in.readUTF();
        @SuppressWarnings("unchecked")
        Map<String, Object> root = (Map<String, Object>) read(in, 10);
        Object status = root.get("Status");
        if (status == null || !status.toString().endsWith("full")) {
            return null;
        }
        Map<String, Integer> names = new HashMap<>();
        List<String> order = new ArrayList<>();
        short[][] ids = new short[256][HEIGHT];
        names.put("minecraft:air", 0);
        order.add("minecraft:air");
        @SuppressWarnings("unchecked")
        List<Object> sections = (List<Object>) root.getOrDefault("sections", List.of());
        for (Object o : sections) {
            @SuppressWarnings("unchecked")
            Map<String, Object> section = (Map<String, Object>) o;
            int sy = ((Number) section.get("Y")).intValue() * 16 - MIN_Y;
            if (sy < 0 || sy >= HEIGHT) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> states = (Map<String, Object>) section.get("block_states");
            if (states == null) {
                continue;
            }
            @SuppressWarnings("unchecked")
            List<Object> palette = (List<Object>) states.get("palette");
            short[] map = new short[palette.size()];
            for (int i = 0; i < palette.size(); i++) {
                String name = name(palette.get(i));
                map[i] = (short) (int) names.computeIfAbsent(name, s -> {
                    order.add(s);
                    return order.size() - 1;
                });
            }
            long[] packed = (long[]) states.get("data");
            for (int i = 0; i < 4096; i++) {
                int p = 0;
                if (packed != null) {
                    int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
                    int per = 64 / bits;
                    p = (int) ((packed[i / per] >>> ((i % per) * bits)) & ((1L << bits) - 1));
                }
                ids[i & 255][sy + (i >> 8)] = map[p];
            }
        }
        int[] tops = new int[256];
        @SuppressWarnings("unchecked")
        Map<String, Object> heightmaps = (Map<String, Object>) root.get("Heightmaps");
        long[] packed = heightmaps == null ? null : (long[]) heightmaps.get("MOTION_BLOCKING_NO_LEAVES");
        if (packed == null) {
            return null;
        }
        int bits = 32 - Integer.numberOfLeadingZeros(HEIGHT);
        int per = 64 / bits;
        for (int i = 0; i < 256; i++) {
            tops[i] = (int) ((packed[i / per] >>> ((i % per) * bits)) & ((1L << bits) - 1));
        }
        return new Chunk(ids, order.toArray(String[]::new), tops);
    }

    private static String name(Object entry) {
        if (entry instanceof String s) {
            int bracket = s.indexOf('[');
            return bracket < 0 ? s : s.substring(0, bracket);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) entry;
        if (m.size() == 1 && m.containsKey("")) {
            return name(m.get(""));
        }
        Object n = m.containsKey("Name") ? m.get("Name") : m.get("id");
        return String.valueOf(n);
    }

    /** A minimal NBT reader: compounds become maps, lists lists, long arrays long[]. */
    private static Object read(DataInputStream in, int type) throws IOException {
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7: {
                byte[] b = new byte[in.readInt()];
                in.readFully(b);
                return b;
            }
            case 8: {
                byte[] b = new byte[in.readUnsignedShort()];
                in.readFully(b);
                return new String(b, StandardCharsets.UTF_8);
            }
            case 9: {
                int element = in.readByte();
                int size = in.readInt();
                List<Object> list = new ArrayList<>(Math.max(size, 0));
                for (int i = 0; i < size; i++) {
                    list.add(read(in, element));
                }
                return list;
            }
            case 10: {
                Map<String, Object> map = new HashMap<>();
                while (true) {
                    int t = in.readByte();
                    if (t == 0) {
                        return map;
                    }
                    byte[] b = new byte[in.readUnsignedShort()];
                    in.readFully(b);
                    map.put(new String(b, StandardCharsets.UTF_8), read(in, t));
                }
            }
            case 11: {
                int[] a = new int[in.readInt()];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readInt();
                }
                return a;
            }
            case 12: {
                long[] a = new long[in.readInt()];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readLong();
                }
                return a;
            }
            default:
                throw new IOException("NBT type " + type + " " + Arrays.toString(new int[0]));
        }
    }
}
