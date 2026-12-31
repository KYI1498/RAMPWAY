package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/** Independent event/path verifier: no planner methods or search success flags are consulted. */
public final class FreeSpaceVerifier {
    public record SegmentResult(int index,double minVehicleGap,double sideWallGap,double sternWallGap,
                                double casingKeepoutGap,double maxFootprintZ,int allowedHeight) { }
    public record Result(double minVehicleGap,int segmentCount,String digest,List<SegmentResult> segments) {
        public Result {segments=List.copyOf(segments);}
    }
    private FreeSpaceVerifier() { }
    private static void require(boolean value,String reason){if(!value)throw new IllegalArgumentException(reason);}
    /** Solve four strict linear inequalities over the segment parameter. */
    private static boolean entersOpenBox(Point a,Point b,double x0,double x1,double z0,double z1) {
        double lo=0,hi=1;
        double[] origin={a.x(),a.z()},delta={b.x()-a.x(),b.z()-a.z()},lower={x0,z0},upper={x1,z1};
        for(int axis=0;axis<2;axis++) {
            double d=delta[axis];
            if(d==0){if(origin[axis]<=lower[axis]||origin[axis]>=upper[axis])return false;continue;}
            double tA=(lower[axis]-origin[axis])/d,tB=(upper[axis]-origin[axis])/d;
            lo=Math.max(lo,Math.min(tA,tB));hi=Math.min(hi,Math.max(tA,tB));
        }
        return lo<hi && hi>0 && lo<1;
    }

