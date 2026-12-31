package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static org.junit.jupiter.api.Assertions.*;

/** Read-only offline comparison. A partial layout is never a safety witness. */
class FixedInputSearchExperimentTest {
    private static final int EXPANSIONS = 25_000;
    private static final long MILLIS = 30_000;
    private static final Set<Long> FOCUS = Set.of(11948L,11949L,11950L,11951L);
    private final ObjectMapper json = new ObjectMapper();

    @Test
    @EnabledIfEnvironmentVariable(named="RAMPWAY_DIAGNOSTIC_FILE", matches=".+")
    void compareFixedCapture() throws Exception {
        Path file=Path.of(System.getenv("RAMPWAY_DIAGNOSTIC_FILE")).toAbsolutePath();
        var capture=json.readTree(Files.readString(file));
        assertEquals(1252,capture.path("voyageId").asLong());
        assertEquals(6243,capture.path("stopId").asLong());
        assertEquals("FINAL",capture.path("executionMode").asString());
        var engine=new StowageEngineService(json);
        var adapter=new V74PlacementAdapter(json,engine);
        var context=engine.prepare(adapter.engineInputForReplay(capture.path("input")));
        assertEquals(34,context.vehicles().size());
        assertEquals(30,context.vehicles().stream().filter(v->v.board()==0).count());
        var report=json.createObjectNode().put("voyageId",1252).put("stopId",6243)
                .put("mode","FINAL").put("timeLimitMsPerRun",MILLIS).put("totalExpansionCeiling",EXPANSIONS)
                .put("partialBeamCeiling",5000).put("partialBacktrackCeiling",20000)
                .put("timeLimitType","COOPERATIVE").put("partialDepthIndex","ZERO_BASED");
        for(boolean firstOnly:new boolean[]{true,false}) {
            var vehicles=context.vehicles().stream().filter(v->!firstOnly || v.board()==0).toList();
            var fixture=new ReservationWitness.Fixture(firstOnly?"FIRST_SEGMENT_ONLY":"FULL_ROUTE",0,"V7.4","STERN_40",
                    context.fixture().visits().stream().map(s->new MultiStopPlanner.Stop(s.order(),s.port(),
                            s.requests().stream().filter(vehicles::contains).toList())).toList(),MultiStopPlanner.State.empty());
            var scope=report.putObject(firstOnly?"firstSegmentOnly":"fullRoute");
            scope.put("vehicleCount",vehicles.size());
            var choices=new HashMap<Long,List<Car>>();
            for(var v:vehicles) choices.put(v.id(),LegPlanner.choices(context.grid(),v,List.of(),null,28100));
            var order=vehicles.stream().sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
            for(boolean revised:new boolean[]{false,true}) {
                String label=revised?"revised":"legacy";
                var partial=scope.putObject(label+"Partial");
                var metrics=new PartialPlacementSearch.BacktrackMetrics();
                var result=PartialPlacementSearch.experiment(fixture,context.grid(),order,choices,metrics,revised,MILLIS);
                partial.put("status",result.status()).put("limitReason",metrics.limitReason())
                        .put("expanded",result.expanded()).put("backtrackExpanded",result.backtrackExpanded())
                        .put("failureVehicleId",result.failureVehicleId()).put("failureReason",result.failureReason())
                        .put("maxFirstSegmentPlaced",metrics.maxFirstSegment());
                var depths=partial.putArray("focusBacktrack");
                for(var row:metrics.snapshot()) if(FOCUS.contains(row.vehicleId())) {
                    var depth=depths.addObject().put("depth",row.depth()).put("vehicleId",row.vehicleId())
                            .put("expansions",row.expansions()).put("rejected",row.rejected()).put("deadEnds",row.deadEnds());
                    var reasons=depth.putObject("rejectionReasons");
                    row.rejectionReasons().forEach(reasons::put);
                }
                snapshot(partial,metrics.deepest(),vehicles,context.grid(),fixture);
                witness(partial,fixture,result.schedule(),result.replay());
                if(!firstOnly && revised) partialPassage(partial,fixture,context.grid(),metrics.deepest());

                var root=scope.putObject(label+"Root");
                var rr=RootLayoutSearch.experiment(fixture,context.grid(),vehicles,!revised,MILLIS,EXPANSIONS);
                root.put("status",rr.searchPhase()).put("expanded",rr.expanded()).put("trials",rr.trials())
                        .put("checked",rr.checked());
                var best=rr.trialDiagnostics().stream().max(Comparator.comparingInt(RootLayoutSearch.TrialDiagnostic::placedVehicleCount)).orElse(null);
                if(best!=null) {
                    root.put("bestTrial",best.trialIndex()).put("trialStopReason",best.stopReason());
                    if(best.failedVehicleId()!=null)root.put("trialFailedVehicleId",best.failedVehicleId());
                    var byId=new HashMap<Long,StowageEngine.Vehicle>(); vehicles.forEach(v->byId.put(v.id(),v));
                    var cars=best.placedCars().stream().map(p->car(context.grid(),byId.get(p.vehicleId()),
                            p.xMm(),p.zMm(),p.lane())).toList();
                    snapshot(root,cars,vehicles,context.grid(),fixture);
                } else snapshot(root,List.of(),vehicles,context.grid(),fixture);
                int maxFirst=rr.trialDiagnostics().stream().mapToInt(t->(int)t.placedCars().stream().filter(p->p.board()==0).count()).max().orElse(0);
                root.put("maxFirstSegmentPlaced",maxFirst);
                witness(root,fixture,rr.schedule(),rr.proof());
            }
        }
        Path out=file.resolveSibling(file.getFileName()+".fixed-budget-experiment.json");
        Files.writeString(out,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        assertTrue(Files.size(out)>0);
    }

    private void witness(ObjectNode out, ReservationWitness.Fixture fixture, Schedule schedule, FreeSpaceVoyage.Replay proof) {
        out.put("validated",schedule!=null && proof!=null);
        if(schedule==null || proof==null) {out.put("centerAfter","N/A");return;}
        FreeSpaceVoyage.verifyReplay(fixture,schedule,proof);
        new IncrementalPlanner(0,Map.of()).verify(schedule,proof.events(),fixture.requests());
        var score=ZonePlan.value(schedule).score();
        out.put("centerAfter",score.peak()).put("meanCenter",score.mean()).put("proofStatus",proof.status());
    }

    /** This validates only the observed subset; omitted vehicles prevent full-route certification. */
    private void partialPassage(ObjectNode out,ReservationWitness.Fixture source,Grid grid,List<Car> cars) {
        var trace=out.putObject("subsetPassage").put("scope","PARTIAL_SUBSET_ONLY");
        var ids=new HashSet<Long>();cars.forEach(c->ids.add(c.v().id()));
        var fixture=new ReservationWitness.Fixture("PARTIAL_SUBSET",0,"V7.4","STERN_40",
                source.visits().stream().map(s->new MultiStopPlanner.Stop(s.order(),s.port(),
                        s.requests().stream().filter(v->ids.contains(v.id())).toList())).toList(),MultiStopPlanner.State.empty());
        var schedule=ZonePlan.assemble(fixture,grid,cars);
        var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);
        trace.put("status",replay.status());
        if(!replay.status().equals("VALID_PLAN")) {
            var failure=FreeSpaceVoyage.lastFailure();
            if(failure!=null)trace.putObject("lastAttemptFailure").put("stop",failure.stop())
                    .put("vehicleId",failure.id()).put("entering",failure.entering()).put("reason",failure.reason());
            trace.set("verifiedPrefixSteps",json.readTree(json.writeValueAsString(FreeSpaceVoyage.describePassage(
                    List.of(),replay.events(),FreeSpaceAccess.Gate.defaultGate()))));
            return;
        }
        FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);
        new IncrementalPlanner(0,Map.of()).verify(schedule,replay.events(),fixture.requests());
        trace.set("steps",json.readTree(json.writeValueAsString(FreeSpaceVoyage.describePassage(
                List.of(),replay.events(),FreeSpaceAccess.Gate.defaultGate()))));
        trace.put("peakCenterScore",ZonePlan.value(schedule).score().peak());
    }

    private void snapshot(ObjectNode out,List<Car> placed,List<StowageEngine.Vehicle> vehicles,Grid grid,
                          ReservationWitness.Fixture fixture) {
        out.put("bestPlaced",placed.size()).put("firstSegmentInBest",placed.stream().filter(c->c.v().board()==0).count());
        var poses=out.putArray("bestPartialPoses");
        for(var c:placed) poses.addObject().put("vehicleId",c.v().id()).put("xMm",c.x()).put("zMm",c.z())
                .put("board",c.v().board()).put("exit",c.v().exit());
        var ids=new HashSet<Long>(); placed.forEach(c->ids.add(c.v().id()));
        var remaining=out.putArray("remaining");
        for(var v:vehicles) if(!ids.contains(v.id())) {
            var row=remaining.addObject().put("vehicleId",v.id()).put("board",v.board()).put("exit",v.exit());
            var staticOptions=LegPlanner.choices(grid,v,List.of(),null,28100);
            var candidates=new LinkedHashSet<Car>(staticOptions);
            candidates.addAll(LegPlanner.choices(grid,v,placed,null,28100));
            int clear=0,staticRejected=0,groupRejected=0,collision=0;
            var blockers=new TreeMap<Long,Integer>();
            var available=row.putArray("availableBeforePathValidation");
            var conflicts=FOCUS.contains(v.id())?row.putArray("candidateConflicts"):null;
            for(var c:candidates) {
                try {for(int i=v.board();i<v.exit();i++)ZoneReplay.parked(c,grid);}
                catch(IllegalArgumentException ex){staticRejected++;continue;}
                boolean blocked=false;
                var gaps=json.createArrayNode();
                for(var p:placed) if(v.board()<p.v().exit() && p.v().board()<v.exit() && ZoneReplay.gap(c,p)<600) {
                    blocked=true;blockers.merge(p.v().id(),1,Integer::sum);
                    if(conflicts!=null) {double gap=ZoneReplay.gap(c,p);gaps.addObject().put("vehicleId",p.v().id())
                            .put("gapMm",gap).put("shortfallMm",600-gap);}
                }
                if(blocked){collision++; if(conflicts!=null)conflicts.addObject().put("xMm",c.x()).put("zMm",c.z())
                        .set("blockers",gaps); continue;}
                var together=new ArrayList<Car>(placed);together.add(c);
                boolean allowed=true;
                for(var stop:fixture.visits()) {
                    var active=together.stream().filter(p->p.v().board()<=stop.order() && stop.order()<p.v().exit()).toList();
                    if(!LoadingGroupPolicy.DEFAULT.allows(active.stream().map(Car::v).toList()) ||
                            active.stream().mapToDouble(p->p.v().kg()).sum()>175277){allowed=false;break;}
                }
                if(allowed){clear++;available.addObject().put("xMm",c.x()).put("zMm",c.z());}
                else groupRejected++;
            }
            row.put("staticCandidates",staticOptions.size()).put("unionCandidates",candidates.size())
                    .put("clearBeforePathValidation",clear).put("collisionRejected",collision)
                    .put("staticRejected",staticRejected).put("groupOrWeightRejected",groupRejected);
            if(FOCUS.contains(v.id())) {
                var counts=row.putObject("collisionVehicleCounts");
                blockers.forEach((id,count)->counts.put(id.toString(),count));
            }
        }
    }
}
