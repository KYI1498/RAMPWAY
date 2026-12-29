package com.project.rampway.placement.admin.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RampGeometryValidationTest {
    @Test void demoAssumptionDoesNotCertifyPhysicalRamp() throws Exception {
        var mapper = new ObjectMapper();
        var input = mapper.readTree("""
                {"decks":[{"layoutData":{}}],"vehicles":[{"id":1,"widthMm":2500,"lengthMm":11395}]}
                """);
        var proof = mapper.readTree("""
                {"routeProof":{"events":[{"reservationVehicleId":1,"verified":true}]}}
                """);
        assertNull(RampGeometryValidation.demoFailure(input, proof));
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.failure(input, proof));
    }

    @Test void transitPhysicalBoundsAndParkingClearanceAreSeparate() {
        var v=new com.project.rampway.stowage.v74.StowageEngine.Vehicle(1877,
                com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL,5135,1740,1970,1855,0,1);
        var car=new com.project.rampway.stowage.v74.ZonePlan.Car(v,-5300,15000,-1,java.util.List.of());
        var path=java.util.List.of(new com.project.rampway.stowage.v74.ZonePlan.Point(-5300,-7167.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(-5300,-2567.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(-5300,2567.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(-5300,15000));
        assertNull(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(path,car,java.util.List.of(),-6400,6400,4600));
        assertEquals("PARK_WALL_CLEARANCE",com.project.rampway.stowage.v74.ParkedPlacementValidation.failure(car,java.util.List.of()));
        assertTrue(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(path,car,java.util.List.of(),-2900,2900,4600)
                .startsWith("RAMP_GATE_PATH_OUTSIDE"));
        var outside=path.stream().map(p -> new com.project.rampway.stowage.v74.ZonePlan.Point(-6100,p.z())).toList();
        assertTrue(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(outside,car,java.util.List.of(),-6400,6400,4600)
                .startsWith("WALL"));
        var center=path.stream().map(p -> new com.project.rampway.stowage.v74.ZonePlan.Point(0,p.z()>0?46000:p.z())).toList();
        assertTrue(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(center,car,java.util.List.of(),-2900,2900,4600)
                .startsWith("CASING"));
    }
    @Test void curvedTransitChecksFullFootprintAgainstLiveVehicles() {
        var v=new com.project.rampway.stowage.v74.StowageEngine.Vehicle(1877,
                com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL,5135,1740,1970,1855,0,1);
        var car=new com.project.rampway.stowage.v74.ZonePlan.Car(v,0,15000,-1,java.util.List.of());
        var path=java.util.List.of(new com.project.rampway.stowage.v74.ZonePlan.Point(0,-7167.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(0,-2567.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(0,2567.5),
                new com.project.rampway.stowage.v74.ZonePlan.Point(0,15000));
        var otherSpec=new com.project.rampway.stowage.v74.StowageEngine.Vehicle(1872,
                com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL,3595,1595,1485,1095,0,1);
        var other=new com.project.rampway.stowage.v74.ZonePlan.Car(otherSpec,0,9000,-1,java.util.List.of());
        assertNull(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(path,car,java.util.List.of(),-2900,2900,4600));
        assertTrue(com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(path,car,
                java.util.List.of(other),-2900,2900,4600).startsWith("VEHICLE_COLLISION:1872"));
    }
    private final ObjectMapper json = new ObjectMapper();
    private final String input = """
            {"decks":[{"layoutData":{"boundary":[[0,0]],"ramps":[
              {"id":"BOW_RAMP","x_center_mm":6400,"z_mm":0,"width_mm":4600,"length_mm":6000,
               "slope_deg":8,"max_load_kg":40000,"physical_verified":true}
            ]}}],"vehicles":[{"id":1,"widthMm":1800,"lengthMm":4000,"actualWeightKg":2000}]}
            """;
    private final String proof = """
            {"routeProof":{"events":[{"reservationVehicleId":1,"widthMm":1800,"lengthMm":4000,"verified":true,
              "waypoints":[{"xMm":6400,"yMm":-2000},{"xMm":6400,"yMm":2000}]}]}}
            """;

    @Test void registeredGeometryIsIndependentOfPhysicalCertificationAndVoyageLabel() {
        var registered = """
            {"decks":[{"layoutData":{"ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,
              "width_mm":5800,"length_mm":4600}]}}]}
            """;
        var routeInput = input.replace(":true", ":false");
        for (String label : new String[]{"RW-DEMO24", "RW-JAN27-20270101-S3"}) {
            var node = (tools.jackson.databind.node.ObjectNode) json.readTree(registered);
            node.put("voyageNumber", label);
            node.put("demo", label.startsWith("RW-DEMO"));
            assertNull(RampGeometryValidation.openFailure(node));
            assertNull(RampGeometryValidation.routeFailure(json.readTree(routeInput), json.readTree(proof)));
            assertEquals("RAMP_PHYSICAL_VERIFICATION_UNAVAILABLE", RampGeometryValidation.physicalFailure(node));
        }
    }

    @Test void rejectsMissingGeometryAndOutsideRoutes() {
        var route = json.readTree(proof);
        var missing = json.readTree(input.replace("width_mm", "unknown_mm"));
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.openFailure(missing));
        assertTrue(RampGeometryValidation.geometryHelp(missing).contains("width_mm"));
        var narrow = json.readTree(input.replace("4600", "1500"));
        assertEquals("RAMP_VEHICLE_LIMIT_EXCEEDED", RampGeometryValidation.routeFailure(narrow, route));
        assertEquals("RAMP_GATE_PATH_OUTSIDE", RampGeometryValidation.routeFailure(
                json.readTree(input), json.readTree(proof.replace("6400", "1000"))));
        assertEquals("RAMP_ROUTE_INVALID", RampGeometryValidation.routeFailure(
                json.readTree(input), json.readTree("{}")));
    }

    @Test void physicalCertificationRemainsSeparate() {
        var partial = json.readTree(input.replace(":true", ":false"));
        assertNull(RampGeometryValidation.openFailure(partial));
        assertEquals("RAMP_PHYSICAL_VERIFICATION_UNAVAILABLE", RampGeometryValidation.physicalFailure(partial));
        assertNull(RampGeometryValidation.physicalFailure(json.readTree(input)));
    }

    @Test void rejectsFootprintOutsideBeforeCenterCrosses() {
        var layout = json.readTree(input).path("decks").get(0).path("layoutData");
        var ramp = layout.path("ramps").get(0);
        var event = json.readTree("""
                {"waypoints":[{"xMm":9400,"yMm":-2000},{"xMm":6400,"yMm":0},{"xMm":6400,"yMm":4000}]}
                """);
        assertEquals("RAMP_GATE_PATH_OUTSIDE", RampGeometryValidation.checkGate(layout, ramp, event,
                1800, 4000, 4600, 6000));
    }

    @Test void replansFromRegisteredRampWithoutMovingParkingTarget() {
        var vehicle = new com.project.rampway.stowage.v74.StowageEngine.Vehicle(
                1872, com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL, 4000, 1800, 1500, 1300, 0, 1);
        var car = new com.project.rampway.stowage.v74.ZonePlan.Car(vehicle, 4300, 15000, -1, java.util.List.of());
        var wide = com.project.rampway.stowage.v74.FreeSpaceAccess.Gate.defaultGate();
        var narrow = new com.project.rampway.stowage.v74.FreeSpaceAccess.Gate(-2900, 2900, 0);
        var layout = json.readTree("""
                {"boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
                 "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
                """);
        var ramp = layout.path("ramps").get(0);
        for (boolean boarding : new boolean[]{true, false}) {
            var active = boarding ? java.util.List.<com.project.rampway.stowage.v74.ZonePlan.Car>of() : java.util.List.of(car);
            var original = com.project.rampway.stowage.v74.FreeSpaceAccess.plan(
                    0, 0, boarding, car, wide, active, 1500, 30000).proof();
            var adjusted = com.project.rampway.stowage.v74.FreeSpaceAccess.plan(
                    0, 0, boarding, car, narrow, active, 1500, 30000).proof();
            assertNotNull(original);
            assertNotNull(adjusted);
            com.project.rampway.stowage.v74.FreeSpaceVerifier.verify(adjusted, 0, 0, boarding, car, narrow, active);
            var oldEvent = json.createObjectNode();
            var oldPoints = oldEvent.putArray("waypoints");
            for (var point : original.waypoints()) oldPoints.addObject().put("xMm", point.x()+6400).put("yMm", point.z());
            var newEvent = json.createObjectNode();
            var newPoints = newEvent.putArray("waypoints");
            for (var point : adjusted.waypoints()) newPoints.addObject().put("xMm", point.x()+6400).put("yMm", point.z());
            assertEquals("RAMP_GATE_PATH_OUTSIDE", RampGeometryValidation.checkGate(layout, ramp, oldEvent, 1800, 4000, 5800, 4600));
            assertNull(RampGeometryValidation.checkGate(layout, ramp, newEvent, 1800, 4000, 5800, 4600));
            var endpoint = boarding ? adjusted.waypoints().getLast() : adjusted.waypoints().getFirst();
            assertEquals(4300, endpoint.x());
            assertEquals(15000, endpoint.z());
        }
    }

    @Test void vehicle1872RecordedPoseCanEnterCenteredRampWithEmptyLiveDeck() {
        var v = new com.project.rampway.stowage.v74.StowageEngine.Vehicle(1872,
                com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL, 3595, 1595, 1485, 1095, 0, 2);
        var car = new com.project.rampway.stowage.v74.ZonePlan.Car(v, -2662.5, 38382.5, -1, java.util.List.of());
        var gate = new com.project.rampway.stowage.v74.FreeSpaceAccess.Gate(-2900, 2900, 0);
        for (boolean boarding : new boolean[]{true, false}) {
            var active = boarding ? java.util.List.<com.project.rampway.stowage.v74.ZonePlan.Car>of() : java.util.List.of(car);
            var search = com.project.rampway.stowage.v74.FreeSpaceAccess.plan(
                    0, 0, boarding, car, gate, active, 1500, 30000);
            assertEquals("VALID_PLAN", search.status());
            com.project.rampway.stowage.v74.FreeSpaceVerifier.verify(
                    search.proof(), 0, 0, boarding, car, gate, active);
            var entry = boarding ? search.proof().waypoints().getFirst() : search.proof().waypoints().getLast();
            assertEquals(4297.5, entry.x()+6400);
            assertEquals(-1797.5, entry.z());
        }
    }

    @Test void headingChangeChecksFullFootprintForRecordedVehicle() {
        var v = new com.project.rampway.stowage.v74.StowageEngine.Vehicle(1872,
                com.project.rampway.stowage.v74.VehicleType.SMALL,
                com.project.rampway.stowage.v74.PriorityType.GENERAL, 3595, 1595, 1485, 1095, 0, 2);
        var car = new com.project.rampway.stowage.v74.ZonePlan.Car(v, -2662.5, 38382.5, -1, java.util.List.of());
        for (double entry : new double[]{-2102.5, 0}) {
            var path = java.util.List.of(
                    new com.project.rampway.stowage.v74.ZonePlan.Point(entry, -6397.5),
                    new com.project.rampway.stowage.v74.ZonePlan.Point(entry, -1797.5),
                    new com.project.rampway.stowage.v74.ZonePlan.Point(entry, 1797.5),
                    new com.project.rampway.stowage.v74.ZonePlan.Point(-2662.5, 38382.5));
            var result = com.project.rampway.stowage.v74.TransitSweepValidation.smoothFailure(
                    path, car, java.util.List.of(), -2900, 2900, 4600);
            if (entry == 0) assertNull(result);
            else assertTrue(result.startsWith("RAMP_GATE_PATH_OUTSIDE:segment="));
        }
    }

    @Test void liveServiceBuildsBothDirectionsForRecordedVehicle() throws Exception {
        var vehicles = org.mockito.Mockito.mock(com.project.rampway.reservations.repository.ReservationVehicleRepository.class);
        var bookings = org.mockito.Mockito.mock(com.project.rampway.reservations.repository.ReservationRepository.class);
        var models = org.mockito.Mockito.mock(com.project.rampway.vehicles.repository.VehicleModelRepository.class);
        var stops = org.mockito.Mockito.mock(com.project.rampway.voyages.repository.VoyageStopRepository.class);
        var plans = org.mockito.Mockito.mock(PlacementPlanService.class);
        var placements = org.mockito.Mockito.mock(com.project.rampway.placement.repository.VehiclePlacementRepository.class);
        var v = org.mockito.Mockito.mock(com.project.rampway.reservations.entity.ReservationVehicle.class);
        var model = new com.project.rampway.vehicles.entity.VehicleModel();
        model.setId(1L); model.setVehicleType("PASSENGER_CAR"); model.setLengthMm(3595); model.setWidthMm(1595); model.setHeightMm(1485);
        var booking = org.mockito.Mockito.mock(com.project.rampway.reservations.entity.Reservation.class);
        org.mockito.Mockito.when(booking.getId()).thenReturn(1L);
        org.mockito.Mockito.when(booking.getBoardingStopOrder()).thenReturn(1);
        org.mockito.Mockito.when(booking.getAlightingStopOrder()).thenReturn(3);
        var stop = new com.project.rampway.voyages.entity.VoyageStop();
        stop.setId(621L); stop.setStopOrder(1);
        var position = new com.project.rampway.placement.entity.VehiclePlacement();
        position.setXMm(new java.math.BigDecimal("3737.5")); position.setYMm(new java.math.BigDecimal("38382.5"));
        position.setVesselDeckId(3L); position.setLengthMm(3595); position.setWidthMm(1595);
        position.setHeightMm(1485); position.setWeightKg(new java.math.BigDecimal("1095"));
        org.mockito.Mockito.when(v.getId()).thenReturn(1872L);
        org.mockito.Mockito.when(v.getReservationId()).thenReturn(1L);
        org.mockito.Mockito.when(v.getVehicleModelId()).thenReturn(1L);
        org.mockito.Mockito.when(v.getLengthMm()).thenReturn(3595);
        org.mockito.Mockito.when(v.getWidthMm()).thenReturn(1595);
        org.mockito.Mockito.when(v.getHeightMm()).thenReturn(1485);
        org.mockito.Mockito.when(v.getActualWeightKg()).thenReturn(new java.math.BigDecimal("1095"));
        org.mockito.Mockito.when(v.getAllocatedSpacePool()).thenReturn("GENERAL");
        org.mockito.Mockito.when(v.getActualPosition()).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper()
                .createObjectNode().put("deckId",3).put("xMm",3737.5).put("yMm",38382.5).put("rotationDeg",0));
        org.mockito.Mockito.when(vehicles.findById(1872L)).thenReturn(java.util.Optional.of(v));
        org.mockito.Mockito.when(vehicles.findByVoyageId(125L)).thenReturn(java.util.List.of(v));
        org.mockito.Mockito.when(bookings.findAllById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(booking));
        org.mockito.Mockito.when(models.findAllById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(model));
        org.mockito.Mockito.when(stops.findByVoyageIdOrderByStopOrderAsc(125L)).thenReturn(java.util.List.of(stop));
        org.mockito.Mockito.when(placements.findByPlacementPlanIdAndReservationVehicleId(28L,1872L))
                .thenReturn(java.util.Optional.of(position));
        org.mockito.Mockito.when(plans.approvedPositions(125L,java.util.List.of(621L))).thenReturn(java.util.Map.of(1872L,position));
        var service = new com.project.rampway.reservations.admin.service.LiveRampPathService(
                vehicles,bookings,models,stops,plans,placements,json);
        var layout = json.readTree("""
                {"profile":"STERN_40","boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
                 "parking_boundary":[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
                 "clearance":{"vehicle_mm":600,"wall_mm":600},
                 "obstacles":[{"type":"CASING","x_min_mm":-800,"x_max_mm":800,"z_min_mm":42900,"z_max_mm":49900,
                   "exclusion_zone":{"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}],
                 "height_zones":[{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
                   {"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}],
                 "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
                """);
        for (boolean boarding : new boolean[]{true,false}) {
            org.mockito.Mockito.when(v.getStatus()).thenReturn(boarding ? "CHECKED_IN" : "LOADED");
            var original = json.createObjectNode().put("eventSequence",1);
            var result = service.plan(125,621,28,1872,boarding,original,layout);
            assertEquals(3737.5, result.path("waypoints").get(boarding ? result.path("waypoints").size()-1 : 0).path("xMm").asDouble());
            assertEquals(-6397.5, result.path("rampApproach").path("yMm").asDouble());
            double approachX=result.path("rampApproach").path("xMm").asDouble();
            assertTrue(approachX-1595/2d>=3500 && approachX+1595/2d<=9300);
        }
    }

    @Test void liveServiceValidatesBusCurveWithRegisteredRampDimensions() throws Exception {
        var vehicles = org.mockito.Mockito.mock(com.project.rampway.reservations.repository.ReservationVehicleRepository.class);
        var bookings = org.mockito.Mockito.mock(com.project.rampway.reservations.repository.ReservationRepository.class);
        var models = org.mockito.Mockito.mock(com.project.rampway.vehicles.repository.VehicleModelRepository.class);
        var stops = org.mockito.Mockito.mock(com.project.rampway.voyages.repository.VoyageStopRepository.class);
        var plans = org.mockito.Mockito.mock(PlacementPlanService.class);
        var placements = org.mockito.Mockito.mock(com.project.rampway.placement.repository.VehiclePlacementRepository.class);
        var v = org.mockito.Mockito.mock(com.project.rampway.reservations.entity.ReservationVehicle.class);
        var model = new com.project.rampway.vehicles.entity.VehicleModel();
        model.setId(1L); model.setVehicleType("BUS"); model.setLengthMm(11395); model.setWidthMm(2500); model.setHeightMm(3780);
        var booking = org.mockito.Mockito.mock(com.project.rampway.reservations.entity.Reservation.class);
        org.mockito.Mockito.when(booking.getId()).thenReturn(1L);
        org.mockito.Mockito.when(booking.getBoardingStopOrder()).thenReturn(1);
        org.mockito.Mockito.when(booking.getAlightingStopOrder()).thenReturn(3);
        var stop = new com.project.rampway.voyages.entity.VoyageStop();
        stop.setId(621L); stop.setStopOrder(1);
        var position = new com.project.rampway.placement.entity.VehiclePlacement();
        position.setXMm(new java.math.BigDecimal("9650")); position.setYMm(new java.math.BigDecimal("12297.5"));
        position.setVesselDeckId(3L); position.setLengthMm(11395); position.setWidthMm(2500);
        position.setHeightMm(3780); position.setWeightKg(new java.math.BigDecimal("11000"));
        org.mockito.Mockito.when(v.getId()).thenReturn(1867L);
        org.mockito.Mockito.when(v.getReservationId()).thenReturn(1L);
        org.mockito.Mockito.when(v.getVehicleModelId()).thenReturn(1L);
        org.mockito.Mockito.when(v.getLengthMm()).thenReturn(11395);
        org.mockito.Mockito.when(v.getWidthMm()).thenReturn(2500);
        org.mockito.Mockito.when(v.getHeightMm()).thenReturn(3780);
        org.mockito.Mockito.when(v.getActualWeightKg()).thenReturn(new java.math.BigDecimal("11000"));
        org.mockito.Mockito.when(v.getAllocatedSpacePool()).thenReturn("GENERAL");
        org.mockito.Mockito.when(v.getActualPosition()).thenReturn(new com.fasterxml.jackson.databind.ObjectMapper()
                .createObjectNode().put("deckId",3).put("xMm",9650).put("yMm",12297.5).put("rotationDeg",0));
        org.mockito.Mockito.when(vehicles.findById(1867L)).thenReturn(java.util.Optional.of(v));
        org.mockito.Mockito.when(vehicles.findByVoyageId(125L)).thenReturn(java.util.List.of(v));
        org.mockito.Mockito.when(bookings.findAllById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(booking));
        org.mockito.Mockito.when(models.findAllById(org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(model));
        org.mockito.Mockito.when(stops.findByVoyageIdOrderByStopOrderAsc(125L)).thenReturn(java.util.List.of(stop));
        org.mockito.Mockito.when(placements.findByPlacementPlanIdAndReservationVehicleId(28L,1867L))
                .thenReturn(java.util.Optional.of(position));
        org.mockito.Mockito.when(plans.approvedPositions(125L,java.util.List.of(621L))).thenReturn(java.util.Map.of(1867L,position));
        var service = new com.project.rampway.reservations.admin.service.LiveRampPathService(
                vehicles,bookings,models,stops,plans,placements,json);
        var layout = json.readTree("""
                {"profile":"STERN_40","boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
                 "parking_boundary":[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
                 "clearance":{"vehicle_mm":600,"wall_mm":600},
                 "obstacles":[{"type":"CASING","x_min_mm":-800,"x_max_mm":800,"z_min_mm":42900,"z_max_mm":49900,
                   "exclusion_zone":{"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}],
                 "height_zones":[{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
                   {"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}],
                 "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
                """);
        for (boolean boarding : new boolean[]{true,false}) {
            org.mockito.Mockito.when(v.getStatus()).thenReturn(boarding ? "CHECKED_IN" : "LOADED");
            var original = json.createObjectNode().put("eventSequence",1)
                    .put("reservationVehicleId",1867).put("action",boarding ? "BOARD" : "UNLOAD")
                    .put("xMm",9650).put("yMm",12297.5).put("lengthMm",11395).put("widthMm",2500).put("heightMm",3780);
            var result = service.plan(125,621,28,1867,boarding,original,layout);
            assertEquals("CUBIC_RAMP_SWEEP_V1", result.path("transitCurvePolicy").asString());
            assertNull(com.project.rampway.stowage.v74.RampCurveTransit.validateEvent(result,layout,5800,4600));
            ((tools.jackson.databind.node.ObjectNode) result).put("verified", true);
            var input = json.createObjectNode();
            input.putArray("decks").addObject().set("layoutData", layout);
            input.putArray("vehicles").addObject().put("id",1867).put("lengthMm",11395).put("widthMm",2500);
            var proof = json.createObjectNode();
            proof.putObject("routeProof").putArray("events").add(result);
            assertNull(RampGeometryValidation.routeFailure(input, proof));
            assertEquals(9650, result.path("waypoints").get(boarding ? result.path("waypoints").size()-1 : 0).path("xMm").asDouble());
        }
    }
}
