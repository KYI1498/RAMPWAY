package com.project.rampway.stowage.v74;

import java.util.*;

/** Searches alternative registered-ramp entry points without changing the parked pose. */
public final class TransitRouteSearch {
    public record Attempt(double entryMinX,double entryMaxX,String status,int nodes,int edges) {}
    public record Result(FreeSpaceAccess.Proof proof,List<Attempt> attempts) {
        public Result { attempts=List.copyOf(attempts); }
    }
    private TransitRouteSearch() {}

    public static Result search(int stop,int sequence,boolean entering,ZonePlan.Car car,
                                Collection<ZonePlan.Car> active,double min,double max,double length) {
        return search(stop,sequence,entering,car,active,min,max,length,false);
    }
    /** Read-only diagnostic comparison with the previous transit margin. */
    public static Result searchWithParkingMargins(int stop,int sequence,boolean entering,ZonePlan.Car car,
                                Collection<ZonePlan.Car> active,double min,double max,double length) {
        return search(stop,sequence,entering,car,active,min,max,length,true);
    }
    private static Result search(int stop,int sequence,boolean entering,ZonePlan.Car car,
                                Collection<ZonePlan.Car> active,double min,double max,double length,boolean legacy) {
        double half=car.v().width()/2d, lo=min+half,hi=max-half;
        if(!Double.isFinite(lo+hi+length) || lo>hi || length<=0)
            return new Result(null,List.of(new Attempt(min,max,"GATE_TOO_NARROW",0,0)));
        var gates=new LinkedHashSet<FreeSpaceAccess.Gate>();
        gates.add(new FreeSpaceAccess.Gate(min,max,0));
        var xs=new LinkedHashSet<Double>();
        xs.add(Math.max(lo,Math.min(hi,car.x()))); xs.add((lo+hi)/2);
        xs.add(lo); xs.add(hi); xs.add(lo+(hi-lo)/4); xs.add(lo+3*(hi-lo)/4);
        var edges=new ArrayList<Double>();
        for(var c:active) if(c.v().id()!=car.v().id()) {
            edges.add(c.left()-half-(legacy?600:0)); edges.add(c.right()+half+(legacy?600:0));
        }
        edges.sort(Comparator.comparingDouble(x -> Math.abs(x-car.x())));
        for(double x:edges) if(x>=lo && x<=hi) xs.add(x);
        for(double x:xs) { if(gates.size()>=16) break; gates.add(new FreeSpaceAccess.Gate(x-half,x+half,0)); }
        var attempts=new ArrayList<Attempt>();
        for(var gate:gates) {
            var s=legacy ? FreeSpaceAccess.plan(stop,sequence,entering,car,gate,active,1500,30000)
                    : FreeSpaceAccess.planTransit(stop,sequence,entering,car,gate,active,1500,30000);
            String status=s.status();
            if(s.proof()!=null) {
                if(legacy) FreeSpaceVerifier.verify(s.proof(),stop,sequence,entering,car,gate,active);
                else FreeSpaceVerifier.verifyTransit(s.proof(),stop,sequence,entering,car,gate,active);
                var refined=TransitPathRefinement.choose(s.proof(),active,min,max,length,legacy);
                if(refined!=null) {
                    attempts.add(new Attempt(gate.minX(),gate.maxX(),"VALID_PLAN",s.nodes(),s.edges()));
                    return new Result(refined,attempts);
                }
                status=Objects.toString(TransitPathRefinement.sweepFailure(s.proof(),active,min,max,length),"REFINEMENT_REJECTED");
                // A shortest geometric path can turn too late for the body sweep.
                // Try earlier turns and a straight final approach, with the same verifier.
                var alternative=approaches(stop,sequence,entering,car,gate,active,s.proof(),min,max,length,legacy);
                if(alternative!=null) {
                    attempts.add(new Attempt(gate.minX(),gate.maxX(),"VALID_PLAN",s.nodes(),s.edges()));
                    return new Result(alternative,attempts);
                }
            }
            attempts.add(new Attempt(gate.minX(),gate.maxX(),status,s.nodes(),s.edges()));
        }
        return new Result(null,attempts);
    }

    private static FreeSpaceAccess.Proof approaches(int stop,int sequence,boolean entering,ZonePlan.Car car,
            FreeSpaceAccess.Gate gate,Collection<ZonePlan.Car> active,FreeSpaceAccess.Proof source,
            double min,double max,double length,boolean legacy) {
        var path=new ArrayList<>(source.waypoints());
        if(!entering) Collections.reverse(path);
        var entry=path.getFirst(); var inside=path.get(1); var goal=path.getLast();
        double l=car.v().length();
        for(double run:new double[]{1,2,3,4}) for(double tail:new double[]{1,2,3,4,6}) {
            double turnStart=inside.z()+run*l, turnEnd=goal.z()-tail*l;
            if(turnEnd<=turnStart || turnEnd-turnStart<Math.max(l,2*Math.abs(goal.x()-entry.x()))) continue;
            var p=new ArrayList<ZonePlan.Point>();p.add(entry);p.add(inside);
            p.add(new ZonePlan.Point(entry.x(),turnStart));p.add(new ZonePlan.Point(goal.x(),turnEnd));p.add(goal);
            if(!entering) Collections.reverse(p);
            var proof=FreeSpaceAccess.proof(stop,sequence,entering,car,gate,active,p);
            try {
                if(legacy) FreeSpaceVerifier.verify(proof,stop,sequence,entering,car,gate,active);
                else FreeSpaceVerifier.verifyTransit(proof,stop,sequence,entering,car,gate,active);
                var refined=TransitPathRefinement.choose(proof,active,min,max,length,legacy);
                if(refined!=null) return refined;
            } catch(IllegalArgumentException ignored) { }
        }
        return null;
    }
}
