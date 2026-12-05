/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import software.hibiscus.hearthlands.terrain.noise.Hashing;
import software.hibiscus.hearthlands.terrain.noise.SimplexNoise;

/**
 * The named layers of the open-land heightfield. Each layer has its own
 * seed-derived noise so they can be tuned independently.
 */
final class HeightLayers {
    private final TerrainSettings settings;
    private final SimplexNoise base1;
    private final SimplexNoise base2;
    private final SimplexNoise[] swellOctaves;
    private final SimplexNoise swellWarpX;
    private final SimplexNoise swellWarpZ;
    private final SimplexNoise swellAmplitude;
    private final SimplexNoise detail1;
    private final SimplexNoise detail2;
    private final SimplexNoise hollow;
    private final SimplexNoise dither1;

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
        this.detail1 = new SimplexNoise(Hashing.derive(seed, "detail/1"));
        this.detail2 = new SimplexNoise(Hashing.derive(seed, "detail/2"));
        this.hollow = new SimplexNoise(Hashing.derive(seed, "hollows"));
        this.dither1 = new SimplexNoise(Hashing.derive(seed, "dither/1"));
    }

    /** Layer 1: very smooth base elevation. River water levels come from here. */
    double base(double x, double z) {
        TerrainSettings.Base b = this.settings.base();
        double w = b.wavelength();
        double n = 0.78 * this.base1.sample(x / w, z / w) + 0.22 * this.base2.sample(x / (w * 0.43), z / (w * 0.43));
        double t = TerrainMath.clamp(n * 1.2, -1.0, 1.0) * 0.5 + 0.5;
        return TerrainMath.lerp(b.minHeight(), b.maxHeight(), t);
    }

    /** Swell shape in [-1, 1] before scaling by the local amplitude. */
    double swellShape(double x, double z) {
        TerrainSettings.Swells s = this.settings.swells();
        double ww = s.wavelength() * 1.7;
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
        return TerrainMath.clamp(sum / total * 1.35, -1.0, 1.0);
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

    /** Layer 3: small undulation, two octaves. */
    double detail(double x, double z) {
        TerrainSettings.Detail d = this.settings.detail();
        double w = d.wavelength();
        double n = 0.75 * this.detail1.sample(x / w, z / w) + 0.25 * this.detail2.sample(x / (w * 0.45), z / (w * 0.45));
        return d.amplitude() * TerrainMath.clamp(n, -1.0, 1.0);
    }

    /**
     * Jitter added to land height right before it is rounded down, so the
     * 1-block ledges come out ragged. Bounded by the configured amplitude.
     */
    double dither(double x, double z) {
        TerrainSettings.Dither d = this.settings.dither();
        if (d.amplitude() <= 0.0) {
            return 0.0;
        }
        double w = d.wavelength();
        return d.amplitude() * TerrainMath.clamp(this.dither1.sample(x / w, z / w) * 1.25, -1.0, 1.0);
    }

    /** 0..1 wetness: how much of a hollow this column is in. */
    double wetness(double x, double z, double swellShape) {
        TerrainSettings.Hollows h = this.settings.hollows();
        double n = this.hollow.sample(x / h.wavelength(), z / h.wavelength());
        return TerrainMath.smoothstep(h.threshold(), h.threshold() + 0.4, n) * TerrainMath.smoothstep(0.4, -0.4, swellShape);
    }

    /** Layer 4: wet hollows, a negative offset. */
    double hollow(double wetness) {
        return -this.settings.hollows().depth() * wetness;
    }
}
