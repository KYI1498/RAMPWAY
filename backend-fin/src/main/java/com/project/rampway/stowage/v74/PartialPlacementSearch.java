package com.project.rampway.stowage.v74;
import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;

/** Root-only bounded partial allocation. Occupancy is overlap of [board, exit). */
public final class PartialPlacementSearch {
    public record DepthCount(int depth,long vehicleId,int expansions,int rejected,int deadEnds,
                             Map<String,Integer> rejectionReasons) {}
    public static final class BacktrackMetrics {
        private String limitReason = "NONE";
        private List<Car> deepest = List.of();
        private int maxFirstSegment;
        private final List<UnloadAwareRepair.Trial> repairTrials=new ArrayList<>();
        private int repairCandidates;
        private int prefixAssessmentStates,prefixAssessmentAttempts;
        private long experimentDeadline = Long.MAX_VALUE;
        public String limitReason() { return limitReason; }
        public List<Car> deepest() { return deepest; }
        public int maxFirstSegment() { return maxFirstSegment; }
        public List<UnloadAwareRepair.Trial> repairTrials() { return List.copyOf(repairTrials); }
        public int repairCandidates() { return repairCandidates; }
        public int prefixAssessmentStates() { return prefixAssessmentStates; }
        public int prefixAssessmentAttempts() { return prefixAssessmentAttempts; }
        private void observe(List<Car> cars) {
            maxFirstSegment = Math.max(maxFirstSegment, (int) cars.stream().filter(c -> c.v().board()==0).count());
            if (cars.size() > deepest.size()) deepest = List.copyOf(cars);
        }
        private static final class Row {
            final long vehicle; final int[] counts=new int[4];
            final Map<String,Integer> reasons=new TreeMap<>();
            Row(long vehicle){this.vehicle=vehicle;}
        }
        private final Map<Integer,Row> counts=new TreeMap<>();
        private void count(int depth,long vehicle,int column) {
            counts.computeIfAbsent(depth,k->new Row(vehicle)).counts[column]++;
        }
        private void rejected(int depth,String reason) {
            counts.get(depth).reasons.merge(reason,1,Integer::sum);
        }
        public List<DepthCount> snapshot() {
            return counts.entrySet().stream().map(e->new DepthCount(e.getKey(),e.getValue().vehicle,
                    e.getValue().counts[1],e.getValue().counts[2],e.getValue().counts[3],
                    Map.copyOf(e.getValue().reasons))).toList();
        }
    }
    public record CandidateStateDiagnostic(int beamStateIndex, String rejectionReason,
                                           List<Long> collisionVehicleIds) { }
    public record CandidateDiagnostic(int candidateIndex, double x, double z,
                                      List<CandidateStateDiagnostic> stateAttempts) { }
    public record BeamDiversity(int size,int exactUniqueLayouts,int comparedVehiclePairs,
                                double meanCenterShiftMm,double maxCenterShiftMm) { }
    public record Result(Schedule schedule,FreeSpaceVoyage.Replay replay,String status,int expanded,int staticPruned,int complete,int checked,long elapsedNanos,
                         String failureVehicleId,String failureReason,int invalidPosePruned,int collisionPruned,int groupOrWeightPruned,
                         int failureBeamSize,int failureCandidateCount,List<CandidateDiagnostic> failureCandidates,
                         BeamDiversity failureBeamDiversity,int backtrackExpanded,String backtrackStatus,
                         List<Long> reallocatedVehicleIds,boolean lastVehicleEntered,
                         String beforePeakCenterScore,String afterPeakCenterScore) { }
    private record State(int index,List<Car> cars,int accessRisk) { }
    private record BacktrackOutcome(List<Car> cars,FreeSpaceVoyage.Replay replay,int expanded,int complete,
                                    int checked,String status) { }
    private static final class CandidateTrace {
        final int index;
        final Car pose;
        final List<CandidateStateDiagnostic> attempts=new ArrayList<>();
        CandidateTrace(int index,Car pose){this.index=index;this.pose=pose;}
        CandidateDiagnostic snapshot(){return new CandidateDiagnostic(index,pose.x(),pose.z(),List.copyOf(attempts));}
    }
    /** Soft, conservative-looking ordering only: this is not a path verdict or pruning proof. */
    private static int futureAccessRisk(List<Car> cars) {
        return UnloadAccessHeuristic.risk(cars);
    }
    private static BeamDiversity diversity(List<State> beam) {
        var signatures=beam.stream().map(s->s.cars().stream()
                .map(c->c.v().id()+"@"+c.x()+"/"+c.z()).sorted().reduce("",(a,b)->a+";"+b))
                .collect(java.util.stream.Collectors.toSet());
        int compared=0;double totalShift=0,maxShift=0;
        for(int i=0;i<beam.size();i++)for(int j=0;j<i;j++) {
            var other=new HashMap<Long,Car>();
            for(var car:beam.get(j).cars())other.put(car.v().id(),car);
            for(var car:beam.get(i).cars()) {
                var match=other.get(car.v().id());
                if(match==null)continue;
                double shift=Math.hypot(car.x()-match.x(),car.z()-match.z());
                totalShift+=shift;maxShift=Math.max(maxShift,shift);compared++;
            }
        }
        return new BeamDiversity(beam.size(),signatures.size(),compared,
                compared==0?0:totalShift/compared,maxShift);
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
        return searchAcross(fixture,grids,order,choices,beamWidth,maxExpanded,eventBudget,nodeBudget,edgeBudget,false);
    }
    public static Result searchWithGapCandidates(Fixture fixture,Grid grid,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
                                                  Map<Long,List<Car>> choices,int beamWidth,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget) {
        return searchAcross(fixture,Collections.nCopies(fixture.visits().size(),grid),order,choices,
                beamWidth,maxExpanded,eventBudget,nodeBudget,edgeBudget,true,null,true);
    }
    public static Result measuredSearch(Fixture fixture,Grid grid,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
            Map<Long,List<Car>> choices,BacktrackMetrics metrics,boolean spaceFirst) {
        return searchAcross(fixture,Collections.nCopies(fixture.visits().size(),grid),order,choices,
                8,5000,500,1500,30000,true,metrics,spaceFirst);
    }
    /** Offline comparison uses the same cooperative deadline and expansion ceilings for both variants. */
    public static Result experiment(Fixture fixture, Grid grid, List<StowageEngine.Vehicle> order,
            Map<Long,List<Car>> choices, BacktrackMetrics metrics, boolean spaceFirst, long timeMillis) {
        if (timeMillis < 1) throw new IllegalArgumentException("INVALID_TIME_BUDGET");
        metrics.experimentDeadline = System.nanoTime() + timeMillis * 1_000_000L;
        return measuredSearch(fixture, grid, order, choices, metrics, spaceFirst);
    }
    private static Result searchAcross(Fixture fixture,List<Grid> grids,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
                                       Map<Long,List<Car>> choices,int beamWidth,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget,
                                       boolean generateGapCandidates) {
        return searchAcross(fixture,grids,order,choices,beamWidth,maxExpanded,eventBudget,nodeBudget,edgeBudget,
                generateGapCandidates,null,false);
    }
    private static Result searchAcross(Fixture fixture,List<Grid> grids,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
            Map<Long,List<Car>> choices,int beamWidth,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget,
            boolean generateGapCandidates,BacktrackMetrics metrics,boolean spaceFirst) {
        long start=System.nanoTime();if(beamWidth<1||maxExpanded<1||grids.size()!=fixture.visits().size())throw new IllegalArgumentException("INVALID_BUDGET_OR_GRIDS");
        var seenIds=new HashSet<Long>();for(var v:order)check(seenIds.add(v.id()),"DUPLICATE_INPUT");
        check(seenIds.equals(fixture.requests().stream().map(v->v.id()).collect(java.util.stream.Collectors.toSet())),"INPUT_MISMATCH");
        var beam=new ArrayList<State>();beam.add(new State(0,List.of(),0));int expanded=0,pruned=0,complete=0,checked=0;
        int invalidPosePruned=0,collisionPruned=0,groupOrWeightPruned=0;
        for(var v:order) {
            var next=new ArrayList<State>();
            int beamSizeBefore=beam.size();
            BeamDiversity beamDiversityBefore=diversity(beam);
            int invalidBefore=invalidPosePruned,collisionBefore=collisionPruned,groupBefore=groupOrWeightPruned;
            var options=choices.getOrDefault(v.id(),List.of());
            var traces=new LinkedHashMap<Car,CandidateTrace>();
            for(int stateIndex=0;stateIndex<beam.size();stateIndex++) {
                var state=beam.get(stateIndex);
                var stateOptions=new LinkedHashSet<>(options);
                if(generateGapCandidates)
                    stateOptions.addAll(LegPlanner.choices(grids.get(v.board()),v,state.cars(),null,28100));
                for(var p:stateOptions) {
                    var trace=traces.computeIfAbsent(p,pose->new CandidateTrace(traces.size(),pose));
                    if(metrics!=null && System.nanoTime()>=metrics.experimentDeadline) {
                        metrics.limitReason="TIME_LIMIT";
                        return new Result(null,null,"SEARCH_BUDGET_EXHAUSTED",expanded,pruned,complete,checked,System.nanoTime()-start,
                                String.valueOf(v.id()),"TIME_LIMIT",invalidPosePruned,collisionPruned,groupOrWeightPruned,
                                beamSizeBefore,traces.size(),List.of(),beamDiversityBefore,0,"NOT_RUN",List.of(),false,"N/A","N/A");
                    }
                    if(expanded>=maxExpanded) {
                        if(spaceFirst) {
                            var recovered=backtrack(fixture,grids,order,choices,generateGapCandidates,maxExpanded,
                                    eventBudget,nodeBudget,edgeBudget,metrics,true);
                            if(recovered.cars()!=null) {
                                var frames=new ArrayList<Frame>();
                                for(var stop:fixture.visits()) {int i=stop.order();frames.add(new Frame(grids.get(i),
                                        recovered.cars().stream().filter(c->c.v().board()<=i&&i<c.v().exit()).toList()));}
                                return new Result(new Schedule(frames),recovered.replay(),"VALID_PLAN",expanded+recovered.expanded(),
                                        pruned,complete+recovered.complete(),checked+recovered.checked(),System.nanoTime()-start,
                                        "","",invalidPosePruned,collisionPruned,groupOrWeightPruned,beamSizeBefore,traces.size(),
                                        List.of(),diversity(beam),recovered.expanded(),recovered.status(),
                                        changedEarlierVehicles(beam.getFirst().cars(),recovered.cars(),-1),true,"N/A","N/A");
                            }
                            return new Result(null,null,"SEARCH_BUDGET_EXHAUSTED",expanded+recovered.expanded(),pruned,
                                    complete+recovered.complete(),checked+recovered.checked(),System.nanoTime()-start,
                                    String.valueOf(v.id()),"SEARCH_BUDGET_EXHAUSTED",invalidPosePruned,collisionPruned,
                                    groupOrWeightPruned,beamSizeBefore,traces.size(),List.of(),diversity(beam),
                                    recovered.expanded(),recovered.status(),List.of(),false,"N/A","N/A");
                        }
                        trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"SEARCH_BUDGET_EXHAUSTED",List.of()));
                        return new Result(null,null,"SEARCH_BUDGET_EXHAUSTED",expanded,pruned,complete,checked,System.nanoTime()-start,
                                String.valueOf(v.id()),"SEARCH_BUDGET_EXHAUSTED",invalidPosePruned,collisionPruned,groupOrWeightPruned,
                                beamSizeBefore,traces.size(),traces.values().stream().map(CandidateTrace::snapshot).toList(),
                                diversity(beam),0,"NOT_RUN",List.of(),false,"N/A","N/A");
                    }
                    expanded++;
                    if(!v.equals(p.v())) {
                        pruned++;invalidPosePruned++;
                        trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"INPUT_MISMATCH",List.of()));
                        continue;
                    }
                    try{for(int i=v.board();i<v.exit();i++)ZoneReplay.parked(p,grids.get(i));}
                    catch(IllegalArgumentException ex) {
                        pruned++;invalidPosePruned++;
                        trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"STATIC_POSITION_INVALID",List.of()));
                        continue;
                    }
                    var collisionIds=state.cars().stream()
                            .filter(q->v.board()<q.v().exit()&&q.v().board()<v.exit()&&ZoneReplay.gap(p,q)<600)
                            .map(q->q.v().id()).sorted().toList();
                    if(!collisionIds.isEmpty()) {
                        pruned++;collisionPruned++;
                        trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"LANE_OR_CLEARANCE_COLLISION",collisionIds));
                        continue;
                    }
                    var candidate=new ArrayList<>(state.cars());candidate.add(p);boolean allowed=true;
                    for(var stop:fixture.visits()){
                        int i=stop.order();var active=candidate.stream().filter(c->c.v().board()<=i&&i<c.v().exit()).toList();
                        if(!LoadingGroupPolicy.DEFAULT.allows(active.stream().map(Car::v).toList())||active.stream().mapToDouble(c->c.v().kg()).sum()>175277){allowed=false;break;}
                    }
                    if(!allowed) {
                        pruned++;groupOrWeightPruned++;
                        trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"GROUP_OR_WEIGHT_LIMIT",List.of()));
                        continue;
                    }
                    next.add(new State(state.index()+1,List.copyOf(candidate),futureAccessRisk(candidate)));
                    if(metrics!=null) metrics.observe(candidate);
                    trace.attempts.add(new CandidateStateDiagnostic(stateIndex,"ACCEPTED",List.of()));
                }
            }
            // Retain the last beam before advancing: this is the actual temporary prefix
            // that must be compared with a recovered layout, not a greedy reconstruction.
            List<Car> previousBest=beam.isEmpty()?List.of():List.copyOf(beam.getFirst().cars());
            next.sort(Comparator.comparingInt(State::accessRisk));
            // Check a bounded shortlist as the first discharge group is assembled. A failed
            // probe only changes ranking. It is never treated as an infeasibility proof.
            if(spaceFirst && v.board()==0 && v.exit()==1 && !next.isEmpty()) {
                long due=next.getFirst().cars().stream().filter(c->c.v().exit()==1).count();
                if(due>=3 && due%3==0) {
                    var shortlist=new ArrayList<>(next.subList(0,Math.min(next.size(),beamWidth*2)));
                    var checks=new IdentityHashMap<State,UnloadPrefixAssessment.Result>();
                    for(var state:shortlist) {
                        var assessment=UnloadPrefixAssessment.assess(state.cars(),1);checks.put(state,assessment);
                        if(metrics!=null){metrics.prefixAssessmentStates++;metrics.prefixAssessmentAttempts+=assessment.attempts();}
                    }
                    shortlist.sort(Comparator.comparingInt((State s)->checks.get(s).due()-checks.get(s).verified())
                            .thenComparingInt(State::accessRisk));
                    next=shortlist;
                }
            }
            beam=new ArrayList<>(next.subList(0,Math.min(beamWidth,next.size())));if(beam.isEmpty()) {
                String reason=traces.isEmpty()?"NO_STATIC_POSES":groupOrWeightPruned>groupBefore?"GROUP_OR_WEIGHT_LIMIT":
                        collisionPruned>collisionBefore?"LANE_OR_CLEARANCE_COLLISION":
                                invalidPosePruned>invalidBefore?"STATIC_POSITION_INVALID":"BEAM_EMPTY";
                // The previous beam is the last complete partial layout. Search from the root so
                // an earlier uncommitted vehicle can move to open space for the blocked vehicle.
                var reference=previousBest;
                var recovered=backtrack(fixture,grids,order,choices,generateGapCandidates,maxExpanded,
                        eventBudget,nodeBudget,edgeBudget,metrics,spaceFirst);
                if(recovered.cars()!=null) {
                    var frames=new ArrayList<Frame>();
                    for(var stop:fixture.visits()) {
                        int i=stop.order();
                        frames.add(new Frame(grids.get(i),recovered.cars().stream()
                                .filter(c->c.v().board()<=i&&i<c.v().exit()).toList()));
                    }
                    var schedule=new Schedule(frames);
                    var moved=changedEarlierVehicles(reference,recovered.cars(),v.id());
                    boolean lastEntered=recovered.replay().events().stream()
                            .anyMatch(e->e.entering()&&e.vehicle().v().id()==order.getLast().id());
                    return new Result(schedule,recovered.replay(),"VALID_PLAN",expanded+recovered.expanded(),
                            pruned,complete+recovered.complete(),checked+recovered.checked(),System.nanoTime()-start,
                            "","",invalidPosePruned,collisionPruned,groupOrWeightPruned,beamSizeBefore,traces.size(),
                            traces.values().stream().map(CandidateTrace::snapshot).toList(),beamDiversityBefore,
                            recovered.expanded(),recovered.status(),moved,lastEntered,
                            formatScore(peakCenterScore(reference,fixture.visits())),formatScore(peakCenterScore(recovered.cars().stream()
                                    .filter(c->reference.stream().anyMatch(before->before.v().id()==c.v().id())).toList(),fixture.visits())));
                }
                return new Result(null,null,recovered.status().equals("SEARCH_LIMIT_REACHED")?
                        "SEARCH_BUDGET_EXHAUSTED":"CANDIDATE_SPACE_EXHAUSTED",expanded+recovered.expanded(),pruned,
                        complete+recovered.complete(),checked+recovered.checked(),System.nanoTime()-start,
                        String.valueOf(v.id()),reason,invalidPosePruned,collisionPruned,groupOrWeightPruned,
                        beamSizeBefore,traces.size(),traces.values().stream().map(CandidateTrace::snapshot).toList(),
                        beamDiversityBefore,recovered.expanded(),recovered.status(),List.of(),false,
                        formatScore(peakCenterScore(reference,fixture.visits())),"N/A");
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
                "","",invalidPosePruned,collisionPruned,groupOrWeightPruned,0,0,List.of(),
                new BeamDiversity(0,0,0,0,0),0,"NOT_NEEDED",List.of(),false,"N/A","N/A");
    }

    private static BacktrackOutcome backtrack(Fixture fixture,List<Grid> grids,
            List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,Map<Long,List<Car>> choices,
            boolean generateGapCandidates,int maxExpanded,int eventBudget,int nodeBudget,int edgeBudget,
            BacktrackMetrics metrics,boolean spaceFirst) {
        int expansionLimit=Math.min(25_000,Math.max(1,maxExpanded)*4);
        long deadline=System.nanoTime()+1_000_000_000L;
        if(metrics!=null && metrics.experimentDeadline!=Long.MAX_VALUE) deadline=metrics.experimentDeadline;
        var context=new BacktrackContext(fixture,grids,order,choices,generateGapCandidates,expansionLimit,deadline,
                eventBudget,nodeBudget,edgeBudget,metrics,spaceFirst);
        boolean found=context.visit(0,new ArrayList<>());
        String status=found?"FOUND_VALID_PLAN":context.limitReached?"SEARCH_LIMIT_REACHED":"CANDIDATE_SPACE_EXHAUSTED";
        return new BacktrackOutcome(found?List.copyOf(context.solution):null,context.replay,context.expanded,
                context.complete,context.checked,status);
    }

    private static final class BacktrackContext {
        final Fixture fixture;final List<Grid> grids;final List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order;
        final Map<Long,List<Car>> choices;final boolean generateGapCandidates;final int expansionLimit;
        final long deadline;final int eventBudget,nodeBudget,edgeBudget;
        final BacktrackMetrics metrics;final boolean spaceFirst;
        int expanded,complete,checked;boolean limitReached;List<Car> solution;FreeSpaceVoyage.Replay replay;
        int repairCandidates,repairReplays;
        BacktrackContext(Fixture fixture,List<Grid> grids,List<com.project.rampway.stowage.v74.StowageEngine.Vehicle> order,
                Map<Long,List<Car>> choices,boolean generateGapCandidates,int expansionLimit,long deadline,
                int eventBudget,int nodeBudget,int edgeBudget,BacktrackMetrics metrics,boolean spaceFirst) {
            this.fixture=fixture;this.grids=grids;this.order=order;this.choices=choices;
            this.generateGapCandidates=generateGapCandidates;this.expansionLimit=expansionLimit;this.deadline=deadline;
            this.eventBudget=eventBudget;this.nodeBudget=nodeBudget;this.edgeBudget=edgeBudget;
            this.metrics=metrics;this.spaceFirst=spaceFirst;
        }
        private boolean limitReached() {
            String reason = expanded >= expansionLimit ? "EXPANSION_LIMIT" :
                    System.nanoTime() >= deadline ? "TIME_LIMIT" : null;
            if (reason == null) return false;
            limitReached = true;
            if (metrics != null) metrics.limitReason = reason;
            return true;
        }
        boolean visit(int index,ArrayList<Car> placed) {
            if(limitReached())return false;
            if(index==order.size()) {
                complete++;
                var frames=new ArrayList<Frame>();
                for(var stop:fixture.visits()) {
                    int i=stop.order();
                    frames.add(new Frame(grids.get(i),placed.stream().filter(c->c.v().board()<=i&&i<c.v().exit()).toList()));
                }
                checked++;var schedule=new Schedule(frames);
                var candidateReplay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),
                        true,eventBudget,nodeBudget,edgeBudget);
                if(candidateReplay.status().equals("VALID_PLAN")) {
                    try { FreeSpaceVoyage.verifyReplay(fixture,schedule,candidateReplay); }
                    catch(IllegalArgumentException invalid) { return false; }
                    solution=List.copyOf(placed);replay=candidateReplay;return true;
                }
                if(spaceFirst && repairCandidates<512 && repairReplays<8 && expanded<expansionLimit) {
                    var failure=FreeSpaceVoyage.lastFailure();
                    var repair=UnloadAwareRepair.attempt(fixture,grids,placed,choices,failure,
                            Math.min(512-repairCandidates,expansionLimit-expanded),8-repairReplays,deadline,
                            eventBudget,nodeBudget,edgeBudget);
                    repairCandidates+=repair.candidates();expanded+=repair.candidates();repairReplays+=repair.trials().size();
                    if(metrics!=null){metrics.repairCandidates+=repair.candidates();metrics.repairTrials.addAll(repair.trials());}
                    checked+=repair.trials().size();
                    if(repair.cars()!=null) {solution=repair.cars();replay=repair.replay();return true;}
                }
                return false;
            }
            var v=order.get(index);var options=new LinkedHashSet<>(choices.getOrDefault(v.id(),List.of()));
            if(generateGapCandidates)options.addAll(LegPlanner.choices(grids.get(v.board()),v,placed,null,28100));
            List<Car> ranked=new ArrayList<>(options);
            if(spaceFirst && index+1<order.size()) {
                var next=order.get(index+1);
                var nextOptions=choices.getOrDefault(next.id(),List.of());
                var space=new HashMap<Car,Integer>();
                for(var p:ranked) {
                    var prefix=new ArrayList<>(placed);prefix.add(p);
                    int count=0;
                    for(var q:nextOptions) {
                        boolean clear=true;
                        for(var c:prefix)if(next.board()<c.v().exit()&&c.v().board()<next.exit()
                                &&ZoneReplay.gap(q,c)<600){clear=false;break;}
                        if(clear)count++;
                    }
                    space.put(p,count);
                }
                ranked.sort(Comparator.comparingInt((Car p)->space.get(p)).reversed());
            }
            for(var p:ranked) {
                if(limitReached())return false;
                expanded++;
                if(metrics!=null)metrics.count(index,v.id(),1);
                String rejection=candidateRejection(fixture,grids,v,p,placed);
                if(rejection!=null){
                    if(metrics!=null){metrics.count(index,v.id(),2);metrics.rejected(index,rejection);}
                    continue;
                }
                placed.add(p);
                if(metrics!=null) metrics.observe(placed);
                if(visit(index+1,placed))return true;
                placed.removeLast();
                if(metrics!=null)metrics.count(index,v.id(),3);
                if(limitReached)return false;
            }
            return false;
        }
    }

    static String candidateRejection(Fixture fixture,List<Grid> grids,
            com.project.rampway.stowage.v74.StowageEngine.Vehicle v,Car p,List<Car> placed) {
        if(!v.equals(p.v()))return "INPUT_MISMATCH";
        try {for(int i=v.board();i<v.exit();i++)ZoneReplay.parked(p,grids.get(i));}
        catch(IllegalArgumentException invalid){return "STATIC_GEOMETRY";}
        for(var other:placed)if(v.board()<other.v().exit()&&other.v().board()<v.exit()
                &&ZoneReplay.gap(p,other)<600)return "CLEARANCE_600MM";
        var together=new ArrayList<>(placed);together.add(p);
        for(var stop:fixture.visits()) {
            int i=stop.order();var active=together.stream().filter(c->c.v().board()<=i&&i<c.v().exit()).toList();
            if(!LoadingGroupPolicy.DEFAULT.allows(active.stream().map(Car::v).toList())
                    ||active.stream().mapToDouble(c->c.v().kg()).sum()>175277)return "GROUP_OR_WEIGHT";
        }
        return null;
    }

    private static List<Long> changedEarlierVehicles(List<Car> prior,List<Car> complete,long lastId) {
        var finalById=new HashMap<Long,Car>();complete.forEach(c->finalById.put(c.v().id(),c));
        return prior.stream().filter(c->c.v().id()!=lastId).filter(c->{
            var moved=finalById.get(c.v().id());return moved!=null&&(moved.x()!=c.x()||moved.z()!=c.z());
        }).map(c->c.v().id()).sorted().toList();
    }

    private static double peakCenterScore(List<Car> cars,List<MultiStopPlanner.Stop> visits) {
        double peak=0;
        for(var stop:visits) {
            var active=cars.stream().filter(c->c.v().board()<=stop.order()&&stop.order()<c.v().exit()).toList();
            double mx=0,mz=0;
            for(var c:active){mx+=c.v().kg()*c.x()/1000;mz+=c.v().kg()*(c.z()-28100)/1000;}
            peak=Math.max(peak,Math.hypot(mx/6.4,mz/22.1)/175277);
        }
        return peak;
    }
    private static String formatScore(double score) {
        return String.format(java.util.Locale.ROOT,"%.6f",score);
    }
}
