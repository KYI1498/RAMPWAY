package com.project.rampway.reservations.repository;

import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.entity.Passenger;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;

// 운영 목록의 예약 범위를 DB에서 제한해 전체 예약과 자식 행을 메모리로 읽지 않는다.
public final class ReservationListSpecs {
    private ReservationListSpecs() {}

    public static final List<String> ACTIVE = List.of("CONFIRMED", "PARTIALLY_CANCELLED", "COMPLETED");

    public static Specification<Reservation> bookings(long voyage, Long stop) {
        return (r, q, cb) -> cb.and(cb.equal(r.get("voyageId"), voyage), r.get("status").in(ACTIVE),
                stop == null ? cb.conjunction() : cb.or(cb.equal(r.get("boardingStopId"), stop),
                        cb.equal(r.get("alightingStopId"), stop)));
    }

    // 차량·여객의 예약이 같은 항차와 기항지에 속하는지 서브쿼리로 검사한다.
    public static Specification<ReservationVehicle> vehicles(long voyage, Long stop, boolean boardingOnly) {
        return (v, q, cb) -> cb.and(cb.equal(v.get("voyageId"), voyage),
                reservationScope(v.get("reservationId"), q, cb, voyage, stop, boardingOnly));
    }

    public static Specification<Passenger> passengers(long voyage, Long stop, boolean boardingOnly) {
        return (p, q, cb) -> reservationScope(p.get("reservationId"), q, cb, voyage, stop, boardingOnly);
    }

    private static Predicate reservationScope(jakarta.persistence.criteria.Path<Long> id, CriteriaQuery<?> q,
                                               CriteriaBuilder cb, long voyage, Long stop, boolean boardingOnly) {
        var sub = q.subquery(Long.class);
        Root<Reservation> r = sub.from(Reservation.class);
        Predicate stopFilter = stop == null ? cb.conjunction() : boardingOnly
                ? cb.equal(r.get("boardingStopId"), stop)
                : cb.or(cb.equal(r.get("boardingStopId"), stop), cb.equal(r.get("alightingStopId"), stop));
        sub.select(r.get("id")).where(cb.equal(r.get("voyageId"), voyage), r.get("status").in(ACTIVE), stopFilter);
        return id.in(sub);
    }
}
