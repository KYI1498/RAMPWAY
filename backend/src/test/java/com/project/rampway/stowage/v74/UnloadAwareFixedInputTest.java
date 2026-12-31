package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;

class UnloadAwareFixedInputTest {
    private final ObjectMapper json=new ObjectMapper();
    // Temporary poses from the earlier fixed-budget experiment of this capture.
    private static final String REFERENCE_POSES="""
            11929 -2350 36912.5
            11930 -2350 32717.5
            11931 -2350 28100
            11932 2350 47802.5
            11933 2350 43607.5
            11934 2350 39412.5
            11935 -4850 47177.5
            11936 -4850 41732.5
            11937 -3100 18302.5
            11938 2350 35217.5
            11939 4850 47802.5
            11940 4850 43607.5
            11941 4850 39412.5
            11942 4850 35217.5
            11943 3100 20192.5
            11944 -4850 36287.5
            11945 -4850 28100
            11946 -3100 9167.5
            11947 2350 31022.5
            11948 2350 25797.5
            11949 4850 31022.5
            11950 4850 25797.5
            11952 -2350 47177.5
            11953 0 21432.5
            11954 3100 9167.5
            11955 0 10930
            11957 -2350 41732.5
            11958 3100 15065
            """;

    @Test void repairsOnlyUnconfirmedPositionsAndVerifiesWholeRoute() {
        var a=vehicle(1,3);var b=vehicle(2,3);var c=vehicle(3,3);var rear=vehicle(4,2);
        var fleet=List.of(a,b,c,rear);var grid=LegPlanner.gridForVehicles(fleet);
        var cars=List.of(car(grid,a,-3100,12000,0),car(grid,b,0,12000,1),
                car(grid,c,3100,12000,2),car(grid,rear,0,21000,1));
        var fixture=new ReservationWitness.Fixture("REPAIR",0,"V7.4","STERN_40",List.of(
                new MultiStopPlanner.Stop(0,"0",fleet),new MultiStopPlanner.Stop(1,"1",List.of()),
                new MultiStopPlanner.Stop(2,"2",List.of()),new MultiStopPlanner.Stop(3,"3",List.of())),MultiStopPlanner.State.empty());
        var gate=FreeSpaceAccess.Gate.defaultGate();
        assertNull(FreeSpaceAccess.plan(1,0,false,cars.getLast(),gate,cars,1500,30000).proof());
        var alt=car(grid,b,-3100,17000,0);
        var outcome=UnloadAwareRepair.attempt(fixture,Collections.nCopies(4,grid),cars,Map.of(2L,List.of(alt)),
                new FreeSpaceVoyage.Failure(2,4,false,"NO_PATH_FOUND"),100,8,System.nanoTime()+10_000_000_000L,500,1500,30000);
        assertNotNull(outcome.cars());assertNotNull(outcome.replay());
        var schedule=assemble(fixture,grid,outcome.cars());
        assertDoesNotThrow(()->FreeSpaceVoyage.verifyReplay(fixture,schedule,outcome.replay()));
    }

