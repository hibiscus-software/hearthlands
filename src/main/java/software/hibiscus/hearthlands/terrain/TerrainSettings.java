/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

/**
 * Every tunable value of the Hearthlands terrain. Distances are in blocks.
 * This is plain data with no Minecraft dependency; the codec lives with the
 * chunk generator.
 */
public record TerrainSettings(
    int seaLevel,
    int minY,
    int height,
    int deepslateLevel,
    Base base,
    Swells swells,
    Detail detail,
    Hollows hollows,
    Channels rivers,
    Channels creeks,
    Oxbows oxbows,
    Ponds ponds,
    Shores shores,
    Dither dither
) {
    /**
     * Very smooth layer that sets the overall elevation and all river water
     * levels.
     */
    public record Base(double minHeight, double maxHeight, double wavelength) {
        public static final Base DEFAULT = new Base(66.0, 82.0, 1200.0);
    }

    /**
     * Low rolling hills that sit on top of the base layer: fractal noise, so
     * hills get irregular shoulders instead of clean concentric rings.
     *
     * @param minAmplitude        height of the gentlest swells
     * @param maxAmplitude        height of the tallest swells
     * @param wavelength          wavelength of the first octave
     * @param warp                domain warp distance
     * @param amplitudeWavelength how fast the local amplitude changes
     * @param octaves             number of octaves
     * @param lacunarity          wavelength divisor from one octave to the next
     * @param gain                amplitude factor from one octave to the next
     */
    public record Swells(
        double minAmplitude,
        double maxAmplitude,
        double wavelength,
        double warp,
        double amplitudeWavelength,
        int octaves,
        double lacunarity,
        double gain
    ) {
        public static final Swells DEFAULT = new Swells(4.0, 8.0, 140.0, 30.0, 800.0, 3, 2.1, 0.45);
    }

    /**
     * Small undulation in two octaves, the second at 0.45 times the
     * wavelength. {@code amplitude} is the total.
     */
    public record Detail(double amplitude, double wavelength) {
        public static final Detail DEFAULT = new Detail(1.5, 20.0);
    }

    /**
     * Shallow depressions where swells dip. {@code threshold} is the noise
     * value above which a hollow starts, so higher means rarer.
     */
    public record Hollows(double depth, double wavelength, double threshold) {
        public static final Hollows DEFAULT = new Hollows(2.5, 200.0, 0.2);
    }

    /**
     * A family of channels (rivers or creeks) traced along the zero contour of
     * a domain-warped noise field.
     *
     * @param spacing            wavelength of the contour noise; channels end up roughly half this far apart
     * @param wanderWavelength   wavelength of the large-scale warp that bends channels across the map
     * @param wanderAmplitude    strength of the large-scale warp
     * @param meanderWavelength  wavelength of the warp that forms S-bends
     * @param meanderAmplitude   strength of the meander warp; much more than ~0.3x the wavelength folds the field
     * @param minWidth           narrowest channel
     * @param maxWidth           widest channel
     * @param minDepth           shallowest depth at the center
     * @param maxDepth           deepest depth at the center
     * @param widthWavelength    how fast width and depth vary along the channel
     * @param valleyFactor       valley half-width as a multiple of the channel width
     * @param minValleyHalfWidth lower bound on the valley half-width (keeps valley walls gentle)
     * @param valleyRelief       share of the swells kept on the valley floor (0 = flat floodplain)
     * @param fadeWavelength     wavelength of the noise that fades channels in and out; 0 = never fades
     * @param fadeThreshold      fade noise value where a channel starts to appear
     */
    public record Channels(
        double spacing,
        double wanderWavelength,
        double wanderAmplitude,
        double meanderWavelength,
        double meanderAmplitude,
        double minWidth,
        double maxWidth,
        double minDepth,
        double maxDepth,
        double widthWavelength,
        double valleyFactor,
        double minValleyHalfWidth,
        double valleyRelief,
        double fadeWavelength,
        double fadeThreshold
    ) {
        public static final Channels RIVERS = new Channels(
            1000.0, 360.0, 70.0, 60.0, 13.0, 5.0, 11.0, 2.0, 4.0, 500.0, 1.6, 14.0, 0.4, 0.0, 0.0
        );
        public static final Channels CREEKS = new Channels(
            350.0, 180.0, 35.0, 30.0, 6.0, 1.0, 3.0, 1.0, 2.0, 200.0, 1.4, 8.0, 0.4, 500.0, -0.1
        );
    }

    /**
     * Crescent ponds left outside tight river bends.
     *
     * @param cellSize        jittered-grid cell size for candidate oxbows
     * @param chance          chance that a tight bend near a candidate gets an oxbow
     * @param maxBendRadius   a bend counts as tight when its radius is below this multiple of the river width
     * @param minWidth        narrowest crescent band
     * @param maxWidth        widest crescent band
     * @param minDepth        shallowest center depth
     * @param maxDepth        deepest center depth
     * @param arcDegrees      angular length of the crescent
     */
    public record Oxbows(
        double cellSize,
        double chance,
        double maxBendRadius,
        double minWidth,
        double maxWidth,
        int minDepth,
        int maxDepth,
        double arcDegrees
    ) {
        public static final Oxbows DEFAULT = new Oxbows(256.0, 0.75, 3.0, 4.0, 8.0, 1, 3, 110.0);
    }

    /**
     * Round kettle ponds on a jittered grid.
     *
     * @param cellSize        jittered-grid cell size
     * @param occupancy       base share of cells with a pond, raised in wet hollows
     * @param minRadius       smallest radius
     * @param maxRadius       largest radius
     * @param minDepth        shallowest center depth
     * @param maxDepth        deepest center depth
     * @param riverClearance  minimum land between a pond and a river
     * @param wobble          edge wobble as a fraction of the radius
     */
    public record Ponds(
        double cellSize,
        double occupancy,
        double minRadius,
        double maxRadius,
        int minDepth,
        int maxDepth,
        double riverClearance,
        double wobble
    ) {
        public static final Ponds DEFAULT = new Ponds(128.0, 0.35, 4.0, 12.0, 2, 4, 16.0, 0.25);
    }

    /**
     * How land meets water. Next to the water the ground sits flush with the
     * surface for a short strip, then rises along a ramp that starts at
     * {@code slope} blocks per block and steepens slowly. Under water the
     * depth eases in over {@code depthRamp} blocks.
     *
     * @param riverFlat          flush strip beside rivers
     * @param creekFlat          flush strip beside creeks
     * @param pondFlat           flush strip beside ponds and oxbows
     * @param slope              rise per block at the start of the ramp
     * @param steepening         added rise per block for every block further out
     * @param depthRamp          blocks over which the water deepens to full depth
     * @param pointBarWidth      extra flush strip on the inside of the tightest bends
     * @param cutBankHeight      height of a cut bank above the flush level
     * @param cutBankThreshold   bend tightness (0..1) where cut banks start; only the tightest bends get them
     */
    public record Shores(
        double riverFlat,
        double creekFlat,
        double pondFlat,
        double slope,
        double steepening,
        double depthRamp,
        double pointBarWidth,
        double cutBankHeight,
        double cutBankThreshold
    ) {
        public static final Shores DEFAULT = new Shores(1.5, 1.0, 1.0, 0.35, 0.02, 3.0, 5.0, 2.0, 0.85);
    }

    /**
     * High-frequency jitter added to the land height just before it is
     * rounded down to whole blocks. It barely changes the ground, but breaks
     * every 1-block ledge into a ragged line instead of a long straight one.
     */
    public record Dither(double amplitude, double wavelength) {
        public static final Dither DEFAULT = new Dither(0.35, 7.0);
    }

    public static final TerrainSettings DEFAULT = new TerrainSettings(
        63,
        -64,
        384,
        0,
        Base.DEFAULT,
        Swells.DEFAULT,
        Detail.DEFAULT,
        Hollows.DEFAULT,
        Channels.RIVERS,
        Channels.CREEKS,
        Oxbows.DEFAULT,
        Ponds.DEFAULT,
        Shores.DEFAULT,
        Dither.DEFAULT
    );
}
