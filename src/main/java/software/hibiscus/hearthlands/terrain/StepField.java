/*
 * Copyright (C), 2026 Hibiscus Software. Some rights reserved. This work is
 * licensed under the terms of the MIT license which can be found in the
 * root directory of this project.
 */

package software.hibiscus.hearthlands.terrain;

import java.util.ArrayList;
import java.util.List;

import software.hibiscus.hearthlands.terrain.noise.CellCache;
import software.hibiscus.hearthlands.terrain.noise.Hashing;

/**
 * Water levels of one channel family, and where they step.
 *
 * <p>Levels belong to the meander <em>belt</em>, not to the channel itself:
 * the belt is cut into segments, and every column whose belt position falls
 * in a segment gets that segment's level. So every thread of a braid, the
 * whole width of a flare and both arms of a hairpin share a level.
 *
 * <p>Segments end at <em>sites</em>: points where the belt crosses the world
 * grid lines {@code x = n * spacing} (where the belt runs more along x) or
 * {@code z = n * spacing}. Sites are found the same way from anywhere, so
 * every column agrees on them. A site only becomes a step if the channel
 * crosses it cleanly: once, nearly square, close to a world axis, away from
 * tight bends, other arms, flares, oxbows, ponds and junctions. Elsewhere
 * neighbouring segments merge. Right at a step, the boundary between the
 * two levels is a straight line along x or z through the crossing point,
 * square to the world axis nearest the channel, which swings back to the
 * belt's own normal well away from the water.
 *
 * <p>A segment's level is the floodplain height's minimum over it, minus
 * one, then limited to change by at most one level per step. Water never
 * sits above its ideal level, so where steps cannot keep up the channel
 * cuts deeper into its valley instead.
 *
 * <p>Everything is a pure function of the seed and the position, cached.
 */
final class StepField {
    /** A channel with water steps only where it runs within 30 degrees of a world axis. */
    private static final double AXIS_COS = Math.cos(Math.toRadians(30.0));
    /** Largest angle between the channel and the belt at a step, whatever the spacing allows. */
    private static final double MAX_STEP_ANGLE = Math.toRadians(40.0);
    /** Land kept between a step and any other arm of the channel. */
    private static final double ARM_CLEARANCE = 12.0;
    /** Bends tighter than this many channel widths (radius), or {@link #MIN_BEND_BLOCKS}, never get a step. */
    private static final double MIN_BEND_RADIUS = 1.5;
    private static final double MIN_BEND_BLOCKS = 12.0;
    /** Steps keep this far from oxbows and ponds, past the sill and drop rows. */
    static final double STILL_WATER_CLEARANCE = 8.0;
    /** Creeks run at the river's level for this far before they join it. */
    static final double JUNCTION_RUN = 16.0;
    /** Past this distance from a step line, banks below it no longer hold the upper level... */
    private static final double BANK_HOLD = 1.5;
    /** ...and they ease down over this length. */
    private static final double BANK_EASE = 4.0;
    /** Step spacing along the belt is filled with a forced step if no clean site is found within half of this. */
    private static final double MAX_GAP = 900.0;
    /** Belt walking step. */
    private static final double WALK = 2.0;
    /** Gaps between clean sites longer than this many spacings get forced steps. */
    private static final double FORCE_GAP = 4.0;
    /** Distance from a centerline within which the channel counts as touching a line. */
    private static final double NEAR_CENTER = 2.0;
    /** Channel values this far from zero are never near a centerline (gradients stay well below 0.1). */
    private static final double NEAR_VALUE = 0.2;
    /** A belt walk that moves less than this over {@link #STUCK_ARC} of arc has run into a fork. */
    private static final double STUCK_MOVE = 12.0;
    private static final double STUCK_ARC = 48.0;
    /** Forks share a level per cell of this size; the level is read around the cell's center. */
    private static final double FORK_CELL = 32.0;
    private static final double FORK_RADIUS = 24.0;

    /** Pure lookups the field needs from outside: other water it must keep clear of. */
    interface Surroundings {
        /** Distance from a point to the nearest oxbow or pond edge, or a large value. */
        double stillWater(double x, double z);

        /** Distance from a point to the other family's water edge (creeks for rivers, rivers for creeks), or a large value. */
        double otherWater(double x, double z);

        /** Water level of the river nearest to a point, for creeks joining it; NO_LEVEL for rivers. */
        int riverLevel(double x, double z);

        /** Floodplain height along the belt at a point. */
        double rim(double x, double z);
    }

    static final int NO_LEVEL = Integer.MIN_VALUE;

    /**
     * A site: belt point {@code (bx, bz)}, belt tangent {@code (tx, tz)} (the
     * belt's own orientation), and for a clean or forced site the channel
     * crossing {@code (cx, cz)}, the channel tangent {@code (ux, uz)} (along
     * the belt tangent) and the channel half-width.
     */
    record Site(int line, int at, double bx, double bz, double tx, double tz, boolean valid, boolean good,
                double cx, double cz, double ux, double uz, double halfWidth) {
    }

    /** Neighbouring good sites of a good site along the belt: {prevLine, prevAt, nextLine, nextAt}, or null ends. */
    private record Links(Site prev, double prevArc, Site next, double nextArc, int prevFork, int nextFork) {
    }

    /**
     * Water level of a column, how far above it its banks stand near a step,
     * the floodplain height, and the distance to the nearest step line (large
     * if no step is near).
     */
    record Level(int water, double lift, double rim, double stepDistance) {
        double bank() {
            return this.water + this.lift;
        }
    }

