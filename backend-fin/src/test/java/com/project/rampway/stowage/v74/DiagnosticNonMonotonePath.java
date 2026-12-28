package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/** Test-only route probe: same fixed-heading swept footprint and clearance model, with z reversal enabled. */
final class DiagnosticNonMonotonePath {
    record Result(boolean found, List<Point> points, int nodes, long edges, String reason) {
        Result { points = List.copyOf(points); }
    }
    private record Rect(double x0, double x1, double z0, double z1) { }
    private DiagnosticNonMonotonePath() { }

    static Result search(Car target, Collection<Car> live) {
        var v = target.v();
        double half = v.length() / 2d;
        double xMin = -5800 + v.width() / 2d;
        double xMax = 5800 - v.width() / 2d;
        double zMax = Math.min(49600 - half, v.height() > HeightZoneProfile.JOB.coveredMaxHeightMm
                ? HeightZoneProfile.JOB.heightBoundaryMm - half : 49600 - half);
        var blocks = new ArrayList<Rect>();
        blocks.add(new Rect(-1400 - v.width() / 2d, 1400 + v.width() / 2d,
                41900 - half, 50200 + half));
        for (var other : live) if (other.v().id() != v.id())
            blocks.add(new Rect(other.left() - v.width() / 2d - 600, other.right() + v.width() / 2d + 600,
                    other.lo() - half - 600, other.hi() + half + 600));

        var xs = new TreeSet<Double>();
        xs.add(xMin); xs.add(xMax); xs.add(Math.max(xMin, Math.min(xMax, target.x())));
        if (xMin <= 0 && xMax >= 0) xs.add(0d);
        for (var r : blocks) for (double x : new double[]{r.x0(), r.x1()})
            if (x >= xMin && x <= xMax) xs.add(x);
        var zs = new TreeSet<Double>();
        zs.add(half); zs.add(Math.max(half, Math.min(zMax, target.z())));
        for (var r : blocks) {
            for (double z : new double[]{r.z0(), r.z1(), r.z0() - v.length(), r.z1() + v.length()})
                if (z > half && z < zMax) zs.add(z);
            for (double x : new double[]{r.x0(), r.x1()}) {
                double approach = r.z0() - Math.max(v.length(), 2 * Math.abs(x - target.x()));
                if (approach > half && approach < zMax) zs.add(approach);
            }
        }
        var points = new ArrayList<Point>();
        for (double z : zs) for (double x : xs) points.add(new Point(x, z));
        var index = new HashMap<Point, Integer>();
        for (int i = 0; i < points.size(); i++) index.put(points.get(i), i);
        Integer goal = index.get(new Point(target.x(), target.z()));
        if (goal == null) return new Result(false, List.of(), points.size(), 0, "TARGET_NOT_IN_GRAPH");
        var prior = new int[points.size()]; Arrays.fill(prior, -2);
        var queue = new ArrayDeque<Integer>(); long edges = 0;
        for (var x : xs) {
            var outside = new Point(x, -half);
            var inside = new Point(x, half);
            if (!safeLine(outside, inside, v.width(), half, xMin, xMax, zMax, blocks)) continue;
            int at = index.get(inside);
            prior[at] = -1; queue.add(at);
        }
        while (!queue.isEmpty() && prior[goal] == -2) {
            int at = queue.remove(); var a = points.get(at);
            for (int j = 0; j < points.size(); j++) {
                if (prior[j] != -2) continue;
                var b = points.get(j);
                double dx = Math.abs(b.x() - a.x()), dz = Math.abs(b.z() - a.z());
                if (dz == 0 || (dx > 0 && dz < Math.max(v.length(), 2 * dx))) continue;
                edges++;
                if (safeLine(a, b, v.width(), half, xMin, xMax, zMax, blocks)) {
                    prior[j] = at; queue.add(j);
                    if (j == goal) break;
                }
            }
        }
        if (prior[goal] == -2) return new Result(false, List.of(), points.size(), edges, "NO_PATH_IN_NON_MONOTONE_FIXED_HEADING_GRAPH");
        var path = new ArrayList<Point>();
        for (int at = goal; at >= 0; at = prior[at]) path.add(points.get(at));
        Collections.reverse(path);
        path.add(0, new Point(path.getFirst().x(), -half));
        return new Result(true, path, points.size(), edges, "DIAGNOSTIC_GEOMETRIC_PATH_ONLY");
    }

    private static boolean safeLine(Point a, Point b, int width, double half, double xMin, double xMax,
                                    double zMax, List<Rect> blocks) {
        if (a.x() < xMin || a.x() > xMax || b.x() < xMin || b.x() > xMax
                || a.z() < -half || b.z() < -half || a.z() > zMax || b.z() > zMax) return false;
        for (var r : blocks) if (crosses(a, b, r)) return false;
        return true;
    }

    private static boolean crosses(Point a, Point b, Rect r) {
        double low = 0, high = 1;
        double[] p = {a.x(), a.z()}, d = {b.x() - a.x(), b.z() - a.z()};
        double[] lo = {r.x0(), r.z0()}, hi = {r.x1(), r.z1()};
        for (int i = 0; i < 2; i++) {
            if (d[i] == 0) { if (p[i] <= lo[i] || p[i] >= hi[i]) return false; }
            else { double t0 = (lo[i] - p[i]) / d[i], t1 = (hi[i] - p[i]) / d[i];
                low = Math.max(low, Math.min(t0, t1)); high = Math.min(high, Math.max(t0, t1)); }
        }
        return low < high && high > 0 && low < 1;
    }
}
