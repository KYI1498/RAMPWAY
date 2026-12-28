package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementEngineClient;
import com.project.rampway.placement.admin.service.PlacementPlanService;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.Instant;
import java.util.UUID;
import com.project.rampway.reservations.dto.ReservationDtos;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Service
public class CustomerPlacementPreviewService {
    private final ReservationAvailabilityQueryService availability;
    private final ReservationSpacePolicy policy;
    private final ReservationQueryService reservations;
    private final com.project.rampway.reservations.repository.ReservationVehicleRepository vehicles;
    private final com.project.rampway.reservations.repository.PassengerRepository passengers;
    private final VehicleModelRepository models;
    private final VoyageStopRepository stops;
    private final PlacementService placement;
    private final PlacementEngineClient engine;
    private final PlacementPlanService plans;
    private final ObjectMapper json;

    public CustomerPlacementPreviewService(ReservationAvailabilityQueryService availability, ReservationSpacePolicy policy,
            ReservationQueryService reservations,
            com.project.rampway.reservations.repository.ReservationVehicleRepository vehicles,
            com.project.rampway.reservations.repository.PassengerRepository passengers, VehicleModelRepository models,
            VoyageStopRepository stops, PlacementService placement, PlacementEngineClient engine,
            PlacementPlanService plans, ObjectMapper json) {
        this.availability = availability; this.policy = policy; this.reservations = reservations;
        this.vehicles = vehicles; this.passengers = passengers; this.models = models; this.stops = stops;
        this.placement = placement; this.engine = engine; this.plans = plans; this.json = json;
    }

    @Transactional
    public ReservationDtos.PlacementPreview preview(SessionPrincipal actor, ReservationDtos.PlacementPreviewRequest body) {
        Long modelId = body.vehicleModelId();
        String plate = body.plateNumber();
        Long saved = body.savedVehicleId();
        int count = body.passengers() == null ? 0 : body.passengers();
        Long replaced = null;
        boolean managed = "REPLACEMENT".equals(body.kind()) || "SCHEDULE".equals(body.kind());
        if (managed) {
            if (body.reservationId() == null) throw PlacementPreviewVerifier.invalid();
            var reservation = reservations.findAuthorized(actor, body.reservationId(), false);
            var rows = vehicles.findByReservationIdOrderByIdAsc(reservation.getId());
            var pendingTarget = reservation.getChangeDetails() == null ? null : reservation.getChangeDetails().path("vehicleReplacementPreview");
            var old = "REPLACEMENT".equals(body.kind()) && pendingTarget != null
                    ? rows.stream().filter(row -> row.getId() == pendingTarget.path("replacementVehicleId").asLong()).findFirst().orElseThrow(PlacementPreviewVerifier::invalid)
                    : (rows.size() == 1 ? rows.getFirst() : null);
            if (old == null) throw PlacementPreviewVerifier.invalid();
            if ("REPLACEMENT".equals(body.kind())) {
                var pending = reservation.getChangeDetails() == null ? null :
                        reservation.getChangeDetails().path("vehicleReplacementPreview");
                if (pending == null || body.requestId() == null
                        || !body.requestId().toString().equals(pending.path("id").asText())
                        || !Instant.now().isBefore(Instant.parse(pending.path("expiresAt").asText()))
                        || pending.path("replacementVehicleId").asLong() != old.getId())
                    throw PlacementPreviewVerifier.invalid();
                modelId = pending.path("vehicleModelId").asLong();
                plate = pending.path("plateNumber").asText();
                saved = pending.hasNonNull("savedVehicleId") ? pending.path("savedVehicleId").asLong() : null;
                count = 0;
                replaced = old.getId();
            } else {
                modelId = old.getVehicleModelId(); plate = old.getPlateNumber(); saved = old.getVehicleId();
                count = passengers.findByReservationIdOrderByIdAsc(reservation.getId()).size();
            }
        } else if (!"BOOKING".equals(body.kind())) throw PlacementPreviewVerifier.invalid();
        if (modelId == null || body.voyageId() == null || body.boardingStopId() == null
                || body.alightingStopId() == null || count < 0 || (!managed && count < 1))
            throw PlacementPreviewVerifier.invalid();
        var request = new AvailabilityRequest(body.voyageId(), body.boardingStopId(), body.alightingStopId(),
                count, 1, modelId, plate, saved);
        var capacity = availability.getAvailability(request, replaced);
        var context = "SCHEDULE".equals(body.kind()) ? policy.inspectForSchedule(actor, request, capacity)
                : policy.inspect(actor, request, capacity, replaced);
        if (!capacity.available() || context == null || context.allowedSpacePools().isEmpty()
                || context.inputFingerprint() == null) return new ReservationDtos.PlacementPreview(false, null);
        if (!context.inputFingerprint().equals(body.inputFingerprint())) throw PlacementPreviewVerifier.invalid();
        var model = models.findById(modelId).orElseThrow(PlacementPreviewVerifier::invalid);
        var exit = stops.findById(body.alightingStopId()).orElseThrow(PlacementPreviewVerifier::invalid);
        var input = placement.previewSnapshot(body.voyageId(), body.boardingStopId());
        var rows = json.createArrayNode();
        long maxId = 0;
        for (var row : input.path("vehicles")) {
            maxId = Math.max(maxId, row.path("id").asLong());
            if (replaced == null || row.path("id").asLong() != replaced) rows.add(row.deepCopy());
        }
        long proposed = Math.addExact(maxId, 1);
        var candidate = PlacementService.appendPreviewVehicle(rows, proposed, modelId,
                com.project.rampway.reservations.entity.ReservationVehicle.Specifications.forBooking(model),
                input.path("currentStopOrder").asInt(), exit.getStopOrder());
        input.set("vehicles", rows);
        placement.attachPreviewContract(input);
        for (String pool : context.allowedSpacePools()) {
            candidate.put("allocatedSpacePool", pool);
            input.set("fullManifest", rows.deepCopy());
            tools.jackson.databind.JsonNode result;
            try {
                result = engine.request("recommend", input);
            } catch (AdminRequestException failure) {
                if ("NO_VALID_PLAN_FOUND".equals(failure.code())) continue;
                throw failure;
            }
            tools.jackson.databind.JsonNode selected = null;
            for (var option : result.path("candidates")) {
                for (var move : option.path("placements"))
                    if (move.path("reservationVehicleId").asLong() == proposed) selected = option;
            }
            if (selected == null) continue;
            String previewId = UUID.randomUUID().toString();
            input.put("previewId", previewId).put("alightingStopId", body.alightingStopId())
                    .put("vehicleModelId", modelId).put("lengthMm", model.getLengthMm())
                    .put("widthMm", model.getWidthMm()).put("heightMm", model.getHeightMm())
                    .put("weightKg", model.getMaxWeightKg()).put("inputFingerprint", context.inputFingerprint());
            input.set("segmentRevisions", json.valueToTree(context.segmentRevisions()));
            long plan = plans.insertPlan(body.boardingStopId(), body.voyageId(), input.path("vesselId").asLong(),
                    null, null, null, "VIRTUAL", input, actor.memberId());
            ObjectNode verdict = json.createObjectNode().put("available", true).put("allocatedSpacePool", pool)
                    .put("expiresAt", Instant.now().plusSeconds(600).toString());
            verdict.set("candidate", selected);
            plans.saveValidation(plan, verdict);
            return new ReservationDtos.PlacementPreview(true, previewId);
        }
        return new ReservationDtos.PlacementPreview(false, null);
    }
}
