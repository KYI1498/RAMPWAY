package com.project.rampway.stowage.v74;
import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;

/** Root-only bounded partial allocation. Occupancy is overlap of [board, exit). */
public final class PartialPlacementSearch {
    public record Result(Schedule schedule,FreeSpaceVoyage.Replay replay,String status,int expanded,int staticPruned,int complete,int checked,long elapsedNanos,
                         String failureVehicleId,String failureReason,int invalidPosePruned,int collisionPruned,int groupOrWeightPruned) { }
    private record State(int index,List<Car> cars,int accessRisk) { }
    /** Soft, conservative-looking ordering only: this is not a path verdict or pruning proof. */
    private static int futureAccessRisk(List<Car> cars) {
        int risk=0;
        for(var target:cars)for(var blocker:cars) {
            if(target==blocker || blocker.v().board()>=target.v().exit() || blocker.v().exit()<=target.v().exit())continue;
            double lateral=Math.abs(target.x()-blocker.x())-(target.v().width()+blocker.v().width())/2d;
            if(lateral<600 && blocker.hi()+600<=target.lo())risk++;
        }
        return risk;
    }
    private PartialPlacementSearch() { }
    /** Candidate generation runs only on an uncommitted planning copy, never on an execution ledger. */
    public static Map<Long,List<Car>> candidates(Schedule baseline,int[] zOffsets,int maxPerVehicle) {
        if(maxPerVehicle<1)throw new IllegalArgumentException("INVALID_CANDIDATE_LIMIT");
        var result=new LinkedHashMap<Long,List<Car>>();var grids=baseline.frames().stream().map(Frame::grid).toList();
        for(var current:ZonePlan.bookings(baseline)) {
            var g=grids.get(current.v().board());var options=new LinkedHashSet<Car>();options.add(current);
            var lanes=new ArrayList<>(g.all());lanes.sort(Comparator.comparingDouble(l->Math.abs(l.x()-current.x())));
            for(var lane:lanes) {
                if(lane.width()<current.v().width())continue;
                for(int offset:zOffsets)try {
                    int ordinal=lane.zone().equals("S")?g.stern().indexOf(lane):g.bow().indexOf(lane);
                    var alt=ZonePlan.car(g,current.v(),lane.x(),current.z()+offset,ordinal);
                    for(int t=current.v().board();t<current.v().exit();t++)ZoneReplay.parked(alt,grids.get(t));
                    options.add(alt);if(options.size()>=maxPerVehicle)break;
                }catch(IllegalArgumentException ignored) { }
                if(options.size()>=maxPerVehicle)break;
            }
            result.put(current.v().id(),List.copyOf(options));
        }
        return Map.copyOf(result);
    }
    public static Result search(Fixture fixture,Grid grid,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
                                Map<Long,List<Car>> choices,int beamWidth,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget) {
        return searchAcross(fixture,Collections.nCopies(fixture.visits().size(),grid),order,choices,beamWidth,maxExpanded,eventBudget,nodeBudget,edgeBudget);
    }
    public static Result searchAcross(Fixture fixture,List<Grid> grids,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
                                      Map<Long,List<Car>> choices,int beamWidth,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget) {
        long start=System.nanoTime();if(beamWidth<1||maxExpanded<1||grids.size()!=fixture.visits().size())throw new IllegalArgumentException("INVALID_BUDGET_OR_GRIDS");
        var seenIds=new HashSet<Long>();for(var v:order)check(seenIds.add(v.id()),"DUPLICATE_INPUT");
        check(seenIds.equals(fixture.requests().stream().map(v->v.id()).collect(java.util.stream.Collectors.toSet())),"INPUT_MISMATCH");
        var beam=new ArrayList<State>();beam.add(new State(0,List.of(),0));int expanded=0,pruned=0,complete=0,checked=0;
        int invalidPosePruned=0,collisionPruned=0,groupOrWeightPruned=0;
        for(var v:order) {
            var next=new ArrayList<State>();
            int invalidBefore=invalidPosePruned,collisionBefore=collisionPruned,groupBefore=groupOrWeightPruned;
            var options=choices.getOrDefault(v.id(),List.of());
            expansion:
            for(var p:options)for(var state:beam) {
                if(expanded>=maxExpanded)return new Result(null,null,"SEARCH_BUDGET_EXHAUSTED",expanded,pruned,complete,checked,System.nanoTime()-start,
                        String.valueOf(v.id()),"SEARCH_BUDGET_EXHAUSTED",invalidPosePruned,collisionPruned,groupOrWeightPruned);
                expanded++;if(!v.equals(p.v())){pruned++;invalidPosePruned++;continue;}
                try{for(int i=v.board();i<v.exit();i++)ZoneReplay.parked(p,grids.get(i));}catch(IllegalArgumentException ex){pruned++;invalidPosePruned++;continue;}
                boolean blocked=false;
                for(var q:state.cars())if(v.board()<q.v().exit()&&q.v().board()<v.exit()&&ZoneReplay.gap(p,q)<600){blocked=true;break;}
                if(blocked){pruned++;collisionPruned++;continue;}
                var candidate=new ArrayList<>(state.cars());candidate.add(p);boolean allowed=true;
                for(var stop:fixture.visits()){
                    int i=stop.order();var active=candidate.stream().filter(c->c.v().board()<=i&&i<c.v().exit()).toList();
                    if(!LoadingGroupPolicy.DEFAULT.allows(active.stream().map(Car::v).toList())||active.stream().mapToDouble(c->c.v().kg()).sum()>175277){allowed=false;break;}
                }
                if(!allowed){pruned++;groupOrWeightPruned++;continue;}
                next.add(new State(state.index()+1,List.copyOf(candidate),futureAccessRisk(candidate)));
                if(next.size()>=beamWidth*4)break expansion;
            }
            next.sort(Comparator.comparingInt(State::accessRisk));
            beam=new ArrayList<>(next.subList(0,Math.min(beamWidth,next.size())));if(beam.isEmpty()) {
                String reason=choices.getOrDefault(v.id(),List.of()).isEmpty()?"NO_STATIC_POSES":groupOrWeightPruned>groupBefore?"GROUP_OR_WEIGHT_LIMIT":
                        collisionPruned>collisionBefore?"LANE_OR_CLEARANCE_COLLISION":
                                invalidPosePruned>invalidBefore?"STATIC_POSITION_INVALID":"BEAM_EMPTY";
                return new Result(null,null,"NO_PARTIAL_CANDIDATE",expanded,pruned,complete,checked,System.nanoTime()-start,
                        String.valueOf(v.id()),reason,invalidPosePruned,collisionPruned,groupOrWeightPruned);
            }
        }
        Schedule best=null;FreeSpaceVoyage.Replay bestProof=null;
        for(var state:beam){complete++;var frames=new ArrayList<Frame>();
            for(var stop:fixture.visits()){int i=stop.order();frames.add(new Frame(grids.get(i),state.cars().stream().filter(c->c.v().board()<=i && i<c.v().exit()).toList()));}
            var schedule=new Schedule(frames);checked++;
            var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,eventBudget,nodeBudget,edgeBudget);
            if(replay.status().equals("VALID_PLAN")) {
                try {FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);} catch(IllegalArgumentException invalid){continue;}
                if(best==null || ZonePlan.value(schedule).score().compare(ZonePlan.value(best).score())<0) {best=schedule;bestProof=replay;}
            }
        }
        return new Result(best,bestProof,best==null?"NO_PATH_FOUND":"VALID_PLAN",expanded,pruned,complete,checked,System.nanoTime()-start,
                "","",invalidPosePruned,collisionPruned,groupOrWeightPruned);
    }
}
