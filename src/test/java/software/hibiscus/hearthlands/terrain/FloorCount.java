/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import software.hibiscus.hearthlands.terrain.trees.TreeKind;
import software.hibiscus.hearthlands.terrain.trees.TreeTemplate;

/**
 * Prints the forest floor over a rectangle, chunk by chunk as the generator
 * makes it: counts per kind, the share of mature crown footprints under leaf
 * litter, and examples. Arguments: seed x0 z0 width depth.
 */
public final class FloorCount {
    private FloorCount() {
    }

    public static void main(String[] args) {
        long seed = Long.parseLong(args[0]);
        int x0 = Integer.parseInt(args[1]);
        int z0 = Integer.parseInt(args[2]);
        int w = Integer.parseInt(args[3]);
        int d = Integer.parseInt(args[4]);
        LandPlants plants = new LandPlants(new AquaticPlants(new TerrainSampler(seed, TerrainSettings.DEFAULT)));
        Map<String, AtomicLong> counts = new ConcurrentHashMap<>();
        Map<String, String> examples = new ConcurrentHashMap<>();
        AtomicLong crown = new AtomicLong();
        AtomicLong litterUnder = new AtomicLong();
        int cw = w / 16;
        int cd = d / 16;
        long start = System.nanoTime();
        IntStream.range(0, cw * cd).parallel().forEach(k -> {
            int cx = x0 + (k % cw) * 16;
            int cz = z0 + (k / cw) * 16;
            LandPlants.Decoration dec = plants.decorate(cx, cz, 16, 16);
            ForestFloor.Floor f = plants.forestFloor().decorate(cx, cz, 16, 16, dec.columns(), dec.stride(16), dec.margin());
            List<ForestFloor.Scatter> all = new ArrayList<>(f.brackets());
            boolean[] litter = new boolean[256];
            for (int i = 0; i < 256; i++) {
                ForestFloor.Scatter s = f.ground()[i];
                if (s != null) {
                    all.add(s);
                    litter[i] = s.kind() == ForestFloor.Kind.LITTER;
                }
            }
            for (ForestFloor.Scatter s : all) {
                String key = s.kind() + (s.kind() == ForestFloor.Kind.TWIGS ? " " + s.wood() + " " + s.amount()
                    : s.kind() == ForestFloor.Kind.ACORNS || s.kind() == ForestFloor.Kind.LITTER ? " " + s.amount() : "");
                counts.computeIfAbsent(key, x -> new AtomicLong()).incrementAndGet();
                examples.putIfAbsent(s.kind().name(), s.x() + " " + s.y() + " " + s.z());
            }
            // Litter share of mature crown footprints on floor ground (trunk columns aside).
            boolean[] under = new boolean[256];
            for (OakTrees.Tree t : plants.trees().treesNear(cx, cz, cx + 15, cz + 15)) {
                TreeTemplate tt = t.template();
                if (tt.size() == TreeTemplate.Size.YOUNG || tt.size() == TreeTemplate.Size.SNAG || tt.size() == TreeTemplate.Size.FALLEN) {
                    continue;
                }
                for (int dz = tt.minDz(); dz <= tt.maxDz(); dz++) {
                    for (int dx = tt.minDx(); dx <= tt.maxDx(); dx++) {
                        int x = t.worldX(dx, dz) - cx;
                        int z = t.worldZ(dx, dz) - cz;
                        if (x >= 0 && z >= 0 && x < 16 && z < 16 && tt.crownAt(dx, dz) && !tt.clearsAt(dx, dz)) {
                            under[z * 16 + x] = true;
                        }
                    }
                }
            }
            for (int i = 0; i < 256; i++) {
                ColumnSample col = dec.columns()[(i / 16 + dec.margin()) * dec.stride(16) + i % 16 + dec.margin()];
                if (under[i] && !col.hasWater() && (col.surface() == SurfaceKind.GRASS || col.surface() == SurfaceKind.SPARSE_GRASS)) {
                    crown.incrementAndGet();
                    if (litter[i]) {
                        litterUnder.incrementAndGet();
                    }
                }
            }
        });
        Map<ForestFloor.Kind, Long> byKind = new EnumMap<>(ForestFloor.Kind.class);
        counts.forEach((k, v) -> byKind.merge(ForestFloor.Kind.valueOf(k.split(" ")[0]), v.get(), Long::sum));
        System.out.printf("Forest floor over %dx%d in %.1f s: %s%n", w, d, (System.nanoTime() - start) / 1e9, byKind);
        counts.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> System.out.println("  " + e.getKey() + " " + e.getValue()));
        System.out.printf("Litter on %.1f%% of mature crown footprints (%d of %d columns)%n", 100.0 * litterUnder.get() / crown.get(), litterUnder.get(), crown.get());
        examples.forEach((k, v) -> System.out.println("e.g. " + k + ": " + v));
        List<double[]> rings = plants.forestFloor().fairyRingsIn(x0, z0, x0 + w - 1, z0 + d - 1);
        System.out.println("fairy ring centres: " + rings.size() + (rings.isEmpty() ? "" : ", e.g. " + Math.round(rings.get(0)[0]) + " " + Math.round(rings.get(0)[1])
            + " across " + Math.round(2 * rings.get(0)[2])));
        // A huge field oak, for the report.
        for (OakTrees.Tree t : plants.trees().treesNear(x0, z0, x0 + w - 1, z0 + d - 1)) {
            if (t.kind() == TreeKind.FIELD_OAK && t.template().size() == TreeTemplate.Size.HUGE) {
                System.out.println("huge field oak: " + t.x() + " " + t.y() + " " + t.z());
                break;
            }
        }
    }
}
