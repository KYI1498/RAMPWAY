package com.project.rampway.stowage.v74;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** DB-free visual diagnostic fixture based on the previously observed demo model mix. */
class SyntheticDemoTrialSnapshotTest {
    private static Vehicle vehicle(long id,VehicleType type,int length,int width,int height,double kg,int exit) {
        return new Vehicle(id,type,PriorityType.GENERAL,length,width,height,kg,0,exit);
    }

    private static List<Vehicle> fleet() {
        var v=new ArrayList<Vehicle>();
        for(int i=0;i<29;i++)v.add(vehicle(11929+i,VehicleType.SMALL,3595,1595,1460,1300,1));
        v.add(vehicle(11958,VehicleType.TRUCK_5T,8660,2420,2660,10430,1));
        return List.copyOf(v);
    }

    @Test
    void writesTwoTwentyNineVehicleFailureSnapshotsForSyntheticVisualization() throws Exception {
        var fleet=fleet();
        var visits=new ArrayList<MultiStopPlanner.Stop>();
        visits.add(new MultiStopPlanner.Stop(0,"board",fleet));
        for(int i=1;i<=4;i++)visits.add(new MultiStopPlanner.Stop(i,"stop"+i,List.of()));
        var fixture=new ReservationWitness.Fixture("SYNTHETIC-DEMO-30",0,"V7.4","STERN_40",
                visits,MultiStopPlanner.State.empty());
        var result=RootLayoutSearch.search(fixture,LegPlanner.gridForVehicles(fleet),fleet);
        var snapshots=result.trialDiagnostics().stream().filter(t->t.placedVehicleCount()==29
                && t.failedVehicleId()!=null).limit(2).toList();
        assertEquals(2,snapshots.size(),"Synthetic input must produce two 29-car failed attempts.");
        var dir=Path.of("build","reports","stowage-diagnostics");
        Files.createDirectories(dir);
        var json=new ObjectMapper();
        Files.writeString(dir.resolve("synthetic-29-car-trial-snapshots.json"),json.writeValueAsString(snapshots));
    }
}
