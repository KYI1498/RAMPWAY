package com.project.rampway.reservations.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementPlanService;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.stowage.v74.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Replans only the transit path. Approved parking coordinates are never changed. */
@Service
public class LiveRampPathService {
    private final ReservationVehicleRepository vehicles;
    private final ReservationRepository reservations;
    private final VehicleModelRepository models;
    private final VoyageStopRepository stops;
    private final PlacementPlanService plans;
    private final VehiclePlacementRepository placements;
    private final ObjectMapper json;

    public LiveRampPathService(ReservationVehicleRepository vehicles, ReservationRepository reservations,
            VehicleModelRepository models, VoyageStopRepository stops, PlacementPlanService plans,
            VehiclePlacementRepository placements, ObjectMapper json) {
        this.vehicles=vehicles; this.reservations=reservations; this.models=models; this.stops=stops;
        this.plans=plans; this.placements=placements; this.json=json;
    }

    public JsonNode plan(long voyage, long stop, long planId, long vehicleId, boolean boarding,
                         JsonNode original, JsonNode layout) {
        if (!TransitDeckContract.matches(layout)) throw invalid();
        var visits=stops.findByVoyageIdOrderByStopOrderAsc(voyage);
        var current=visits.stream().filter(s -> s.getId()==stop).findFirst().orElseThrow(LiveRampPathService::invalid);
        var visited=visits.stream().filter(s -> s.getStopOrder()<=current.getStopOrder()).map(s -> s.getId()).toList();
        var positions=plans.approvedPositions(voyage, visited);
        var targetPosition=placements.findByPlacementPlanIdAndReservationVehicleId(planId, vehicleId)
                .orElseThrow(LiveRampPathService::invalid);
        var loaded=vehicles.findByVoyageId(voyage).stream().filter(v -> "LOADED".equals(v.getStatus())).toList();
        var all=new ArrayList<>(loaded);
        if (boarding) {
            if (loaded.stream().anyMatch(v -> v.getId()==vehicleId)) throw invalid();
            all.add(vehicles.findById(vehicleId).orElseThrow(LiveRampPathService::invalid));
        } else if (loaded.stream().noneMatch(v -> v.getId()==vehicleId)) throw invalid();
        var bookings=new HashMap<Long,com.project.rampway.reservations.entity.Reservation>();
        reservations.findAllById(all.stream().map(ReservationVehicle::getReservationId).distinct().toList())
                .forEach(r -> bookings.put(r.getId(),r));
        var modelMap=new HashMap<Long,com.project.rampway.vehicles.entity.VehicleModel>();
        models.findAllById(all.stream().map(ReservationVehicle::getVehicleModelId).filter(Objects::nonNull).distinct().toList())
                .forEach(m -> modelMap.put(m.getId(),m));
        var active=new ArrayList<Car>();
        Car target=null;
        for (var v: all) {
            boolean isTarget=v.getId()==vehicleId;
            var p=isTarget ? targetPosition : positions.get(v.getId());
            var booking=bookings.get(v.getReservationId());
            var type=V74VehicleModelClassifier.classify(modelMap.get(v.getVehicleModelId()));
            var weight=v.getActualWeightKg();
            if (p==null || booking==null || type==null || weight==null || weight.signum()<=0
                    || p.getXMm()==null || p.getYMm()==null || p.getWeightKg()==null
                    || weight.compareTo(p.getWeightKg())!=0
                    || !Objects.equals(v.getLengthMm(),p.getLengthMm())
                    || !Objects.equals(v.getWidthMm(),p.getWidthMm())
                    || !Objects.equals(v.getHeightMm(),p.getHeightMm())
                    || !Objects.equals(p.getVesselDeckId(),targetPosition.getVesselDeckId())
                    || booking.getBoardingStopOrder()==null || booking.getAlightingStopOrder()==null)
                throw invalid();
            if (!isTarget || !boarding) {
                var a=v.getActualPosition();
                if (a==null || a.path("deckId").asLong(-1)!=p.getVesselDeckId()
                        || !a.path("xMm").isNumber() || !a.path("yMm").isNumber()
                        || a.path("xMm").decimalValue().compareTo(p.getXMm())!=0
                        || a.path("yMm").decimalValue().compareTo(p.getYMm())!=0
                        || a.path("rotationDeg").asInt(-1)!=0) throw invalid();
            }
            var priority=switch(Objects.toString(v.getAllocatedSpacePool(),"")) {
                case "WHITELIST" -> PriorityType.WHITELIST;
                case "ISLAND_RESIDENT" -> PriorityType.RESIDENT;
                case "GENERAL" -> PriorityType.GENERAL;
                default -> throw invalid();
            };
            var spec=new StowageEngine.Vehicle(v.getId(),type,priority,p.getLengthMm(),p.getWidthMm(),
                    p.getHeightMm(),weight.doubleValue(),booking.getBoardingStopOrder(),booking.getAlightingStopOrder());
            var car=new Car(spec,p.getXMm().doubleValue()-6400,p.getYMm().doubleValue(),-1,List.of());
            if (isTarget) target=car;
            if (!isTarget || !boarding) active.add(car);
        }
        if (target==null) throw invalid();
        String parkedFailure=ParkedPlacementValidation.failure(target,active);
        if(parkedFailure!=null) throw new AdminRequestException(HttpStatus.CONFLICT,parkedFailure,
                "차량 " + vehicleId + " · 최종 주차 600mm 및 갑판 제약을 확인해 주세요.");
        var geometry=RegisteredRampGeometry.read(layout);
        if (geometry==null) throw blocked(vehicleId,"RAMP_GEOMETRY_REQUIRED",stop);
        // Gate supports the certified parking-width envelope; physical ramp
        // checks still use the registered width and length below.
        double min=Math.max(-5800,geometry.minX()), max=Math.min(5800,geometry.maxX());
        if (min>=max || target.v().width()>max-min)
            throw blocked(vehicleId,"GATE_TOO_NARROW",stop);
        int seq=original.path("eventSequence").asInt(1)-1;
        var result=TransitRouteSearch.search(current.getStopOrder()-1,seq,boarding,target,active,min,max,
                geometry.length());
        if (result.proof()==null) {
            var curve=RampCurveTransit.search(target,active,min,max,geometry.length());
            if(curve==null) throw blocked(vehicleId,result.attempts(),stop);
            var event=(ObjectNode)original.deepCopy();
            event.put("transitCurvePolicy","CUBIC_RAMP_SWEEP_V1");
            event.put("transitClearancePolicy","GEOMETRY_ONLY_V1");
            event.put("operationalClearanceStatus","UNVERIFIED");
            event.put("steeringRadiusStatus","UNVERIFIED");
            event.put("gateMinXMm",BigDecimal.valueOf(min).add(BigDecimal.valueOf(6400)));
            event.put("gateMaxXMm",BigDecimal.valueOf(max).add(BigDecimal.valueOf(6400)));
            event.put("snapshotHash",FreeSpaceAccess.snapshot(active));
            var ordered=new ArrayList<>(curve);
            if(!boarding) Collections.reverse(ordered);
            var points=event.putArray("waypoints");
            for(var k:ordered) {
                var row=points.addObject().put("headingRad",k.heading());
                if(k.z()==target.z()) row.put("xMm",targetPosition.getXMm()).put("yMm",targetPosition.getYMm());
                else row.put("xMm",BigDecimal.valueOf(k.x()).add(BigDecimal.valueOf(6400)))
                        .put("yMm",BigDecimal.valueOf(k.z()));
            }
            var approach=event.putObject("rampApproach");
            var first=curve.getFirst();
            approach.put("xMm",BigDecimal.valueOf(first.x()).add(BigDecimal.valueOf(6400)))
                    .put("yMm",BigDecimal.valueOf(first.z())).put("headingRad",first.heading());
            event.put("digest",RampCurveTransit.eventDigest(event));
            String invalidCurve=RampCurveTransit.validateEvent(event,layout,geometry.width(),geometry.length());
            if(invalidCurve!=null) throw blocked(vehicleId,invalidCurve,stop);
            return event;
        }
        var proof=result.proof();
        var event=(ObjectNode)original.deepCopy();
        event.put("transitCurvePolicy","CUBIC_HERMITE_V1");
        event.put("transitClearancePolicy","GEOMETRY_ONLY_V1");
        event.put("operationalClearanceStatus","UNVERIFIED");
        event.put("gateMinXMm",BigDecimal.valueOf(proof.gate().minX()).add(BigDecimal.valueOf(6400)));
        event.put("gateMaxXMm",BigDecimal.valueOf(proof.gate().maxX()).add(BigDecimal.valueOf(6400)));
        event.put("snapshotHash",proof.snapshotHash()).put("digest",proof.digest());
        var points=event.putArray("waypoints");
        var path=proof.waypoints();
        var headings=TransitPathRefinement.waypointHeadings(proof,geometry.length());
        var gatePoint=boarding ? path.getFirst() : path.getLast();
        event.putObject("rampApproach").put("xMm",BigDecimal.valueOf(gatePoint.x()).add(BigDecimal.valueOf(6400)))
                .put("yMm",BigDecimal.valueOf(-geometry.length()-target.v().length()/2d))
                .put("headingRad",0d);
        for (int i=0;i<path.size();i++) {
            var p=path.get(i);
            var row=points.addObject().put("headingRad",headings.get(i));
            if ((boarding && i==path.size()-1) || (!boarding && i==0)) {
                row.put("xMm",targetPosition.getXMm()).put("yMm",targetPosition.getYMm());
            } else {
                row.put("xMm",BigDecimal.valueOf(p.x()).add(BigDecimal.valueOf(6400)))
                        .put("yMm",BigDecimal.valueOf(p.z()));
            }
        }
        return event;
    }

