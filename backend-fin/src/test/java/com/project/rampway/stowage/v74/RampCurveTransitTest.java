package com.project.rampway.stowage.v74;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class RampCurveTransitTest {
    record F(long id,double x,double z,int l,int w,int h,double kg,boolean loaded) {
        ZonePlan.Car car() {return new ZonePlan.Car(new StowageEngine.Vehicle(id,id==1867?VehicleType.BUS:VehicleType.SMALL,
                PriorityType.GENERAL,l,w,h,kg,1,3),x-6400,z,-1,List.of());}
    }
    static final List<F> ROWS=List.of(
            new F(1872L,3737.5,38382.5,3595,1595,1485,1095,true),
            new F(1879L,5932.5,38382.5,3595,1595,1485,1095,true),
            new F(1883L,9862.209030489488,43568.776973390064,5135,1740,1970,1855,true),
            new F(1871L,11277.5,36102.5,3595,1595,1485,1095,true),
            new F(1877L,1470,34637.5,5135,1740,1970,1855,true),
            new F(1880L,3990,33530,4910,1860,1445,1595,true),
            new F(1881L,6450,33530,4910,1860,1445,1595,true),
            new F(1875L,8950,32565,4910,1860,1445,1595,true),
            new F(1869L,11277.5,31907.5,3595,1595,1485,1095,true),
            new F(1874L,1530,29015,4910,1860,1445,1595,true),
            new F(1870L,4030,28020,4910,1860,1445,1595,true),
            new F(1873L,6490,28020,4910,1860,1445,1595,true),
            new F(1882L,9105,26780,5460,1900,1495,2100,true),
            new F(1876L,1550,23230,5460,1900,1495,2100,true),
            new F(1884L,9310,21022.5,4855,2310,2915,6520,true),
            new F(1878L,6345,20635,8660,2420,2660,10430,true),
            new F(1864L,3737.5,18102.5,3595,1595,1485,1095,true),
            new F(1868L,1470,14677.5,5135,1740,1970,1855,true),
            new F(1861L,3737.5,13907.5,3595,1595,1485,1120,true),
            new F(1863L,5932.5,13907.5,3595,1595,1485,1095,true),
            new F(1867L,9650,12297.5,11395,2500,3780,11000,false),
            new F(1862L,1530,9055,4910,1860,1445,1600,false),
            new F(1865L,3990,9055,4910,1860,1445,1595,false),
            new F(1866L,6450,9055,4910,1860,1445,1595,false));
    @Test void earlyTurnsFitCurrentOccupancyWithoutChangingParking() {
        var active=new ArrayList<ZonePlan.Car>();
        ROWS.stream().filter(F::loaded).map(F::car).forEach(active::add);
        for(long id:new long[]{1867,1862,1865,1866}) {
            var target=ROWS.stream().filter(r->r.id==id).findFirst().orElseThrow().car();
            assertNull(ParkedPlacementValidation.failure(target,active));
            var path=RampCurveTransit.search(target,active,-2900,2900,4600);
            assertNotNull(path,"vehicle "+id);
            assertNull(RampCurveTransit.validate(path,target,active,-2900,2900,4600));
            active.add(target);
        }
    }
    @Test void rejectsRampAndVehicleCollision() {
        var target=ROWS.stream().filter(r->r.id==1867).findFirst().orElseThrow().car();
        var path=RampCurveTransit.search(target,List.of(),-2900,2900,4600);
        assertNotNull(path);
        var blocker=new ZonePlan.Car(new StowageEngine.Vehicle(999,VehicleType.SMALL,PriorityType.GENERAL,
                4000,1800,1500,1500,1,3),path.getFirst().x(),0,-1,List.of());
        assertNotNull(RampCurveTransit.validate(path,target,List.of(blocker),-2900,2900,4600));
        assertNotNull(RampCurveTransit.validate(path,target,List.of(),-500,500,4600));
    }
    @Test void serializedCurveRevalidatesAndRejectsTampering() {
        var json=new tools.jackson.databind.ObjectMapper();
        var layout=json.readTree("""
            {"profile":"STERN_40","boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
             "parking_boundary":[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
             "clearance":{"vehicle_mm":600,"wall_mm":600},
             "obstacles":[{"type":"CASING","x_min_mm":-800,"x_max_mm":800,"z_min_mm":42900,"z_max_mm":49900,
               "exclusion_zone":{"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}],
             "height_zones":[{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
               {"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}],
             "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
            """);
        var target=ROWS.stream().filter(r->r.id==1867).findFirst().orElseThrow().car();
        var active=ROWS.stream().filter(F::loaded).map(F::car).toList();
        var knots=RampCurveTransit.search(target,active,-2900,2900,4600);
        assertNotNull(knots);
        for(String action:List.of("BOARD","UNLOAD")) {
            var event=json.createObjectNode();
            event.put("reservationVehicleId",1867).put("action",action).put("xMm",9650).put("yMm",12297.5)
                .put("lengthMm",11395).put("widthMm",2500).put("heightMm",3780)
                .put("transitCurvePolicy","CUBIC_RAMP_SWEEP_V1").put("transitClearancePolicy","GEOMETRY_ONLY_V1")
                .put("snapshotHash",FreeSpaceAccess.snapshot(active));
            var ordered=new ArrayList<>(knots);
            if(action.equals("UNLOAD")) Collections.reverse(ordered);
            var points=event.putArray("waypoints");
            for(var k:ordered) points.addObject().put("xMm",k.x()+6400).put("yMm",k.z()).put("headingRad",k.heading());
            event.put("digest",RampCurveTransit.eventDigest(event));
            assertNull(RampCurveTransit.validateEvent(event,layout,5800,4600));
            ((tools.jackson.databind.node.ObjectNode)points.get(1)).put("xMm",99999);
            assertEquals("CURVE_INVALID",RampCurveTransit.validateEvent(event,layout,5800,4600));
        }
    }
}
