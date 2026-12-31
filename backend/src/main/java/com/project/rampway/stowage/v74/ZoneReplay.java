package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.project.rampway.stowage.v74.StowageEngine.Placement;

/** Reconstruct every event from the immutable manifest, without calling the path finder. */
public final class ZoneReplay {
    public static double gap(Car a,Car b) {
        return Math.max(Math.abs(a.x()-b.x())-(a.v().width()+b.v().width())/2d,
            Math.abs(a.z()-b.z())-(a.v().length()+b.v().length())/2d);
    }
    public static void parked(Car a,Grid grid) {
        double lo=a.lo(),hi=a.hi();var v=a.v();
        check(a.left()>=-5800 && a.right()<=5800 && lo>=6600 && hi<=49600,"PARK_BOUNDS");
        check(v.height()<=HeightZoneProfile.JOB.openMaxHeightMm && (v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm || hi<=HeightZoneProfile.JOB.heightBoundaryMm),"HEIGHT");
        check(a.left()>=1400 || a.right()<=-1400 || hi<=41900,"CASING");
        double cursor=lo;
        for(var l:a.occupied()) {
            boolean inBow=!grid.bow().isEmpty() && l.zone().equals(grid.bow().getFirst().zone())
                    && l.start()==grid.bow().getFirst().start() && l.end()==grid.bow().getFirst().end();
            boolean inStern=!grid.stern().isEmpty() && l.zone().equals(grid.stern().getFirst().zone())
                    && l.start()==grid.stern().getFirst().start() && l.end()==grid.stern().getFirst().end();
            boolean physicalDynamic=l.id().startsWith("DYNAMIC:"+v.id()+":") && l.x()==a.x()
                    && l.width()>=v.width() && (inBow || inStern);
            check(((grid.bow().contains(l)||grid.stern().contains(l)) || physicalDynamic) && l.x()==a.x()
                && l.width()>=v.width() && l.start()<=cursor && l.end()>cursor && cursor<hi,"OCCUPIED_SIGNATURE");
            cursor=Math.min(hi,l.end());
        }
        check(cursor==hi,"BRIDGE");
    }
    public static void sweep(Move m,Grid g,Collection<Car> others) {
        var a=m.car();var v=a.v();
        var pts=m.entering()?m.path():m.path().reversed();
        check(pts.size()>=2,"ACCESS_UNVERIFIED");
        var entry=pts.getFirst();var last=pts.getLast();
        check(entry.z()==-v.length()/2d && last.x()==a.x() && last.z()==a.z(),"PATH_ENDPOINT");
        check(g.bow().stream().anyMatch(l->l.width()>=v.width() && l.x()==entry.x()
            && m.edge().equals(l.id()+"->"+a.occupied().getLast().id())),"EDGE_WIDTH");
        double min=Double.POSITIVE_INFINITY;
        for(int i=1;i<pts.size();i++) {
            var p=pts.get(i-1);var q=pts.get(i);
            double dz=q.z()-p.z(),dx=Math.abs(q.x()-p.x());
            check(dz>0 && (dx==0 || p.z()>=v.length()/2d && dz>=Math.max(v.length(),2*dx)),"TRANSITION_LENGTH");
            double right=Math.max(p.x(),q.x())+v.width()/2d,left=Math.min(p.x(),q.x())-v.width()/2d;
            double low=p.z()-v.length()/2d,high=q.z()+v.length()/2d;
            check(left>=-5800 && right<=5800 && high<=49600 && (i==1 || low>=0),"SWEEP_WALL");
            check(high<=41900 || left>=1400 || right<=-1400,"SWEEP_CASING");
            check(v.height()<=HeightZoneProfile.JOB.openMaxHeightMm && (v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm || high<=HeightZoneProfile.JOB.heightBoundaryMm),"SWEEP_HEIGHT");
            for(var b:others) if(b.v().id()!=v.id()) {
                double sx=Math.abs((left+right)/2-b.x())-(right-left+b.v().width())/2;
                double sz=Math.abs((low+high)/2-b.z())-(high-low+b.v().length())/2;
                double dist=Math.max(sx,sz);
                check(dist>=600-1e-8,m.entering()?"BLOCKED_ENTRY":"BLOCKED_UNLOAD");
                min=Math.min(min,dist);
            }
        }
        check(min==m.gap() || Math.abs(min-m.gap())<1e-7,"GAP_EVIDENCE");
    }
    public static void replay(Fixture f,Schedule plan,Evidence proof) {
        check(f.initial().cars().isEmpty() && plan.frames().size()==f.visits().size(),"INITIAL_OR_HORIZON");
        var manifest=new TreeMap<Long,Vehicle>();
        for(var v:f.requests())check(manifest.put(v.id(),v)==null,"ID");
        var live=new TreeMap<Long,Car>();
        var on=new HashSet<Long>();var off=new HashSet<Long>();
        var scores=value(plan);int index=0,fixed=0;
        Grid arrival=null;
        for(var visit:f.visits()) {
            int i=visit.order();var frame=plan.frames().get(i);var g=frame.grid();
            boolean entering=false;int seq=0;
            while(index<proof.moves().size() && proof.moves().get(index).stop()==i) {
                var m=proof.moves().get(index++);var a=m.car();var v=a.v();long id=v.id();
                check(m.index()==seq++ && v.equals(manifest.get(id)),"EVENT");
                if(m.entering()) {
                    check(v.board()==i && on.add(id) && !live.containsKey(id),"LOAD");
                    if(!entering)check(live.values().stream().noneMatch(b->b.v().exit()<=i),"UNCONFIRMED");
                    entering=true;
                    parked(a,g);sweep(m,g,live.values());live.put(id,a);
                } else {
                    check(!entering && v.exit()==i && off.add(id) && a.equals(live.get(id)),"UNLOAD");
                    sweep(m,arrival,live.values());live.remove(id);
                }
            }
            var expected=new TreeSet<Long>();
            for(var v:manifest.values())if(v.board()<=i && i<v.exit())expected.add(v.id());
            check(expected.equals(live.keySet()) && expected.equals(frame.ids()) && frame.cars().size()==live.size(),"ACTIVE_IDS");
            var ps=new ArrayList<Placement>();
            for(var a:frame.cars()) {
                check(a.equals(live.get(a.v().id())),"FIXED_CONFLICT");parked(a,g);
                if(a.v().board()<i)fixed++;
                for(var b:frame.cars())if(a!=b)check(gap(a,b)>=600,"CLEARANCE");
                ps.add(new Placement(a.v(),a.originalLane(),a.x(),a.z(),null));
            }
            check(LoadingGroupPolicy.DEFAULT.allows(frame.cars().stream().map(Car::v).toList()),"GROUP");
            var b=MassWeightedBalanceEvaluator.evaluate(V681Layout.deck(1,List.of(2500)),ps,175277,List.of(i)).segments().getFirst();
            var leg=scores.legs().get(i);
            check(b.weightKg()<=175277 && b.weightKg()==leg.kg() && Math.abs(b.mxKgM()-leg.mx())<1e-6
                && Math.abs(b.mzKgM()-leg.mz())<1e-6 && Math.abs(b.weightedScore()-leg.ew())<1e-10
                && Math.abs(b.centerScore()-leg.e())<1e-10,"WEIGHT_OR_SCORE");
            arrival=g;
        }
        check(live.isEmpty() && on.equals(manifest.keySet()) && on.equals(off) && fixed==proof.fixed()
              && index==proof.moves().size(),"FINAL");
    }
    /** Single-event execution: delays preserve the actual ledger; no automatic partial replanning. */
    public static final class Execution {
        private final List<Move> moves;
        private int cursor;
        private final Map<Long,Car> active=new TreeMap<>();
        public Execution(Fixture f,Schedule plan,Evidence evidence) {
            replay(f,plan,evidence);moves=evidence.moves();
        }
        public Map<Long,Car> actual(){return Map.copyOf(active);}
        public void confirm(Move event) {
            check(cursor<moves.size() && event.equals(moves.get(cursor)),"HOLD_EVENT_ORDER");
            if(event.entering())active.put(event.car().v().id(),event.car());
            else active.remove(event.car().v().id());
            cursor++;
        }
        public void finish(int stop) {check(cursor==moves.size() || moves.get(cursor).stop()>stop,"HOLD_PENDING");}
        /** Rebind a certified suffix only at a completed visit. Already executed
         * steps, path evidence and the true residual ledger must still match. */
        public Execution resume(Fixture fixture,int completed,Schedule previous,Schedule next,Evidence proof) {
            finish(completed);
            check(cursor==0 || moves.get(cursor-1).stop()<=completed,"HOLD_PARTIAL");
            check(previous.frames().subList(0,completed+1).equals(next.frames().subList(0,completed+1)),"HOLD_PREFIX");
            var replacement=new Execution(fixture,next,proof);
            for(int i=0;i<cursor;i++)replacement.confirm(moves.get(i));
            check(active.equals(replacement.active),"HOLD_SNAPSHOT");
            replacement.finish(completed);
            return replacement;
        }
        public boolean complete(){return cursor==moves.size() && active.isEmpty();}
    }
}