    private final ChannelField field;
    private final Surroundings around;
    private final boolean creeks;
    private final double spacing;
    private final double minSpacing;
    private final double reach;
    private final int floorLevel;
    private final long seed;
    /** Site geometry and direction validity only. */
    private final CellCache<Site> geometry;
    /** Valid, kept after the spacing check, and crossed cleanly (good), else not good. */
    private final CellCache<Site> clean;
    /** Clean or forced. */
    private final CellCache<Site> sites;
    private final CellCache<Links> links;
    private final CellCache<double[]> segments;
    private final CellCache<int[]> levels;
    private final CellCache<Site> nearest;
    private final CellCache<int[]> forks;
    /** Fork level for belt cells with no site in reach. */
    private final CellCache<int[]> siteless;

    StepField(long seed, ChannelField field, boolean creeks, double minLevelHeight, Surroundings around) {
        this.seed = Hashing.derive(seed, creeks ? "steps/creeks" : "steps/rivers");
        this.field = field;
        this.creeks = creeks;
        this.around = around;
        TerrainSettings.Channels s = field.settings();
        this.minSpacing = creeks ? 12.0 : 24.0;
        this.spacing = Math.ceil(this.minSpacing * 4.0 / 3.0);
        this.reach = 1.4 * field.maxMeanderAmplitude() + 0.5 * s.maxWidth() + 6.0;
        this.floorLevel = TerrainMath.floor(minLevelHeight) - 2;
        this.geometry = new CellCache<>(8192, this::computeGeometry);
        this.clean = new CellCache<>(4096, this::computeClean);
        this.sites = new CellCache<>(4096, this::computeGood);
        this.links = new CellCache<>(4096, (line, at) -> this.computeLinks(this.sites.get(line, at)));
        this.segments = new CellCache<>(4096, (line, at) -> this.computeSegment(this.sites.get(line, at)));
        this.levels = new CellCache<>(4096, (line, at) -> this.computeLevel(this.sites.get(line, at)));
        this.nearest = new CellCache<>(8192, (i, j) -> this.findNearestGood(i * 4.0, j * 4.0));
        this.forks = new CellCache<>(256, this::computeFork);
        this.siteless = new CellCache<>(2048, (i, j) -> {
            int fork = this.forkLevel(i * 4.0, j * 4.0, 1);
            return new int[] {fork != NO_LEVEL ? fork : this.forkLevel(i * 4.0, j * 4.0, -1)};
        });
    }

    double reach() {
        return this.reach;
    }

    // ---------------------------------------------------------------- sites

    /** Unit belt tangent at a point, oriented by the belt field: {tx, tz}. */
    private double[] tangent(double x, double z) {
        double[] g = new double[3];
        this.field.beltGradient(x, z, g);
        double n = Math.max(Math.sqrt(g[1] * g[1] + g[2] * g[2]), 1.0e-12);
        return new double[] {-g[2] / n, g[1] / n};
    }

    /**
     * Where the belt crosses grid line {@code line} (even: x = n * spacing,
     * odd: z = n * spacing), found with Newton steps from coordinate
     * {@code t} along the line. Returns the coordinate along the line.
     */
    private double root(int line, double t) {
        boolean xLine = (line & 1) == 0;
        double fixed = (line >> 1) * this.spacing;
        double[] g = new double[3];
        for (int i = 0; i < 12; i++) {
            this.field.beltGradient(xLine ? fixed : t, xLine ? t : fixed, g);
            double d = xLine ? g[2] : g[1];
            if (Math.abs(d) < 1.0e-12) {
                break;
            }
            double step = Math.max(-4.0, Math.min(4.0, g[0] / d));
            t -= step;
            if (Math.abs(step) < 1.0e-7) {
                break;
            }
        }
        return t;
    }

    /** The site on a grid line nearest to coordinate {@code t} along it, keyed by its exact root. */
    private Site siteOn(int line, double t, int tier) {
        int at = (int) Math.round(this.root(line, t));
        return (tier == 0 ? this.geometry : tier == 1 ? this.clean : this.sites).get(line, at);
    }

    /** Site geometry: the belt root on the line, its tangent, and whether its family suits the belt direction there. */
    private Site computeGeometry(int line, int at) {
        boolean xLine = (line & 1) == 0;
        double fixed = (line >> 1) * this.spacing;
        double t = this.root(line, at);
        double bx = xLine ? fixed : t;
        double bz = xLine ? t : fixed;
        double[] tan = this.tangent(bx, bz);
        // A site is only used where the belt crosses its line more squarely than the other family's lines.
        boolean valid = (int) Math.round(t) == at && Math.abs(this.field.beltValue(bx, bz)) < 1.0e-5
            && (xLine ? Math.abs(tan[0]) >= Math.abs(tan[1]) : Math.abs(tan[1]) > Math.abs(tan[0]));
        return new Site(line, at, bx, bz, tan[0], tan[1], valid, false, bx, bz, tan[0], tan[1], 0.0);
    }

