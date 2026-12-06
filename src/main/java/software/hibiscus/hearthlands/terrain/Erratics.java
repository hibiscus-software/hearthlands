/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * Glacial erratics (handoff 08, part C). Stub: no erratics yet.
 */
public final class Erratics {
    public enum Size {
        SMALL, MEDIUM, LARGE
    }

    public enum Material {
        STONE, COBBLESTONE, ANDESITE, MOSSY_COBBLESTONE
    }

    /**
     * One boulder: centre, horizontal radii and visible height, size class.
     * {@code radius} bounds its footprint.
     */
    public record Erratic(double x, double z, double radius, Size size, long hash) {
    }

    /** Receives an erratic's blocks. */
    public interface Sink {
        void accept(int x, int y, int z, Material material);
    }

    private final TerrainSampler sampler;
    private final Trails trails;

    Erratics(TerrainSampler sampler, Trails trails) {
        this.sampler = sampler;
        this.trails = trails;
    }

    /** Erratics whose footprint overlaps a rectangle. */
    public List<Erratic> in(int minX, int minZ, int maxX, int maxZ) {
        return List.of();
    }

    /** Whether an erratic's footprint is within {@code margin} blocks of a column. */
    public boolean near(int x, int z, double margin) {
        return false;
    }

    /**
     * An erratic's blocks. {@code ground} gives the height (top solid
     * block) of the terrain at a column; blocks go into the ground too.
     */
    public void blocks(Erratic erratic, IntBinaryOperator ground, Sink sink) {
    }
}