    // 진단에도 본 검증과 동일한 600mm 금지 사각형을 사용한다.
    public static List<Long> blockingVehicleIds(List<Point> boardingPoints, Car target, Collection<Car> active) {
        var points = boardingPoints.reversed();
        var ids = new TreeSet<Long>();
        for (var other : active) {
            if (other.v().id() == target.v().id()) continue;
            double rx = (target.v().width() + other.v().width()) / 2d + 600;
            double rz = (target.v().length() + other.v().length()) / 2d + 600;
            for (int i = 1; i < points.size(); i++) {
                if (entersOpenBox(points.get(i - 1), points.get(i), other.x()-rx, other.x()+rx,
                        other.z()-rz, other.z()+rz)) {
                    ids.add(other.v().id());
                    break;
                }
            }
        }
        return List.copyOf(ids);
    }
    private static double separation(Point p,Point q,Car a,Car b,double t) {
        double x=p.x()+(q.x()-p.x())*t,z=p.z()+(q.z()-p.z())*t;
        return Math.max(Math.abs(x-b.x())-(a.v().width()+b.v().width())/2d,Math.abs(z-b.z())-(a.v().length()+b.v().length())/2d);
    }
    private static double minimumGap(Point p,Point q,Car a,Car b) {
        // max of four affine functions is convex; bounded ternary search is used only for reporting.
        double l=0,r=1;for(int i=0;i<90;i++){double x=(2*l+r)/3,y=(l+2*r)/3;if(separation(p,q,a,b,x)<=separation(p,q,a,b,y))r=y;else l=x;}
        return Math.min(Math.min(separation(p,q,a,b,0),separation(p,q,a,b,1)),separation(p,q,a,b,(l+r)/2));
    }
    private static double keepoutGap(Point p,Point q,Car a,double t) {
        double x=p.x()+(q.x()-p.x())*t,z=p.z()+(q.z()-p.z())*t;
        double left=x-a.v().width()/2d,right=x+a.v().width()/2d,front=z-a.v().length()/2d,rear=z+a.v().length()/2d;
        return Math.max(Math.max(left-1400,-1400-right),Math.max(front-50200,41900-rear));
    }
    private static double minimumKeepoutGap(Point p,Point q,Car a) {
        double l=0,r=1;for(int i=0;i<90;i++){double x=(2*l+r)/3,y=(l+2*r)/3;if(keepoutGap(p,q,a,x)<=keepoutGap(p,q,a,y))r=y;else l=x;}
        return Math.min(Math.min(keepoutGap(p,q,a,0),keepoutGap(p,q,a,1)),keepoutGap(p,q,a,(l+r)/2));
    }
    public static Result verify(FreeSpaceAccess.Proof proof,int stop,int sequence,boolean entering,Car vehicle,
                                FreeSpaceAccess.Gate gate,Collection<Car> active) {
        return verify(proof,stop,sequence,entering,vehicle,gate,active,false);
    }
    public static Result verifyTransit(FreeSpaceAccess.Proof proof,int stop,int sequence,boolean entering,Car vehicle,
                                       FreeSpaceAccess.Gate gate,Collection<Car> active) {
        return verify(proof,stop,sequence,entering,vehicle,gate,active,true);
    }
    private static Result verify(FreeSpaceAccess.Proof proof,int stop,int sequence,boolean entering,Car vehicle,
                                FreeSpaceAccess.Gate gate,Collection<Car> active,boolean transit) {
        require(proof!=null && proof.stop()==stop && proof.sequence()==sequence && proof.entering()==entering
                && proof.vehicle().equals(vehicle) && proof.gate().equals(gate) && proof.policy().equals(FreeSpaceAccess.POLICY),"EVENT_OR_POLICY");
        String snap=AccessFingerprint.snapshot(active);require(proof.snapshotHash().equals(snap),"SNAPSHOT_MISMATCH");
        require(proof.digest().equals(AccessFingerprint.digest(stop,sequence,entering,vehicle,gate,snap,proof.waypoints())),"PROOF_HASH");
        long occurrences=active.stream().filter(c->c.v().id()==vehicle.v().id()).count();
        require(entering?occurrences==0:occurrences==1 && active.stream().anyMatch(vehicle::equals),"OCCUPANCY_EVENT");
        var v=vehicle.v();var p=entering?proof.waypoints():proof.waypoints().reversed();require(p.size()>=2,"MISSING_PATH");
        var entry=p.getFirst();var end=p.getLast();double half=v.length()/2d;
        require(entry.z()==-half && entry.x()-v.width()/2d>=gate.minX() && entry.x()+v.width()/2d<=gate.maxX(),"GATE");
        require(end.x()==vehicle.x()&&end.z()==vehicle.z(),"POSE");
        require(v.height()>0 && v.height()<=HeightZoneProfile.JOB.openMaxHeightMm,"HEIGHT_INPUT");double minimum=Double.POSITIVE_INFINITY;var results=new ArrayList<SegmentResult>();
        for(int i=1;i<p.size();i++) {
            var a=p.get(i-1);var b=p.get(i);require(Double.isFinite(a.x())&&Double.isFinite(a.z())&&Double.isFinite(b.x())&&Double.isFinite(b.z()),"NON_FINITE");
            double dz=b.z()-a.z(),dx=Math.abs(b.x()-a.x());
            require(dz>0 && (dx==0 || a.z()>=half && dz>=Math.max(v.length(),2*dx)),"TRANSITION_LENGTH");
            require(i!=1||dx==0,"LATERAL_OUTSIDE");
            double wall=transit?6400:5800, wallEnd=transit?50200:49600, margin=transit?0:600;
            require(Math.min(a.x(),b.x())-v.width()/2d>=-wall && Math.max(a.x(),b.x())+v.width()/2d<=wall && b.z()+half<=wallEnd && (i==1||a.z()>=half),"WALL");
            require(v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm || b.z()+half<=HeightZoneProfile.JOB.heightBoundaryMm,"HEIGHT_LIMIT");
            double casingX=transit?800:1400, casingStart=transit?42900:41900, casingEnd=transit?49900:50200;
            require(!entersOpenBox(a,b,-casingX-v.width()/2d,casingX+v.width()/2d,casingStart-half,casingEnd+half),"CASING");
            double segmentMin=Double.POSITIVE_INFINITY;
            for(var other:active)if(other.v().id()!=v.id()) {
                double rx=(v.width()+other.v().width())/2d+margin,rz=(v.length()+other.v().length())/2d+margin;
                require(!entersOpenBox(a,b,other.x()-rx,other.x()+rx,other.z()-rz,other.z()+rz),"VEHICLE_CLEARANCE");
                double actualGap=minimumGap(a,b,vehicle,other);segmentMin=Math.min(segmentMin,actualGap);minimum=Math.min(minimum,actualGap);
            }
            double sideGap=Math.min(Math.min(a.x(),b.x())-v.width()/2d+6400,6400-(Math.max(a.x(),b.x())+v.width()/2d));
            double maxZ=b.z()+half;results.add(new SegmentResult(i-1,segmentMin,sideGap,50200-maxZ,minimumKeepoutGap(a,b,vehicle),maxZ,maxZ>HeightZoneProfile.JOB.heightBoundaryMm?HeightZoneProfile.JOB.coveredMaxHeightMm:HeightZoneProfile.JOB.openMaxHeightMm));
        }
        return new Result(minimum,p.size()-1,proof.digest(),results);
    }
}
