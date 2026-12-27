package com.project.rampway.members.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.repository.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

// 현재 관리자 역할과 종료되지 않은 담당 배정으로 선박·기항지 접근 범위를 확인한다.
@Service
@Transactional(readOnly = true)
public class AdminScopeService {
    private final MemberRepository members;
    private final VesselAssignmentRepository vessels;
    private final StopAssignmentRepository stops;
    private final VoyageStopRepository voyageStops;
    private final VoyageRepository voyages;

    public AdminScopeService(
            MemberRepository members,
            VesselAssignmentRepository vessels,
            StopAssignmentRepository stops,
            VoyageStopRepository voyageStops,
            VoyageRepository voyages) {
        this.members = members;
        this.vessels = vessels;
        this.stops = stops;
        this.voyageStops = voyageStops;
        this.voyages = voyages;
    }

    // 활성 계정의 현재 역할을 DB에서 읽는다.
    // JWT의 오래된 역할을 업무 권한으로 신뢰하지 않는다.
    public AdminRole role(long actor) {
        return AdminRole.fromMemberRole(members.findById(actor)
                .filter(m -> "ACTIVE".equals(m.getStatus()) && m.getDeletedAt() == null)
                .orElseThrow(AdminScopeService::forbidden)
                .getRole());
    }

    // 관리자의 활성 선박·기항지·항구 배정을 반환한다.
    // 사용자 예약 소유권과 구분되는 운영 범위이다.
    public Scope read(long member, AdminRole role) {
        if (role == AdminRole.VESSEL_MANAGER) {
            return new Scope(
                    vessels.findByMemberIdAndEndedAtIsNull(member).stream()
                            .map(a -> a.getVesselId())
                            .toList(),
                    List.of(),
                    List.of());
        }
        if (role == AdminRole.FIELD_MANAGER) {
            var ids =
                    stops.findByMemberIdAndEndedAtIsNull(member).stream()
                            .map(a -> a.getVoyageStopId())
                            .toList();
            return new Scope(
                    List.of(),
                    ids,
                    voyageStops.findAllById(ids).stream()
                            .map(s -> s.getPortId())
                            .distinct()
                            .toList());
        }
        return new Scope(List.of(), List.of(), List.of());
    }

    // 역할과 활성 배정으로 기항지 접근을 검사한다.
    // fieldOnly이면 현장 배정만 허용한다.
    public void requireStop(long actor, long stop, boolean fieldOnly) {
        AdminRole role = role(actor);
        var target = voyageStops.findById(stop).orElseThrow(AdminScopeService::forbidden);
        if (!fieldOnly && role == AdminRole.SUPER_ADMIN) return;
        if (role == AdminRole.FIELD_MANAGER
                && stops.existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(actor, stop)) return;
        if (!fieldOnly && role == AdminRole.VESSEL_MANAGER) {
            var voyage =
                    voyages.findById(target.getVoyageId())
                            .orElseThrow(AdminScopeService::forbidden);
            if (vessels.existsByMemberIdAndVesselIdAndEndedAtIsNull(actor, voyage.getVesselId()))
                return;
        }
        throw forbidden();
    }

    // 예약 접수 전용 범위: 사이트/최고 관리자는 전체, 현장은 담당 기항지, 선박은 담당 선박.
    // 다른 운영 API의 requireStop(fieldOnly) 정책은 변경하지 않는다.
    public void requireBookingStop(long actor, long stop) {
        // 토큰 발급 당시 역할 대신 현재 DB 역할을 사용한다. 예약 저장·결제 확정 시에도 재호출한다.
        AdminRole current = role(actor);
        if (current == AdminRole.ADMIN || current == AdminRole.SUPER_ADMIN) {
            if (!voyageStops.existsById(stop)) throw forbidden();
            return;
        }
        requireStop(actor, stop, false);
    }

    // 번호판 조회도 현장/선박 관리자는 접수할 기항지를 먼저 지정해 배정을 검사한다.
    public void requireBookingLookup(long actor, Long stop) {
        // 전체 범위 관리자의 기존 번호판 조회는 기항지 생략을 허용해 API 호환성을 유지한다.
        // 현장/선박 관리자는 기항지를 생략해 담당 범위 검사를 건너뛸 수 없다.
        AdminRole current = role(actor);
        if (!current.isAdministrator()) throw forbidden();
        if (stop != null) { requireBookingStop(actor, stop); return; }
        if (current != AdminRole.ADMIN && current != AdminRole.SUPER_ADMIN) throw forbidden();
    }

    // 담당 선박 배정을 검사한다.
    // allowSuper인 호출에서만 최고 관리자의 전체 선박 접근을 허용한다.
    public void requireVessel(long actor, long vessel, boolean allowSuper) {
        AdminRole role = role(actor);
        if (allowSuper && role == AdminRole.SUPER_ADMIN) return;
        if (role != AdminRole.VESSEL_MANAGER
                || !vessels.existsByMemberIdAndVesselIdAndEndedAtIsNull(actor, vessel)) {
            throw forbidden();
        }
    }

    public static AdminRequestException forbidden() {
        return new AdminRequestException(
                HttpStatus.FORBIDDEN, "SCOPE_FORBIDDEN", "담당 범위를 확인해 주세요.");
    }

    public record Scope(List<Long> vesselIds, List<Long> voyageStopIds, List<Long> portIds) {}
}
