package com.project.rampway.placement.admin.service;

import com.project.rampway.stowage.v74.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import java.util.*;
import tools.jackson.databind.JsonNode;

/** Replays the proposed event order against registered ramp geometry without changing parking poses. */
final class RampOpeningPathValidation {
    private RampOpeningPathValidation() {}

    record Result(String failure, long vehicleId) {}

    static Result validate(JsonNode input, JsonNode result) {
        var decks=input.path("decks");
        if (!decks.isArray() || decks.size()!=1) return new Result("RAMP_DECK_REQUIRED",-1);
        var layout=decks.get(0).path("layoutData");
        var ramp=RegisteredRampGeometry.read(layout);
        if (ramp==null || !TransitDeckContract.matches(layout))
            return new Result("RAMP_GEOMETRY_REQUIRED",-1);
        var events=result.path("routeProof").path("events");
        if (!events.isArray() || events.isEmpty()) return new Result("RAMP_ROUTE_INVALID",-1);
        var manifest=new HashMap<Long,JsonNode>();
        for (var v:input.path("fullManifest")) manifest.put(v.path("id").asLong(),v);
        for (var v:input.path("vehicles")) manifest.put(v.path("id").asLong(),v);
        var active=new TreeMap<Long,Car>();
        var boarded=new HashSet<Long>();
        for (var event:events) {
            long id=event.path("reservationVehicleId").asLong(-1);
            var v=manifest.get(id);
            boolean board="BOARD".equals(event.path("action").asString());
            if (v==null || !event.path("verified").asBoolean(false)
                    || (!board && !"UNLOAD".equals(event.path("action").asString()))
                    || !event.path("xMm").isNumber() || !event.path("yMm").isNumber()
                    || !event.path("lengthMm").isNumber() || !event.path("widthMm").isNumber()
                    || !event.path("heightMm").isNumber()
                    || event.path("lengthMm").asInt()!=v.path("lengthMm").asInt()
                    || event.path("widthMm").asInt()!=v.path("widthMm").asInt()
                    || event.path("heightMm").asInt()!=v.path("heightMm").asInt())
                return new Result("RAMP_ROUTE_INVALID",id);
            double kg=v.path("actualWeightKg").asDouble(0);
            if (kg<=0) kg=v.path("weightKg").asDouble(0);
            double x=event.path("xMm").asDouble()-6400, z=event.path("yMm").asDouble();
            if (!Double.isFinite(x+z+kg) || kg<=0 || v.path("lengthMm").asInt()<=0
                    || v.path("widthMm").asInt()<=0 || v.path("heightMm").asInt()<=0)
                return new Result("RAMP_VEHICLE_SPEC_REQUIRED",id);
            var spec=new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,
                    v.path("lengthMm").asInt(),v.path("widthMm").asInt(),v.path("heightMm").asInt(),kg,0,1);
            var car=new Car(spec,x,z,-1,List.of());
            if (board ? active.containsKey(id) || !boarded.add(id)
                    : !active.containsKey(id) || active.get(id).x()!=x || active.get(id).z()!=z)
                return new Result("RAMP_ROUTE_INVALID",id);
            var parked=ParkedPlacementValidation.failure(car,active.values());
            if (parked!=null) return new Result(parked,id);
            var search=TransitRouteSearch.search(event.path("stopOrder").asInt()-1,
                    event.path("eventSequence").asInt()-1,board,car,active.values(),
                    ramp.minX(),ramp.maxX(),ramp.length());
            if (search.proof()==null) {
                var curve=RampCurveTransit.search(car,active.values(),ramp.minX(),ramp.maxX(),ramp.length());
                if (curve==null) return new Result("RAMP_TRANSIT_SEARCH_FAILED",id);
            }
            if (board) active.put(id,car); else active.remove(id);
        }
        return new Result(null,-1);
    }
}
