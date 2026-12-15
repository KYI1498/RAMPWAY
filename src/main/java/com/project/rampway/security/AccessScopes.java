package com.project.rampway.security;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

// URL 권한과 별도로 예약 소유권 및 관리자 담당 범위를 검사한다.
@Component("accessScopes")
public class AccessScopes {
    private final VesselAssignmentRepository vessels;
    private final StopAssignmentRepository stops;
    private final PaymentRepository payments;
    private final RefundRepository refunds;

    public AccessScopes(VesselAssignmentRepository vessels, StopAssignmentRepository stops,
                        PaymentRepository payments, RefundRepository refunds) {
        this.vessels = vessels;
        this.stops = stops;
        this.payments = payments;
        this.refunds = refunds;
    }

    // 회원은 서비스의 소유권 검사를 거치고 비회원은 URL에서 예약 범위를 먼저 검사한다.
    boolean customer(Authentication authentication, HttpServletRequest request) {
        if (authentication == null || !(authentication.getPrincipal() instanceof SessionPrincipal actor)) {
            return false;
        }
        if (actor.role() == Role.USER) {
            return true;
        }
        if (actor.role() != Role.GUEST) {
            return false;
        }
        String[] path = request.getServletPath().split("/");
        if (path.length < 3) return false;
        if ("POST".equals(request.getMethod()) && "reservations".equals(path[2])
                && (path.length == 3 || (path.length == 4 && "round-trip".equals(path[3])))) {
            return "CREATE".equals(actor.guestPurpose());
        }
        if (path.length < 4 || !"MANAGE".equals(actor.guestPurpose())) {
            return false;
        }
        boolean orderRead = "GET".equals(request.getMethod()) && path.length == 5;
        boolean orderCancel = "POST".equals(request.getMethod()) && path.length == 6 && "cancel".equals(path[5]);
        if ((orderRead || orderCancel)
                && "reservations".equals(path[2]) && "orders".equals(path[3])) {
            return actor.canManage(payments.findByOrderNumber(path[4]).map(Payment::getReservationId).orElse(null));
        }
        try {
            long id = Long.parseLong(path[3]);
            if (id <= 0) {
                return false;
            }
            Long reservationId = switch (path[2]) {
                case "reservations" -> id;
                case "payments" -> payments.findById(id).map(Payment::getReservationId).orElse(null);
                case "refunds" -> refunds.findById(id)
                        .flatMap(refund -> payments.findById(refund.getPaymentId()))
                        .map(Payment::getReservationId).orElse(null);
                default -> null;
            };
            return actor.canManage(reservationId);
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    // 예약·결제 서비스에서 인증 회원과 실제 소유자가 일치하는지 확인한다.
    public void requireReservation(SessionPrincipal actor, Long ownerId, Long reservationId) {
        if (actor == null || !((actor.role() == Role.USER && actor.memberId() != null
                && Objects.equals(actor.memberId(), ownerId)) || actor.canManage(reservationId))) {
            throw ApiException.forbidden();
        }
    }

    // 운영 서비스에서 활성 기항지 또는 선박 배정 검증에 사용한다.
    public void requireAssignment(SessionPrincipal actor, Long vesselId, Long stopId) {
        boolean assigned = actor != null && switch (actor.role()) {
            case FIELD_MANAGER -> stopId != null && stops.existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(actor.memberId(), stopId);
            case VESSEL_MANAGER -> vesselId != null && vessels.existsByMemberIdAndVesselIdAndEndedAtIsNull(actor.memberId(), vesselId);
            default -> false;
        };
        if (!assigned) {
            throw ApiException.forbidden();
        }
    }
}