    /** A valid site kept after the spacing check whose channel crossing is clean is good here, else not. */
    private Site computeClean(int line, int at) {
        Site site = this.geometry.get(line, at);
        if (!site.valid) {
            return site;
        }
        // Sites of the two families can land close together where the belt turns past 45 degrees: of two
        // sites closer than the minimum spacing, the one with the lower hash is kept.
        long own = Hashing.hash(this.seed, line, at);
        for (Found f : this.walkSites(site.bx, site.bz, -this.minSpacing, this.minSpacing, 0, false, site)) {
            if (Long.compareUnsigned(Hashing.hash(this.seed, f.site.line, f.site.at), own) < 0) {
                return new Site(line, at, site.bx, site.bz, site.tx, site.tz, false, false, site.bx, site.bz, site.tx, site.tz, 0.0);
            }
        }
        Site good = this.inspect(site);
        return good != null ? good : site;
    }

    /** A clean site, or a valid one forced to be a step because no clean site is near on either side. */
    private Site computeGood(int line, int at) {
        Site site = this.clean.get(line, at);
        if (site.good || !site.valid) {
            return site;
        }
        // Where clean sites are too far apart, the water would sink far below its floodplain between
        // them: force a step about every half gap, counted from the clean site before.
        Found[] f = this.firstSites(site.bx, site.bz, MAX_GAP * 0.5, 1, site);
        double before = f[0] == null ? MAX_GAP * 0.5 : -f[0].arc;
        double after = f[1] == null ? MAX_GAP * 0.5 : f[1].arc;
        double gap = this.spacing * FORCE_GAP;
        if (before + after <= gap || before % (gap * 0.5) >= this.spacing || before < this.spacing || after < this.spacing) {
            return site;
        }
        // Even a forced step keeps clear of junctions and still water.
        double[] c = this.singleCrossing(site.bx, site.bz, site.tz, -site.tx);
        double cx = c != null ? c[0] : site.bx;
        double cz = c != null ? c[1] : site.bz;
        double half = this.field.probe(cx, cz).halfWidth();
        if (half >= 0.6 && (this.around.stillWater(cx, cz) < half + STILL_WATER_CLEARANCE + 3.0
            || this.around.otherWater(cx, cz) < half + JUNCTION_RUN + (this.creeks ? 3.0 : 12.0))) {
            return site;
        }
        if (half < 0.6) {
            return new Site(line, at, site.bx, site.bz, site.tx, site.tz, true, true, site.bx, site.bz, site.tx, site.tz, 0.0);
        }
        // Across water the line runs along a world axis through the real crossing, and stays straight
        // the whole width of the water before it swings to the belt.
        double[] axis = axisOf(site.tx, site.tz);
        return new Site(line, at, site.bx, site.bz, site.tx, site.tz, true, true, cx, cz, axis[0], axis[1], half);
    }

    /**
     * The world axis direction nearest to a direction, with its sign. Step
     * lines are square to it, so they run straight along x or z and their
     * sill and drop rows are straight rows of blocks.
     */
    private static double[] axisOf(double ux, double uz) {
        return Math.abs(ux) >= Math.abs(uz) ? new double[] {Math.signum(ux), 0.0} : new double[] {0.0, Math.signum(uz)};
    }

    /**
     * Checks whether the channel crosses a site cleanly. Returns the good
     * site with its crossing, or null.
     */
    /** Debug counters of why sites were rejected, by reason. */
    final java.util.concurrent.ConcurrentHashMap<Long, String> rejections = new java.util.concurrent.ConcurrentHashMap<>();
    private final ThreadLocal<Site> inspecting = new ThreadLocal<>();

    private Site reject(String reason) {
        Site site = this.inspecting.get();
        this.rejections.put(((long) site.line << 32) ^ (site.at & 0xFFFFFFFFL), reason);
        return null;
    }

    /** Rejected sites so far, counted by reason. */
    java.util.Map<String, Long> rejectionCounts() {
        java.util.Map<String, Long> out = new java.util.TreeMap<>();
        for (String r : this.rejections.values()) {
            out.merge(r, 1L, Long::sum);
        }
        return out;
    }

