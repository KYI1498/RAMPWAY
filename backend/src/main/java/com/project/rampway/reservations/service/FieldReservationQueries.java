package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 현장 관리자는 활성 배정된 승선 기항지의 예약만 조회한다.
@Service
@Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class FieldReservationQueries {
    private final StopAssignmentRepository assignments;
    private final ReservationRepository reservations;
    private final AdminReservationQueries queries;

    public FieldReservationQueries(StopAssignmentRepository assignments, ReservationRepository reservations,
                                   AdminReservationQueries queries) {
        this.assignments = assignments;
        this.reservations = reservations;
        this.queries = queries;
    }

    private Set<Long> boardingStops(SessionPrincipal actor) {
        if (actor == null || actor.role() != Role.FIELD_MANAGER || actor.memberId() == null) {
            throw ApiException.forbidden();
        }
        return assignments.findByMemberIdAndEndedAtIsNull(actor.memberId()).stream()
                .map(assignment -> assignment.getVoyageStopId()).collect(Collectors.toSet());
    }

    public com.project.rampway.common.dto.AdminPage<java.util.Map<String, Object>> list(
            SessionPrincipal actor, String keyword, String status, LocalDate date, int page, int size) {
        return list(actor, keyword, null, status, date, null, page, size);
    }

    public com.project.rampway.common.dto.AdminPage<java.util.Map<String, Object>> list(
            SessionPrincipal actor, String keyword, String bookerType, String status, LocalDate date,
            Long memberId, int page, int size) {
        return queries.reservations(keyword, bookerType, status, date, memberId, page, size, boardingStops(actor));
    }

    public com.project.rampway.common.dto.AdminPage<java.util.Map<String, Object>> onsite(
            SessionPrincipal actor, int page, int size) {
        return queries.reservations("", null, null, null, null, page, size, boardingStops(actor), "ONSITE");
    }

    public java.util.Map<String, Object> detail(SessionPrincipal actor, long id) {
        var stops = boardingStops(actor);
        var reservation = reservations.findById(id).orElseThrow(ApiException::forbidden);
        if (!stops.contains(reservation.getBoardingStopId())) throw ApiException.forbidden();
        return queries.reservation(id);
    }
}
