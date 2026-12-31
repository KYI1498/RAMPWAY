package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;

/** Candidate anchors in real free longitudinal intervals at the deck center. */
final class CentralSpaceCandidates {
    private CentralSpaceCandidates() {}
    static boolean laterThanAnother(Vehicle v, Collection<Car> live) {
        return live.stream().anyMatch(c -> v.board()<c.v().exit() && c.v().board()<v.exit()
                && v.exit()>c.v().exit());
    }
    static List<Double> centers(Vehicle v, Collection<Car> live) {
        double half=v.length()/2d;
        double low=6600+half;
        double high=Math.min(41900, v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm
                ? HeightZoneProfile.JOB.heightBoundaryMm : 49600)-half;
        if(v.width()>11600 || low>high) return List.of();
        var blocked=new ArrayList<double[]>();
        for(var c:live) {
            if(v.board()>=c.v().exit() || c.v().board()>=v.exit())continue;
            if(Math.abs(c.x()) >= (v.width()+c.v().width())/2d+600)continue;
            blocked.add(new double[]{c.lo()-600-half,c.hi()+600+half});
        }
        blocked.sort(Comparator.comparingDouble(a->a[0]));
        var points=new TreeSet<Double>(Comparator.reverseOrder());
        double cursor=low;
        for(var interval:blocked) {
            if(interval[1]<cursor || interval[0]>high)continue;
            if(interval[0]>=cursor) add(points,cursor,Math.min(high,interval[0]));
            cursor=Math.max(cursor,interval[1]);
            if(cursor>high)break;
        }
        if(cursor<=high)add(points,cursor,high);
        return List.copyOf(points);
    }
    private static void add(Set<Double> points,double low,double high) {
        if(low>high)return;
        points.add(high);points.add((low+high)/2d);points.add(low);
    }
}
