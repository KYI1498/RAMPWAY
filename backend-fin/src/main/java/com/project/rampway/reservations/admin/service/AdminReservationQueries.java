package com.project.rampway.reservations.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.*;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

// 회원·상태·날짜 조건으로 예약을 조회하고 연결된 승객·차량·결제 내역을 함께 반환한다.
@Service
@Transactional(readOnly = true)
public class AdminReservationQueries {
    public static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private final ReservationRepository reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final PaymentRepository payments;

    public AdminReservationQueries(
            ReservationRepository reservations,
            PassengerRepository passengers,
            ReservationVehicleRepository vehicles,
            PaymentRepository payments) {
        this.reservations = reservations;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.payments = payments;
    }

    // 관리자가 회원·예약자 구분·상태·생성일로 운영 예약을 조회한다.
    public AdminPage<Map<String, Object>> reservations(
            String keyword,
            String type,
            String status,
            LocalDate date,
            Long memberId,
            int page,
            int size) {
        return AdminPage.from(
                reservations
                        .findAll(
                                (r, q, cb) -> {
                                    var filters =
                                            new ArrayList<jakarta.persistence.criteria.Predicate>();
                                    if (keyword != null && !keyword.isBlank()) {
                                        String pattern =
                                                "%"
                                                        + keyword.toLowerCase(Locale.ROOT)
                                                                .replace("!", "!!")
                                                                .replace("%", "!%")
                                                                .replace("_", "!_")
                                                        + "%";
                                        var matchingVehicle = q.subquery(Long.class);
                                        var vehicle = matchingVehicle.from(com.project.rampway.reservations.entity.ReservationVehicle.class);
                                        String normalizedPlate = keyword.replaceAll("[\\p{javaWhitespace}\\p{Z}-]+", "").toUpperCase(Locale.ROOT);
                                        String platePattern = "%" + normalizedPlate.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                                        matchingVehicle.select(vehicle.get("reservationId")).where(
                                                cb.equal(vehicle.get("reservationId"), r.get("id")),
                                                cb.like(cb.upper(cb.function("regexp_replace", String.class,
                                                        vehicle.get("plateNumber"), cb.literal("[[:space:]-]"),
                                                        cb.literal(""), cb.literal("g"))), platePattern, '!'));
                                        filters.add(
                                                cb.or(
                                                        cb.like(
                                                                cb.lower(
                                                                        r.get("reservationNumber")),
                                                                pattern,
                                                                '!'),
                                                        cb.like(
                                                                cb.lower(r.get("bookerName")),
                                                                pattern,
                                                                '!'),
                                                        normalizedPlate.isEmpty() ? cb.disjunction() : cb.exists(matchingVehicle)));
                                    }
                                    if (type != null)
                                        filters.add(cb.equal(r.get("bookerType"), type));
                                    if (status != null)
                                        filters.add(cb.equal(r.get("status"), status));
                                    if (memberId != null)
                                        filters.add(cb.equal(r.get("memberId"), memberId));
                                    if (date != null) {
                                        filters.add(
                                                cb.greaterThanOrEqualTo(
                                                        r.get("createdAt"),
                                                        date.atStartOfDay(KOREA).toInstant()));
                                        filters.add(
                                                cb.lessThan(
                                                        r.get("createdAt"),
                                                        date.plusDays(1)
                                                                .atStartOfDay(KOREA)
                                                                .toInstant()));
                                    }
                                    return cb.and(
                                            filters.toArray(
                                                    jakarta.persistence.criteria.Predicate[]::new));
                                },
                                PageRequest.of(
                                        page,
                                        size,
                                        Sort.by(Sort.Direction.DESC, "createdAt", "id")))
                        .map(this::view));
    }

    private Map<String, Object> view(Reservation r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("reservationNumber", r.getReservationNumber());
        m.put("bookerType", r.getBookerType());
        m.put("memberId", r.getMemberId());
        m.put("bookerName", r.getBookerName());
        m.put("voyageId", r.getVoyageId());
        m.put("status", r.getStatus());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    // 관리자가 예약과 연결 승객·차량·결제 정보를 함께 조회한다.
    public Map<String, Object> reservation(long id) {
        var r =
                reservations
                        .findById(id)
                        .orElseThrow(
                                () ->
                                        new AdminRequestException(
                                                HttpStatus.NOT_FOUND,
                                                "RESERVATION_NOT_FOUND",
                                                "예약을 찾을 수 없습니다."));
        var m = view(r);
        m.put("boardingStopId", r.getBoardingStopId());
        m.put("alightingStopId", r.getAlightingStopId());
        m.put(
                "passengers",
                passengers.findByReservationId(id).stream()
                        .map(
                                p ->
                                        Map.of(
                                                "id",
                                                p.getId(),
                                                "name",
                                                p.getName(),
                                                "status",
                                                p.getStatus()))
                        .toList());
        m.put(
                "vehicles",
                vehicles.findByReservationId(id).stream()
                        .map(
                                v ->
                                        Map.of(
                                                "id",
                                                v.getId(),
                                                "plateNumber",
                                                v.getPlateNumber(),
                                                "status",
                                                v.getStatus()))
                        .toList());
        m.put(
                "payments",
                payments.findByReservationIdOrderById(id).stream()
                        .map(
                                p -> {
                                    Map<String, Object> row = new LinkedHashMap<>();
                                    row.put("paymentId", p.getId());
                                    row.put("paymentOrderNumber", p.getOrderNumber());
                                    row.put("amount", p.getAmount());
                                    row.put("status", p.getStatus());
                                    row.put("paidAt", p.getPaidAt());
                                    return row;
                                })
                        .toList());
        return m;
    }
}
