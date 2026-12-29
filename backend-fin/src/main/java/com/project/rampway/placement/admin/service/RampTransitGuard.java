package com.project.rampway.placement.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import java.util.Map;

/** Checks the selected vehicle against the current registered ramp before a state change. */
@Service
public class RampTransitGuard {
    private final PlacementPlanService plans;
    private final VesselDeckRepository decks;
    private final ReservationVehicleRepository vehicles;
    private final VoyageRepository voyages;
    private final boolean demoRampEnabled;
    private final JpaJson json;
    private final ObjectMapper mapper;
    private final com.project.rampway.reservations.admin.service.LiveRampPathService livePaths;

    public RampTransitGuard(PlacementPlanService plans, VesselDeckRepository decks,
            ReservationVehicleRepository vehicles, VoyageRepository voyages, JpaJson json, ObjectMapper mapper,
            com.project.rampway.reservations.admin.service.LiveRampPathService livePaths,
            @org.springframework.beans.factory.annotation.Value("${rampway.placement.demo-ramp-enabled:false}") boolean demoRampEnabled) {
        this.plans = plans; this.decks = decks; this.vehicles = vehicles;
        this.demoRampEnabled = demoRampEnabled;
        this.voyages = voyages; this.json = json; this.mapper = mapper; this.livePaths = livePaths;
    }

    public static boolean isDemo(String reason, String number) {
        return "STERN_40_DEMO".equals(reason) || (number != null && number.startsWith("RW-DEMO"));
    }

