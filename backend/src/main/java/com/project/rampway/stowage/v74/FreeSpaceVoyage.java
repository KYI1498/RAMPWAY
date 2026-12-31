package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;

/** Virtual-only event order search. Actual state changes only through confirm(). */
public final class FreeSpaceVoyage {
    public record Replay(String fixtureHash,String scheduleHash,List<FreeSpaceAccess.Proof> events,String status,int eventAttempts,int pathEdges,long elapsedNanos) {
        public Replay {events=List.copyOf(events);}
    }
    public record OrderResult(List<FreeSpaceAccess.Proof> events,String status,int attempts,int pathEdges,Set<Long> remainingIds) {
        public OrderResult {events=List.copyOf(events);remainingIds=Set.copyOf(remainingIds);}
    }
    public record PassageStep(int stop,int sequence,boolean entering,long vehicleId,List<Long> beforeIds,
                              List<Long> afterIds,String beforeStopStatus,String pathStatus,
                              List<ZonePlan.Point> waypoints) {}
    static final class Budget {int attempts,edges;final int maxEvents,maxNodes,maxEdges;final PathMemo memo;
        Budget(int e,int n,int x){this(e,n,x,new PathMemo(true,false,2048));}
        Budget(int e,int n,int x,PathMemo memo){maxEvents=e;maxNodes=n;maxEdges=x;this.memo=memo;}}
    record Failure(int stop,long id,boolean entering,String reason,int sequence,int attempt,Set<Long> liveIds){
        Failure { liveIds=Set.copyOf(liveIds); }
        Failure(int stop,long id,boolean entering,String reason){ this(stop,id,entering,reason,-1,0,Set.of()); }
    }
    private static final ThreadLocal<Failure> failure=new ThreadLocal<>();
    static Failure lastFailure(){return failure.get();}
    private FreeSpaceVoyage() { }
    /** Reconstruct the virtual corridor state from independently checked event proofs. */
    static List<PassageStep> describePassage(Collection<Car> initial,List<FreeSpaceAccess.Proof> events,
                                             FreeSpaceAccess.Gate gate) {
        var live=new TreeMap<Long,Car>();initial.forEach(c->live.put(c.v().id(),c));
        var atStop=new TreeMap<Long,Car>();int stop=-1;
        var steps=new ArrayList<PassageStep>();
        for(var event:events) {
            if(stop!=event.stop()){stop=event.stop();atStop=new TreeMap<>(live);}
            var car=event.vehicle();
            String beforeStop=event.entering()?"N/A":FreeSpaceAccess.plan(stop,event.sequence(),false,car,gate,
                    atStop.values(),5000,30000).status();
            var before=List.copyOf(live.keySet());
            FreeSpaceVerifier.verify(event,stop,event.sequence(),event.entering(),car,gate,live.values());
            if(event.entering())live.put(car.v().id(),car);else check(live.remove(car.v().id())!=null,"NOT_ON_DECK");
            steps.add(new PassageStep(stop,event.sequence(),event.entering(),car.v().id(),before,
                    List.copyOf(live.keySet()),beforeStop,"VALID_PLAN",event.waypoints()));
        }
        return List.copyOf(steps);
    }
    static boolean order(int stop,boolean entering,List<Car> pending,TreeMap<Long,Car> live,
                                 List<FreeSpaceAccess.Proof> proof,FreeSpaceAccess.Gate gate,Budget budget,boolean backtrack) {
        if(pending.isEmpty())return true;
        record Candidate(Car car, FreeSpaceAccess.Search path) { }
        var sorted=new ArrayList<>(pending);
        sorted.sort(entering?Comparator.comparingDouble(Car::z).reversed().thenComparingLong(x->x.v().id())
                :Comparator.comparingDouble(Car::z).thenComparingLong(x->x.v().id()));
        // Probe the current state once and try immediately traversable vehicles first. This
        // makes the order depend on actual clearance/path checks instead of z alone; failed
        // paths remain candidates after the open-path group so they can become reachable later.
        var candidates=new ArrayList<Candidate>();
        for (var car : sorted) {
            var path=budget.memo.plan(stop,proof.size(),entering,car,gate,live.values(),
                    budget.maxNodes,budget.maxEdges,proof);
            budget.edges+=path.edges();
            candidates.add(new Candidate(car,path));
        }
        candidates.sort(Comparator.comparing((Candidate c)->c.path().proof()==null)
                .thenComparing(entering?Comparator.comparingDouble((Candidate c)->-c.car().z())
                        :Comparator.comparingDouble(c->c.car().z()))
                .thenComparingLong(c->c.car().v().id()));
        for(var candidate:candidates) {
            if (budget.attempts >= budget.maxEvents) return false;
            budget.attempts++;
            if(candidate.path().proof()==null) {
                failure.set(new Failure(stop,candidate.car().v().id(),entering,candidate.path().status(),
                        proof.size(),budget.attempts,live.keySet()));
                if(!backtrack)return false;
                continue;
            }
            var car=candidate.car();var path=candidate.path();
            FreeSpaceVerifier.verify(path.proof(),stop,proof.size(),entering,car,gate,live.values());
            if(entering)live.put(car.v().id(),car);else live.remove(car.v().id());proof.add(path.proof());
            var rest=new ArrayList<>(pending);rest.remove(car);
            if(order(stop,entering,rest,live,proof,gate,budget,backtrack))return true;
            proof.removeLast();if(entering)live.remove(car.v().id());else live.put(car.v().id(),car);
            if(!backtrack)return false;
        }
        return false;
    }
    /** Plans only discharges due now against a copy of actual occupancy; no real removal occurs. */
    public static OrderResult planUnload(int stop,Collection<Car> actual,FreeSpaceAccess.Gate gate,
                                         boolean backtracking,int eventBudget,int nodeBudget,int edgeBudget) {
        if(eventBudget<1||nodeBudget<2||edgeBudget<1)throw new IllegalArgumentException("INVALID_BUDGET");
        var live=new TreeMap<Long,Car>();for(var c:actual){
            check(c.v().board()<=stop && c.v().exit()>=stop,"FIXED_CONFLICT");
            check(live.put(c.v().id(),c)==null,"DUPLICATE_OCCUPANCY");
        }
        var due=live.values().stream().filter(c->c.v().exit()==stop).toList();var events=new ArrayList<FreeSpaceAccess.Proof>();
        var budget=new Budget(eventBudget,nodeBudget,edgeBudget);boolean ok=order(stop,false,due,live,events,gate,budget,backtracking);
        return new OrderResult(events,ok?"VALID_ORDER":budget.attempts>=eventBudget?"ORDER_SEARCH_EXHAUSTED":"NO_PATH_FOUND",budget.attempts,budget.edges,live.keySet());
    }
    public static Replay replay(Fixture fixture,Schedule schedule,FreeSpaceAccess.Gate gate,
                                boolean backtracking,int eventBudget,int nodeBudget,int edgeBudget) {
        return replay(fixture,schedule,gate,backtracking,eventBudget,nodeBudget,edgeBudget,new PathMemo(true,false,2048));
    }
    static Replay replay(Fixture fixture,Schedule schedule,FreeSpaceAccess.Gate gate,
                         boolean backtracking,int eventBudget,int nodeBudget,int edgeBudget,PathMemo memo) {
        failure.remove();long start=System.nanoTime();check(fixture.initial().cars().isEmpty()&&schedule.frames().size()==fixture.visits().size(),"INITIAL_OR_HORIZON");
        var manifest=new TreeMap<Long,com.project.rampway.stowage.v74.StowageEngine.Vehicle>();for(var v:fixture.requests())check(manifest.put(v.id(),v)==null,"DUPLICATE");
        var live=new TreeMap<Long,Car>();var loaded=new HashSet<Long>();var discharged=new HashSet<Long>();var proofs=new ArrayList<FreeSpaceAccess.Proof>();var budget=new Budget(eventBudget,nodeBudget,edgeBudget,memo);
        for(var stop:fixture.visits()){
            int i=stop.order();var frame=schedule.frames().get(i);var expected=new TreeMap<Long,Car>();
            for(var c:frame.cars()){
                check(c.v().equals(manifest.get(c.v().id())) && c.v().board()<=i && c.v().exit()>i && expected.put(c.v().id(),c)==null,"FRAME_MANIFEST");
                ZoneReplay.parked(c,frame.grid());
            }
            var required=new TreeSet<Long>();for(var v:manifest.values())if(v.board()<=i&&v.exit()>i)required.add(v.id());
            check(required.equals(expected.keySet()),"FRAME_MISSING_ID");
            for(var a:frame.cars())for(var b:frame.cars())if(a.v().id()!=b.v().id())check(ZoneReplay.gap(a,b)>=600,"PARK_CLEARANCE");
            check(LoadingGroupPolicy.DEFAULT.allows(frame.cars().stream().map(Car::v).toList()) && frame.cars().stream().mapToDouble(c->c.v().kg()).sum()<=175277,"GROUP_OR_WEIGHT");
            var off=live.values().stream().filter(c->c.v().exit()==i).toList();
            if(!order(i,false,off,live,proofs,gate,budget,backtracking))return new Replay(fixture.fingerprint(),schedule.fingerprint(),proofs,budget.attempts>=eventBudget?"ORDER_SEARCH_EXHAUSTED":"NO_PATH_FOUND_UNLOAD",budget.attempts,budget.edges,System.nanoTime()-start);
            for(var c:off)check(discharged.add(c.v().id()),"DUPLICATE_UNLOAD");
            for(var c:live.values())check(c.equals(expected.get(c.v().id())),"FIXED_CONFLICT");
            var on=expected.values().stream().filter(c->c.v().board()==i).toList();
            if(!order(i,true,on,live,proofs,gate,budget,backtracking))return new Replay(fixture.fingerprint(),schedule.fingerprint(),proofs,budget.attempts>=eventBudget?"ORDER_SEARCH_EXHAUSTED":"NO_PATH_FOUND_LOAD",budget.attempts,budget.edges,System.nanoTime()-start);
            for(var c:on)check(loaded.add(c.v().id()),"DUPLICATE_LOAD");
            check(live.equals(expected),"ACTIVE_IDS");
        }
        check(live.isEmpty() && loaded.equals(manifest.keySet()) && discharged.equals(loaded),"TERMINAL");
        return new Replay(fixture.fingerprint(),schedule.fingerprint(),proofs,"VALID_PLAN",budget.attempts,budget.edges,System.nanoTime()-start);
    }
    /** Existing witness is first replayed by the original verifier, then independently reverified. */
    public static Replay importLegacy(Fixture fixture,Schedule schedule,Evidence old,FreeSpaceAccess.Gate gate) {
        long start=System.nanoTime();ZoneReplay.replay(fixture,schedule,old);
        var live=new TreeMap<Long,Car>();var result=new ArrayList<FreeSpaceAccess.Proof>();
        for(var move:old.moves()){
            var car=move.car();var proof=FreeSpaceAccess.proof(move.stop(),result.size(),move.entering(),car,gate,live.values(),move.path());
            try{FreeSpaceVerifier.verify(proof,move.stop(),result.size(),move.entering(),car,gate,live.values());}
            catch(IllegalArgumentException ex){return new Replay(fixture.fingerprint(),schedule.fingerprint(),result,"LEGACY_COMPATIBILITY_REJECT:"+ex.getMessage(),result.size(),0,System.nanoTime()-start);}
            result.add(proof);if(move.entering())live.put(car.v().id(),car);else live.remove(car.v().id());
        }
        check(live.isEmpty(),"TERMINAL");return new Replay(fixture.fingerprint(),schedule.fingerprint(),result,"VALID_PLAN",result.size(),0,System.nanoTime()-start);
    }
    /** Independently reconstruct the entire event ledger without calling the planner. */
    public static void verifyReplay(Fixture fixture,Schedule schedule,Replay replay) {
        verifyReplay(fixture,schedule,replay,FreeSpaceAccess.Gate.defaultGate());
    }
    public static void verifyReplay(Fixture fixture,Schedule schedule,Replay replay,FreeSpaceAccess.Gate gate) {
        check(replay.status().equals("VALID_PLAN") && replay.fixtureHash().equals(fixture.fingerprint())
                && replay.scheduleHash().equals(schedule.fingerprint()),"REPLAY_FINGERPRINT");
        check(fixture.initial().cars().isEmpty() && schedule.frames().size()==fixture.visits().size(),"INITIAL_OR_HORIZON");
        var manifest=new TreeMap<Long,com.project.rampway.stowage.v74.StowageEngine.Vehicle>();for(var v:fixture.requests())check(manifest.put(v.id(),v)==null,"DUPLICATE_MANIFEST");
        var active=new TreeMap<Long,Car>();var loaded=new HashSet<Long>();var unloaded=new HashSet<Long>();int cursor=0;
        for(var visit:fixture.visits()){
            int stop=visit.order();var frame=schedule.frames().get(stop);boolean loadedAtStop=false;
            while(cursor<replay.events().size() && replay.events().get(cursor).stop()==stop){
                var event=replay.events().get(cursor);var car=event.vehicle();var v=car.v();
                check(v.equals(manifest.get(v.id())),"EVENT_MANIFEST");
                if(event.entering()){
                    check(v.board()==stop && loaded.add(v.id()) && !active.containsKey(v.id()),"LOAD_ORDER");
                    check(active.values().stream().noneMatch(x->x.v().exit()<=stop),"UNCONFIRMED_UNLOAD");loadedAtStop=true;
                }else check(!loadedAtStop && v.exit()==stop && unloaded.add(v.id()) && car.equals(active.get(v.id())),"UNLOAD_ORDER");
                FreeSpaceVerifier.verify(event,stop,cursor,event.entering(),car,gate,active.values());
                if(event.entering())active.put(v.id(),car);else active.remove(v.id());cursor++;
            }
            var expected=new TreeMap<Long,Car>();for(var car:frame.cars()){
                check(car.v().equals(manifest.get(car.v().id())) && car.v().board()<=stop && stop<car.v().exit()
                        && expected.put(car.v().id(),car)==null,"FRAME_MANIFEST");ZoneReplay.parked(car,frame.grid());
                for(var other:frame.cars())if(other.v().id()!=car.v().id())check(ZoneReplay.gap(car,other)>=600,"PARK_CLEARANCE");
            }
            var required=new TreeSet<Long>();for(var v:manifest.values())if(v.board()<=stop&&stop<v.exit())required.add(v.id());
            check(required.equals(expected.keySet())&&active.equals(expected),"FIXED_OR_ACTIVE_CONFLICT");
            check(LoadingGroupPolicy.DEFAULT.allows(frame.cars().stream().map(Car::v).toList()) && frame.cars().stream().mapToDouble(c->c.v().kg()).sum()<=175277,"GROUP_OR_WEIGHT");
        }
        check(cursor==replay.events().size()&&active.isEmpty()&&loaded.equals(manifest.keySet())&&unloaded.equals(loaded),"TERMINAL");
    }
    /** No predicted event changes the real ledger; callers explicitly confirm each event. */
    public static final class Execution {
        private final List<FreeSpaceAccess.Proof> events;private final TreeMap<Long,Car> active=new TreeMap<>();private int cursor;
        public Execution(Fixture fixture,Schedule schedule,Replay replay){this(fixture,schedule,replay,FreeSpaceAccess.Gate.defaultGate());}
        public Execution(Fixture fixture,Schedule schedule,Replay replay,FreeSpaceAccess.Gate gate){verifyReplay(fixture,schedule,replay,gate);events=replay.events();}
        public Map<Long,Car> actual(){return Map.copyOf(active);}
        public void confirm(FreeSpaceAccess.Proof event){
            check(cursor<events.size()&&events.get(cursor).equals(event),"HOLD_EVENT_ORDER");
            FreeSpaceVerifier.verify(event,event.stop(),cursor,event.entering(),event.vehicle(),event.gate(),active.values());
            if(event.entering())active.put(event.vehicle().v().id(),event.vehicle());else active.remove(event.vehicle().v().id());cursor++;
        }
        public boolean complete(){return cursor==events.size()&&active.isEmpty();}
    }
}


