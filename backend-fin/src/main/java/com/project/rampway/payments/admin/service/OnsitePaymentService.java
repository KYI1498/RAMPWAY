package com.project.rampway.payments.admin.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.payments.admin.dto.OnsitePayment.Receipt;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.reservations.service.ReservationPaymentService;
import com.project.rampway.reservations.service.ReservationPaymentConfirmationService;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.security.Role;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// 관리자 API는 필드/오류 형식을 유지하고, 주문·승인은 사용자와 같은 결제 코어를 사용한다.
@Service
public class OnsitePaymentService {
    private final AdminScopeService scopes;
    private final OnsitePaymentStore payments;
    private final ReservationPaymentService orders;
    private final ReservationPaymentConfirmationService confirmation;
    private final TransactionTemplate transaction;

    public OnsitePaymentService(AdminScopeService scopes, OnsitePaymentStore payments,
            ReservationPaymentService orders, ReservationPaymentConfirmationService confirmation,
            PlatformTransactionManager manager) {
        this.scopes=scopes; this.payments=payments; this.orders=orders; this.confirmation=confirmation;
        this.transaction=new TransactionTemplate(manager);
    }

    // 역할 표시는 내부 호출 문맥이다. 실제 권한은 공통 코어에서 DB의 현재 역할·배정으로 다시 확인한다.
    private SessionPrincipal actor(long id) { return new SessionPrincipal(id,null,Role.ADMIN,null,null,null); }

    public Receipt prepare(long actor, long reservationId) {
        try {
            return transaction.execute(status -> {
                var booking=payments.lockReservation(reservationId);
                scopes.requireBookingStop(actor,booking.path("boardingStopId").asLong());
                var existing=payments.payment(reservationId,true);
                if (existing!=null) return payments.receipt(existing);
                var order=orders.start(actor(actor),reservationId,null,null).order();
                return new Receipt(order.id(),order.orderId(),order.amount(),order.paymentStatus().name(),reservationId);
            });
        } catch (ApiException failure) { throw adminError(failure); }
    }

    // 같은 예약과 결제 행 잠금·결제 키 확보·결제사 멱등 키·승인 검증을 양쪽 API에서 공유한다.
    public Receipt confirm(long actor, long reservationId, String key) {
        try {
            var order=transaction.execute(status -> {
                var booking=payments.lockReservation(reservationId);
                scopes.requireBookingStop(actor,booking.path("boardingStopId").asLong());
                var current=payments.payment(reservationId,true);
                if (current==null) throw new AdminRequestException(HttpStatus.CONFLICT,"PAYMENT_NOT_PREPARED","결제를 먼저 준비해 주세요.");
                return payments.receipt(current);
            });
            var result=confirmation.confirm(actor(actor),order.paymentId(),new PaymentDtos.Confirm(key,order.orderId(),order.amount()));
            return new Receipt(result.id(),result.orderId(),result.amount(),result.paymentStatus().name(),reservationId);
        } catch (ApiException failure) { throw adminError(failure); }
    }

    private AdminRequestException adminError(ApiException error) {
        return new AdminRequestException(error.getStatus(),error.getCode(),error.getMessage());
    }
}
