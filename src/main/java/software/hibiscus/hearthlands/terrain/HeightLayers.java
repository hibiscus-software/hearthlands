/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * The layers of the open-land heightfield: a very smooth base and rolling
 * swells on top of it. Both are low-frequency simplex noise, so the land is
 * smooth before anything else touches it. Each layer has its own
 * seed-derived noise so they can be tuned independently.
 */
final class HeightLayers {
    /**
     * Swell noise is scaled by this before use. Two summed octaves rarely
     * reach their full range, so this lets hills use more of the amplitude.
     * There is no clamp: a rare peak may overshoot a little, but no crest
     * or trough is ever cut flat.
     */
    private static final double SWELL_CONTRAST = 1.25;
    /** Steepness of the smooth remap of the base noise. */
    private static final double BASE_CONTRAST = 1.2;
    /** Domain warp wavelength as a multiple of the swell wavelength. */
    private static final double WARP_SCALE = 2.0;

    private final TerrainSettings settings;
    private final SimplexNoise base1;
    private final SimplexNoise base2;
    private final SimplexNoise[] swellOctaves;
    private final SimplexNoise swellWarpX;
    private final SimplexNoise swellWarpZ;
    private final SimplexNoise swellAmplitude;
    private final SimplexNoise hollow;

    HeightLayers(long seed, TerrainSettings settings) {
        this.settings = settings;
        this.base1 = new SimplexNoise(Hashing.derive(seed, "base/1"));
        this.base2 = new SimplexNoise(Hashing.derive(seed, "base/2"));
        this.swellOctaves = new SimplexNoise[Math.max(1, settings.swells().octaves())];
        for (int i = 0; i < this.swellOctaves.length; i++) {
            this.swellOctaves[i] = new SimplexNoise(Hashing.derive(seed, "swells/" + (i + 1)));
        }
        this.swellWarpX = new SimplexNoise(Hashing.derive(seed, "swells/warp_x"));
        this.swellWarpZ = new SimplexNoise(Hashing.derive(seed, "swells/warp_z"));
        this.swellAmplitude = new SimplexNoise(Hashing.derive(seed, "swells/amplitude"));
        this.hollow = new SimplexNoise(Hashing.derive(seed, "hollows"));
    }

    /**
     * Layer 1: very smooth base elevation. River water levels come from
     * here. The noise is mapped into the height range with a tanh curve, so
     * the range holds without any flat clamped regions.
     */
    double base(double x, double z) {
        TerrainSettings.Base b = this.settings.base();
        double w = b.wavelength();
        double n = 0.78 * this.base1.sample(x / w, z / w) + 0.22 * this.base2.sample(x / (w * 0.43), z / (w * 0.43));
        double t = 0.5 + 0.5 * Math.tanh(BASE_CONTRAST * n) / Math.tanh(BASE_CONTRAST);
        return TerrainMath.lerp(b.minHeight(), b.maxHeight(), t);
    }

    /** Swell shape, about [-1, 1], before scaling by the local amplitude. */
    double swellShape(double x, double z) {
        TerrainSettings.Swells s = this.settings.swells();
        double ww = s.wavelength() * WARP_SCALE;
        double wx = x + s.warp() * this.swellWarpX.sample(x / ww, z / ww);
        double wz = z + s.warp() * this.swellWarpZ.sample(x / ww, z / ww);
        double w = s.wavelength();
        double amplitude = 1.0;
        double sum = 0.0;
        double total = 0.0;
        for (SimplexNoise octave : this.swellOctaves) {
            sum += amplitude * octave.sample(wx / w, wz / w);
            total += amplitude;
            amplitude *= s.gain();
            w /= s.lacunarity();
        }
        return sum / total * SWELL_CONTRAST;
    }

    /**
     * Layer 2: swells. They rise above the base layer (0 at the trough, the
     * local amplitude at the crest) so rivers sit in the low ground.
     */
    double swells(double x, double z, double shape) {
        TerrainSettings.Swells s = this.settings.swells();
        double a = this.swellAmplitude.sample(x / s.amplitudeWavelength(), z / s.amplitudeWavelength()) * 0.5 + 0.5;
        double amplitude = TerrainMath.lerp(s.minAmplitude(), s.maxAmplitude(), TerrainMath.clamp01(a));
        return amplitude * (shape * 0.5 + 0.5);
    }

    /**
     * 0..1 wetness: how much of a wet hollow this column is in. It does not
     * change the height; it only makes kettle ponds more likely.
     */
    double wetness(double x, double z, double swellShape) {
        TerrainSettings.Hollows h = this.settings.hollows();
        double n = this.hollow.sample(x / h.wavelength(), z / h.wavelength());
        return TerrainMath.smoothstep(h.threshold(), h.threshold() + 0.4, n) * TerrainMath.smoothstep(0.4, -0.4, swellShape);
    }
}