    private Site inspect(Site site) {
        this.inspecting.set(site);
        double nx = site.tz;
        double nz = -site.tx;
        // Exactly one crossing of the channel along the belt normal.
        double[] crossing = this.singleCrossing(site.bx, site.bz, nx, nz);
        if (crossing == null) {
            return this.reject("crossing");
        }
        double cx = crossing[0];
        double cz = crossing[1];
        ChannelField.Probe p = this.field.probe(cx, cz);
        double half = p.halfWidth();
        double[] f = new double[9];
        this.field.fieldAt(cx, cz, f);
        double gn = Math.sqrt(f[1] * f[1] + f[2] * f[2]);
        if (gn < 1.0e-12) {
            return this.reject("gradient");
        }
        double ux = -f[2] / gn;
        double uz = f[1] / gn;
        if (ux * site.tx + uz * site.tz < 0.0) {
            ux = -ux;
            uz = -uz;
        }
        if (half >= 0.6 && Math.max(Math.abs(ux), Math.abs(uz)) < AXIS_COS) {
            // A step line across a diagonal channel would be a staircase of one-block sills and drops,
            // which renders as a sawtooth wall of falling water.
            return this.reject("diagonal");
        }
        if (half >= 0.6) {
            // Only water shows the step line; a dry valley floor keeps the line square to the channel.
            double[] axis = axisOf(ux, uz);
            ux = axis[0];
            uz = axis[1];
        }
        Site good = new Site(site.line, site.at, site.bx, site.bz, site.tx, site.tz, true, true, cx, cz, ux, uz, half);
        if (half < 0.6) {
            // No water here: a step only changes the dry valley floor.
            return good;
        }
        double width = 2.0 * half;
        // Square enough across the belt that the step line, square to the channel, stays between the
        // neighbouring sites' lines (at least the minimum spacing away) across the water and its banks.
        double angle = Math.min(MAX_STEP_ANGLE, Math.atan((this.minSpacing * 0.5 - 1.0) / (half + 6.0)));
        if (ux * site.tx + uz * site.tz < Math.cos(angle)) {
            return this.reject("angle");
        }
        // Not in a tight bend.
        double kappa = Math.abs(this.field.curvatureAt(cx, cz));
        if (kappa * Math.max(MIN_BEND_RADIUS * width, MIN_BEND_BLOCKS) > 1.0) {
            return this.reject("bend");
        }
        // No other arm, braid thread or flare near the step: lines parallel to the belt normal on both
        // sides each cross the channel once, and circles around the crossing cut it exactly twice.
        double clear = width + ARM_CLEARANCE;
        for (double shift : new double[] {-clear, -clear * 0.5, clear * 0.5, clear}) {
            if (this.singleCrossing(site.bx + site.tx * shift, site.bz + site.tz * shift, nx, nz) == null) {
                return this.reject("arms");
            }
        }
        for (double r : new double[] {clear * 0.5, clear}) {
            if (this.circleCrossings(cx, cz, r) != 2) {
                return this.reject("circle");
            }
        }
        // No flare: the water does not run wider than its width here (the distance across it is not compressed).
        double wx = -uz;
        double wz = ux;
        for (int sign = -1; sign <= 1; sign += 2) {
            double t = sign * (half + 3.0);
            this.field.fieldAt(cx + wx * t, cz + wz * t, f);
            double d = Math.abs(f[0]) / Math.max(Math.sqrt(f[1] * f[1] + f[2] * f[2]), 1.0e-12);
            if (d < 0.75 * Math.abs(t) - 0.5) {
                return this.reject("flare");
            }
        }
        // Away from still water and from the other family's water (a creek mouth, or the river a creek joins).
        if (this.around.stillWater(cx, cz) < half + STILL_WATER_CLEARANCE + 3.0) {
            return this.reject("still");
        }
        // Rivers keep well clear of creek water, so a creek never meets the river on both sides of a step.
        if (this.around.otherWater(cx, cz) < half + JUNCTION_RUN + (this.creeks ? 3.0 : 12.0)) {
            return this.reject("junction");
        }
        return good;
    }

    /**
     * The one point where the channel crosses the line through {@code (x, z)}
     * along {@code (nx, nz)} within the reach, or null if it crosses it more
     * or less than once.
     */
    private double[] singleCrossing(double x, double z, double nx, double nz) {
        double step = 1.0;
        int count = 0;
        int wetRuns = 0;
        boolean wasWet = false;
        double[] found = null;
        double[] f = new double[9];
        double prev = this.field.value(x - nx * this.reach, z - nz * this.reach);
        for (double s = -this.reach + step; s <= this.reach + 1.0e-9; s += step) {
            double v = this.field.value(x + nx * s, z + nz * s);
            // The channel can also come within a block or two of a line without crossing it (where the
            // field only dips toward zero): that is water too, so count separate wet runs as well.
            boolean wet = (v >= 0.0) != (prev >= 0.0) || Math.abs(v) < NEAR_VALUE && this.nearCenter(x + nx * s, z + nz * s, f);
            if (wet && !wasWet && ++wetRuns > 1) {
                return null;
            }
            wasWet = wet;
            if ((v >= 0.0) != (prev >= 0.0)) {
                count++;
                if (count > 1) {
                    return null;
                }
                // Refine by bisection.
                double lo = s - step;
                double hi = s;
                double vlo = prev;
                for (int i = 0; i < 20; i++) {
                    double mid = 0.5 * (lo + hi);
                    double vm = this.field.value(x + nx * mid, z + nz * mid);
                    if ((vm >= 0.0) == (vlo >= 0.0)) {
                        lo = mid;
                        vlo = vm;
                    } else {
                        hi = mid;
                    }
                }
                double t = 0.5 * (lo + hi);
                found = new double[] {x + nx * t, z + nz * t};
            }
            prev = v;
        }
        return count == 1 ? found : null;
    }

    /** Every point where the channel crosses the belt normal through a belt point, within a distance. */
    private List<double[]> crossings(double x, double z, double reach) {
        double[] t = this.tangent(x, z);
        double nx = t[1];
        double nz = -t[0];
        List<double[]> out = new ArrayList<>();
        double prev = this.field.value(x - nx * reach, z - nz * reach);
        for (double s = -reach + 1.5; s <= reach; s += 1.5) {
            double v = this.field.value(x + nx * s, z + nz * s);
            if ((v >= 0.0) != (prev >= 0.0)) {
                double f = prev / (prev - v);
                double at = s - 1.5 + 1.5 * f;
                out.add(new double[] {x + nx * at, z + nz * at});
            }
            prev = v;
        }
        return out;
    }

    /** Within a couple of blocks of the channel's centerline. */
    private boolean nearCenter(double x, double z, double[] f) {
        this.field.fieldAt(x, z, f);
        return Math.abs(f[0]) < NEAR_CENTER * Math.sqrt(f[1] * f[1] + f[2] * f[2]);
    }

