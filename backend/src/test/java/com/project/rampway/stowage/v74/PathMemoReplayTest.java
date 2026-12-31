package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static org.junit.jupiter.api.Assertions.*;

class PathMemoReplayTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void cacheRebindsAndVerifiesProofAndSeparatesOccupancyAndBudgets() {
        var v=new StowageEngine.Vehicle(1,VehicleType.SMALL,PriorityType.GENERAL,3000,1800,1500,1500,0,1);
        var car=new Car(v,0,12000,0,List.of());var gate=FreeSpaceAccess.Gate.defaultGate();
        var memo=new PathMemo(true,true,10);
        var first=memo.plan(0,0,true,car,gate,List.of(),1500,30000,List.of());
        var second=memo.plan(0,7,true,car,gate,List.of(),1500,30000,List.of());
        assertNotNull(first.proof());assertNotNull(second.proof());assertEquals(7,second.proof().sequence());
        assertDoesNotThrow(()->FreeSpaceVerifier.verify(second.proof(),0,7,true,car,gate,List.of()));
        memo.plan(0,0,true,car,gate,List.of(),1501,30000,List.of());
        var other=new Car(new StowageEngine.Vehicle(2,VehicleType.SMALL,PriorityType.GENERAL,
                3000,1800,1500,1500,0,1),3500,12000,0,List.of());
        memo.plan(0,0,true,car,gate,List.of(other),1500,30000,List.of());
        var blocker=new Car(other.v(),0,8000,0,List.of());
        var rerouted=memo.plan(0,0,true,car,gate,List.of(blocker),1500,30000,List.of());
        if(rerouted.proof()!=null)assertDoesNotThrow(()->FreeSpaceVerifier.verify(
                rerouted.proof(),0,0,true,car,gate,List.of(blocker)));
        assertEquals(2,memo.stats().cacheHits());assertEquals(1,memo.stats().verifiedRouteHits());
        assertEquals(1,memo.stats().rejectedRoutes());assertEquals(3,memo.stats().searches());
    }

    @Test void equivalentFootprintsReuseOnlyReverifiedProofs() {
        var gate=FreeSpaceAccess.Gate.defaultGate();var memo=new PathMemo(true,true,10);
        var first=new Car(new StowageEngine.Vehicle(11,VehicleType.SMALL,PriorityType.GENERAL,
                3000,1800,1500,1500,0,1),0,12000,0,List.of());
        var sameShape=new Car(new StowageEngine.Vehicle(12,VehicleType.SMALL,PriorityType.GENERAL,
                3000,1800,1500,1600,0,1),0,12000,0,List.of());
        assertNotNull(memo.plan(0,0,true,first,gate,List.of(),1500,30000,List.of()).proof());
        var reused=memo.plan(0,1,true,sameShape,gate,List.of(),1500,30000,List.of());
        assertNotNull(reused.proof());assertEquals(12,reused.proof().vehicle().v().id());
        assertDoesNotThrow(()->FreeSpaceVerifier.verify(reused.proof(),0,1,true,sameShape,gate,List.of()));
        assertEquals(1,memo.stats().searches());assertEquals(1,memo.stats().cacheHits());
    }

    @Test @EnabledIfEnvironmentVariable(named="RAMPWAY_DIAGNOSTIC_FILE",matches=".+")
    void auditFixedInput() throws Exception {
        Path file=Path.of(System.getenv("RAMPWAY_DIAGNOSTIC_FILE")).toAbsolutePath();
        var doc=json.readTree(Files.readString(file));
        assertEquals(1252,doc.path("voyageId").asLong());assertEquals(6243,doc.path("stopId").asLong());
        assertEquals("FINAL",doc.path("executionMode").asString());
        var engine=new StowageEngineService(json);
        var ctx=engine.prepare(new V74PlacementAdapter(json,engine).engineInputForReplay(doc.path("input")));
        assertEquals(34,ctx.vehicles().size());
        var order=ctx.vehicles().stream().sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
        var choices=new HashMap<Long,List<Car>>();
        for(var v:order)choices.put(v.id(),LegPlanner.choices(ctx.grid(),v,List.of(),null,28100));
        var metrics=new PartialPlacementSearch.BacktrackMetrics();
        var search=PartialPlacementSearch.experiment(ctx.fixture(),ctx.grid(),order,choices,metrics,true,30000);
        var report=json.createObjectNode().put("voyageId",1252).put("stopId",6243).put("mode","FINAL")
                .put("inputVehicles",34).put("searchStatus",search.status()).put("searchExpanded",search.expanded())
                .put("searchLimit",metrics.limitReason()).put("fullValidated",false)
                .put("pathEventBudget",500).put("pathNodeBudget",1500).put("pathEdgeBudget",30000)
                .put("cacheKeyBasis","EXACT_FOOTPRINTS_GATE_POLICY_AND_BUDGETS");
        var stops=report.putObject("stopIdsByOrdinal");
        for(var s:ctx.fixture().visits())stops.put(Integer.toString(s.order()),s.port());
        if(search.schedule()!=null && search.replay()!=null && search.status().equals("VALID_PLAN")) {
            FreeSpaceVoyage.verifyReplay(ctx.fixture(),search.schedule(),search.replay());
            new IncrementalPlanner(0,Map.of()).verify(search.schedule(),search.replay().events(),ctx.vehicles());
            report.put("fullValidated",true).put("peakCenterScore",ZonePlan.value(search.schedule()).score().peak());
        }
        if(!report.path("fullValidated").asBoolean()) {
            var root=RootLayoutSearch.experiment(ctx.fixture(),ctx.grid(),ctx.vehicles(),false,30000,25000);
            report.put("rootStatus",root.searchPhase()).put("rootExpanded",root.expanded());
            if(root.schedule()!=null && root.proof()!=null) {
                FreeSpaceVoyage.verifyReplay(ctx.fixture(),root.schedule(),root.proof());
                new IncrementalPlanner(0,Map.of()).verify(root.schedule(),root.proof().events(),ctx.vehicles());
                report.put("fullValidated",true).put("peakCenterScore",ZonePlan.value(root.schedule()).score().peak());
            }
        }
        var cars=metrics.deepest();report.put("partialVehicleCount",cars.size());
        var ids=new HashSet<Long>();cars.forEach(c->ids.add(c.v().id()));
        var fixture=new ReservationWitness.Fixture("AUDIT_SUBSET",0,"V7.4","STERN_40",
                ctx.fixture().visits().stream().map(s->new MultiStopPlanner.Stop(s.order(),s.port(),
                        s.requests().stream().filter(v->ids.contains(v.id())).toList())).toList(),MultiStopPlanner.State.empty());
        var schedule=ZonePlan.assemble(fixture,ctx.grid(),cars);var gate=FreeSpaceAccess.Gate.defaultGate();
        var beforeMemo=new PathMemo(false,true,2048,false);
        var directedMemo=new PathMemo(false,true,2048,true);var afterMemo=new PathMemo(true,true,2048,true);
        var before=FreeSpaceVoyage.replay(fixture,schedule,gate,true,500,1500,30000,beforeMemo);
        var directed=FreeSpaceVoyage.replay(fixture,schedule,gate,true,500,1500,30000,directedMemo);
        var after=FreeSpaceVoyage.replay(fixture,schedule,gate,true,500,1500,30000,afterMemo);
        if(before.status().equals("VALID_PLAN"))FreeSpaceVoyage.verifyReplay(fixture,schedule,before);
        if(directed.status().equals("VALID_PLAN"))FreeSpaceVoyage.verifyReplay(fixture,schedule,directed);
        if(after.status().equals("VALID_PLAN")) {
            FreeSpaceVoyage.verifyReplay(fixture,schedule,after);
            new IncrementalPlanner(0,Map.of()).verify(schedule,after.events(),fixture.requests());
        }
        assertTrue(afterMemo.stats().searches()<=directedMemo.stats().searches());
        report.put("replayScope",cars.size()==34?"FULL_ROUTE":"PARTIAL_SUBSET_ONLY")
                .put("uncachedStatus",before.status()).put("cachedStatus",after.status());
        report.set("uncached",json.readTree(json.writeValueAsString(beforeMemo.stats())));
        report.put("directedStatus",directed.status());
        report.set("directedNoCache",json.readTree(json.writeValueAsString(directedMemo.stats())));
        report.set("cached",json.readTree(json.writeValueAsString(afterMemo.stats())));
        var sample=afterMemo.stats().lastFailure();
        if(sample!=null) {
            var byId=new HashMap<Long,StowageEngine.Vehicle>();ctx.vehicles().forEach(v->byId.put(v.id(),v));
            var occupied=sample.atAttempt().stream().map(p->new Car(byId.get(p.vehicleId()),p.xMm(),p.zMm(),0,List.of())).toList();
            var target=occupied.stream().filter(c->c.v().id()==sample.vehicleId()).findFirst().orElse(null);
            if(target!=null) {
                // A separate diagnostic retry with a larger edge budget never counts as a full-route result.
                var probe=FreeSpaceAccess.plan(sample.stop(),sample.sequence(),sample.entering(),target,gate,occupied,1500,150000);
                var detail=report.putObject("extendedSinglePathProbe").put("vehicleId",sample.vehicleId())
                        .put("stopOrdinal",sample.stop()).put("nodeBudget",1500).put("edgeBudget",150000)
                        .put("status",probe.status()).put("nodes",probe.nodes()).put("edges",probe.edges());
                if(probe.proof()!=null) {
                    FreeSpaceVerifier.verify(probe.proof(),sample.stop(),sample.sequence(),sample.entering(),target,gate,occupied);
                    detail.set("verifiedWaypoints",json.readTree(json.writeValueAsString(probe.proof().waypoints())));
                }
            }
        }
        Path out=file.resolveSibling(file.getFileName()+".path-audit.json");
        Files.writeString(out,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        if(sample!=null) {
            Files.writeString(file.resolveSibling(file.getFileName()+".occupancy.svg"),svg(sample,ctx.fixture()));
        }
    }

    private String svg(PathMemo.FailureSample f,ReservationWitness.Fixture fixture) {
        double scale=.023, left=45, top=58, panel=350;
        String stopId=fixture.visits().get(f.stop()).port();
        var s=new StringBuilder("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1260\" height=\"760\" viewBox=\"0 0 1260 760\"><rect width=\"100%\" height=\"100%\" fill=\"white\"/>");
        s.append("<g font-family=\"Arial,sans-serif\" fill=\"#182334\"><text x=\"45\" y=\"24\" font-size=\"17\">Search diagnostic - PARTIAL SUBSET; not an approved plan</text>");
        s.append("<text x=\"45\" y=\"45\" font-size=\"13\">stop ").append(stopId).append(" / vehicle ").append(f.vehicleId())
                .append(" / ").append(f.status()).append(" / nodes ").append(f.nodes()).append(" / edges ").append(f.edges()).append("</text>");
        for(int i=0;i<2;i++) {
            double y=top+i*panel;
            var poses=i==0?f.atStopStart():f.atAttempt();
            s.append("<text x=\"45\" y=\"").append(y).append("\" font-size=\"14\">")
                    .append(i==0?"Before stop events":"At failed attempt; removed vehicles dashed").append("</text>");
            double deckTop=y+10, h=12800*scale;
            rect(s,left,deckTop,50200*scale,h,"#f2f5f8","#30445c",false);
            rect(s,left+30120*scale,deckTop,(50200-30120)*scale,h,"#fbe7cf","none",false);
            rect(s,left+41900*scale,deckTop+(6400-1400)*scale,(50200-41900)*scale,2800*scale,"#b2a69a","#776b60",false);
            for(var p:poses)draw(s,p,left,deckTop,scale,p.vehicleId()==f.vehicleId()?"#ef6c55":"#70a9df",false);
            if(i==1)for(var p:f.atStopStart())if(poses.stream().noneMatch(q->q.vehicleId()==p.vehicleId()))
                draw(s,p,left,deckTop,scale,"none",true);
        }
        return s.append("</g></svg>").toString();
    }
    private void draw(StringBuilder s,PathMemo.Pose p,double left,double top,double k,String fill,boolean dashed) {
        double x=left+(p.zMm()-p.lengthMm()/2d)*k,y=top+(6400+p.xMm()-p.widthMm()/2d)*k;
        rect(s,x,y,p.lengthMm()*k,p.widthMm()*k,fill,dashed?"#e07816":"#334b65",dashed);
        if(!dashed)s.append("<text font-size=\"9\" text-anchor=\"middle\" x=\"").append(x+p.lengthMm()*k/2)
                .append("\" y=\"").append(y+p.widthMm()*k/2+3).append("\">").append(p.vehicleId()).append("</text>");
    }
    private void rect(StringBuilder s,double x,double y,double w,double h,String fill,String stroke,boolean dashed) {
        s.append("<rect x=\"").append(x).append("\" y=\"").append(y).append("\" width=\"").append(w)
                .append("\" height=\"").append(h).append("\" fill=\"").append(fill).append("\" stroke=\"")
                .append(stroke).append(dashed?"\" stroke-dasharray=\"4 3\"/>":"\"/>");
    }
}
