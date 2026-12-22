package com.project.rampway.stowage.v74.space;

import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.geometry.V681Layout;
import com.project.rampway.stowage.v74.geometry.V68Layout;
import com.project.rampway.stowage.v74.model.VehicleGroup;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.MassWeightedBalanceEvaluator;
import com.project.rampway.stowage.v74.validation.FixedPlacementValidator;

import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import static com.project.rampway.stowage.v74.voyage.MultiStopPlanner.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.project.rampway.stowage.v74.StowageEngine.Placement;

/** Certification for a static candidate-B reservation fixture, not operational authorization. */
public final class ReservationWitness {
    private ReservationWitness() {}
    public record Fixture(String name,long seed,String revision,String profile,List<Stop> visits,State initial) {
        public Fixture {
            visits=List.copyOf(visits);
            check(!visits.isEmpty() && !revision.isBlank(),"EMPTY_ROUTE");
            var ids=new HashSet<Long>();
            for(var p:initial.cars()) check(ids.add(p.vehicle().id()),"INITIAL_DUPLICATE");
            for(int i=0;i<visits.size();i++) {
                var stop=visits.get(i);
                check(stop.order()==i,"VISIT_ORDER");
                for(var v:stop.requests()) check(ids.add(v.id()) && v.board()==i && v.exit()<visits.size(),"ID_OD");
            }
        }
        public List<Vehicle> requests(){return visits.stream().flatMap(s->s.requests().stream()).toList();}
        public String fingerprint(){return hash(policy()+"|"+this);}
    }
    public record Visit(List<Long> off,List<Long> on,State departure) {
        public Visit {off=List.copyOf(off);on=List.copyOf(on);}
    }
    public record Proof(String fixtureHash,List<Visit> visits) {
        public Proof {visits=List.copyOf(visits);}
        public String fingerprint(){return hash(this);}
    }
    public record Metrics(double peakEw,double meanEw,double maxE,double maxMx,double maxMz,int worst,int fixed) {}
    public static String policy() {
        var d=V681Layout.deck(1,List.of(2500));
        return "straight-v711/y=0/yaw=0/"+d+"/"+V681Layout.casing(d)+"/"+V68Layout.historical(d)+"/"+LoadingGroupPolicy.DEFAULT;
    }
    public static String hash(Object x) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(x.toString().getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException ex){throw new AssertionError(ex);}
    }
    public static void check(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    public static Proof capture(Fixture f,List<State> departures) {
        var log=new ArrayList<Visit>();
        State previous=f.initial();
        for(var s:departures) {
            var prior=previous.ids();var now=s.ids();
            var off=previous.cars().stream().filter(p->!now.contains(p.vehicle().id()))
                .sorted(Comparator.comparingDouble(Placement::z)).map(p->p.vehicle().id()).toList();
            var on=s.cars().stream().filter(p->!prior.contains(p.vehicle().id()))
                .sorted(Comparator.comparingDouble(Placement::z).reversed()).map(p->p.vehicle().id()).toList();
            log.add(new Visit(off,on,s)); previous=s;
        }
        return new Proof(f.fingerprint(),log);
    }
    private static Map<Long,Placement> index(State s) {
        var result=new TreeMap<Long,Placement>();
        for(var p:s.cars()) check(result.put(p.vehicle().id(),p)==null,"DUPLICATE");
        return result;
    }
    /** Rebuild occupancy from events, never use a planner feasibility flag. */
    public static Metrics replay(Fixture f,Proof proof) {
        check(proof.fixtureHash.equals(f.fingerprint()),"STALE_REVISION");
        check(proof.visits.size()==f.visits.size(),"INCOMPLETE_ROUTE");
        var all=new TreeMap<Long,Vehicle>();
        var loaded=new HashSet<Long>();var removed=new HashSet<Long>();
        for(var p:f.initial.cars()) {all.put(p.vehicle().id(),p.vehicle());loaded.add(p.vehicle().id());}
        for(var v:f.requests()) all.put(v.id(),v);
        State before=f.initial;
        FixedPlacementValidator.validate(before,0);
        double peak=0,sum=0,maxE=0,mx=0,mz=0;
        int worst=0,fixed=0;
        for(int i=0;i<proof.visits.size();i++) {
            var event=proof.visits.get(i);
            var live=index(before);
            var after=event.departure;
            var positions=index(after);
            for(long id:event.off) {
                var p=live.get(id);
                check(p!=null && p.vehicle().exit()==i && removed.add(id),"EARLY_OR_DUPLICATE_UNLOAD");
                for(var q:live.values()) check(p.lane()!=q.lane() || p.z()<=q.z(),"BLOCKED_UNLOAD");
                live.remove(id);
            }
            for(var p:live.values()) {
                var q=positions.get(p.vehicle().id());
                check(p.vehicle().exit()>i && q!=null && q.vehicle().equals(p.vehicle()) && p.lane()==q.lane()
                    && p.x()==q.x() && p.z()==q.z() && before.layout().widths().get(p.lane()).equals(after.layout().widths().get(q.lane()))
                    && before.layout().centers().get(p.lane()).equals(after.layout().centers().get(q.lane())),"FIXED_CONFLICT");
                fixed++;
            }
            for(long id:event.on) {
                var p=positions.get(id);
                check(p!=null && p.vehicle().equals(all.get(id)) && p.vehicle().board()==i && loaded.add(id),"INVALID_LOAD");
                for(var q:live.values()) check(p.lane()!=q.lane() || p.z()<q.z(),"BLOCKED_ENTRY");
                live.put(id,p);
            }
            var expected=new TreeSet<Long>();
            for(var v:all.values()) if(v.board()<=i && i<v.exit()) expected.add(v.id());
            check(expected.equals(live.keySet()) && expected.equals(positions.keySet()),"ACTIVE_IDS");
            FixedPlacementValidator.transition(before,after,Set.copyOf(event.off),f.visits.get(i).requests());
            FixedPlacementValidator.validate(after,i);
            var b=physical(after,i);
            if(b.weightedScore()>peak){peak=b.weightedScore();worst=i;}
            sum+=b.weightedScore(); maxE=Math.max(maxE,b.centerScore());
            mx=Math.max(mx,Math.abs(b.mxKgM()));mz=Math.max(mz,Math.abs(b.mzKgM()));
            before=after;
        }
        check(before.cars().isEmpty() && loaded.equals(all.keySet()) && removed.equals(loaded),"TERMINAL_LEDGER");
        return new Metrics(peak,sum/Math.max(1,proof.visits.size()-1),maxE,mx,mz,worst,fixed);
    }
    public static MassWeightedBalanceEvaluator.Segment physical(State s,int order) {
        double w=0,mx=0,mz=0;
        var counts=new EnumMap<VehicleGroup,Integer>(VehicleGroup.class);
        for(var p:s.cars()) {
            var v=p.vehicle();
            double left=p.x()-v.width()/2d,right=p.x()+v.width()/2d;
            double low=p.z()-v.length()/2d,high=p.z()+v.length()/2d;
            check(left>=-5800 && right<=5800 && low>=6600 && high<=49600,"WALL");
            check(right<=-1400 || left>=1400 || high<=41900,"CASING");
            check(v.height()<=HeightZoneProfile.JOB.openMaxHeightMm && (high<=HeightZoneProfile.JOB.heightBoundaryMm || v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm),"HEIGHT");
            check(p.x()==s.layout().centers().get(p.lane()) && v.width()<=s.layout().widths().get(p.lane()),"LANE");
            for(var q:s.cars()) if(p!=q) {
                var t=q.vehicle();
                check(Math.abs(p.x()-q.x())>=(v.width()+t.width())/2d+600 ||
                      Math.abs(p.z()-q.z())>=(v.length()+t.length())/2d+600,"CLEARANCE");
                if(p.lane()==q.lane() && p.z()<q.z()) check(v.exit()<=t.exit(),"UNLOAD_ORDER");
            }
            counts.merge(VehicleGroup.of(v.type()),1,Integer::sum);
            w+=v.kg();mx+=v.kg()*p.x()/1000;mz+=v.kg()*(p.z()-28100)/1000;
        }
        int h=counts.getOrDefault(VehicleGroup.HEAVY_SPECIAL,0),t=counts.getOrDefault(VehicleGroup.TANKER,0);
        check(counts.getOrDefault(VehicleGroup.MEDIUM_TRUCK,0)<=12 && counts.getOrDefault(VehicleGroup.MIXER,0)<=4
              && (h==0?t<=3:h+t<=2),"GROUP");
        var b=s.balance(order);
        double e=w==0?0:Math.hypot(mx/6.4,mz/22.1)/w;
        check(w<=175277 && Math.abs(w-b.weightKg())<1e-6 && Math.abs(mx-b.mxKgM())<1e-6
            && Math.abs(mz-b.mzKgM())<1e-6 && Math.abs(e-b.centerScore())<1e-10
            && Math.abs(e*w/175277-b.weightedScore())<1e-10,"MASS_MOMENT");
        return b;
    }
}

