package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;

/** Bounded pre-boarding relocation. Never used for a retained or confirmed position. */
final class UnloadAwareRepair {
    record Trial(long movedId,double xMm,double zMm,int risk,String replayStatus,Integer failedStop,Long failedId) {}
    record Outcome(List<Car> cars,FreeSpaceVoyage.Replay replay,int candidates,List<Trial> trials) {}
    private record Draft(List<Car> cars,Car moved,int risk,int corridor,double displacement) {}
    private UnloadAwareRepair() {}

    static Outcome attempt(Fixture fixture,List<Grid> grids,List<Car> initial,Map<Long,List<Car>> choices,
                           FreeSpaceVoyage.Failure failure,int maxCandidates,int maxReplays,long deadline,
                           int eventBudget,int nodeBudget,int edgeBudget) {
        check(fixture.initial().cars().isEmpty(),"REPAIR_ROOT_ONLY");
        if(failure==null || failure.entering() || maxCandidates<1 || maxReplays<1)
            return new Outcome(null,null,0,List.of());
        var queue=new ArrayDeque<Map.Entry<List<Car>,FreeSpaceVoyage.Failure>>();
        queue.add(Map.entry(initial,failure));var trials=new ArrayList<Trial>();
        var seen=new HashSet<String>();seen.add(signature(initial));int candidates=0;
        while(!queue.isEmpty() && candidates<maxCandidates && trials.size()<maxReplays && System.nanoTime()<deadline) {
            var current=queue.remove();var cars=current.getKey();var blocked=current.getValue();var drafts=new ArrayList<Draft>();
            for(var target:UnloadAccessHeuristic.repairTargets(cars,blocked.id(),blocked.stop()).stream().limit(4).toList()) {
                var others=new ArrayList<>(cars);others.remove(target);
                var options=new LinkedHashSet<>(choices.getOrDefault(target.v().id(),List.of()));
                options.addAll(LegPlanner.choices(grids.get(target.v().board()),target.v(),others,target,28100));
                for(var pose:options) {
                    if(candidates>=maxCandidates || System.nanoTime()>=deadline)break;
                    if(pose.x()==target.x() && pose.z()==target.z())continue;
                    candidates++;
                    if(PartialPlacementSearch.candidateRejection(fixture,grids,target.v(),pose,others)!=null)continue;
                    var next=new ArrayList<>(others);next.add(pose);var key=signature(next);
                    if(!seen.add(key))continue;
                    var failed=next.stream().filter(c->c.v().id()==blocked.id()).findFirst().orElseThrow();
                    int corridor=(int)next.stream().filter(c->c!=failed && c.v().board()<=blocked.stop()
                            && c.v().exit()>=blocked.stop() && UnloadAccessHeuristic.aheadInCorridor(c,failed)).count();
                    drafts.add(new Draft(List.copyOf(next),pose,UnloadAccessHeuristic.risk(next),corridor,
                            Math.hypot(pose.x()-target.x(),pose.z()-target.z())));
                }
            }
            drafts.sort(Comparator.comparingInt(Draft::corridor).thenComparingInt(Draft::risk)
                    .thenComparingDouble(Draft::displacement));
            for(var draft:drafts.stream().limit(3).toList()) {
                if(trials.size()>=maxReplays || System.nanoTime()>=deadline)break;
                var schedule=assemble(fixture,grids.getFirst(),draft.cars());
                // Preserve per-stop grids when the caller supplies different geometries.
                var frames=new ArrayList<Frame>();
                for(var stop:fixture.visits())frames.add(new Frame(grids.get(stop.order()),schedule.frames().get(stop.order()).cars()));
                schedule=new Schedule(frames);
                var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,eventBudget,nodeBudget,edgeBudget);
                var nextFailure=FreeSpaceVoyage.lastFailure();
                trials.add(new Trial(draft.moved().v().id(),draft.moved().x(),draft.moved().z(),draft.risk(),replay.status(),
                        nextFailure==null?null:nextFailure.stop(),nextFailure==null?null:nextFailure.id()));
                if(replay.status().equals("VALID_PLAN")) {
                    FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);
                    return new Outcome(draft.cars(),replay,candidates,List.copyOf(trials));
                }
                if(nextFailure!=null && !nextFailure.entering())queue.add(Map.entry(draft.cars(),nextFailure));
            }
        }
        return new Outcome(null,null,candidates,List.copyOf(trials));
    }
    private static String signature(List<Car> cars) {
        return cars.stream().sorted(Comparator.comparingLong(c->c.v().id()))
                .map(c->c.v().id()+"@"+c.x()+"/"+c.z()).reduce("",(a,b)->a+";"+b);
    }
}