    private StowageEngine.Vehicle vehicle(long id,int exit) {
        return new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,3000,2500,1500,1500,0,exit);
    }

    @Test @EnabledIfEnvironmentVariable(named="RAMPWAY_DIAGNOSTIC_FILE",matches=".+")
    void analyzeCapturedInput() throws Exception {
        Path file=Path.of(System.getenv("RAMPWAY_DIAGNOSTIC_FILE")).toAbsolutePath();
        var doc=json.readTree(Files.readString(file));
        assertEquals(1252,doc.path("voyageId").asLong());assertEquals(6243,doc.path("stopId").asLong());
        assertEquals("FINAL",doc.path("executionMode").asString());
        var engine=new StowageEngineService(json);
        var ctx=engine.prepare(new V74PlacementAdapter(json,engine).engineInputForReplay(doc.path("input")));
        assertEquals(34,ctx.vehicles().size());
        var report=json.createObjectNode().put("voyageId",1252).put("stopId",6243).put("mode","FINAL");
        // This reference is a derived temporary snapshot, not a saved plan.
        var byId=new HashMap<Long,StowageEngine.Vehicle>();ctx.vehicles().forEach(v->byId.put(v.id(),v));
        var cars=new ArrayList<Car>();
        for(var line:REFERENCE_POSES.lines().toList()) {
            var p=line.split(" ");var v=byId.get(Long.parseLong(p[0]));assertNotNull(v);
            assertEquals(0,v.board());cars.add(car(ctx.grid(),v,Double.parseDouble(p[1]),Double.parseDouble(p[2]),0));
        }
        assertEquals(28,cars.size());var gate=FreeSpaceAccess.Gate.defaultGate();
        var due=cars.stream().filter(c->c.v().exit()==1).toList();
        var rows=report.putArray("referenceStop6244");
        for(var c:due.stream().sorted(Comparator.comparingLong(x->x.v().id())).toList()) {
            var path=FreeSpaceAccess.plan(1,0,false,c,gate,cars,1500,30000);
            var row=rows.addObject().put("vehicleId",c.v().id()).put("xMm",c.x()).put("zMm",c.z())
                    .put("initialPathStatus",path.status()).put("nodes",path.nodes()).put("edges",path.edges());
            var ahead=row.putArray("straightCorridorAhead");
            cars.stream().filter(x->x!=c && UnloadAccessHeuristic.aheadInCorridor(x,c))
                    .forEach(x->ahead.add(x.v().id()));
        }
        var live=new TreeMap<Long,Car>();cars.forEach(c->live.put(c.v().id(),c));
        var events=new ArrayList<FreeSpaceAccess.Proof>();var memo=new PathMemo(true,true,2048);
        var budget=new FreeSpaceVoyage.Budget(500,1500,30000,memo);
        boolean ok=FreeSpaceVoyage.order(1,false,due,live,events,gate,budget,true);
        report.put("referenceUnloadOrderVerified",ok).put("eventAttempts",budget.attempts)
                .put("unloadEdges",budget.edges).put("verifiedPrefixCount",events.size());
        report.set("unloadDiagnostics",json.readTree(json.writeValueAsString(memo.stats())));
        if(ok)report.set("unloadOrder",json.readTree(json.writeValueAsString(events.stream().map(p->p.vehicle().v().id()).toList())));
        var target=cars.stream().filter(c->c.v().id()==11932).findFirst().orElseThrow();
        var options=LegPlanner.choices(ctx.grid(),target.v(),cars.stream().filter(c->c!=target).toList(),null,28100);
        int collisions=0;double minGap=Double.POSITIVE_INFINITY;
        for(var c:cars)if(c!=target){double gap=ZoneReplay.gap(target,c);minGap=Math.min(minGap,gap);if(gap<600)collisions++;}
        report.putObject("reference11932").put("xMm",target.x()).put("zMm",target.z())
                .put("minimumParkedGapMm",minGap).put("parkedCollisions",collisions)
                .put("dynamicCandidateCount",options.size()).put("inDynamicCandidates",options.stream()
                        .anyMatch(c->c.x()==target.x()&&c.z()==target.z()))
                .put("straightCorridorRiskScore",UnloadAccessHeuristic.risk(cars));
        var alternatives=report.putArray("singleMoveChecksFor11932");
        int checkedMoves=0;
        for(var mover:UnloadAccessHeuristic.repairTargets(cars,11932,1)) {
            var others=new ArrayList<>(cars);others.remove(mover);
            var moveOptions=LegPlanner.choices(ctx.grid(),mover.v(),others,mover,28100);
            for(var pose:moveOptions) {
                if(checkedMoves>=48)break;
                if(pose.x()==mover.x() && pose.z()==mover.z())continue;
                if(PartialPlacementSearch.candidateRejection(ctx.fixture(),Collections.nCopies(ctx.fixture().visits().size(),ctx.grid()),
                        mover.v(),pose,others)!=null)continue;
                checkedMoves++;var changed=new ArrayList<>(others);changed.add(pose);
                var movedTarget=changed.stream().filter(c->c.v().id()==11932).findFirst().orElseThrow();
                var path=FreeSpaceAccess.plan(1,0,false,movedTarget,gate,changed,1500,30000);
                alternatives.addObject().put("movedId",mover.v().id()).put("xMm",pose.x()).put("zMm",pose.z())
                        .put("targetDirectStateStatus",path.status()).put("nodes",path.nodes()).put("edges",path.edges());
            }
            if(checkedMoves>=48)break;
        }
        for(boolean firstOnly:new boolean[]{true,false}) {
            var vehicles=ctx.vehicles().stream().filter(v->!firstOnly||v.board()==0).toList();
            var fixture=new ReservationWitness.Fixture("REPLAY",0,"V7.4","STERN_40",ctx.fixture().visits().stream()
                    .map(s->new MultiStopPlanner.Stop(s.order(),s.port(),s.requests().stream().filter(vehicles::contains).toList())).toList(),
                    MultiStopPlanner.State.empty());
            var choices=new HashMap<Long,List<Car>>();
            vehicles.forEach(v->choices.put(v.id(),LegPlanner.choices(ctx.grid(),v,List.of(),null,28100)));
            var order=vehicles.stream().sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
            var metrics=new PartialPlacementSearch.BacktrackMetrics();
            var result=PartialPlacementSearch.experiment(fixture,ctx.grid(),order,choices,metrics,true,30000);
            var scope=report.putObject(firstOnly?"first30":"full34").put("vehicles",vehicles.size())
                    .put("status",result.status()).put("limit",metrics.limitReason()).put("expanded",result.expanded())
                    .put("maxFirstSegment",metrics.maxFirstSegment()).put("deepest",metrics.deepest().size())
                    .put("repairCandidates",metrics.repairCandidates()).put("prefixAssessmentStates",metrics.prefixAssessmentStates())
                    .put("prefixAssessmentAttempts",metrics.prefixAssessmentAttempts()).put("fullValidated",false);
            scope.set("repairTrials",json.readTree(json.writeValueAsString(metrics.repairTrials())));
            if(result.schedule()!=null && result.replay()!=null && result.status().equals("VALID_PLAN")) {
                FreeSpaceVoyage.verifyReplay(fixture,result.schedule(),result.replay());
                new IncrementalPlanner(0,Map.of()).verify(result.schedule(),result.replay().events(),vehicles);
                scope.put("fullValidated",true).put("peakCenterScore",value(result.schedule()).score().peak());
                scope.set("steps",json.readTree(json.writeValueAsString(FreeSpaceVoyage.describePassage(
                        List.of(),result.replay().events(),gate))));
            } else scope.put("peakCenterScore","N/A");
            if(!scope.path("fullValidated").asBoolean()) {
                var root=RootLayoutSearch.experiment(fixture,ctx.grid(),vehicles,false,30000,25000);
                scope.put("rootStatus",root.searchPhase()).put("rootExpanded",root.expanded());
                if(root.schedule()!=null && root.proof()!=null) {
                    FreeSpaceVoyage.verifyReplay(fixture,root.schedule(),root.proof());
                    new IncrementalPlanner(0,Map.of()).verify(root.schedule(),root.proof().events(),vehicles);
                    scope.put("fullValidated",true).put("peakCenterScore",value(root.schedule()).score().peak());
                    scope.set("steps",json.readTree(json.writeValueAsString(FreeSpaceVoyage.describePassage(
                            List.of(),root.proof().events(),gate))));
                }
            }
        }
        Files.writeString(file.resolveSibling(file.getFileName()+".unload-aware.json"),
                json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }
}
