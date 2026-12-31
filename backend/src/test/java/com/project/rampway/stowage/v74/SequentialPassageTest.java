package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.project.rampway.stowage.v74.ZonePlan.Car;

class SequentialPassageTest {
    private final ObjectMapper json=new ObjectMapper();
    private StowageEngine.Vehicle vehicle(long id,int exit) {
        return new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,3000,2500,1500,1500,1,exit);
    }
    private Car at(StowageEngine.Vehicle v,double x,double z) { return new Car(v,x,z,0,List.of()); }

    @Test void laterVehicleCanLeaveOnlyAfterFrontVehiclesDischarge() throws Exception {
        var a=vehicle(1,2);var b=vehicle(2,2);var c=vehicle(3,2);var rear=vehicle(4,2);
        var cars=List.of(at(a,-3100,12000),at(b,0,12000),at(c,3100,12000),at(rear,0,26000));
        var gate=FreeSpaceAccess.Gate.defaultGate();
        var initially=FreeSpaceAccess.plan(1,0,false,cars.getLast(),gate,cars,5000,30000);
        assertNull(initially.proof(),"Front row must block the rear vehicle initially");
        var input=json.readTree("""
            {"currentStopOrder":2,"vehicles":[{"id":1,"alightingStopOrder":2},
              {"id":2,"alightingStopOrder":2},{"id":3,"alightingStopOrder":2},
              {"id":4,"alightingStopOrder":2}],"retainedPositions":{
              "1":{"deckId":1,"xMm":3300,"yMm":12000,"rotationDeg":0},
              "2":{"deckId":1,"xMm":6400,"yMm":12000,"rotationDeg":0},
              "3":{"deckId":1,"xMm":9500,"yMm":12000,"rotationDeg":0},
              "4":{"deckId":1,"xMm":6400,"yMm":26000,"rotationDeg":0}}}
            """);
        var planner=new RetainedPlacementPlanner(1,1,175277,List.of(a,b,c,rear),input,json);
        var solution=planner.solve();assertNotNull(solution);
        assertNull(planner.validate(planner.placements(solution)));
        var steps=planner.passageSteps(solution);
        assertEquals(4,steps.size());
        var last=steps.getLast();assertEquals(4,last.vehicleId());
        assertEquals("VALID_PLAN",last.pathStatus());
        assertNotEquals("VALID_PLAN",last.beforeStopStatus());
        assertEquals(List.of(4L),last.beforeIds());assertTrue(last.afterIds().isEmpty());
        var dir=Path.of("build","reports","stowage-diagnostics");Files.createDirectories(dir);
        Files.writeString(dir.resolve("sequential-unload-synthetic.json"),json.writerWithDefaultPrettyPrinter()
                .writeValueAsString(steps));
    }

    @Test void verifiedDischargeFreesSpaceForNewBoardingWithoutMovingFixedCars() {
        var old=vehicle(1,2);var newCar=vehicle(2,3);
        var input=json.readTree("""
            {"currentStopOrder":2,"vehicles":[{"id":1,"alightingStopOrder":2},
              {"id":2,"alightingStopOrder":3}],"retainedPositions":{
              "1":{"deckId":1,"xMm":6400,"yMm":12000,"rotationDeg":0}}}
            """);
        var planner=new RetainedPlacementPlanner(1,1,175277,List.of(old,newCar),input,json);
        var rows=json.readTree("""
            [{"reservationVehicleId":1,"deckId":1,"xMm":6400,"yMm":12000,"rotationDeg":0,"isFixed":true,"loadingOrder":1},
             {"reservationVehicleId":2,"deckId":1,"xMm":6400,"yMm":12000,"rotationDeg":0,"isFixed":false,"loadingOrder":2}]
            """);
        assertNull(planner.validate(rows));
    }

    @Test void centralAnchorsRespectCasingHeightAndClearance() {
        var front=at(vehicle(1,2),0,12000);
        var later=vehicle(2,3);
        assertTrue(CentralSpaceCandidates.laterThanAnother(later,List.of(front)));
        var zs=CentralSpaceCandidates.centers(later,List.of(front));assertFalse(zs.isEmpty());
        for(double z:zs) {
            var candidate=at(later,0,z);
            assertTrue(candidate.hi()<=41900 && ZoneReplay.gap(candidate,front)>=600);
        }
        var grid=LegPlanner.gridForVehicles(List.of(front.v(),later));
        var parked=ZonePlan.car(grid,front.v(),0,12000,1);
        var options=LegPlanner.choices(grid,later,List.of(parked),null,28100);
        assertTrue(options.stream().anyMatch(p->p.x()==0 && ZoneReplay.gap(p,parked)>=600));
    }

    @Test void fullVoyageReplayVerifiesSequentialDischarge() {
        var a=vehicle(1,2);var b=vehicle(2,2);var c=vehicle(3,2);var rear=vehicle(4,2);
        var fleet=List.of(a,b,c,rear);var grid=LegPlanner.gridForVehicles(fleet);
        var cars=List.of(ZonePlan.car(grid,a,-3100,12000,0),ZonePlan.car(grid,b,0,12000,1),
                ZonePlan.car(grid,c,3100,12000,2),ZonePlan.car(grid,rear,0,19500,1));
        var fixture=new ReservationWitness.Fixture("SEQUENTIAL",0,"V7.4","STERN_40",List.of(
                new MultiStopPlanner.Stop(0,"start",List.of()),new MultiStopPlanner.Stop(1,"board",fleet),
                new MultiStopPlanner.Stop(2,"exit",List.of())),MultiStopPlanner.State.empty());
        var schedule=ZonePlan.assemble(fixture,grid,cars);var gate=FreeSpaceAccess.Gate.defaultGate();
        var replay=FreeSpaceVoyage.replay(fixture,schedule,gate,true,500,1500,30000);
        assertEquals("VALID_PLAN",replay.status());
        assertDoesNotThrow(()->FreeSpaceVoyage.verifyReplay(fixture,schedule,replay,gate));
        var steps=FreeSpaceVoyage.describePassage(List.of(),replay.events(),gate);
        assertEquals(8,steps.size());
        assertTrue(steps.stream().anyMatch(s->!s.entering() && s.vehicleId()==4 &&
                s.beforeStopStatus().equals("NO_PATH_FOUND") && s.pathStatus().equals("VALID_PLAN")));
    }
}
