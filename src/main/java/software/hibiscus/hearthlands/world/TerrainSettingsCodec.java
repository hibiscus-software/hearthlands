/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.world;

import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import software.hibiscus.hearthlands.terrain.CaveSettings;
import software.hibiscus.hearthlands.terrain.TerrainSettings;

/**
 * Codecs for {@link TerrainSettings}, so every tuning value can be set from the
 * dimension JSON. Every field is optional and defaults to
 * {@link TerrainSettings#DEFAULT}.
 */
public final class TerrainSettingsCodec {
    private TerrainSettingsCodec() {
    }

    /**
     * Optional when reading, but always written. Plain {@code optionalFieldOf}
     * leaves out default values when saving, so a world would silently change
     * if a default changed in a later version.
     */
    private static <T> MapCodec<T> field(Codec<T> codec, String name, T fallback) {
        return codec.optionalFieldOf(name).xmap(value -> value.orElse(fallback), Optional::of);
    }

    private static MapCodec<Double> number(String name, double fallback) {
        return field(Codec.DOUBLE, name, fallback);
    }

    private static MapCodec<Integer> integer(String name, int fallback) {
        return field(Codec.INT, name, fallback);
    }

    public static final Codec<TerrainSettings.Base> BASE = RecordCodecBuilder.create(i -> {
        TerrainSettings.Base d = TerrainSettings.Base.DEFAULT;
        return i.group(
            number("min_height", d.minHeight()).forGetter(TerrainSettings.Base::minHeight),
            number("max_height", d.maxHeight()).forGetter(TerrainSettings.Base::maxHeight),
            number("wavelength", d.wavelength()).forGetter(TerrainSettings.Base::wavelength)
        ).apply(i, TerrainSettings.Base::new);
    });