    /**
     * How many times the channel cuts a circle: sign changes, plus wet runs
     * where it only comes near the circle without crossing it (counted twice).
     */
    private int circleCrossings(double x, double z, double r) {
        int n = Math.max(24, (int) Math.ceil(2.0 * Math.PI * r / 1.5));
        double[] f = new double[9];
        double first = this.field.value(x + r, z);
        double prev = first;
        int count = 0;
        int touches = 0;
        boolean run = false;
        boolean crossed = false;
        for (int i = 1; i <= n; i++) {
            double a = 2.0 * Math.PI * i / n;
            double px = x + Math.cos(a) * r;
            double pz = z + Math.sin(a) * r;
            double v = i == n ? first : this.field.value(px, pz);
            boolean cross = (v >= 0.0) != (prev >= 0.0);
            if (cross) {
                count++;
            }
            boolean near = cross || Math.abs(v) < NEAR_VALUE && this.nearCenter(px, pz, f);
            if (near) {
                crossed |= cross;
                run = true;
            } else if (run) {
                touches += crossed ? 0 : 1;
                run = false;
                crossed = false;
            }
            prev = v;
        }
        if (run && !crossed) {
            touches++;
        }
        return count + 2 * touches;
    }

    /** A site met on a belt walk, at {@code arc} blocks along the belt from the start. */
    private record Found(Site site, double arc) {
    }

    /**
     * Sites along the belt from a point on it, between arc lengths
     * {@code from} and {@code to}, ordered by arc: valid ones (tier 0),
     * clean ones (tier 1) or good ones (tier 2).
     */
    private List<Found> walkSites(double x, double z, double from, double to, int tier) {
        return this.walkSites(x, z, from, to, tier, false, null);
    }

    /** The first site each way along the belt within the limits (at most one per direction). */
    private Found[] firstSites(double x, double z, double limit, int tier, Site skip) {
        Found[] out = new Found[2];
        for (int dir = -1; dir <= 1; dir += 2) {
            for (Found f : this.walkSites(x, z, dir < 0 ? -limit : 0.0, dir < 0 ? 0.0 : limit, tier, true, skip)) {
                out[dir < 0 ? 0 : 1] = f;
            }
        }
        return out;
    }

    private List<Found> walkSites(double x, double z, double from, double to, int tier, boolean firstOnly, Site skip) {
        List<Found> out = new ArrayList<>();
        for (int dir = -1; dir <= 1; dir += 2) {
            int found = out.size();
            double limit = dir < 0 ? -from : to;
            if (limit <= 0.0) {
                continue;
            }
            double px = x;
            double pz = z;
            double arc = 0.0;
            double ax = x;
            double az = z;
            double anchor = 0.0;
            while (arc < limit && !(firstOnly && out.size() > found)) {
                double[] q = this.field.beltWalk(px, pz, dir * WALK);
                double len = Math.hypot(q[0] - px, q[1] - pz);
                if (len < 1.0e-6) {
                    break;
                }
                if (arc - anchor >= STUCK_ARC) {
                    // Run into a fork, where the walk only jitters about: nothing more along this way.
                    if (Math.hypot(px - ax, pz - az) < STUCK_MOVE) {
                        break;
                    }
                    ax = px;
                    az = pz;
                    anchor = arc;
                }
                this.collectCrossings(px, pz, q[0], q[1], dir, arc, len, limit, tier, skip, out);
                arc += len;
                px = q[0];
                pz = q[1];
            }
        }
        out.sort((a, b) -> Double.compare(a.arc, b.arc));
        return out;
    }

    private void collectCrossings(double x0, double z0, double x1, double z1, int dir, double arc, double len, double limit,
                                  int tier, Site skip, List<Found> out) {
        for (int axis = 0; axis < 2; axis++) {
            double a0 = axis == 0 ? x0 : z0;
            double a1 = axis == 0 ? x1 : z1;
            long k0 = (long) Math.floor(a0 / this.spacing);
            long k1 = (long) Math.floor(a1 / this.spacing);
            if (k0 == k1) {
                continue;
            }
            long n = Math.max(k0, k1);
            double t = (n * this.spacing - a0) / (a1 - a0);
            double other = axis == 0 ? z0 + (z1 - z0) * t : x0 + (x1 - x0) * t;
            int line = (int) (n * 2 + axis);
            Site site = this.siteOn(line, other, tier);
            if (!site.valid || (tier > 0 && !site.good) || (skip != null && site.line == skip.line && site.at == skip.at)) {
                continue;
            }
            double s = dir * (arc + t * len);
            if (Math.abs(s) <= limit + 1.0e-9) {
                out.add(new Found(site, s));
            }
        }
    }

    // ---------------------------------------------------------------- segments

    private Links computeLinks(Site site) {
        Found[] f = this.firstSites(site.bx, site.bz, MAX_GAP, 2, site);
        int prevFork = f[0] == null ? this.forkLevel(site.bx, site.bz, -1) : NO_LEVEL;
        int nextFork = f[1] == null ? this.forkLevel(site.bx, site.bz, 1) : NO_LEVEL;
        return new Links(f[0] == null ? null : f[0].site, f[0] == null ? 0.0 : -f[0].arc, f[1] == null ? null : f[1].site, f[1] == null ? 0.0 : f[1].arc,
            prevFork, nextFork);
    }

    /**
     * Where a belt walk from a point runs into a fork, the fork's level;
     * {@link #NO_LEVEL} if it runs on for {@link #MAX_GAP} instead.
     */
    private int forkLevel(double x, double z, int dir) {
        double[] p = this.stuckPoint(x, z, dir);
        return p == null ? NO_LEVEL : this.forks.get((int) Math.floor(p[0] / FORK_CELL), (int) Math.floor(p[1] / FORK_CELL))[0];
    }