    private static AdminRequestException invalid() {
        return new AdminRequestException(HttpStatus.CONFLICT,"LIVE_OCCUPANCY_UNVERIFIED",
                "실제 선내 좌표와 승인 배치의 차량 제원을 확인할 수 없습니다.");
    }
    private static AdminRequestException blocked(long vehicle,String reason,long stop) {
        return new AdminRequestException(HttpStatus.CONFLICT,"RAMP_TRANSIT_SEARCH_FAILED",
                "차량 " + vehicle + " · 램프 연결 경로 탐색 실패 · " + reason,
                Map.of("vehicleId",vehicle,"stopId",stop,"reason",reason));
    }
    private static AdminRequestException blocked(long vehicle,List<TransitRouteSearch.Attempt> attempts,long stop) {
        var reasons=attempts.stream().map(TransitRouteSearch.Attempt::status).map(s -> {
            String[] parts=s.split(":");
            return String.join(":",Arrays.copyOf(parts,Math.min(parts.length,2)));
        }).distinct().toList();
        return new AdminRequestException(HttpStatus.CONFLICT,"RAMP_TRANSIT_SEARCH_FAILED",
                "차량 " + vehicle + " · 램프 연결 경로 탐색 실패 · " + String.join(" / ",reasons),
                Map.of("vehicleId",vehicle,"stopId",stop,"attempts",attempts,"reason",reasons));
    }
}
