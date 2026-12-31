package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MixedFleetWideTruckPlacementTest {
    static List<Vehicle> fleet() {
        var vehicles = new ArrayList<Vehicle>();
        for (int i=0; i<6; i++) vehicles.add(new Vehicle(11881+i,VehicleType.MEDIUM,
                PriorityType.GENERAL,5460,1900,1495,2050,0,1));
        for (int i=0; i<2; i++) vehicles.add(new Vehicle(11887+i,VehicleType.TRUCK_1T,
                PriorityType.GENERAL,5135,1740,1970,2300,0,1));
        vehicles.add(new Vehicle(11889,VehicleType.TRUCK_18T,PriorityType.GENERAL,12610,2490,2870,20000,0,1));
        vehicles.add(new Vehicle(11890,VehicleType.TRUCK_25T,PriorityType.GENERAL,12630,2495,2980,25000,0,1));
        return vehicles;
    }
    @Test void mixedFleetIncludesWideTruckAndProducesVerifiedPlan() {
        var vehicles = fleet();
        var grid = LegPlanner.gridForVehicles(vehicles);
        var oldGrid = LegPlanner.grid(3,4,24000,0);
        assertFalse(LegPlanner.choices(oldGrid,vehicles.get(8),List.of(),null,28100).isEmpty());
        assertFalse(LegPlanner.choices(oldGrid,vehicles.get(9),List.of(),null,28100).isEmpty());
        for (var v : vehicles) assertFalse(LegPlanner.choices(grid,v,List.of(),null,28100).isEmpty(), "vehicle " + v.id());
        var fixture = new ReservationWitness.Fixture("mixed-1249",0,"V74","STERN_40",
                List.of(new MultiStopPlanner.Stop(0,"board",vehicles),
                        new MultiStopPlanner.Stop(1,"arrival",List.of())),MultiStopPlanner.State.empty());
        var choices = new HashMap<Long,List<ZonePlan.Car>>();
        for (var v : vehicles) choices.put(v.id(),LegPlanner.choices(grid,v,List.of(),null,28100));
        var partial = PartialPlacementSearch.search(fixture,grid,
                vehicles.stream().sorted(Comparator.comparingDouble(Vehicle::kg).reversed()).toList(),
                choices,8,5000,500,1500,30000);
        var root = RootLayoutSearch.search(fixture,grid,vehicles);
        System.out.println("PARTIAL=" + partial.status() + " expanded=" + partial.expanded()
                + " checked=" + partial.checked() + " ROOT expanded=" + root.expanded() + " checked=" + root.checked());
        assertNotNull(root.schedule());
        FreeSpaceVoyage.verifyReplay(fixture,root.schedule(),root.proof());
        assertEquals(10,root.schedule().frames().getFirst().cars().size());
    }
}
