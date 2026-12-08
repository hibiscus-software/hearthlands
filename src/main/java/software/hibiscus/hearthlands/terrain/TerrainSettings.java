/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.List;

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
    Hollows hollows,
    Channels rivers,
    Channels creeks,
    Oxbows oxbows,
    Ponds ponds,
    Shores shores,
    Meadow meadow,
    Features features,
    CaveSettings caves
) {
    /**
     * Very smooth layer that sets the overall elevation and all river water
     * levels.
     */
    public record Base(double minHeight, double maxHeight, double wavelength) {
        public static final Base DEFAULT = new Base(66.0, 86.0, 900.0);
    }

    /**
     * Rolling hills that sit on top of the base layer: low-frequency simplex
     * noise with at most a weak second octave, so hill sides stay smooth.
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
        public static final Swells DEFAULT = new Swells(5.0, 12.0, 160.0, 30.0, 600.0, 2, 2.0, 0.25);
    }

    /**
     * Wet hollows where swells dip. They do not change the land's height;
     * kettle ponds are just more likely in them. {@code threshold} is the
     * noise value above which a hollow starts, so higher means rarer.
     */
    public record Hollows(double wavelength, double threshold) {
        public static final Hollows DEFAULT = new Hollows(200.0, 0.2);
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
     * @param minWidth           narrowest channel (a clamp on the size classes and local variation)
     * @param maxWidth           widest channel, downstream growth included
     * @param minDepth           shallowest depth at the center
     * @param maxDepth           deepest depth at the center
     * @param widthWavelength    how fast the local width variation changes along the channel
     * @param valleyFactor       valley half-width as a multiple of the channel width
     * @param minValleyHalfWidth lower bound on the valley half-width (keeps valley walls gentle)
     * @param valleyRelief       share of the swells kept on the valley floor (0 = flat floodplain)
     * @param waterRelief        share of the swells the water level follows along the channel, so it cuts less deeply through hills
     * @param fadeWavelength     wavelength of the noise that fades channels in and out; 0 = never fades
     * @param fadeThreshold      fade noise value where a channel starts to appear
     * @param sizes              per-channel size classes, depth and downstream growth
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
        double waterRelief,
        double fadeWavelength,
        double fadeThreshold,
        Sizes sizes
    ) {
        /**
         * Meander wavelength and amplitude are for the narrowest class; they grow
         * with the channel's size up to {@code sizes.meanderScale()} times that.
         */
        public static final Channels RIVERS = new Channels(
            650.0, 240.0, 50.0, 96.0, 21.0, 7.0, 29.0, 2.0, 12.0, 900.0, 2.2, 24.0, 0.4, 0.1, 0.0, 0.0,
            new Sizes(5000.0, List.of(new SizeClass(0.35, 7.0, 10.0), new SizeClass(0.45, 11.0, 16.0), new SizeClass(0.2, 17.0, 26.0)),
                0.15, 0.15, 0.45, 1.8)
        );
        public static final Channels CREEKS = new Channels(
            240.0, 120.0, 25.0, 48.0, 10.0, 2.0, 6.5, 1.0, 3.0, 200.0, 3.0, 12.0, 0.4, 0.2, 500.0, -0.1,
            new Sizes(1500.0, List.of(new SizeClass(0.45, 2.0, 3.5), new SizeClass(0.4, 3.5, 5.0), new SizeClass(0.15, 5.0, 6.5)),
                0.15, 0.0, 0.42, 1.0)
        );

        /** The same channels with other size settings. */
        public Channels withSizes(Sizes other) {
            return new Channels(
                this.spacing, this.wanderWavelength, this.wanderAmplitude, this.meanderWavelength, this.meanderAmplitude, this.minWidth,
                this.maxWidth, this.minDepth, this.maxDepth, this.widthWavelength, this.valleyFactor, this.minValleyHalfWidth,
                this.valleyRelief, this.waterRelief, this.fadeWavelength, this.fadeThreshold, other
            );
        }
    }

    /**
     * One size class of channels.
     *
     * @param share    share of channel length in this class
     * @param minWidth narrowest width of the class
     * @param maxWidth widest width of the class
     */
    public record SizeClass(double share, double minWidth, double maxWidth) {
    }

    /**
     * How big each channel is. A very slow noise picks a size factor that
     * stays nearly constant along a channel, which picks the class and the
     * width within it; a faster local variation and downstream growth go on
     * top.
     *
     * @param sizeWavelength        wavelength of the size factor noise
     * @param classes               size classes, smallest first
     * @param localWidthVariation   local width wander as a fraction of the width
     * @param downstreamGrowth      added width per block the base layer drops below its maximum
     * @param depthRatio            full depth as a share of the width (clamped to the depth range)
     * @param meanderScale          meander wavelength and amplitude of the widest class relative to the narrowest
     */
    public record Sizes(
        double sizeWavelength,
        List<SizeClass> classes,
        double localWidthVariation,
        double downstreamGrowth,
        double depthRatio,
        double meanderScale
    ) {
    }

    /**
     * Crescent ponds left outside tight river bends.
     *
     * @param cellSize        jittered-grid cell size for candidate oxbows
     * @param chance          chance that a tight bend near a candidate gets an oxbow
     * @param maxBendRadius   a bend counts as tight when its radius is below this multiple of the river width
     * @param minWidth        narrowest crescent band (the band follows the river's width)
     * @param maxWidth        widest crescent band
     * @param minDepth        shallowest center depth (depth follows the band width)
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
        public static final Oxbows DEFAULT = new Oxbows(256.0, 0.75, 3.0, 5.0, 20.0, 1, 3, 110.0);
    }

    /**
     * Kettle ponds on a jittered grid, one per cell at most.
     *
     * @param cellSize        jittered-grid cell size
     * @param occupancy       base share of cells with a pond, raised in wet hollows
     * @param classes         size classes, smallest first
     * @param riverClearance  minimum land between a pond and a river (the largest class keeps at least 32)
     * @param wobble          edge wobble as a fraction of the radius
     * @param maxElongation   longest-to-shortest axis ratio of the most elongated ponds
     * @param lobes           strength of the 2- or 3-lobed outline term, as a fraction of the radius
     * @param islandChance    chance that a pond of the largest class has a small island
     */
    public record Ponds(
        double cellSize,
        double occupancy,
        List<PondClass> classes,
        double riverClearance,
        double wobble,
        double maxElongation,
        double lobes,
        double islandChance
    ) {
        public static final Ponds DEFAULT = new Ponds(
            128.0, 0.55,
            List.of(new PondClass(0.6, 3.0, 6.0, 1, 2), new PondClass(0.3, 7.0, 12.0, 2, 4), new PondClass(0.1, 15.0, 25.0, 4, 6)),
            24.0, 0.2, 2.2, 0.12, 0.25
        );
    }

    /**
     * One size class of ponds. Radii are half the longest axis; depth grows
     * with the radius across the class.
     */
    public record PondClass(double share, double minRadius, double maxRadius, int minDepth, int maxDepth) {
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
        public static final Shores DEFAULT = new Shores(2.5, 1.5, 1.0, 0.45, 0.02, 4.0, 8.0, 2.0, 0.85);
    }

    /**
     * Drifts and stands of one species on a jittered grid: a cell holds at most
     * one, centred anywhere in it. Inside, the share of columns that get the
     * plant is {@code density} at the centre and thins towards the edge.
     *
     * @param cellSize  grid cell size; at least the largest radius
     * @param minRadius smallest drift radius
     * @param maxRadius largest drift radius
     * @param chance    share of cells with a drift (before terrain preferences)
     * @param density   share of columns planted at the centre of a drift
     */
    public record Patches(double cellSize, double minRadius, double maxRadius, double chance, double density) {
    }

    /**
     * Shrubs outside hedgerows: lone hawthorns and small groups, hazel
     * clusters, elderberries near water, blackthorn thickets and wild rose
     * tangles at the edges of tall-grass stands.
     *
     * @param hawthornCell   cell size of hawthorn groups (one to four shrubs)
     * @param hawthornChance share of cells with a hawthorn group
     * @param hazelCell      cell size of hazel clusters (three to seven shrubs)
     * @param hazelChance    share of cells with a hazel cluster, on swell sides and in dips
     * @param elderCell      cell size of elderberries (one or two)
     * @param elderChance    share of cells with elderberries, if the cell's spot is near water
     * @param elderReach     elderberries grow at most this far from water
     * @param briarChance    share of tall-grass stands with a wild rose tangle on their edge
     * @param thicketCell    cell size of blackthorn thickets (three to six joined pieces)
     * @param thicketChance  share of cells with a thicket
     */
    public record Shrubs(
        double hawthornCell,
        double hawthornChance,
        double hazelCell,
        double hazelChance,
        double elderCell,
        double elderChance,
        double elderReach,
        double briarChance,
        double thicketCell,
        double thicketChance
    ) {
        public static final Shrubs DEFAULT = new Shrubs(14.0, 0.6, 32.0, 0.8, 18.0, 0.7, 12.0, 0.85, 80.0, 0.15);
    }

    /**
     * Hedgerows: gently curving lines along old field boundaries, one per
     * jittered cell at most, single or meeting at a right angle.
     *
     * @param cellSize       cell size
     * @param chance         share of cells with a hedgerow (or a corner of two)
     * @param minLength      shortest hedgerow; shorter ones (after stopping short of water) are dropped
     * @param maxLength      longest hedgerow
     * @param waterClearance hedgerows stop at least this far from water
     */
    public record Hedgerows(double cellSize, double chance, double minLength, double maxLength, double waterClearance) {
        public static final Hedgerows DEFAULT = new Hedgerows(224.0, 0.6, 12.0, 40.0, 4.0);
    }

    /**
     * Meadow grasses, wildflowers and shrubs on open land.
     *
     * @param shortGrass           share of the remaining columns covered by ryegrass and fescue
     * @param shortGrassWavelength wavelength of the ryegrass and fescue patches
     * @param tallGrass            bluestem and switchgrass stands
     * @param foxtail              foxtail patches
     * @param clover               clover carpets (with red clover in and beside them)
     * @param flowers              wildflower drifts; {@code chance} is the share of cells with a drift in flower meadows
     * @param flowerRegionWavelength wavelength of the noise that makes some areas flower meadows
     * @param barrenFlowerChance   share of cells with a drift in the least flowery areas
     * @param sedgeReach           sedge grows this far from water
     * @param sedgeDensity         share of columns with sedge right at the water
     * @param shrubs               shrubs outside hedgerows
     * @param hedgerows            hedgerows
     */
    public record Meadow(
        double shortGrass,
        double shortGrassWavelength,
        Patches tallGrass,
        Patches foxtail,
        Patches clover,
        Patches flowers,
        double flowerRegionWavelength,
        double barrenFlowerChance,
        double sedgeReach,
        double sedgeDensity,
        Shrubs shrubs,
        Hedgerows hedgerows
    ) {
        public static final Meadow DEFAULT = new Meadow(
            0.8, 28.0,
            new Patches(44.0, 6.0, 16.0, 0.4, 0.18),
            new Patches(20.0, 2.5, 6.0, 0.9, 0.7),
            new Patches(20.0, 2.0, 5.0, 0.8, 0.85),
            new Patches(18.0, 3.0, 9.0, 0.75, 0.12),
            420.0, 0.05,
            6.0, 0.65,
            Shrubs.DEFAULT,
            Hedgerows.DEFAULT
        );
    }

    /**
     * A jittered grid of things, one per cell at most.
     *
     * @param cellSize   cell size
     * @param chance     share of cells with one (before terrain preferences)
     * @param minSpacing never two closer than this (0 = no limit beyond the grid)
     */
    public record Grid(double cellSize, double chance, double minSpacing) {
    }

    /**
     * White oak copses: a few trees whose crowns touch, young oaks around
     * the edge, sometimes a huge oak in the middle, a snag or a fallen oak.
     *
     * @param cellSize      cell size
     * @param chance        share of cells with a copse
     * @param minTrees      fewest copse oaks
     * @param maxTrees      most copse oaks
     * @param hugeChance    share of large copses (five or more) with a huge oak in the middle
     * @param snagChance    share of copses with a snag at the edge
     * @param fallenChance  share of copses with a fallen oak beside them
     */
    public record Copses(double cellSize, double chance, int minTrees, int maxTrees, double hugeChance, double snagChance, double fallenChance) {
        public static final Copses DEFAULT = new Copses(150.0, 0.85, 3, 7, 0.3, 0.15, 0.2);
    }

    /**
     * Trees on open land.
     *
     * @param fieldOaks           lone big and huge field oaks
     * @param burOaks             bur oaks on drier slopes and crests
     * @param loneYoungOaks       young oaks beside shrubs
     * @param snags               dead oaks in open grassland
     * @param copses              white oak copses
     * @param burOakPairChance    share of bur oaks with a second one beside them
     * @param hedgerowYoungShare  share of a hedgerow's free columns that get a young oak
     * @param waterClearance      trees keep at least this far from water
     * @param largeWaterClearance big and huge trees keep at least this far from water
     * @param maxTrunkSlope       steepest ground (rise per block) under a trunk
     */
    public record Trees(
        Grid fieldOaks,
        Grid burOaks,
        Grid loneYoungOaks,
        Grid snags,
        Copses copses,
        double burOakPairChance,
        double hedgerowYoungShare,
        double waterClearance,
        double largeWaterClearance,
        double maxTrunkSlope
    ) {
        public static final Trees DEFAULT = new Trees(
            new Grid(220.0, 0.8, 60.0), new Grid(120.0, 0.75, 24.0), new Grid(56.0, 0.5, 0.0), new Grid(320.0, 0.45, 0.0),
            Copses.DEFAULT, 0.35, 0.5, 6.0, 10.0, 0.5
        );
    }

    /**
     * Glacial erratics: lone boulders, sometimes small groups.
     *
     * @param cellSize       cell size (one erratic or group per cell at most)
     * @param chance         share of cells with one
     * @param groupChance    share that are a group of two to four
     * @param smallShare     share of small erratics
     * @param mediumShare    share of medium erratics (the rest are large)
     * @param patchChance    share of erratics with a rock patch around them
     * @param waterClearance erratics keep at least this far from water
     * @param scatterCellSize cell size of the scattered stones (tiny and small, one per cell at most)
     * @param scatterChance   share of cells with a scattered stone
     * @param scatterTinyShare share of scattered stones that are tiny (the rest are small)
     */
    public record Erratics(double cellSize, double chance, double groupChance, double smallShare, double mediumShare, double patchChance,
                           double waterClearance, double scatterCellSize, double scatterChance, double scatterTinyShare) {
        public static final Erratics DEFAULT = new Erratics(120.0, 0.85, 0.35, 0.55, 0.32, 0.5, 6.0, 40.0, 0.55, 0.7);
    }

    /**
     * Patches of rock showing through the grass, flush with the surface.
     *
     * @param cellSize       cell size of stand-alone patches
     * @param chance         share of cells with a stand-alone patch (raised on crests and steeper ground)
     * @param minRadius      smallest patch radius
     * @param maxRadius      largest patch radius
     * @param waterClearance patches keep at least this far from water
     * @param mossCellSize   cell size of moss patches (moss and mossy cobblestone, sparse grass around)
     * @param mossChance     share of cells with a moss patch
     * @param mossMinRadius  smallest moss patch radius
     * @param mossMaxRadius  largest moss patch radius (most are small: the radius is skewed toward the smallest)
     */
    public record RockPatches(double cellSize, double chance, double minRadius, double maxRadius, double waterClearance,
                              double mossCellSize, double mossChance, double mossMinRadius, double mossMaxRadius) {
        public static final RockPatches DEFAULT = new RockPatches(110.0, 0.7, 1.5, 5.0, 4.0, 72.0, 0.6, 1.5, 10.0);
    }

    /**
     * Animal trails: narrow worn paths that wind toward water.
     *
     * @param cellSize   cell size (one trail per cell at most)
     * @param chance     share of cells with a trail
     * @param minLength  shortest trail
     * @param maxLength  longest trail
     * @param forkChance share of trails with a fork
     * @param maxSlope   steepest rise per block a trail prefers
     */
    public record Trails(double cellSize, double chance, double minLength, double maxLength, double forkChance, double maxSlope) {
        public static final Trails DEFAULT = new Trails(260.0, 0.85, 60.0, 300.0, 0.3, 0.25);
    }

    /**
     * The forest floor under the trees, and mushrooms in the open.
     *
     * @param litterCover       share of a mature crown's footprint under leaf litter
     * @param twigShare         share of a crown's footprint with fallen twigs
     * @param acornShare        share of a mature crown's footprint with fallen acorns
     * @param honeyFungusChance share of mature and fallen trees with honey fungus by the trunk
     * @param bracketChance     share of snags and fallen oaks with bracket fungus
     * @param hugeBracketChance share of living huge oaks with bracket fungus on the trunk
     * @param fieldMushrooms    loose groups of field mushrooms in open grass
     * @param fairyRings        field mushroom fairy rings on open flat grass
     * @param puffballs         puffballs, alone or in pairs
     * @param inkCaps           candidate shaggy ink cap clusters (only those on trail edges, beside hedgerows or near water stay)
     */
    public record ForestFloor(
        double litterCover,
        double twigShare,
        double acornShare,
        double honeyFungusChance,
        double bracketChance,
        double hugeBracketChance,
        Grid fieldMushrooms,
        Grid fairyRings,
        Grid puffballs,
        Grid inkCaps
    ) {
        public static final ForestFloor DEFAULT = new ForestFloor(
            0.5, 0.06, 0.045, 0.33, 0.67, 0.1,
            new Grid(90.0, 0.8, 0.0), new Grid(800.0, 0.6, 0.0), new Grid(60.0, 0.8, 0.0), new Grid(24.0, 0.6, 0.0)
        );
    }

    /** Trees, erratics, rock patches, trails and the forest floor. */
    public record Features(Trees trees, Erratics erratics, RockPatches rockPatches, Trails trails, ForestFloor forestFloor) {
        public static final Features DEFAULT = new Features(Trees.DEFAULT, Erratics.DEFAULT, RockPatches.DEFAULT, Trails.DEFAULT, ForestFloor.DEFAULT);
    }

    public static final TerrainSettings DEFAULT = new TerrainSettings(
        63,
        -64,
        384,
        0,
        Base.DEFAULT,
        Swells.DEFAULT,
        Hollows.DEFAULT,
        Channels.RIVERS,
        Channels.CREEKS,
        Oxbows.DEFAULT,
        Ponds.DEFAULT,
        Shores.DEFAULT,
        Meadow.DEFAULT,
        Features.DEFAULT,
        CaveSettings.DEFAULT
    );
}
