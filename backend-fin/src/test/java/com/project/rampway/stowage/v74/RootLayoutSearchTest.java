package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import java.util.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import static org.junit.jupiter.api.Assertions.*;

class RootLayoutSearchTest {
    @Test void elevenVehicleBookingHasACompleteReplayableLayout() {
        var vehicles = new ArrayList<Vehicle>();
        for (int i = 1; i <= 11; i++) vehicles.add(new Vehicle(i, VehicleType.MEDIUM, PriorityType.GENERAL,
                4800, 1850, 1500, 2000, 0, 1));
        var fixture = fixture(vehicles);
        var result = RootLayoutSearch.search(fixture, LegPlanner.grid(3,4,24000,0), vehicles);
        assertNotNull(result.schedule());
        FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.proof());
        assertEquals(11, result.schedule().frames().getFirst().cars().size());
    }

    @Test void defaultPolicyAllowsGroupsBeyondFormerCountCaps() {
        var vehicles = new ArrayList<Vehicle>();
        for (int i=0; i<5; i++) vehicles.add(new Vehicle(i+1, VehicleType.BUS,
                PriorityType.GENERAL,4000,1800,1500,2000,0,1));
        assertTrue(LoadingGroupPolicy.DEFAULT.allows(vehicles));
    }

    private static ReservationWitness.Fixture fixture(List<Vehicle> vehicles) {
        var visits=new ArrayList<MultiStopPlanner.Stop>();
        for(int i=0;i<=4;i++) {
            int stopOrder=i;
            visits.add(new MultiStopPlanner.Stop(i,i==0?"board":"stop"+i,
                    vehicles.stream().filter(v->v.board()==stopOrder).toList()));
        }
        return new ReservationWitness.Fixture("synthetic",0,"V74","STERN_40",visits,MultiStopPlanner.State.empty());
    }
    @Test void fourVehiclesKeepSafetyAndImproveBalance() {
        var vehicles=new ArrayList<Vehicle>();
        for(int i=0;i<4;i++)vehicles.add(new Vehicle(i+1,VehicleType.MEDIUM,PriorityType.GENERAL,
                5460,1900,1495,2200,0,1));
        var fixture=fixture(vehicles);
        var result=RootLayoutSearch.search(fixture,LegPlanner.grid(3,4,24000,0),vehicles);
        assertNotNull(result.schedule());
        FreeSpaceVoyage.verifyReplay(fixture,result.schedule(),result.proof());
        assertEquals(4,result.schedule().frames().getFirst().cars().size());
        assertTrue(ZonePlan.value(result.schedule()).score().peak()<0.0060600507);
    }
    @Test void sixteenVehiclesAreReplannedFromEmptyDeck() {
        var vehicles=new ArrayList<Vehicle>();
        vehicles.add(new Vehicle(1,VehicleType.TRUCK_5T,PriorityType.GENERAL,8660,2420,2660,5530,0,2));
        vehicles.add(new Vehicle(2,VehicleType.TRUCK_1T,PriorityType.GENERAL,5135,1740,1970,1805,0,3));
        vehicles.add(new Vehicle(3,VehicleType.MEDIUM,PriorityType.GENERAL,5460,1900,1495,2000,0,4));
        vehicles.add(new Vehicle(4,VehicleType.TRUCK_1T,PriorityType.GENERAL,5135,1740,1970,1805,0,1));
        for(int i=5;i<=16;i++)vehicles.add(new Vehicle(i,VehicleType.MEDIUM,PriorityType.GENERAL,
                5460,1900,1495,1900,0,1));
        var fixture=fixture(vehicles);
        var result=RootLayoutSearch.search(fixture,LegPlanner.grid(3,4,24000,0),vehicles);
        assertNotNull(result.schedule(),"현재 탐색에서 해를 찾지 못함");
        FreeSpaceVoyage.verifyReplay(fixture,result.schedule(),result.proof());
        assertEquals(16,result.schedule().frames().getFirst().cars().size());
        assertEquals(16,result.proof().events().stream().filter(e->e.entering()).count());
    }

    @Test void stern40BowLaneFitsTheRegistered2500MillimeterBus() {
        var grid = LegPlanner.grid(3, 4, 24000, 0);
        var bus = new Vehicle(9001, VehicleType.BUS, PriorityType.GENERAL,
                11395, 2500, 3780, 11000, 0, 1);

        assertTrue(grid.bow().stream().anyMatch(lane -> lane.width() >= bus.width()),
                "시연 버스 폭 2,500mm를 수용하는 선수 차로가 있어야 합니다.");
        assertFalse(LegPlanner.choices(grid, bus, List.of(), null, 28100).isEmpty(),
                "시연 버스의 정적 배치 후보가 생성되어야 합니다.");
    }

    @Test void rootSearchUsesValidatedBoundedMultistartAbove24Vehicles() {
        var vehicles = new ArrayList<Vehicle>();
        for (int i = 0; i < 30; i++) {
            vehicles.add(new Vehicle(i + 1, VehicleType.SMALL, PriorityType.GENERAL,
                    3595, 1595, 1460, 1300, 0, 1));
        }
        var fixture = fixture(vehicles);
        var result = RootLayoutSearch.search(fixture, LegPlanner.gridForVehicles(vehicles), vehicles);

        assertNotNull(result.schedule());
        assertEquals("BOUNDED_MULTISTART", result.searchPhase());
        assertEquals(result.trials(), result.trialDiagnostics().size());
        System.out.println("ROOT_30_SYNTHETIC_TRIALS=" + result.trials() + "; summary="
                + RootLayoutSearch.summarizeTrials(result.trialDiagnostics()));
        assertTrue(result.trialDiagnostics().stream().anyMatch(t -> t.stopReason().equals("VALIDATED")));
        FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.proof());
        assertEquals(30, result.schedule().frames().getFirst().cars().size());
    }

    @Test void boundedBeamFallbackValidatesSixteenTwentyTwentyFiveAndThirtyVehicleStages() {
        for (int count : List.of(16, 20, 25, 30)) {
            var vehicles = new ArrayList<Vehicle>();
            for (int i = 0; i < count; i++) {
                vehicles.add(new Vehicle(20_000L + i,VehicleType.SMALL,PriorityType.GENERAL,
                        3595,1595,1460,1300,0,1));
            }
            var fixture = fixture(vehicles);
            long started = System.nanoTime();
            // The 30-vehicle stage exercises the production feasible-first path; smaller stages
            // directly exercise the alternate-order fallback.
            var result = count == 30
                    ? RootLayoutSearch.search(fixture, LegPlanner.gridForVehicles(vehicles), vehicles)
                    : RootLayoutSearch.searchBeam(fixture, LegPlanner.gridForVehicles(vehicles), vehicles);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            System.out.printf("V74_STAGE_DIAG,count=%d,found=%s,expanded=%d,checked=%d,phase=%s,elapsedMs=%d%n",
                    count,result.schedule()!=null,result.expanded(),result.checked(),result.searchPhase(),elapsedMs);

            assertNotNull(result.schedule(), "Bounded beam did not find a validated synthetic " + count + "-vehicle plan");
            assertEquals(count, result.schedule().frames().getFirst().cars().size());
            FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.proof());
            assertEquals("VALID_PLAN", result.proof().status());
            System.out.printf("V74_STAGE,count=%d,placed=%d,unplaced=%d,expanded=%d,checked=%d,phase=%s,elapsedMs=%d%n",
                    count, result.schedule().frames().getFirst().cars().size(),
                    count - result.schedule().frames().getFirst().cars().size(), result.expanded(),
                    result.checked(), result.searchPhase(), elapsedMs);
        }
    }

    @Test void multiStopBeamReplayKeepsEveryVehicleAndSequentialUnloadPathValid() {
        var vehicles = List.of(
                new Vehicle(21_001, VehicleType.SMALL, PriorityType.GENERAL, 3595,1595,1460,1300,0,2),
                new Vehicle(21_002, VehicleType.MEDIUM, PriorityType.GENERAL, 4845,1835,1455,1750,0,3),
                new Vehicle(21_003, VehicleType.SMALL, PriorityType.GENERAL, 3595,1595,1460,1300,1,3),
                new Vehicle(21_004, VehicleType.MEDIUM, PriorityType.GENERAL, 4845,1835,1455,1750,1,4),
                new Vehicle(21_005, VehicleType.SMALL, PriorityType.GENERAL, 3595,1595,1460,1300,2,4),
                new Vehicle(21_006, VehicleType.SMALL, PriorityType.GENERAL, 3595,1595,1460,1300,0,4));
        var fixture = fixture(vehicles);
        var result = RootLayoutSearch.searchBeam(fixture, LegPlanner.gridForVehicles(vehicles), vehicles);
        System.out.printf("V74_MULTISTOP_DIAG,found=%s,expanded=%d,checked=%d,phase=%s%n",
                result.schedule()!=null,result.expanded(),result.checked(),result.searchPhase());

        assertNotNull(result.schedule());
        assertEquals(6, ZonePlan.bookings(result.schedule()).size());
        FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.proof());
        assertEquals("VALID_PLAN", result.proof().status());
    }

    @Test void rootMultiStartCanCompareLegacyAndVehicle11937FirstOnIdenticalInput() {
        var constrained = new Vehicle(11937,VehicleType.BUS,PriorityType.GENERAL,
                11395,2500,3780,8000,0,1);
        var ordinary = new Vehicle(11938,VehicleType.TRUCK_5T,PriorityType.GENERAL,
                8660,2600,2660,10000,0,1);
        var input=List.of(constrained,ordinary);
        var fixture=fixture(input);
        var grid=LegPlanner.gridForVehicles(input);

        var legacy=RootLayoutSearch.searchMultiStart(fixture,grid,input);
        var first=RootLayoutSearch.searchPrioritizingVehicle(fixture,grid,input,11937);

        assertEquals(11938L,legacy.trialDiagnostics().getFirst().vehicleOrder().getFirst());
        assertEquals(11937L,first.trialDiagnostics().getFirst().vehicleOrder().getFirst());
        assertNotNull(legacy.schedule());
        assertNotNull(first.schedule());
        System.out.println("ROOT_ORDER_COMPARE_SYNTHETIC legacyFirst="
                +legacy.trialDiagnostics().getFirst().vehicleOrder().getFirst()+", legacyTrials="+legacy.trials()
                +", legacyExpanded="+legacy.expanded()+", legacyFailed="
                +RootLayoutSearch.summarizeFailedVehicles(legacy.trialDiagnostics())+", priorityFirst="
                +first.trialDiagnostics().getFirst().vehicleOrder().getFirst()+", priorityTrials="+first.trials()
                +", priorityExpanded="+first.expanded()+", priorityFailed="
                +RootLayoutSearch.summarizeFailedVehicles(first.trialDiagnostics()));
        FreeSpaceVoyage.verifyReplay(fixture,legacy.schedule(),legacy.proof());
        FreeSpaceVoyage.verifyReplay(fixture,first.schedule(),first.proof());
    }
}
