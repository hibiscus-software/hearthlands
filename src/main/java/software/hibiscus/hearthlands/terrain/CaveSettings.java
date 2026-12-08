/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.List;

/**
 * Every tunable value of the cave system. Plain data; the codec lives with
 * the chunk generator.
 *
 * @param enabled        caves on or off
 * @param levels         cave levels, top first (upper, middle, deep)
 * @param maxEdgeCells   longest tunnel between two nodes of a level, in cells of that level
 * @param deadEndChance  share of nodes with a dead-end side passage
 * @param rampChance     share of upper and middle nodes with a ramp down to the next level
 * @param shaftChance    share of middle and deep caverns with a vertical shaft up to the level above
 * @param huge           huge caverns
 * @param pillarChance   share of caverns at least 22 blocks in radius with natural pillars
 * @param keyholeChance  share of tunnels with a keyhole stretch (a trench cut into the floor)
 * @param canyonChance   share of tunnels with a short canyon stretch
 * @param roofThickness  solid blocks kept under the land surface, top block included
 * @param bedSeal        solid blocks kept under every water bed, and sideways from any water column
 * @param lavaLevel      open cave at or below this Y is lava
 * @param entrances      cave entrances on the surface
 * @param oreVeins       vanilla's large copper and iron veins
 */
public record CaveSettings(
    boolean enabled,
    List<Level> levels,
    double maxEdgeCells,
    double deadEndChance,
    double rampChance,
    double shaftChance,
    Huge huge,
    double pillarChance,
    double keyholeChance,
    double canyonChance,
    int roofThickness,
    int bedSeal,
    int lavaLevel,
    Entrances entrances,
    boolean oreVeins
) {
    /**
     * One cave level: passages that formed at one old water table and mostly
     * run level. Nodes (caverns and plain junctions) sit on a jittered grid.
     *
     * @param floorY           mean floor height of the level
     * @param floorVariation   how far the level's floor drifts up and down
     * @param floorWavelength  wavelength of that drift
     * @param cellSize         node grid cell size
     * @param cavernShare      share of cells with a cavern
     * @param junctionShare    share of cells with a plain tunnel junction (the rest are empty)
     * @param minCavernRadius  smallest cavern half-width
     * @param maxCavernRadius  largest cavern half-width
     * @param minCavernHeight  lowest cavern
     * @param maxCavernHeight  tallest cavern
     * @param minTunnelWidth   narrowest tunnel
     * @param maxTunnelWidth   widest tunnel
     * @param minTunnelHeight  lowest tunnel
     * @param maxTunnelHeight  tallest tunnel
     * @param poolChance       share of caverns and tunnels with a pool (water, or lava on the deep level)
     */
    public record Level(
        double floorY,
        double floorVariation,
        double floorWavelength,
        double cellSize,
        double cavernShare,
        double junctionShare,
        double minCavernRadius,
        double maxCavernRadius,
        double minCavernHeight,
        double maxCavernHeight,
        double minTunnelWidth,
        double maxTunnelWidth,
        double minTunnelHeight,
        double maxTunnelHeight,
        double poolChance
    ) {
        public static final Level UPPER = new Level(20.0, 5.0, 500.0, 176.0, 0.22, 0.55, 10.0, 18.0, 10.0, 16.0, 5.0, 8.0, 4.0, 6.0, 0.3);
        public static final Level MIDDLE = new Level(-8.0, 4.0, 450.0, 192.0, 0.6, 0.3, 12.0, 30.0, 12.0, 30.0, 6.0, 12.0, 5.0, 9.0, 0.3);
        public static final Level DEEP = new Level(-46.0, 4.0, 500.0, 208.0, 0.62, 0.28, 15.0, 35.0, 16.0, 36.0, 7.0, 12.0, 6.0, 9.0, 0.45);
    }

    /**
     * Huge caverns: a share of all caverns grows to this size.
     *
     * @param chance share of caverns that are huge
     * @param radius half-width of a huge cavern
     * @param height height of a huge cavern
     */
    public record Huge(double chance, double radius, double height) {
        public static final Huge DEFAULT = new Huge(1.0 / 15.0, 55.0, 50.0);
    }

    /**
     * Cave entrances, one per jittered cell at most.
     *
     * @param cellSize       cell size
     * @param chance         share of cells that try to place an entrance
     * @param sinkholeShare  share of cells that try a sinkhole first (hillside openings fail more often on gentle land, so
     *                       the shares that come out are about 60% sinkholes, 30% hillsides, 10% collapse windows)
     * @param hillsideShare  share of cells that try a hillside opening first (the rest try a collapse window)
     * @param waterClearance no entrance this close to water
     * @param minRim         smallest sinkhole rim diameter
     * @param maxRim         largest sinkhole rim diameter
     * @param walkIn         length of the gentle first stretch behind an entrance (at most 1 in 2)
     */
    public record Entrances(
        double cellSize,
        double chance,
        double sinkholeShare,
        double hillsideShare,
        double waterClearance,
        double minRim,
        double maxRim,
        double walkIn
    ) {
        public static final Entrances DEFAULT = new Entrances(650.0, 0.9, 0.45, 0.43, 24.0, 8.0, 20.0, 24.0);
    }

    public static final CaveSettings DEFAULT = new CaveSettings(
        true,
        List.of(Level.UPPER, Level.MIDDLE, Level.DEEP),
        2.2, 0.2, 0.3, 0.08,
        Huge.DEFAULT,
        0.4, 0.25, 0.12,
        8, 6, -55,
        Entrances.DEFAULT,
        true
    );
}
