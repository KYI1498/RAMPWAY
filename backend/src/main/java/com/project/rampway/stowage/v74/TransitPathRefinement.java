package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Point;

/** Refines geometric turns, then independently rechecks the entire route. */
public final class TransitPathRefinement {
    private TransitPathRefinement() {}

    public static FreeSpaceAccess.Proof choose(FreeSpaceAccess.Proof source, Collection<ZonePlan.Car> active,
                                                double rampMin, double rampMax, double rampLength) {
        return choose(source,active,rampMin,rampMax,rampLength,false);
    }
    static FreeSpaceAccess.Proof choose(FreeSpaceAccess.Proof source, Collection<ZonePlan.Car> active,
                                        double rampMin,double rampMax,double rampLength,boolean legacy) {
        if (safe(source,active,rampMin,rampMax,rampLength,legacy)) return source;
        var forward=new ArrayList<>(source.waypoints());
        if (!source.entering()) Collections.reverse(forward);
        var refined=new ArrayList<Point>();
        refined.add(forward.getFirst());
        double length=source.vehicle().v().length();
        for (int i=1;i<forward.size();i++) {
            var a=forward.get(i-1); var b=forward.get(i);
            double dx=b.x()-a.x(), dy=b.z()-a.z();
            if (dx!=0 && i==2 && dy>4*length) {
                // Leave the ramp before changing heading.
                a=new Point(a.x(),a.z()+length);
                refined.add(a);
                dx=b.x()-a.x(); dy=b.z()-a.z();
            }
            if (dx!=0 && dy/4>=Math.max(length,2*Math.abs(dx*.1))) {
                refined.add(new Point(a.x()+dx*.1,a.z()+dy*.25));
                refined.add(new Point(a.x()+dx*.9,a.z()+dy*.75));
            }
            refined.add(b);
        }
        if (!source.entering()) Collections.reverse(refined);
        var snap=FreeSpaceAccess.snapshot(active);
        var proof=new FreeSpaceAccess.Proof(source.stop(),source.sequence(),source.entering(),source.vehicle(),
                source.gate(),FreeSpaceAccess.POLICY,snap,refined,
                FreeSpaceAccess.digest(source.stop(),source.sequence(),source.entering(),source.vehicle(),source.gate(),snap,refined));
        try {
            if(legacy) FreeSpaceVerifier.verify(proof,source.stop(),source.sequence(),source.entering(),source.vehicle(),source.gate(),active);
            else FreeSpaceVerifier.verifyTransit(proof,source.stop(),source.sequence(),source.entering(),source.vehicle(),source.gate(),active);
            return safe(proof,active,rampMin,rampMax,rampLength,legacy) ? proof : null;
        } catch (IllegalArgumentException ex) { return null; }
    }

    private static boolean safe(FreeSpaceAccess.Proof proof,Collection<ZonePlan.Car> active,
                                double min,double max,double length,boolean legacy) {
        var path=new ArrayList<>(proof.waypoints());
        if (!proof.entering()) Collections.reverse(path);
        path.addFirst(new Point(path.getFirst().x(),-length-proof.vehicle().v().length()/2d));
        return (legacy ? TransitSweepValidation.legacySmoothFailure(path,proof.vehicle(),active,min,max,length)
                : TransitSweepValidation.smoothFailure(path,proof.vehicle(),active,min,max,length))==null;
    }

    /** Diagnostic for a geometrically planned route before turn refinement. */
    public static String sweepFailure(FreeSpaceAccess.Proof proof, Collection<ZonePlan.Car> active,
                                      double min, double max, double length) {
        var path=new ArrayList<>(proof.waypoints());
        if (!proof.entering()) Collections.reverse(path);
        path.addFirst(new Point(path.getFirst().x(),-length-proof.vehicle().v().length()/2d));
        return TransitSweepValidation.smoothFailure(path,proof.vehicle(),active,min,max,length);
    }

    public static List<Double> waypointHeadings(FreeSpaceAccess.Proof proof, double length) {
        var path=new ArrayList<>(proof.waypoints());
        if (!proof.entering()) Collections.reverse(path);
        path.addFirst(new Point(path.getFirst().x(),-length-proof.vehicle().v().length()/2d));
        var headings=new ArrayList<>(TransitSweepValidation.headings(path,true));
        headings.removeFirst();
        if (!proof.entering()) Collections.reverse(headings);
        return List.copyOf(headings);
    }
}