    /** The point where a belt walk gets stuck at a fork, or null. */
    private double[] stuckPoint(double x, double z, int dir) {
        double px = x;
        double pz = z;
        double ax = x;
        double az = z;
        double anchor = 0.0;
        for (double arc = 0.0; arc < MAX_GAP; arc += WALK) {
            double[] q = this.field.beltWalk(px, pz, dir * WALK);
            if (Math.hypot(q[0] - px, q[1] - pz) < 1.0e-6) {
                return new double[] {px, pz};
            }
            px = q[0];
            pz = q[1];
            if (arc - anchor >= STUCK_ARC) {
                if (Math.hypot(px - ax, pz - az) < STUCK_MOVE) {
                    return new double[] {0.5 * (px + ax), 0.5 * (pz + az)};
                }
                ax = px;
                az = pz;
                anchor = arc;
            }
        }
        return null;
    }

    /**
     * The level every arm meeting at a fork in this cell shares: the lowest
     * floodplain height around the cell's center, less one.
     */
    private int[] computeFork(int i, int j) {
        double cx = (i + 0.5) * FORK_CELL;
        double cz = (j + 0.5) * FORK_CELL;
        double min = Double.POSITIVE_INFINITY;
        for (double dz = -FORK_RADIUS; dz <= FORK_RADIUS; dz += 8.0) {
            for (double dx = -FORK_RADIUS; dx <= FORK_RADIUS; dx += 8.0) {
                if (dx * dx + dz * dz <= FORK_RADIUS * FORK_RADIUS) {
                    min = Math.min(min, this.around.rim(cx + dx, cz + dz));
                }
            }
        }
        return new int[] {TerrainMath.floor(min) - 1};
    }

    /**
     * The segment that starts at a good site: {raw level, pin level, length}.
     * The raw level is the minimum floodplain height along it, minus one. A
     * creek segment that comes near a river is pinned to the river's level.
     */
    private double[] computeSegment(Site start) {
        Links l = this.links.get(start.line, start.at);
        double length = l.next == null ? MAX_GAP : l.nextArc;
        double min = Double.POSITIVE_INFINITY;
        int pin = NO_LEVEL;
        double px = start.bx;
        double pz = start.bz;
        double arc = 0.0;
        while (true) {
            min = Math.min(min, this.around.rim(px, pz));
            if (this.creeks) {
                // The creek may wander far off its belt to meet the river: look from every point where the
                // channel crosses the belt normal here.
                for (double[] c : this.crossings(px, pz, 2.0 * this.reach)) {
                    double[] size = new double[4];
                    this.field.sizeAt(c[0], c[1], size);
                    if (size[0] < 1.2) {
                        // A dry creek bed need not match the river.
                        continue;
                    }
                    int river = this.around.riverLevel(c[0], c[1]);
                    if (river != NO_LEVEL) {
                        pin = pin == NO_LEVEL ? river : Math.min(pin, river);
                    }
                }
            }
            if (arc >= length) {
                break;
            }
            if (l.next == null && arc >= 160.0) {
                // Past the last site the belt runs on into a fork or far away; its own floodplain counts.
                break;
            }
            double step = Math.min(4.0, length - arc);
            double[] q = this.field.beltWalk(px, pz, step);
            double len = Math.hypot(q[0] - px, q[1] - pz);
            if (len < 1.0e-6) {
                break;
            }
            arc += step;
            px = q[0];
            pz = q[1];
        }
        int raw = TerrainMath.floor(min) - 1;
        // A segment that runs into a fork (or is the last one before it) takes the fork's level exactly.
        int fork = l.next == null ? l.nextFork : NO_LEVEL;
        if (l.prev == null && l.prevFork != NO_LEVEL) {
            fork = fork == NO_LEVEL ? l.prevFork : Math.min(fork, l.prevFork);
        }
        if (fork != NO_LEVEL) {
            return new double[] {fork, fork, length};
        }
        // A creek that meets the river runs at the river's level there, and its neighbours step from that.
        return new double[] {pin == NO_LEVEL ? raw : pin, pin, length};
    }

    /**
     * The level of the segment starting at a good site: the lowest raw level
     * nearby plus one per step in between, so neighbouring segments differ
     * by at most one, then raised to any pin nearby less one per step.
     */
    private int[] computeLevel(Site start) {
        double[] own = this.segments.get(start.line, start.at);
        int best = (int) own[0];
        int pinFloor = own[1] == NO_LEVEL ? Integer.MIN_VALUE : (int) own[1];
        for (int dir = -1; dir <= 1; dir += 2) {
            Site s = start;
            for (int d = 1; d < 64; d++) {
                if (this.floorLevel + d >= best && (pinFloor == Integer.MIN_VALUE || d > 8)) {
                    break;
                }
                Links l = this.links.get(s.line, s.at);
                s = dir < 0 ? l.prev : l.next;
                if (s == null) {
                    break;
                }
                double[] seg = this.segments.get(s.line, s.at);
                best = Math.min(best, (int) seg[0] + d);
                if (seg[1] != NO_LEVEL && d <= 8) {
                    pinFloor = Math.max(pinFloor, (int) seg[1] - d);
                }
            }
        }
        return new int[] {Math.max(best, pinFloor)};
    }

    private int segmentLevel(Site start) {
        return this.levels.get(start.line, start.at)[0];
    }