    public JsonNode verify(long planId, long stop, long vehicleId, String action) {
        var plan = plans.findDetailRow(planId);
        boolean boarding = "BOARD".equals(action);
        if (!boarding && !"UNLOAD".equals(action)) throw invalid();
        if (!("APPROVED".equals(plan.path("status").asString())
                || (!boarding && "SUPERSEDED".equals(plan.path("status").asString())))
                || (boarding && plan.path("voyageStopId").asLong(-1) != stop)
                || "VIRTUAL".equals(plan.path("executionMode").asString()))
            throw invalid();
        var validation = plan.path("validationResult");
        var proof = validation.path("routeProof");
        if (!validation.path("valid").asBoolean(false) || proof.path("planId").asLong(-1) != planId
                || proof.path("planRevision").asInt(-1) != plan.path("revision").asInt(-2)) throw invalid();
        JsonNode event = null, position = null;
        for (var row : proof.path("events")) {
            if (row.path("reservationVehicleId").asLong(-1) == vehicleId && row.path("stopId").asLong(-1) == stop
                    && action.equals(row.path("action").asString()) && row.path("verified").asBoolean(false)) {
                if (event != null) throw invalid();
                event = row;
            }
        }
        for (var row : plans.findPlacements(planId))
            if (row.path("reservationVehicleId").asLong(-1) == vehicleId) position = row;
        if (event == null || position == null || event.path("rotationDeg").asInt(-1) != 0
                || position.path("rotationDeg").asInt(-1) != 0
                || !equalNumber(event, position, "xMm") || !equalNumber(event, position, "yMm")) throw invalid();
        var vehicle = vehicles.findById(vehicleId).orElseThrow(RampTransitGuard::invalid);
        if (vehicle.getLengthMm() == null || vehicle.getWidthMm() == null || vehicle.getHeightMm() == null
                || event.path("lengthMm").asInt(-1) != vehicle.getLengthMm()
                || event.path("widthMm").asInt(-1) != vehicle.getWidthMm()
                || event.path("heightMm").asInt(-1) != vehicle.getHeightMm()) throw invalid();
        if (vehicle.getActualWeightKg() == null || !position.path("weightKg").isNumber()
                || vehicle.getActualWeightKg().compareTo(position.path("weightKg").decimalValue()) != 0) throw invalid();
        var deck = decks.findById(position.path("vesselDeckId").asLong(-1)).orElseThrow(RampTransitGuard::invalid);
        if (!deck.getVesselId().equals(plan.path("vesselId").asLong(-1))) throw invalid();
        var voyage = voyages.findById(plan.path("voyageId").asLong(-1)).orElseThrow(RampTransitGuard::invalid);
        boolean demo = demoRampEnabled || isDemo(voyage.getStatusReason(), voyage.getVoyageNumber());
        var input = mapper.createObjectNode();
        var layout = json.view(deck.getLayoutData());
        input.putArray("decks").addObject().set("layoutData", layout);
        var v = input.putArray("vehicles").addObject();
        v.put("id", vehicleId).put("lengthMm", vehicle.getLengthMm()).put("widthMm", vehicle.getWidthMm())
                .put("heightMm", vehicle.getHeightMm());
        if (vehicle.getActualWeightKg() != null) v.put("actualWeightKg", vehicle.getActualWeightKg());
        if (vehicle.getWeightKg() != null) v.put("weightKg", vehicle.getWeightKg());
        // 시연 항차의 가정 램프는 실측 형상으로 승격하지 않는다.
        // 기존 가정 폭 검증과 승인 좌표 검증을 통과한 경우에만 가상 이동을 허용한다.
        if (demo && RampGeometryValidation.geometryFailure(input) != null) {
            var virtualProof = mapper.createObjectNode();
            virtualProof.putObject("routeProof").putArray("events").add(event.deepCopy());
            String demoFailure = RampGeometryValidation.demoFailure(input, virtualProof);
            if (demoFailure != null) throw new AdminRequestException(HttpStatus.CONFLICT, demoFailure,
                    RampGeometryValidation.geometryHelp(input));
            var virtualEvent = (tools.jackson.databind.node.ObjectNode) event.deepCopy();
            virtualEvent.put("virtualRamp", true).put("planId", planId)
                    .put("planRevision", plan.path("revision").asInt());
            return virtualEvent;
        }
        String failure = RampGeometryValidation.openFailure(input);
        if (failure != null) throw new AdminRequestException(HttpStatus.CONFLICT, failure,
                RampGeometryValidation.geometryHelp(input));
        event = livePaths.plan(plan.path("voyageId").asLong(), stop, planId, vehicleId, boarding, event, layout);
        var result = mapper.createObjectNode();
        result.putObject("routeProof").putArray("events").add(event.deepCopy());
        if (failure == null) failure = RampGeometryValidation.routeFailure(input, result);
        if (failure == null) {
            var ramp = layout.path("ramps").path(0);
            var extended = mapper.createObjectNode();
            var points = extended.putArray("waypoints");
            if (boarding) points.add(event.path("rampApproach").deepCopy());
            for (var point : event.path("waypoints")) points.add(point.deepCopy());
            if (!boarding) points.add(event.path("rampApproach").deepCopy());
            var checkedEvent="CUBIC_RAMP_SWEEP_V1".equals(event.path("transitCurvePolicy").asString()) ? event : extended;
            failure = RampGeometryValidation.checkGate(layout, ramp, checkedEvent, vehicle.getWidthMm(),
                    vehicle.getLengthMm(), ramp.path("width_mm").asDouble(), ramp.path("length_mm").asDouble());
        }
        if (failure != null) {
            var ramp = layout.path("ramps").path(0);
            throw new AdminRequestException(HttpStatus.CONFLICT, failure,
                    "차량 " + vehicleId + " · 등록 램프와 이동 경로를 확인해 주세요.",
                    Map.of("vehicleId", vehicleId, "stopId", stop, "planId", planId,
                            "action", action, "ramp", ramp, "waypoints", event.path("waypoints"),
                            "vehicleWidthMm", vehicle.getWidthMm(), "vehicleLengthMm", vehicle.getLengthMm(),
                            "gate", RampGeometryValidation.gateDiagnostic(layout, ramp, event,
                                    vehicle.getWidthMm(), vehicle.getLengthMm())));
        }
        // A geometric non-overlap proof does not establish an operational safety margin.
        if (!demo) throw new AdminRequestException(HttpStatus.CONFLICT,"TRANSIT_OPERATING_CLEARANCE_UNVERIFIED",
                "실제 운항 이동 여유 기준이 승인되지 않았습니다. 선박별 위험성 평가와 운항 기준을 확인해 주세요.");
        ((tools.jackson.databind.node.ObjectNode) event).put("planId", planId)
                .put("planRevision", plan.path("revision").asInt());
        return event;
    }

    private static boolean equalNumber(JsonNode a, JsonNode b, String field) {
        return a.path(field).isNumber() && b.path(field).isNumber()
                && a.path(field).decimalValue().compareTo(b.path(field).decimalValue()) == 0;
    }

    private static AdminRequestException invalid() {
        return new AdminRequestException(HttpStatus.CONFLICT, "RAMP_ROUTE_INVALID",
                "현재 차량의 승인 경로와 좌표를 확인해 주세요.");
    }
}
