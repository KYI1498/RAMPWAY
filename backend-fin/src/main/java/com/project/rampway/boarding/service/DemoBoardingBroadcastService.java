package com.project.rampway.boarding.service;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.AdminRole;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

// 일반 서버에서 계산한 시연 배치와 호출만 임시 보관한다. 운영 DB는 변경하지 않는다.
@Service
@Transactional(readOnly = true)
public class DemoBoardingBroadcastService {
    private record Row(long vehicleId, int order) {}
    private record Preview(long actor, long stop, Instant createdAt, List<Row> rows) {}

    private final AdminScopeService scope;
    private final ReservationVehicleRepository vehicles;
    private final com.project.rampway.voyages.service.DemoVoyageGuard modeGuard;
    private final ConcurrentHashMap<String, Preview> previews = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, PublicVehicleGuidanceService.Boarding> calls = new ConcurrentHashMap<>();

    public DemoBoardingBroadcastService(AdminScopeService scope, ReservationVehicleRepository vehicles,
            com.project.rampway.voyages.service.DemoVoyageGuard modeGuard) {
        this.scope = scope;
        this.vehicles = vehicles;
        this.modeGuard = modeGuard;
    }

    private void authorize(long actor, long stop) {
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, false);
        modeGuard.requireDemoStop(actor, stop);
    }

    // 백엔드가 반환한 가상 배치의 순서를 세션에 연결한다.
    public String register(long actor, long stop, JsonNode placements) {
        authorize(actor, stop);
        Instant cutoff = Instant.now().minusSeconds(1800);
        previews.entrySet().removeIf(entry -> entry.getValue().createdAt().isBefore(cutoff));
        var rows = new java.util.ArrayList<Row>();
        for (var placement : placements) {
            long id = placement.path("reservationVehicleId").asLong(-1);
            int order = placement.path("loadingOrder").asInt(-1);
            if (id > 0 && order > 0) rows.add(new Row(id, order));
        }
        rows.sort(Comparator.comparingInt(Row::order));
        String id = UUID.randomUUID().toString();
        previews.put(id, new Preview(actor, stop, Instant.now(), List.copyOf(rows)));
        return id;
    }

    public PublicVehicleGuidanceService.Boarding publish(long actor, long stop, String previewId, long vehicleId) {
        authorize(actor, stop);
        var preview = previews.get(previewId);
        if (preview == null || preview.createdAt().isBefore(Instant.now().minusSeconds(1800))) {
            if (preview != null) previews.remove(previewId, preview);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "시연 배치를 다시 조회해 주세요.");
        }
        if (preview.actor() != actor || preview.stop() != stop) throw AdminScopeService.forbidden();
        var ids = preview.rows().stream().map(Row::vehicleId).toList();
        var byId = vehicles.findAllById(ids).stream()
                .filter(v -> v.getReservationIdReference() != null
                        && Long.valueOf(stop).equals(v.getReservationIdReference().getBoardingStopId()))
                .collect(java.util.stream.Collectors.toMap(v -> v.getId(), v -> v));
        var current = preview.rows().stream().filter(row -> row.vehicleId() == vehicleId && byId.containsKey(vehicleId))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "시연 차량이 없습니다."));
        var next = preview.rows().stream().filter(row -> row.order() > current.order() && byId.containsKey(row.vehicleId()))
                .findFirst().orElse(null);
        var plate = byId.get(vehicleId).getPlateNumber();
        if (plate == null || plate.isBlank()) throw new ResponseStatusException(HttpStatus.CONFLICT, "차량번호가 없습니다.");
        var call = new PublicVehicleGuidanceService.Boarding("CALLED", plate, current.order(), Instant.now(),
                next == null ? null : byId.get(next.vehicleId()).getPlateNumber(), next == null ? null : next.order());
        calls.put(stop, call);
        return call;
    }

    public PublicVehicleGuidanceService.Boarding current(long stop) {
        var call = calls.get(stop);
        if (call != null && call.calledAt().isBefore(Instant.now().minusSeconds(600))) {
            calls.remove(stop, call);
            call = null;
        }
        return call == null ? new PublicVehicleGuidanceService.Boarding(
                "NOT_CURRENTLY_CALLED", null, null, null, null, null) : call;
    }

    public void clear(long actor, long stop) {
        authorize(actor, stop);
        calls.remove(stop);
    }
}
