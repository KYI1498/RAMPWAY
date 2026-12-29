package com.project.rampway.reservations.admin.service;

import static com.project.rampway.reservations.admin.service.VehicleOperation.LOAD;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.reservations.admin.entity.BookingChannel;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.dto.BookingOverview;
import com.project.rampway.reservations.admin.dto.VehicleCompletion;
import com.project.rampway.reservations.admin.dto.VehicleProgress;
import com.project.rampway.reservations.admin.service.VehicleOperationQueries.VehicleQueue;
import com.project.rampway.security.AdminRole;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 담당 운항의 예약·차량 진행 상황을 조회하고 계근·배치 승인 여부를 확인해 선적·하선을 처리한다.
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class VehicleOperationService {
    private final MemberRepository members;
    private final VehicleOperationQueries operations;
    private final com.project.rampway.members.admin.service.AdminScopeService scope;
    private final com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard;
    private final LiveUnloadPathService unloadPaths;
    private final com.project.rampway.placement.admin.service.RampTransitGuard rampTransit;

    public VehicleOperationService(MemberRepository members, VehicleOperationQueries operations,
            com.project.rampway.members.admin.service.AdminScopeService scope,
            com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard,
            LiveUnloadPathService unloadPaths,
            com.project.rampway.placement.admin.service.RampTransitGuard rampTransit) {
        this.members = members;
        this.operations = operations;
        this.scope = scope;
        this.modeGuard = modeGuard;
        this.unloadPaths = unloadPaths;
        this.rampTransit = rampTransit;
    }

    // 담당 기항지의 차량 진행 상태를 번호판 또는 인식 로그로 조회한다.
    // 접수·계근 대기 목록을 구분한다.
    public Page<VehicleProgress> progress(
            long actor,
            long voyage,
            long stop,
            String plateNumber,
            Long plateLogId,
            VehicleQueue queue,
            Pageable page) {
        requireAssignedStop(actor, voyage, stop);
        if (plateLogId != null && !plateNumber.isBlank()) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "AMBIGUOUS_PLATE_FILTER",
                    "Specify either plateNumber or plateLogId.");
        }
        String rawPlate =
                plateLogId == null
                        ? plateNumber
                        : operations
                                .plateAtStop(voyage, stop, plateLogId)
                                .orElseThrow(
                                        () ->
                                                new AdminRequestException(
                                                        HttpStatus.NOT_FOUND,
                                                        "PLATE_LOG_NOT_FOUND",
                                                        "No usable plate recognition result exists"
                                                                + " at the assigned stop."));
        String plate = rawPlate.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
        return operations.progress(voyage, stop, plate, queue, page);
    }

    // 운항의 온라인·현장 예약 목록과 채널별 건수를 조회한다.
    // 운영 관리자는 담당 기항지를 지정해야 한다.
    public BookingOverview bookings(
            long actor, long voyage, Long stop, BookingChannel channel, Pageable page) {
        AdminRole role = activeRole(actor);
        if (role == AdminRole.SUPER_ADMIN) {
            if (!operations.hasBookingScope(voyage, stop)) {
                throw new AdminRequestException(
                        HttpStatus.NOT_FOUND,
                        "BOOKING_SCOPE_NOT_FOUND",
                        "운항편 또는 해당 운항편의 기항지를 찾을 수 없습니다.");
            }
        } else {
            if (stop == null) {
                throw new AdminRequestException(
                        HttpStatus.BAD_REQUEST, "VOYAGE_STOP_REQUIRED", "기항지를 지정해 주세요.");
            }
            requireAssignedStop(actor, voyage, stop, role);
        }
        return operations.bookings(voyage, stop, channel, page);
    }

    private AdminRole activeRole(long actor) {
        return AdminRole.fromMemberRole(members.findById(actor)
                .filter(member -> "ACTIVE".equals(member.getStatus()))
                .orElseThrow(VehicleOperationService::forbidden)
                .getRole());
    }

    private void requireAssignedStop(long actor, long voyage, long stop) {
        requireAssignedStop(actor, voyage, stop, activeRole(actor));
    }

    private void requireAssignedStop(long actor, long voyage, long stop, AdminRole role) {
        boolean vesselManager = role == AdminRole.VESSEL_MANAGER;
        if ((!vesselManager && role != AdminRole.FIELD_MANAGER)
                || !operations.canReadStop(actor, voyage, stop, vesselManager)) {
            throw forbidden();
        }
    }

    // 선박 배정·현재 입항·차량 상태를 확인해 선적·하선을 완료한다.
    // 선적에는 계근·승인 배치가 필요하며 같은 요청 키는 기존 결과를 반환한다.
    @Transactional
    public VehicleCompletion complete(
            VehicleOperation operation, long actor, long vehicle, long stop, String key) {
        var role = lockActiveRole(actor);
        boolean fieldLoading = role == AdminRole.FIELD_MANAGER && operation == LOAD;
        if (fieldLoading) scope.requireStop(actor, stop, true);
        else if (role != AdminRole.VESSEL_MANAGER) throw forbidden();
        var target =
                operations
                        .findAssignedTarget(actor, vehicle, true, fieldLoading)
                        .orElseThrow(
                                () ->
                                        new AdminRequestException(
                                                HttpStatus.NOT_FOUND,
                                                "VEHICLE_NOT_FOUND",
                                                "예약 차량을 찾을 수 없습니다."));
        modeGuard.requireOperational(actor, target.voyageId());
        boolean loading = operation == LOAD;
        long expectedStop = loading ? target.boardingStopId() : target.alightingStopId();
        if (stop != expectedStop) {
            throw conflict("WRONG_VOYAGE_STOP", "예약에 지정된 선적 또는 하선 기항지에서만 처리할 수 있습니다.");
        }
        var previous = operations.eventByKey(key);
        if (previous.isPresent()) {
            var recorded = previous.get();
            var result = recorded.completion();
            if (recorded.actorId() == actor
                    && recorded.eventType().equals(operation.name())
                    && result.reservationVehicleId() == vehicle
                    && result.voyageStopId() == stop) {
                return result;
            }
            throw keyConflict();
        }
        if (!operation.previousStatus.equals(target.status())
                || !("CONFIRMED".equals(target.reservationStatus())
                        || "PARTIALLY_CANCELLED".equals(target.reservationStatus()))
                || !"BOARDING".equals(target.voyageStatus())) {
            throw conflict("INVALID_VEHICLE_STATE", "현재 예약, 운항편 또는 차량 상태에서 처리할 수 없습니다.");
        }
        var stopState = operations.lockStop(stop);
        if (!stopState.alongside()) {
            throw conflict("VESSEL_NOT_AT_STOP", "운항편의 실제 입항이 기록된 현재 기항지에서만 처리할 수 있습니다.");
        }
        if (loading
                ? !stopState.boardingAllowed() || !"BOARDING".equals(stopState.status())
                : !stopState.alightingAllowed()
                        || !("ARRIVED".equals(stopState.status())
                                || "BOARDING".equals(stopState.status()))) {
            throw conflict("STOP_NOT_OPERATING", "기항지가 해당 선적 또는 하선 작업을 진행할 수 있는 상태가 아닙니다.");
        }
        Long plan = null;
        if (loading) {
            if (!"OPEN".equals(operations.rampState(stop)))
                throw conflict("RAMP_CLOSED", "램프가 개방된 기항지에서만 선적할 수 있습니다.");
            if (target.actualWeightKg() == null || "TEMP_EXIT".equals(target.yardState())) {
                throw conflict("VEHICLE_NOT_READY", "계근이 완료되고 차량이 현장에 있어야 선적할 수 있습니다.");
            }
            plan =
                    operations
                            .approvedPlan(stop, vehicle)
                            .orElseThrow(
                                    () ->
                                            conflict(
                                                    "APPROVED_PLACEMENT_REQUIRED",
                                                    "해당 차량이 포함된 승인 배치안이 필요합니다."));
        }
        tools.jackson.databind.JsonNode transitEvent = null;
        if (loading) transitEvent = rampTransit.verify(plan, stop, vehicle, "BOARD");
        if (!loading) {
            if (!"OPEN".equals(operations.rampState(stop)))
                throw conflict("RAMP_CLOSED", "램프가 개방된 기항지에서만 하선할 수 있습니다.");
            // Each completion must be checked against the remaining live occupancy.
            long sourcePlan = unloadPaths.verify(target.voyageId(), stop, vehicle);
            transitEvent = rampTransit.verify(sourcePlan, stop, vehicle, "UNLOAD");
        }
        var event =
                operations
                        .record(
                                operation,
                                actor,
                                vehicle,
                                target.voyageId(),
                                stop,
                                plan,
                                key,
                                target.status(), transitEvent)
                        .orElseThrow(VehicleOperationService::keyConflict);
        operations.update(operation, event);
        return event;
    }

    // 같은 회원의 역할·상태 변경이나 배정 해제와 선적·하선 처리가 동시에 진행되지 않도록 계정을 잠근다.
    private AdminRole lockActiveRole(long actor) {
        return AdminRole.fromMemberRole(members.lockById(actor)
                .filter(member -> "ACTIVE".equals(member.getStatus()))
                .orElseThrow(VehicleOperationService::forbidden)
                .getRole());
    }

    // 폐쇄 후에도 출항 전 미승선 차량의 미탑승 사실은 명시적으로 기록할 수 있다.
    @Transactional
    public void noShow(long actor, long vehicle, long stop, String key) {
        recordNoShow(actor, vehicle, stop, key, false);
    }

    @Transactional
    public void fieldNoShow(long actor, long vehicle, long stop, String key) {
        recordNoShow(actor, vehicle, stop, key, true);
    }

    private void recordNoShow(long actor, long vehicle, long stop, String key, boolean field) {
        if (lockActiveRole(actor) != (field ? AdminRole.FIELD_MANAGER : AdminRole.VESSEL_MANAGER)) throw forbidden();
        if (field) scope.requireStop(actor, stop, true);
        var target = operations.findAssignedTarget(actor, vehicle, true, field)
                .orElseThrow(VehicleOperationService::forbidden);
        modeGuard.requireOperational(actor, target.voyageId());
        var previous = operations.eventByKey(key);
        if (previous.isPresent()) {
            var event = previous.get();
            if (event.actorId() == actor && event.eventType().equals("NO_SHOW")
                    && event.completion().reservationVehicleId() == vehicle
                    && event.completion().voyageStopId() == stop) return;
            throw keyConflict();
        }
        var state = operations.lockStop(stop);
        if (target.boardingStopId() != stop || !target.status().equals("CHECKED_IN")
                || !target.voyageStatus().equals("BOARDING") || !state.alongside()
                || !state.status().equals("BOARDING")
                || !java.util.List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(target.reservationStatus()))
            throw conflict("INVALID_VEHICLE_STATE", "현재 기항지의 미승선 접수 차량만 미탑승 처리할 수 있습니다.");
        operations.markNoShow(actor, vehicle, target.voyageId(), stop, key);
    }

    private static AdminRequestException forbidden() {
        return new AdminRequestException(
                HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "담당 범위의 운영 권한이 필요합니다.");
    }

    private static AdminRequestException keyConflict() {
        return conflict("IDEMPOTENCY_KEY_CONFLICT", "다른 작업에 사용한 요청 키입니다.");
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }
}
