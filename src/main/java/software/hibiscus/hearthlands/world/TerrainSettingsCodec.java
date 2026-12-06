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
            field(SHORES, "shores", d.shores()).forGetter(TerrainSettings::shores)
        ).apply(i, TerrainSettings::new);
    });
}
