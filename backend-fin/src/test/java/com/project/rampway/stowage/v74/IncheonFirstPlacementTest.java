package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.space.ReservationWitness;
import com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage;
import com.project.rampway.stowage.v74.voyage.LegPlanner;
import com.project.rampway.stowage.v74.search.RootLayoutSearch;
import com.project.rampway.stowage.v74.voyage.MultiStopPlanner;

import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IncheonFirstPlacementTest {
    // 02_seed_1248.sql의 첫 기항지 16대와 vehicle_models 1~3의 제원.
    @Test void firstDepartureFromEmptyDeck() {
        int[][] input = {
            {1,1,2,2050},{1,1,2,2150},{3,1,2,2450},{1,1,2,2000},
            {1,1,3,2200},{3,1,3,2700},{2,1,3,7600},{1,1,3,2100},
            {1,1,4,1950},{1,1,4,2050},{1,1,4,2150},{1,1,4,2000},
            {3,1,4,2300},{3,1,4,2800},{1,1,4,2200},{2,1,4,8200}
        };
        var vehicles = new ArrayList<Vehicle>();
        for (int i=0; i<input.length; i++) {
            int model = input[i][0];
            var type = model==1 ? VehicleType.MEDIUM : model==2 ? VehicleType.TRUCK_5T : VehicleType.TRUCK_1T;
            int length = model==1 ? 5460 : model==2 ? 8660 : 5135;
            int width = model==1 ? 1900 : model==2 ? 2420 : 1740;
            int height = model==1 ? 1495 : model==2 ? 2660 : 1970;
            vehicles.add(new Vehicle(i+1,type,PriorityType.GENERAL,length,width,height,input[i][3],
                    input[i][1]-1,input[i][2]-1));
        }
        var stops = new ArrayList<MultiStopPlanner.Stop>();
        for (int i=0; i<5; i++) {
            final int order=i;
            stops.add(new MultiStopPlanner.Stop(i,"stop-"+i,
                    vehicles.stream().filter(v -> v.board()==order).toList()));
        }
        var fixture = new ReservationWitness.Fixture("incheon-first",0,"V74","STERN_40",
                stops,MultiStopPlanner.State.empty());
        var result = RootLayoutSearch.search(fixture,LegPlanner.grid(3,4,24000,0),vehicles);
        assertNotNull(result.schedule());
        FreeSpaceVoyage.verifyReplay(fixture,result.schedule(),result.proof());
        assertEquals(16,result.schedule().frames().getFirst().cars().size());
    }
}
