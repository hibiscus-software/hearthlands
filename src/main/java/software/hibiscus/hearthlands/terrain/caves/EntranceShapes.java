/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain.caves;

import software.hibiscus.hearthlands.terrain.CaveSettings;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/** Builds the open shapes of cave entrances. */
public final class EntranceShapes {
    private EntranceShapes() {
    }

    /**
     * The passage behind an entrance: straight from the mouth for the
     * walk-in stretch, then wandering to the target node.
     */
    public static Tunnel passage(CaveNetwork network, double x, double z, double walkX, double walkZ, CaveNetwork.Node target, double width,
                                 long h, CaveNetwork.FloorProfile profile, double exemptArc) {
        double[][] wander = network.wander(walkX, walkZ, target.x(), target.z(), h, 0.12);
        double[][] controls = {{x, z}, {walkX, walkZ}, wander[1], wander[2], {target.x(), target.z()}};
        double height = 4.0 + 2.0 * Hashing.unit(Hashing.mix(h ^ 7L));
        CaveSettings.Level size = new CaveSettings.Level(0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, width, width, height, height, 0.0);
        return network.build(size, controls, profile, h, null, network.cavern(target), CaveTag.ENTRANCE, exemptArc, false);
    }

    /** The round throat of a sinkhole, from the passage start up through the funnel floor. */
    public static CaveShape throat(double x, double z, double radius, double bottom, double top, CaveNoise noise) {
        return new Shaft(x, z, radius, bottom, top, CaveTag.ENTRANCE, Spans.EXEMPT, noise);
    }

    /** The drop under a collapse window, with the breakdown pile it left on the cavern floor. */
    public static CaveShape drop(double x, double z, double radius, double bottom, double top, double pileRadius, double pileHeight, int pileBase,
                                 CaveNoise noise) {
        Shaft shaft = new Shaft(x, z, radius, bottom, top, CaveTag.ENTRANCE, Spans.EXEMPT, noise);
        shaft.pile(pileRadius, pileHeight, pileBase);
        return shaft;
    }
}