    // ---------------------------------------------------------------- columns

    /** The good site nearest along the belt to the belt point near {@code (x, z)}, or null. */
    private Site findNearestGood(double x, double z) {
        double[] foot = this.field.beltFoot(x, z);
        Found[] f = this.firstSites(foot[0], foot[1], MAX_GAP * 0.5 + this.spacing, 2, null);
        if (f[0] == null) {
            return f[1] == null ? null : f[1].site;
        }
        return f[1] == null || -f[0].arc <= f[1].arc ? f[0].site : f[1].site;
    }

    /**
     * Which side of a step a column is on: positive past it (along the
     * belt). Near the channel the boundary is the line square to the channel
     * through its crossing; further out it swings back to the belt normal.
     */
    private double side(Site s, double x, double z) {
        double rx = x - s.cx;
        double rz = z - s.cz;
        double square = rx * s.ux + rz * s.uz;
        double belt = (x - s.bx) * s.tx + (z - s.bz) * s.tz;
        double across = Math.abs(-rx * s.uz + rz * s.ux);
        double w = TerrainMath.smoothstep(s.halfWidth + 6.0, s.halfWidth + 22.0, across);
        return TerrainMath.lerp(square, belt, w);
    }

    /** Level of a column near the channel, or null if it is too far from the belt to tell. */
    Level levelAt(double x, double z, double rim) {
        double[] foot = this.field.beltFoot(x, z);
        Site g = this.nearest.get((int) Math.round(foot[0] / 4.0), (int) Math.round(foot[1] / 4.0));
        if (g == null) {
            // Around a fork no walk gets anywhere: the arms meeting there share the fork's level.
            int fork = this.siteless.get((int) Math.round(foot[0] / 4.0), (int) Math.round(foot[1] / 4.0))[0];
            return fork == NO_LEVEL ? null : new Level(fork, 0.0, rim, Double.POSITIVE_INFINITY);
        }
        // Find the segment whose bounding steps the column lies between. Only steps near the column
        // along the belt can cut it: a far step's line, extended this far, says nothing.
        Site start = g;
        double limit = this.reach + this.spacing;
        double back = 0.0;
        double ahead = 0.0;
        for (int i = 0; i < 6; i++) {
            Links l = this.links.get(start.line, start.at);
            if (this.side(start, x, z) < 0.0) {
                if (l.prev == null) {
                    break;
                }
                back += l.prevArc;
                start = l.prev;
                if (back > limit) {
                    // Behind this step, and the one before is too far along to cut the column.
                    break;
                }
                continue;
            }
            if (l.next != null && ahead + l.nextArc <= limit && this.side(l.next, x, z) >= 0.0) {
                ahead += l.nextArc;
                start = l.next;
                continue;
            }
            break;
        }
        int water = this.segmentLevel(start);
        double lift = 0.0;
        double stepDistance = Double.POSITIVE_INFINITY;
        Links l = this.links.get(start.line, start.at);
        // The step at the segment's start, and the one at its end.
        if (l.prev != null) {
            int before = this.segmentLevel(l.prev);
            if (before != water) {
                double d = Math.abs(this.side(start, x, z));
                stepDistance = Math.min(stepDistance, d);
                if (before > water) {
                    lift = Math.max(lift, (before - water) * (1.0 - TerrainMath.smoothstep(BANK_HOLD, BANK_HOLD + BANK_EASE, d)));
                }
            }
        }
        if (l.next != null) {
            int after = this.segmentLevel(l.next);
            if (after != water) {
                double d = Math.abs(this.side(l.next, x, z));
                stepDistance = Math.min(stepDistance, d);
                if (after > water) {
                    lift = Math.max(lift, (after - water) * (1.0 - TerrainMath.smoothstep(BANK_HOLD, BANK_HOLD + BANK_EASE, d)));
                }
            }
        }
        return new Level(water, lift, rim, stepDistance);
    }

    /** Sites along the belt near a point with their rejection reasons, for debugging. */
    String debugReasons(double x, double z, double range) {
        double[] foot = this.field.beltFoot(x, z);
        StringBuilder b = new StringBuilder();
        for (Found f : this.walkSites(foot[0], foot[1], -range, range, 0)) {
            Site c = this.clean.get(f.site.line, f.site.at);
            Site g = this.sites.get(f.site.line, f.site.at);
            String why = this.rejections.get(((long) f.site.line << 32) ^ (f.site.at & 0xFFFFFFFFL));
            b.append(String.format(" [%.0f,%.0f arc %.0f %s]", f.site.bx, f.site.bz, f.arc, g.good ? (c.good ? "good" : "forced") : c.valid ? "rejected:" + why : "deduped"));
        }
        return b.toString();
    }

    /** The segment chain levelAt walks for a column, for debugging. */
    String debugChain(double x, double z) {
        double[] foot = this.field.beltFoot(x, z);
        Site g = this.nearest.get((int) Math.round(foot[0] / 4.0), (int) Math.round(foot[1] / 4.0));
        if (g == null) {
            return "no g";
        }
        StringBuilder b = new StringBuilder("g " + fmt(g));
        Site start = g;
        for (int i = 0; i < 6; i++) {
            Links l = this.links.get(start.line, start.at);
            b.append(String.format(" | at %s side %.2f", fmt(start), this.side(start, x, z)));
            if (l.next != null) {
                b.append(String.format(" next %s side %.2f", fmt(l.next), this.side(l.next, x, z)));
            }
            if (this.side(start, x, z) < 0.0) {
                if (l.prev == null) {
                    break;
                }
                start = l.prev;
                continue;
            }
            if (l.next != null && this.side(l.next, x, z) >= 0.0) {
                start = l.next;
                continue;
            }
            break;
        }
        return b.toString();
    }

