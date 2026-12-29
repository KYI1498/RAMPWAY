package com.project.rampway.boarding.service;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.concurrent.ConcurrentHashMap;

// 화면의 조회 선택만 공유한다. 예약·배치·차량 상태는 기존 DB API에서 조회한다.
@Service
public class FieldOperationContextService {
    public record Context(long stopId, long voyageId, LocalDate operationDate, Instant selectedAt) {}
    public record Selection(Context context, boolean assignmentRequired, String requiredPortName) {}
    private final ConcurrentHashMap<Long, Context> selectedByVessel = new ConcurrentHashMap<>();
    private final AdminScopeService scopes;
    private final VoyageStopRepository stops;
    private final VoyageRepository voyages;

    public FieldOperationContextService(AdminScopeService scopes, VoyageStopRepository stops, VoyageRepository voyages) {
        this.scopes = scopes;
        this.stops = stops;
        this.voyages = voyages;
    }

    public Context select(long actor, long stopId) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        scopes.requireStop(actor, stopId, false);
        var stop = stops.findById(stopId).orElseThrow(AdminScopeService::forbidden);
        var voyage = voyages.findById(stop.getVoyageId()).orElseThrow(AdminScopeService::forbidden);
        var context = new Context(stopId, voyage.getId(), voyage.getOperationDate(), Instant.now());
        selectedByVessel.put(voyage.getVesselId(), context);
        return context;
    }

    @Transactional(readOnly = true)
    public Selection current(long actor) {
        if (scopes.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        var scope = scopes.read(actor, AdminRole.FIELD_MANAGER);
        // 항구가 바뀌면 이전 항구 ID로는 새 선택을 찾을 수 없다.
        // 담당자가 배정된 항차에서 전환을 찾고, 실제 기항지 권한은 별도로 검사한다.
        var assignedVoyages = new HashSet<Long>();
        stops.findAllById(scope.voyageStopIds()).forEach(s -> assignedVoyages.add(s.getVoyageId()));
        var latest = selectedByVessel.values().stream()
                .filter(c -> assignedVoyages.contains(c.voyageId()))
                .max(Comparator.comparing(Context::selectedAt)).orElse(null);
        if (latest == null) return new Selection(null, false, null);
        if (!scope.voyageStopIds().contains(latest.stopId())) {
            String portName = stops.findById(latest.stopId())
                    .map(s -> s.getPortIdReference() == null ? null : s.getPortIdReference().getName())
                    .orElse(null);
            return new Selection(null, true, portName);
        }
        return new Selection(latest, false, null);
    }
}
