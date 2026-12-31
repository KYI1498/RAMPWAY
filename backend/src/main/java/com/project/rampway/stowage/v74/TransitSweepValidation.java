package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.ZonePlan.Point;

/** Conservative geometric sweep for transit. This does not certify operational clearance or steering. */
public final class TransitSweepValidation {
    private TransitSweepValidation() {}

    /** Heading in the deck coordinate frame, in boarding order. */
    public static List<Double> headings(List<Point> points, boolean entering) {
        var p=new ArrayList<>(points);
        if (!entering) Collections.reverse(p);
        var angles=new ArrayList<Double>(Collections.nCopies(p.size(),0d));
        for(int i=2;i<p.size()-1;i++) {
            var a=p.get(i-1); var b=p.get(i); var c=p.get(i+1);
            double incoming=Math.atan2(b.x()-a.x(),b.z()-a.z());
            double outgoing=Math.atan2(c.x()-b.x(),c.z()-b.z());
            angles.set(i,(incoming+outgoing)/2d);
        }
        if (!entering) Collections.reverse(angles);
        return List.copyOf(angles);
    }

    /** Validate a cubic Hermite path with tangent-aligned headings. The same
     * curve is rendered by the client. Subdivided Bezier hulls bound the sweep. */
    public static String smoothFailure(List<Point> path, Car car, Collection<Car> active,
                                       double rampMin, double rampMax, double rampLength) {
        return smoothFailure(path,car,active,rampMin,rampMax,rampLength,false);
    }
    /** Comparison only. Replays the former parking-margin transit rule. */
    public static String legacySmoothFailure(List<Point> path, Car car, Collection<Car> active,
                                             double rampMin, double rampMax, double rampLength) {
        return smoothFailure(path,car,active,rampMin,rampMax,rampLength,true);
    }
    private static String smoothFailure(List<Point> path, Car car, Collection<Car> active,
                                        double rampMin, double rampMax, double rampLength, boolean parkingMargins) {
        if(path.size()<2 || !Double.isFinite(rampMin+rampMax+rampLength) || rampMin>=rampMax || rampLength<=0)
            return "INVALID_RAMP_PATH";
        var yaw=headings(path,true); var v=car.v();
        double hw=v.width()/2d, hl=v.length()/2d;
        double wall=parkingMargins?5800:6400, end=parkingMargins?49600:50200, margin=parkingMargins?600:0;
        for(int i=0;i<path.size()-1;i++) {
            var a=path.get(i); var b=path.get(i+1); double ta=yaw.get(i),tb=yaw.get(i+1);
            if(!Double.isFinite(a.x()+a.z()+b.x()+b.z()+ta+tb) || b.z()<=a.z()) return "INVALID_RAMP_PATH";
            if(v.height()>HeightZoneProfile.JOB.openMaxHeightMm) return "HEIGHT_LIMIT:segment="+i;
            double dz=b.z()-a.z();
            var curve=new double[]{a.x(),a.x()+dz*Math.tan(ta)/3,b.x()-dz*Math.tan(tb)/3,b.x()};
            var pieces=new ArrayList<Curve>();
            subdivide(new Curve(curve,a.z(),b.z()),6,pieces);
            for(var piece:pieces) {
                var x=piece.x(); double span=piece.end()-piece.start();
                double d0=3*(x[1]-x[0])/span,d1=3*(x[2]-x[1])/span,d2=3*(x[3]-x[2])/span;
                double[] slopes={d0,(d0+2*d1)/3,(2*d1+d2)/3,d2};
                // Bernstein control points bound x +/- halfLength*|slope|.
                // |sin(atan(slope))| <= |slope|, cos <= 1.
                for(int k=0;k<4;k++) {
                    double left=x[k]-hw-hl*Math.abs(slopes[k]),right=x[k]+hw+hl*Math.abs(slopes[k]);
                    if(left < -wall || right > wall) return "WALL:segment="+i+":xBound="+
                            (left < -wall ? left : right)+":zFrom="+piece.start()+":deficitMm="+
                            Math.max(-wall-left,right-wall);
                }
                double angle=Math.atan(Math.max(Math.abs(d0),Math.max(Math.abs(d1),Math.abs(d2))));
                double xh=projection(hw,hl,angle),zh=projection(hl,hw,angle);
                double left=Arrays.stream(x).min().orElseThrow(),right=Arrays.stream(x).max().orElseThrow();
                if(piece.end()+zh>end) return "WALL:segment="+i;
                if(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm && piece.end()+zh>HeightZoneProfile.JOB.heightBoundaryMm)
                    return "HEIGHT_LIMIT:segment="+i;
                double lo=-rampLength-zh,hi=zh;
                if(piece.end()>=lo && piece.start()<=hi) {
                    if(left-xh<rampMin || right+xh>rampMax)
                        return "RAMP_GATE_PATH_OUTSIDE:segment="+i+":xBound="+(left-xh)+".."+(right+xh)
                                +":zFrom="+piece.start();
                }
                double casingX=parkingMargins?1400:800, casingStart=parkingMargins?41900:42900, casingEnd=parkingMargins?50200:49900;
                if(overlaps(left,right,piece,-casingX-xh,casingX+xh,casingStart-zh,casingEnd+zh)) return "CASING:segment="+i;
                for(var other:active) if(other.v().id()!=v.id() && overlaps(left,right,piece,other.left()-xh-margin,other.right()+xh+margin,
                        other.lo()-zh-margin,other.hi()+zh+margin)) return "VEHICLE_COLLISION:"+other.v().id()+":segment="+i
                                +":xBound="+(left-xh)+".."+(right+xh)+":zBound="+(piece.start()-zh)+".."+(piece.end()+zh);
            }
        }
        return null;
    }

    private record Curve(double[] x,double start,double end) {}
    private static void subdivide(Curve c,int depth,List<Curve> out) {
        if(depth==0) { out.add(c); return; }
        var x=c.x(); double a=(x[0]+x[1])/2,b=(x[1]+x[2])/2,d=(x[2]+x[3])/2;
        double e=(a+b)/2,f=(b+d)/2,m=(e+f)/2,z=(c.start()+c.end())/2;
        subdivide(new Curve(new double[]{x[0],a,e,m},c.start(),z),depth-1,out);
        subdivide(new Curve(new double[]{m,f,d,x[3]},z,c.end()),depth-1,out);
    }
    private static boolean overlaps(double left,double right,Curve c,double x0,double x1,double z0,double z1) {
        return right>x0 && left<x1 && c.end()>z0 && c.start()<z1;
    }

    private static double projection(double base,double other,double angle) {
        double peak=Math.min(angle,Math.atan2(other,base));
        return base*Math.cos(peak)+other*Math.sin(peak);
    }

}