    /** Channel crossings along the normal of the site nearest a point, for debugging. */
    String debugCrossings(double x, double z) {
        Site g = this.findNearestGood(x, z);
        if (g == null) {
            return "no site";
        }
        Site raw = this.clean.get(g.line, g.at);
        StringBuilder b = new StringBuilder("site " + fmt(g) + " clean=" + raw.good + " reach " + this.reach + " t=" + g.tx + "," + g.tz + ":");
        for (double[] c : this.crossings(g.bx, g.bz, this.reach)) {
            b.append(String.format(" (%.1f,%.1f)", c[0], c[1]));
        }
        for (double sv = -this.reach; sv <= this.reach; sv += 2.0) {
            double px = g.bx + g.tz * sv;
            double pz = g.bz - g.tx * sv;
            ChannelField.Probe p = this.field.probe(px, pz);
            b.append(String.format(" [%.0f,%.0f v=%.3f d=%.1f]", px, pz, this.field.value(px, pz), p.distance()));
        }
        return b.toString();
    }

    /** Traces a belt walk from a column, for debugging. */
    String debugWalk(double x, double z, double limit) {
        double[] foot = this.field.beltFoot(x, z);
        StringBuilder b = new StringBuilder();
        for (int dir = -1; dir <= 1; dir += 2) {
            double px = foot[0];
            double pz = foot[1];
            double arc = 0.0;
            b.append(dir < 0 ? "back:" : " fwd:");
            int n = 0;
            while (arc < limit) {
                double[] q = this.field.beltWalk(px, pz, dir * WALK);
                double len = Math.hypot(q[0] - px, q[1] - pz);
                List<Found> found = new ArrayList<>();
                this.collectCrossings(px, pz, q[0], q[1], dir, arc, len, limit, 0, null, found);
                for (Found f : found) {
                    Site t = this.sites.get(f.site.line, f.site.at);
                    b.append(String.format(" [%.0f,%.0f arc %.0f %s]", f.site.bx, f.site.bz, f.arc, t.good ? (t.halfWidth > 0 ? "good" : "dry/forced") : "bad"));
                }
                if (n++ % 25 == 0) {
                    b.append(String.format(" (%.0f,%.0f)", q[0], q[1]));
                }
                arc += len;
                px = q[0];
                pz = q[1];
            }
        }
        return b.toString();
    }

    /** The segment a column falls in, for debugging. */
    String debugSegment(double x, double z) {
        double[] foot = this.field.beltFoot(x, z);
        Site g = this.nearest.get((int) Math.round(foot[0] / 4.0), (int) Math.round(foot[1] / 4.0));
        if (g == null) {
            return "no site";
        }
        StringBuilder b = new StringBuilder("nearest " + fmt(g));
        Links l = this.links.get(g.line, g.at);
        b.append(" prev ").append(l.prev == null ? "-" : fmt(l.prev)).append(" next ").append(l.next == null ? "-" : fmt(l.next));
        double[] seg = this.segments.get(g.line, g.at);
        b.append(String.format(" seg raw %d pin %d len %.0f level %d", (int) seg[0], (int) seg[1], seg[2], this.segmentLevel(g)));
        if (l.prev != null) {
            double[] ps = this.segments.get(l.prev.line, l.prev.at);
            b.append(String.format(" prevseg raw %d pin %d len %.0f level %d", (int) ps[0], (int) ps[1], ps[2], this.segmentLevel(l.prev)));
        }
        for (int dir = -1; dir <= 1; dir += 2) {
            b.append(dir < 0 ? " BACK" : " FWD");
            Site s = g;
            for (int d = 1; d < 12 && s != null; d++) {
                Links k = this.links.get(s.line, s.at);
                s = dir < 0 ? k.prev : k.next;
                if (s != null) {
                    double[] q = this.segments.get(s.line, s.at);
                    b.append(String.format(" %s raw %d pin %d", fmt(s), (int) q[0], (int) q[1]));
                } else {
                    b.append(" end fork " + (dir < 0 ? k.prevFork : k.nextFork));
                }
            }
        }
        return b.toString();
    }

    private String fmt(Site s) {
        return String.format("(%.0f,%.0f c %.0f,%.0f side %.1f)", s.bx, s.bz, s.cx, s.cz, 0.0);
    }

    /** Steps (good sites with a level change) near a point, for debugging and tests: {cx, cz, ux, uz, upper, lower}. */
    List<double[]> stepsNear(double x, double z) {
        List<double[]> out = new ArrayList<>();
        double[] foot = this.field.beltFoot(x, z);
        if (foot[2] > this.reach + 24.0) {
            return out;
        }
        for (Found f : this.walkSites(foot[0], foot[1], -64.0, 64.0, 2)) {
            Links l = this.links.get(f.site.line, f.site.at);
            if (l.prev == null) {
                continue;
            }
            int before = this.segmentLevel(l.prev);
            int after = this.segmentLevel(f.site);
            if (before != after) {
                out.add(new double[] {f.site.cx, f.site.cz, f.site.ux, f.site.uz, Math.max(before, after), Math.min(before, after)});
            }
        }
        return out;
    }
}
