package com.project.rampway.operation.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.operation.domain.VehicleOperation;
import com.project.rampway.operation.dto.VehicleCompletion;
import com.project.rampway.operation.dto.VehicleProgress;
import com.project.rampway.operation.repository.VehicleOperationRepository;
import com.project.rampway.operation.repository.VehicleOperationRepository.VehicleQueue;
import com.project.rampway.operation.repository.VehicleOperationRepository.BookingProgress;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import static com.project.rampway.operation.domain.VehicleOperation.LOAD;

/** 담당 범위와 현재 기항지를 확인하고 차량 선적·하선 상태를 변경합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class VehicleOperationService {
    private final RampwayMemberRepository members;
    private final VehicleOperationRepository operations;

    public VehicleOperationService(RampwayMemberRepository members, VehicleOperationRepository operations) {
        this.members = members;
        this.operations = operations;
    }

    public Page<VehicleProgress> progress(long actor, long voyage, long stop, String plateNumber, Long plateLogId,
                                          VehicleQueue queue, Pageable page) {
        requireAssignedStop(actor, voyage, stop);
        if (plateLogId != null && !plateNumber.isBlank()) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "AMBIGUOUS_PLATE_FILTER",
                    "Specify either plateNumber or plateLogId.");
        }
        String rawPlate = plateLogId == null ? plateNumber : operations.plateAtStop(voyage, stop, plateLogId)
                .orElseThrow(() -> new AdminRequestException(HttpStatus.NOT_FOUND, "PLATE_LOG_NOT_FOUND",
                        "No usable plate recognition result exists at the assigned stop."));
        String plate = rawPlate.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
        return operations.progress(voyage, stop, plate, queue, page);
    }

    public Page<BookingProgress> bookings(long actor, long voyage, long stop, Pageable page) {
        requireAssignedStop(actor, voyage, stop);
        return operations.bookings(voyage, stop, page);
    }

    private void requireAssignedStop(long actor, long voyage, long stop) {
        var role = members.findById(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(VehicleOperationService::forbidden).getRole();
        boolean vesselManager = role == MemberRole.VESSEL_MANAGER;
        if ((!vesselManager && role != MemberRole.FIELD_MANAGER)
                || !operations.canReadStop(actor, voyage, stop, vesselManager)) {
            throw forbidden();
        }
    }

    /** 차량을 잠가 동시 처리를 제어하고 선적 시 계근과 승인 배치안을 검증합니다. */
    @Transactional
    public VehicleCompletion complete(VehicleOperation operation, long actor, long vehicle, long stop, String key) {
        if (lockActiveRole(actor) != MemberRole.VESSEL_MANAGER) {
            throw forbidden();
        }
        var target = operations.lockTarget(actor, vehicle).orElseThrow(() ->
                new AdminRequestException(HttpStatus.NOT_FOUND, "VEHICLE_NOT_FOUND",
                        "예약 차량을 찾을 수 없습니다."));
        boolean loading = operation == LOAD;
        long expectedStop = loading ? target.boardingStopId() : target.alightingStopId();
        if (stop != expectedStop) {
            throw conflict("WRONG_VOYAGE_STOP", "예약에 지정된 선적 또는 하선 기항지에서만 처리할 수 있습니다.");
        }
        var previous = operations.eventByKey(key);
        if (previous.isPresent()) {
            var recorded = previous.get();
            var result = recorded.completion();
            if (recorded.actorId() == actor && recorded.eventType().equals(operation.name())
                    && result.reservationVehicleId() == vehicle && result.voyageStopId() == stop) {
                return result;
            }
            throw keyConflict();
        }
        if (!operation.previousStatus.equals(target.status())
                || !("CONFIRMED".equals(target.reservationStatus()) || "PARTIALLY_CANCELLED".equals(target.reservationStatus()))
                || !"BOARDING".equals(target.voyageStatus())) {
            throw conflict("INVALID_VEHICLE_STATE", "현재 예약, 운항편 또는 차량 상태에서 처리할 수 없습니다.");
        }
        var stopState = operations.lockStop(stop);
        if (!stopState.alongside()) {
            throw conflict("VESSEL_NOT_AT_STOP", "운항편의 실제 입항이 기록된 현재 기항지에서만 처리할 수 있습니다.");
        }
        if (loading ? !stopState.boardingAllowed() || !"BOARDING".equals(stopState.status())
                : !stopState.alightingAllowed() || !("ARRIVED".equals(stopState.status()) || "BOARDING".equals(stopState.status()))) {
            throw conflict("STOP_NOT_OPERATING", "기항지가 해당 선적 또는 하선 작업을 진행할 수 있는 상태가 아닙니다.");
        }
        Long plan = null;
        if (loading) {
            if (target.actualWeightKg() == null || "TEMP_EXIT".equals(target.yardState())) {
                throw conflict("VEHICLE_NOT_READY", "계근이 완료되고 차량이 현장에 있어야 선적할 수 있습니다.");
            }
            plan = operations.approvedPlan(stop, vehicle).orElseThrow(() ->
                    conflict("APPROVED_PLACEMENT_REQUIRED", "해당 차량이 포함된 승인 배치안이 필요합니다."));
        }
        var event = operations.record(operation, actor, vehicle, target.voyageId(), stop, plan, key, target.status())
                .orElseThrow(VehicleOperationService::keyConflict);
        operations.update(operation, event);
        return event;
    }

    // Serializes access with role/status changes and assignment revocation for the same member.
    private MemberRole lockActiveRole(long actor) {
        return members.findByIdForUpdate(actor)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .orElseThrow(VehicleOperationService::forbidden).getRole();
    }

    private static AdminRequestException forbidden() {
        return new AdminRequestException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "담당 범위의 운영 권한이 필요합니다.");
    }

    private static AdminRequestException keyConflict() {
        return conflict("IDEMPOTENCY_KEY_CONFLICT", "다른 작업에 사용한 요청 키입니다.");
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }
}
