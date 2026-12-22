package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.space.ReservationWitness;
import com.project.rampway.stowage.v74.space.ZonePlan;
import com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage;
import com.project.rampway.stowage.v74.voyage.LegPlanner;
import com.project.rampway.stowage.v74.search.RootLayoutSearch;
import com.project.rampway.stowage.v74.voyage.MultiStopPlanner;

import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import static org.junit.jupiter.api.Assertions.*;

class PlanReferenceRegressionTest {
    private static List<String[]> rows(String file) throws Exception {
        try (var in = new BufferedReader(new InputStreamReader(
                PlanReferenceRegressionTest.class.getResourceAsStream("/fixtures/" + file),
                StandardCharsets.UTF_8))) {
            return in.lines().skip(1).filter(s -> !s.isBlank()).map(s -> s.split(",")).toList();
        }
    }

    private static void verify(int plan, int count) throws Exception {
        var vehicles = new ArrayList<Vehicle>();
        for (var a : rows("plan-" + plan + "-input.csv")) {
            vehicles.add(new Vehicle(Long.parseLong(a[0]), VehicleType.valueOf(a[1]),
                    PriorityType.valueOf(a[2]), Integer.parseInt(a[3]), Integer.parseInt(a[4]),
                    Integer.parseInt(a[5]), Double.parseDouble(a[6]),
                    Integer.parseInt(a[7]), Integer.parseInt(a[8])));
        }
        assertEquals(count, vehicles.size());
        var byId = new HashMap<Long,Vehicle>();
        vehicles.forEach(v -> byId.put(v.id(), v));
        var reference = rows("plan-" + plan + "-reference.csv");
        assertEquals(count, reference.size());
        var seen = new java.util.HashSet<Long>();
        for (int i = 0; i < reference.size(); i++) {
            var a = reference.get(i);
            var v = byId.get(Long.parseLong(a[0]));
            assertNotNull(v);
            assertTrue(seen.add(v.id()));
            double x = Double.parseDouble(a[1]) - 6400, y = Double.parseDouble(a[2]);
            double left = x - v.width()/2d, right = x + v.width()/2d;
            double lo = y - v.length()/2d, hi = y + v.length()/2d;
            assertEquals(0, Integer.parseInt(a[3]));
            assertTrue(left >= -5800 && right <= 5800 && lo >= 6600 && hi <= 49600);
            assertTrue(hi <= 41900 || left >= 1400 || right <= -1400);
            assertTrue(v.height() <= 4500 && (v.height() <= 3000 || hi <= 30120));
            for (int j = 0; j < i; j++) {
                var b = reference.get(j);
                var other = byId.get(Long.parseLong(b[0]));
                double dx = Math.abs(x - (Double.parseDouble(b[1])-6400)) - (v.width()+other.width())/2d;
                double dy = Math.abs(y - Double.parseDouble(b[2])) - (v.length()+other.length())/2d;
                assertTrue(Math.max(dx,dy) >= 600);
            }
        }
        var stops = new ArrayList<MultiStopPlanner.Stop>();
        for (int i=0; i<5; i++) {
            final int stop=i;
            stops.add(new MultiStopPlanner.Stop(i,"stop-"+i,
                    vehicles.stream().filter(v -> v.board()==stop).toList()));
        }
        var fixture = new ReservationWitness.Fixture("reference",0,"V74","STERN_40",
                stops,MultiStopPlanner.State.empty());
        var result = RootLayoutSearch.search(fixture,LegPlanner.grid(3,4,24000,0),vehicles);
        assertNotNull(result.schedule(),"현재 탐색에서 해를 찾지 못함");
        FreeSpaceVoyage.verifyReplay(fixture,result.schedule(),result.proof());
        assertEquals(count,result.schedule().frames().getFirst().cars().size());
        if (plan==100) assertTrue(ZonePlan.value(result.schedule()).score().peak() < 0.0060600507);
    }

    @Test void plan100FourVehicles() throws Exception { verify(100,4); }
    @Test void plan102SixteenVehicles() throws Exception { verify(102,16); }
}