    public static final Codec<TerrainSettings.Swells> SWELLS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Swells d = TerrainSettings.Swells.DEFAULT;
        return i.group(
            number("min_amplitude", d.minAmplitude()).forGetter(TerrainSettings.Swells::minAmplitude),
            number("max_amplitude", d.maxAmplitude()).forGetter(TerrainSettings.Swells::maxAmplitude),
            number("wavelength", d.wavelength()).forGetter(TerrainSettings.Swells::wavelength),
            number("warp", d.warp()).forGetter(TerrainSettings.Swells::warp),
            number("amplitude_wavelength", d.amplitudeWavelength()).forGetter(TerrainSettings.Swells::amplitudeWavelength),
            integer("octaves", d.octaves()).forGetter(TerrainSettings.Swells::octaves),
            number("lacunarity", d.lacunarity()).forGetter(TerrainSettings.Swells::lacunarity),
            number("gain", d.gain()).forGetter(TerrainSettings.Swells::gain)
        ).apply(i, TerrainSettings.Swells::new);
    });

    public static final Codec<TerrainSettings.Hollows> HOLLOWS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Hollows d = TerrainSettings.Hollows.DEFAULT;
        return i.group(
            number("wavelength", d.wavelength()).forGetter(TerrainSettings.Hollows::wavelength),
            number("threshold", d.threshold()).forGetter(TerrainSettings.Hollows::threshold)
        ).apply(i, TerrainSettings.Hollows::new);
    });

    private static final Codec<TerrainSettings.SizeClass> SIZE_CLASS = RecordCodecBuilder.create(i -> i.group(
        Codec.DOUBLE.fieldOf("share").forGetter(TerrainSettings.SizeClass::share),
        Codec.DOUBLE.fieldOf("min_width").forGetter(TerrainSettings.SizeClass::minWidth),
        Codec.DOUBLE.fieldOf("max_width").forGetter(TerrainSettings.SizeClass::maxWidth)
    ).apply(i, TerrainSettings.SizeClass::new));

    private static MapCodec<TerrainSettings.Sizes> sizes(TerrainSettings.Sizes d) {
        return RecordCodecBuilder.mapCodec(i -> i.group(
            number("size_wavelength", d.sizeWavelength()).forGetter(TerrainSettings.Sizes::sizeWavelength),
            field(SIZE_CLASS.listOf(), "size_classes", d.classes()).forGetter(TerrainSettings.Sizes::classes),
            number("local_width_variation", d.localWidthVariation()).forGetter(TerrainSettings.Sizes::localWidthVariation),
            number("downstream_growth", d.downstreamGrowth()).forGetter(TerrainSettings.Sizes::downstreamGrowth),
            number("depth_ratio", d.depthRatio()).forGetter(TerrainSettings.Sizes::depthRatio),
            number("meander_size_scale", d.meanderScale()).forGetter(TerrainSettings.Sizes::meanderScale)
        ).apply(i, TerrainSettings.Sizes::new));
    }

    /** Channels have more fields than one codec group takes: the size fields are a second group in the same object. */
    private static Codec<TerrainSettings.Channels> channels(TerrainSettings.Channels d) {
        MapCodec<TerrainSettings.Channels> core = channelCore(d);
        MapCodec<TerrainSettings.Sizes> sizes = sizes(d.sizes());
        return RecordCodecBuilder.create(i -> i.group(
            core.forGetter(c -> c),
            sizes.forGetter(TerrainSettings.Channels::sizes)
        ).apply(i, TerrainSettings.Channels::withSizes));
    }

    private static MapCodec<TerrainSettings.Channels> channelCore(TerrainSettings.Channels d) {
        return RecordCodecBuilder.mapCodec(i -> i.group(
            number("spacing", d.spacing()).forGetter(TerrainSettings.Channels::spacing),
            number("wander_wavelength", d.wanderWavelength()).forGetter(TerrainSettings.Channels::wanderWavelength),
            number("wander_amplitude", d.wanderAmplitude()).forGetter(TerrainSettings.Channels::wanderAmplitude),
            number("meander_wavelength", d.meanderWavelength()).forGetter(TerrainSettings.Channels::meanderWavelength),
            number("meander_amplitude", d.meanderAmplitude()).forGetter(TerrainSettings.Channels::meanderAmplitude),
            number("min_width", d.minWidth()).forGetter(TerrainSettings.Channels::minWidth),
            number("max_width", d.maxWidth()).forGetter(TerrainSettings.Channels::maxWidth),
            number("min_depth", d.minDepth()).forGetter(TerrainSettings.Channels::minDepth),
            number("max_depth", d.maxDepth()).forGetter(TerrainSettings.Channels::maxDepth),
            number("width_wavelength", d.widthWavelength()).forGetter(TerrainSettings.Channels::widthWavelength),
            number("valley_factor", d.valleyFactor()).forGetter(TerrainSettings.Channels::valleyFactor),
            number("min_valley_half_width", d.minValleyHalfWidth()).forGetter(TerrainSettings.Channels::minValleyHalfWidth),
            number("valley_relief", d.valleyRelief()).forGetter(TerrainSettings.Channels::valleyRelief),
            number("water_relief", d.waterRelief()).forGetter(TerrainSettings.Channels::waterRelief),
            number("fade_wavelength", d.fadeWavelength()).forGetter(TerrainSettings.Channels::fadeWavelength),
            number("fade_threshold", d.fadeThreshold()).forGetter(TerrainSettings.Channels::fadeThreshold)
        ).apply(i, (a, b, c, e, f, g, h, j, k, l, m, n, o, p, q, r) -> new TerrainSettings.Channels(
            a, b, c, e, f, g, h, j, k, l, m, n, o, p, q, r, d.sizes()
        )));
    }

    public static final Codec<TerrainSettings.Channels> RIVERS = channels(TerrainSettings.Channels.RIVERS);
    public static final Codec<TerrainSettings.Channels> CREEKS = channels(TerrainSettings.Channels.CREEKS);

    public static final Codec<TerrainSettings.Oxbows> OXBOWS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Oxbows d = TerrainSettings.Oxbows.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Oxbows::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Oxbows::chance),
            number("max_bend_radius", d.maxBendRadius()).forGetter(TerrainSettings.Oxbows::maxBendRadius),
            number("min_width", d.minWidth()).forGetter(TerrainSettings.Oxbows::minWidth),
            number("max_width", d.maxWidth()).forGetter(TerrainSettings.Oxbows::maxWidth),
            integer("min_depth", d.minDepth()).forGetter(TerrainSettings.Oxbows::minDepth),
            integer("max_depth", d.maxDepth()).forGetter(TerrainSettings.Oxbows::maxDepth),
            number("arc_degrees", d.arcDegrees()).forGetter(TerrainSettings.Oxbows::arcDegrees)
        ).apply(i, TerrainSettings.Oxbows::new);
    });

    private static final Codec<TerrainSettings.PondClass> POND_CLASS = RecordCodecBuilder.create(i -> i.group(
        Codec.DOUBLE.fieldOf("share").forGetter(TerrainSettings.PondClass::share),
        Codec.DOUBLE.fieldOf("min_radius").forGetter(TerrainSettings.PondClass::minRadius),
        Codec.DOUBLE.fieldOf("max_radius").forGetter(TerrainSettings.PondClass::maxRadius),
        Codec.INT.fieldOf("min_depth").forGetter(TerrainSettings.PondClass::minDepth),
        Codec.INT.fieldOf("max_depth").forGetter(TerrainSettings.PondClass::maxDepth)
    ).apply(i, TerrainSettings.PondClass::new));

    public static final Codec<TerrainSettings.Ponds> PONDS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Ponds d = TerrainSettings.Ponds.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Ponds::cellSize),
            number("occupancy", d.occupancy()).forGetter(TerrainSettings.Ponds::occupancy),
            field(POND_CLASS.listOf(), "classes", d.classes()).forGetter(TerrainSettings.Ponds::classes),
            number("river_clearance", d.riverClearance()).forGetter(TerrainSettings.Ponds::riverClearance),
            number("wobble", d.wobble()).forGetter(TerrainSettings.Ponds::wobble),
            number("max_elongation", d.maxElongation()).forGetter(TerrainSettings.Ponds::maxElongation),
            number("lobes", d.lobes()).forGetter(TerrainSettings.Ponds::lobes),
            number("island_chance", d.islandChance()).forGetter(TerrainSettings.Ponds::islandChance)
        ).apply(i, TerrainSettings.Ponds::new);
    });

    public static final Codec<TerrainSettings.Shores> SHORES = RecordCodecBuilder.create(i -> {
        TerrainSettings.Shores d = TerrainSettings.Shores.DEFAULT;
        return i.group(
            number("river_flat", d.riverFlat()).forGetter(TerrainSettings.Shores::riverFlat),
            number("creek_flat", d.creekFlat()).forGetter(TerrainSettings.Shores::creekFlat),
            number("pond_flat", d.pondFlat()).forGetter(TerrainSettings.Shores::pondFlat),
            number("slope", d.slope()).forGetter(TerrainSettings.Shores::slope),
            number("steepening", d.steepening()).forGetter(TerrainSettings.Shores::steepening),
            number("depth_ramp", d.depthRamp()).forGetter(TerrainSettings.Shores::depthRamp),
            number("point_bar_width", d.pointBarWidth()).forGetter(TerrainSettings.Shores::pointBarWidth),
            number("cut_bank_height", d.cutBankHeight()).forGetter(TerrainSettings.Shores::cutBankHeight),
            number("cut_bank_threshold", d.cutBankThreshold()).forGetter(TerrainSettings.Shores::cutBankThreshold)
        ).apply(i, TerrainSettings.Shores::new);
    });

    private static Codec<TerrainSettings.Patches> patches(TerrainSettings.Patches d) {
        return RecordCodecBuilder.create(i -> i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Patches::cellSize),
            number("min_radius", d.minRadius()).forGetter(TerrainSettings.Patches::minRadius),
            number("max_radius", d.maxRadius()).forGetter(TerrainSettings.Patches::maxRadius),
            number("chance", d.chance()).forGetter(TerrainSettings.Patches::chance),
            number("density", d.density()).forGetter(TerrainSettings.Patches::density)
        ).apply(i, TerrainSettings.Patches::new));
    }

    public static final Codec<TerrainSettings.Shrubs> SHRUBS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Shrubs d = TerrainSettings.Shrubs.DEFAULT;
        return i.group(
            number("hawthorn_cell", d.hawthornCell()).forGetter(TerrainSettings.Shrubs::hawthornCell),
            number("hawthorn_chance", d.hawthornChance()).forGetter(TerrainSettings.Shrubs::hawthornChance),
            number("hazel_cell", d.hazelCell()).forGetter(TerrainSettings.Shrubs::hazelCell),
            number("hazel_chance", d.hazelChance()).forGetter(TerrainSettings.Shrubs::hazelChance),
            number("elder_cell", d.elderCell()).forGetter(TerrainSettings.Shrubs::elderCell),
            number("elder_chance", d.elderChance()).forGetter(TerrainSettings.Shrubs::elderChance),
            number("elder_reach", d.elderReach()).forGetter(TerrainSettings.Shrubs::elderReach),
            number("briar_chance", d.briarChance()).forGetter(TerrainSettings.Shrubs::briarChance),
            number("thicket_cell", d.thicketCell()).forGetter(TerrainSettings.Shrubs::thicketCell),
            number("thicket_chance", d.thicketChance()).forGetter(TerrainSettings.Shrubs::thicketChance)
        ).apply(i, TerrainSettings.Shrubs::new);
    });

    public static final Codec<TerrainSettings.Hedgerows> HEDGEROWS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Hedgerows d = TerrainSettings.Hedgerows.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Hedgerows::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Hedgerows::chance),
            number("min_length", d.minLength()).forGetter(TerrainSettings.Hedgerows::minLength),
            number("max_length", d.maxLength()).forGetter(TerrainSettings.Hedgerows::maxLength),
            number("water_clearance", d.waterClearance()).forGetter(TerrainSettings.Hedgerows::waterClearance)
        ).apply(i, TerrainSettings.Hedgerows::new);
    });

    public static final Codec<TerrainSettings.Meadow> MEADOW = RecordCodecBuilder.create(i -> {
        TerrainSettings.Meadow d = TerrainSettings.Meadow.DEFAULT;
        return i.group(
            number("short_grass", d.shortGrass()).forGetter(TerrainSettings.Meadow::shortGrass),
            number("short_grass_wavelength", d.shortGrassWavelength()).forGetter(TerrainSettings.Meadow::shortGrassWavelength),
            field(patches(d.tallGrass()), "tall_grass", d.tallGrass()).forGetter(TerrainSettings.Meadow::tallGrass),
            field(patches(d.foxtail()), "foxtail", d.foxtail()).forGetter(TerrainSettings.Meadow::foxtail),
            field(patches(d.clover()), "clover", d.clover()).forGetter(TerrainSettings.Meadow::clover),
            field(patches(d.flowers()), "flowers", d.flowers()).forGetter(TerrainSettings.Meadow::flowers),
            number("flower_region_wavelength", d.flowerRegionWavelength()).forGetter(TerrainSettings.Meadow::flowerRegionWavelength),
            number("barren_flower_chance", d.barrenFlowerChance()).forGetter(TerrainSettings.Meadow::barrenFlowerChance),
            number("sedge_reach", d.sedgeReach()).forGetter(TerrainSettings.Meadow::sedgeReach),
            number("sedge_density", d.sedgeDensity()).forGetter(TerrainSettings.Meadow::sedgeDensity),
            field(SHRUBS, "shrubs", d.shrubs()).forGetter(TerrainSettings.Meadow::shrubs),
            field(HEDGEROWS, "hedgerows", d.hedgerows()).forGetter(TerrainSettings.Meadow::hedgerows)
        ).apply(i, TerrainSettings.Meadow::new);
    });

    private static Codec<TerrainSettings.Grid> grid(TerrainSettings.Grid d) {
        return RecordCodecBuilder.create(i -> i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Grid::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Grid::chance),
            number("min_spacing", d.minSpacing()).forGetter(TerrainSettings.Grid::minSpacing)
        ).apply(i, TerrainSettings.Grid::new));
    }

    public static final Codec<TerrainSettings.Copses> COPSES = RecordCodecBuilder.create(i -> {
        TerrainSettings.Copses d = TerrainSettings.Copses.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Copses::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Copses::chance),
            integer("min_trees", d.minTrees()).forGetter(TerrainSettings.Copses::minTrees),
            integer("max_trees", d.maxTrees()).forGetter(TerrainSettings.Copses::maxTrees),
            number("huge_chance", d.hugeChance()).forGetter(TerrainSettings.Copses::hugeChance),
            number("snag_chance", d.snagChance()).forGetter(TerrainSettings.Copses::snagChance),
            number("fallen_chance", d.fallenChance()).forGetter(TerrainSettings.Copses::fallenChance)
        ).apply(i, TerrainSettings.Copses::new);
    });

    public static final Codec<TerrainSettings.Trees> TREES = RecordCodecBuilder.create(i -> {
        TerrainSettings.Trees d = TerrainSettings.Trees.DEFAULT;
        return i.group(
            field(grid(d.fieldOaks()), "field_oaks", d.fieldOaks()).forGetter(TerrainSettings.Trees::fieldOaks),
            field(grid(d.burOaks()), "bur_oaks", d.burOaks()).forGetter(TerrainSettings.Trees::burOaks),
            field(grid(d.loneYoungOaks()), "lone_young_oaks", d.loneYoungOaks()).forGetter(TerrainSettings.Trees::loneYoungOaks),
            field(grid(d.snags()), "snags", d.snags()).forGetter(TerrainSettings.Trees::snags),
            field(COPSES, "copses", d.copses()).forGetter(TerrainSettings.Trees::copses),
            number("bur_oak_pair_chance", d.burOakPairChance()).forGetter(TerrainSettings.Trees::burOakPairChance),
            number("hedgerow_young_share", d.hedgerowYoungShare()).forGetter(TerrainSettings.Trees::hedgerowYoungShare),
            number("water_clearance", d.waterClearance()).forGetter(TerrainSettings.Trees::waterClearance),
            number("large_water_clearance", d.largeWaterClearance()).forGetter(TerrainSettings.Trees::largeWaterClearance),
            number("max_trunk_slope", d.maxTrunkSlope()).forGetter(TerrainSettings.Trees::maxTrunkSlope)
        ).apply(i, TerrainSettings.Trees::new);
    });

    public static final Codec<TerrainSettings.Erratics> ERRATICS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Erratics d = TerrainSettings.Erratics.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Erratics::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Erratics::chance),
            number("group_chance", d.groupChance()).forGetter(TerrainSettings.Erratics::groupChance),
            number("small_share", d.smallShare()).forGetter(TerrainSettings.Erratics::smallShare),
            number("medium_share", d.mediumShare()).forGetter(TerrainSettings.Erratics::mediumShare),
            number("patch_chance", d.patchChance()).forGetter(TerrainSettings.Erratics::patchChance),
            number("water_clearance", d.waterClearance()).forGetter(TerrainSettings.Erratics::waterClearance),
            number("scatter_cell_size", d.scatterCellSize()).forGetter(TerrainSettings.Erratics::scatterCellSize),
            number("scatter_chance", d.scatterChance()).forGetter(TerrainSettings.Erratics::scatterChance),
            number("scatter_tiny_share", d.scatterTinyShare()).forGetter(TerrainSettings.Erratics::scatterTinyShare)
        ).apply(i, TerrainSettings.Erratics::new);
    });

    public static final Codec<TerrainSettings.RockPatches> ROCK_PATCHES = RecordCodecBuilder.create(i -> {
        TerrainSettings.RockPatches d = TerrainSettings.RockPatches.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.RockPatches::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.RockPatches::chance),
            number("min_radius", d.minRadius()).forGetter(TerrainSettings.RockPatches::minRadius),
            number("max_radius", d.maxRadius()).forGetter(TerrainSettings.RockPatches::maxRadius),
            number("water_clearance", d.waterClearance()).forGetter(TerrainSettings.RockPatches::waterClearance),
            number("moss_cell_size", d.mossCellSize()).forGetter(TerrainSettings.RockPatches::mossCellSize),
            number("moss_chance", d.mossChance()).forGetter(TerrainSettings.RockPatches::mossChance),
            number("moss_min_radius", d.mossMinRadius()).forGetter(TerrainSettings.RockPatches::mossMinRadius),
            number("moss_max_radius", d.mossMaxRadius()).forGetter(TerrainSettings.RockPatches::mossMaxRadius)
        ).apply(i, TerrainSettings.RockPatches::new);
    });

    public static final Codec<TerrainSettings.ForestFloor> FOREST_FLOOR = RecordCodecBuilder.create(i -> {
        TerrainSettings.ForestFloor d = TerrainSettings.ForestFloor.DEFAULT;
        return i.group(
            number("litter_cover", d.litterCover()).forGetter(TerrainSettings.ForestFloor::litterCover),
            number("twig_share", d.twigShare()).forGetter(TerrainSettings.ForestFloor::twigShare),
            number("acorn_share", d.acornShare()).forGetter(TerrainSettings.ForestFloor::acornShare),
            number("honey_fungus_chance", d.honeyFungusChance()).forGetter(TerrainSettings.ForestFloor::honeyFungusChance),
            number("bracket_chance", d.bracketChance()).forGetter(TerrainSettings.ForestFloor::bracketChance),
            number("huge_bracket_chance", d.hugeBracketChance()).forGetter(TerrainSettings.ForestFloor::hugeBracketChance),
            field(grid(d.fieldMushrooms()), "field_mushrooms", d.fieldMushrooms()).forGetter(TerrainSettings.ForestFloor::fieldMushrooms),
            field(grid(d.fairyRings()), "fairy_rings", d.fairyRings()).forGetter(TerrainSettings.ForestFloor::fairyRings),
            field(grid(d.puffballs()), "puffballs", d.puffballs()).forGetter(TerrainSettings.ForestFloor::puffballs),
            field(grid(d.inkCaps()), "ink_caps", d.inkCaps()).forGetter(TerrainSettings.ForestFloor::inkCaps)
        ).apply(i, TerrainSettings.ForestFloor::new);
    });

    public static final Codec<TerrainSettings.Trails> TRAILS = RecordCodecBuilder.create(i -> {
        TerrainSettings.Trails d = TerrainSettings.Trails.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(TerrainSettings.Trails::cellSize),
            number("chance", d.chance()).forGetter(TerrainSettings.Trails::chance),
            number("min_length", d.minLength()).forGetter(TerrainSettings.Trails::minLength),
            number("max_length", d.maxLength()).forGetter(TerrainSettings.Trails::maxLength),
            number("fork_chance", d.forkChance()).forGetter(TerrainSettings.Trails::forkChance),
            number("max_slope", d.maxSlope()).forGetter(TerrainSettings.Trails::maxSlope)
        ).apply(i, TerrainSettings.Trails::new);
    });

    public static final Codec<TerrainSettings.Features> FEATURES = RecordCodecBuilder.create(i -> {
        TerrainSettings.Features d = TerrainSettings.Features.DEFAULT;
        return i.group(
            field(TREES, "trees", d.trees()).forGetter(TerrainSettings.Features::trees),
            field(ERRATICS, "erratics", d.erratics()).forGetter(TerrainSettings.Features::erratics),
            field(ROCK_PATCHES, "rock_patches", d.rockPatches()).forGetter(TerrainSettings.Features::rockPatches),
            field(TRAILS, "trails", d.trails()).forGetter(TerrainSettings.Features::trails),
            field(FOREST_FLOOR, "forest_floor", d.forestFloor()).forGetter(TerrainSettings.Features::forestFloor)
        ).apply(i, TerrainSettings.Features::new);
    });

    private static final Codec<CaveSettings.Level> CAVE_LEVEL = RecordCodecBuilder.create(i -> {
        CaveSettings.Level d = CaveSettings.Level.MIDDLE;
        return i.group(
            number("floor_y", d.floorY()).forGetter(CaveSettings.Level::floorY),
            number("floor_variation", d.floorVariation()).forGetter(CaveSettings.Level::floorVariation),
            number("floor_wavelength", d.floorWavelength()).forGetter(CaveSettings.Level::floorWavelength),
            number("cell_size", d.cellSize()).forGetter(CaveSettings.Level::cellSize),
            number("cavern_share", d.cavernShare()).forGetter(CaveSettings.Level::cavernShare),
            number("junction_share", d.junctionShare()).forGetter(CaveSettings.Level::junctionShare),
            number("min_cavern_radius", d.minCavernRadius()).forGetter(CaveSettings.Level::minCavernRadius),
            number("max_cavern_radius", d.maxCavernRadius()).forGetter(CaveSettings.Level::maxCavernRadius),
            number("min_cavern_height", d.minCavernHeight()).forGetter(CaveSettings.Level::minCavernHeight),
            number("max_cavern_height", d.maxCavernHeight()).forGetter(CaveSettings.Level::maxCavernHeight),
            number("min_tunnel_width", d.minTunnelWidth()).forGetter(CaveSettings.Level::minTunnelWidth),
            number("max_tunnel_width", d.maxTunnelWidth()).forGetter(CaveSettings.Level::maxTunnelWidth),
            number("min_tunnel_height", d.minTunnelHeight()).forGetter(CaveSettings.Level::minTunnelHeight),
            number("max_tunnel_height", d.maxTunnelHeight()).forGetter(CaveSettings.Level::maxTunnelHeight),
            number("pool_chance", d.poolChance()).forGetter(CaveSettings.Level::poolChance)
        ).apply(i, CaveSettings.Level::new);
    });

    public static final Codec<CaveSettings.Huge> HUGE_CAVERNS = RecordCodecBuilder.create(i -> {
        CaveSettings.Huge d = CaveSettings.Huge.DEFAULT;
        return i.group(
            number("chance", d.chance()).forGetter(CaveSettings.Huge::chance),
            number("radius", d.radius()).forGetter(CaveSettings.Huge::radius),
            number("height", d.height()).forGetter(CaveSettings.Huge::height)
        ).apply(i, CaveSettings.Huge::new);
    });

    public static final Codec<CaveSettings.Entrances> CAVE_ENTRANCES = RecordCodecBuilder.create(i -> {
        CaveSettings.Entrances d = CaveSettings.Entrances.DEFAULT;
        return i.group(
            number("cell_size", d.cellSize()).forGetter(CaveSettings.Entrances::cellSize),
            number("chance", d.chance()).forGetter(CaveSettings.Entrances::chance),
            number("sinkhole_share", d.sinkholeShare()).forGetter(CaveSettings.Entrances::sinkholeShare),
            number("hillside_share", d.hillsideShare()).forGetter(CaveSettings.Entrances::hillsideShare),
            number("water_clearance", d.waterClearance()).forGetter(CaveSettings.Entrances::waterClearance),
            number("min_rim", d.minRim()).forGetter(CaveSettings.Entrances::minRim),
            number("max_rim", d.maxRim()).forGetter(CaveSettings.Entrances::maxRim),
            number("walk_in", d.walkIn()).forGetter(CaveSettings.Entrances::walkIn)
        ).apply(i, CaveSettings.Entrances::new);
    });

    public static final Codec<CaveSettings> CAVES = RecordCodecBuilder.create(i -> {
        CaveSettings d = CaveSettings.DEFAULT;
        return i.group(
            field(Codec.BOOL, "enabled", d.enabled()).forGetter(CaveSettings::enabled),
            field(CAVE_LEVEL.listOf(), "levels", d.levels()).forGetter(CaveSettings::levels),
            number("max_edge_cells", d.maxEdgeCells()).forGetter(CaveSettings::maxEdgeCells),
            number("dead_end_chance", d.deadEndChance()).forGetter(CaveSettings::deadEndChance),
            number("ramp_chance", d.rampChance()).forGetter(CaveSettings::rampChance),
            number("shaft_chance", d.shaftChance()).forGetter(CaveSettings::shaftChance),
            field(HUGE_CAVERNS, "huge", d.huge()).forGetter(CaveSettings::huge),
            number("pillar_chance", d.pillarChance()).forGetter(CaveSettings::pillarChance),
            number("keyhole_chance", d.keyholeChance()).forGetter(CaveSettings::keyholeChance),
            number("canyon_chance", d.canyonChance()).forGetter(CaveSettings::canyonChance),
            integer("roof_thickness", d.roofThickness()).forGetter(CaveSettings::roofThickness),
            integer("bed_seal", d.bedSeal()).forGetter(CaveSettings::bedSeal),
            integer("lava_level", d.lavaLevel()).forGetter(CaveSettings::lavaLevel),
            field(CAVE_ENTRANCES, "entrances", d.entrances()).forGetter(CaveSettings::entrances),
            field(Codec.BOOL, "ore_veins", d.oreVeins()).forGetter(CaveSettings::oreVeins)
        ).apply(i, CaveSettings::new);
    });

    public static final Codec<TerrainSettings> CODEC = RecordCodecBuilder.create(i -> {
        TerrainSettings d = TerrainSettings.DEFAULT;
        return i.group(
            integer("sea_level", d.seaLevel()).forGetter(TerrainSettings::seaLevel),
            integer("min_y", d.minY()).forGetter(TerrainSettings::minY),
            integer("height", d.height()).forGetter(TerrainSettings::height),
            integer("deepslate_level", d.deepslateLevel()).forGetter(TerrainSettings::deepslateLevel),
            field(BASE, "base", d.base()).forGetter(TerrainSettings::base),
            field(SWELLS, "swells", d.swells()).forGetter(TerrainSettings::swells),
            field(HOLLOWS, "hollows", d.hollows()).forGetter(TerrainSettings::hollows),
            field(RIVERS, "rivers", d.rivers()).forGetter(TerrainSettings::rivers),
            field(CREEKS, "creeks", d.creeks()).forGetter(TerrainSettings::creeks),
            field(OXBOWS, "oxbows", d.oxbows()).forGetter(TerrainSettings::oxbows),
            field(PONDS, "ponds", d.ponds()).forGetter(TerrainSettings::ponds),
            field(SHORES, "shores", d.shores()).forGetter(TerrainSettings::shores),
            field(MEADOW, "meadow", d.meadow()).forGetter(TerrainSettings::meadow),
            field(FEATURES, "features", d.features()).forGetter(TerrainSettings::features),
            field(CAVES, "caves", d.caves()).forGetter(TerrainSettings::caves)
        ).apply(i, TerrainSettings::new);
    });
}
