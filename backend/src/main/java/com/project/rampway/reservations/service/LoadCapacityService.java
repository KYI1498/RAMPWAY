package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// 섬과 섬 사이의 각 운항 구간에서 기존 예약이 차지하는 인원, 차량 수, 중량을 계산한다.
@Service
@Transactional(readOnly = true)
public class LoadCapacityService {

    private final VoyageSegmentRepository segmentRepository;
    private final ReservationRepository reservationRepository;
    private final PassengerRepository passengerRepository;
    private final ReservationVehicleRepository vehicleRepository;
    private final com.project.rampway.payments.repository.PaymentRepository payments;

    // 구간, 예약, 여객, 차량 정보를 읽는 저장소를 생성자로 주입받는다.
    public LoadCapacityService(
            VoyageSegmentRepository segmentRepository,
            ReservationRepository reservationRepository,
            PassengerRepository passengerRepository,
            ReservationVehicleRepository vehicleRepository,
            com.project.rampway.payments.repository.PaymentRepository payments
    ) {
        this.segmentRepository = segmentRepository;
        this.reservationRepository = reservationRepository;
        this.passengerRepository = passengerRepository;
        this.vehicleRepository = vehicleRepository;
        this.payments = payments;
    }

    // '인천 → 자월' 같은 한 구간의 기존 예약 점유량을 담는다.
    // 여객과 차량 중량은 각각 따로 보관하고 단위는 kg을 사용한다.
    public record SegmentUsage(
            Long segmentId,
            int segmentOrder,
            Long departureStopId,
            Long arrivalStopId,
            String segmentStatus,
            int passengerCount,
            int vehicleCount,
            BigDecimal passengerWeightKg,
            BigDecimal vehicleWeightKg
    ) {}

    // 특정 예약의 여객과 차량이 선박의 특정 운항 구간에 탑승하는지를 판단한다.
    // 인천에서 타고 자월에서 내리면 '인천 → 자월'에는 포함한다.
    // 같은 예약은 자월에서 이미 내렸으므로 '자월 → 승봉'에서는 제외한다.
    private boolean occupies(Reservation reservation, int segmentOrder) {
        return reservation.getBoardingStopOrder() <= segmentOrder
                && segmentOrder < reservation.getAlightingStopOrder();
    }

    // 특정 운항 구간에 탑승하는 여객과 차량의 수, 각각의 총중량을 계산한다.
    private SegmentUsage summarize(
            VoyageSegment segment, // 지금 계산할 구간, 예: 인천 → 자월
            List<Reservation> reservations, // 사용자 요청 범위와 겹치는 예약 목록
            Map<Long, List<Passenger>> passengersByReservation, // DB 예약 ID별 여객 목록
            Map<Long, List<ReservationVehicle>> vehiclesByReservation, // DB 예약 ID별 차량 목록
            List<ReservationRepository.ScheduleHold> scheduleHolds // 새 항차에 확보한 여객 좌석
    ) {
        // 아직 이 구간에 포함되는 여객과 차량을 세지 않았으므로 0부터 시작한다.
        int passengerCount = 0;
        int vehicleCount = 0;

        // 여객과 차량 중량을 각각 0kg으로 초기화한다.
        BigDecimal passengerWeight = BigDecimal.ZERO;
        BigDecimal vehicleWeight = BigDecimal.ZERO;

        // 새 항차에 자리만 확보한 변경 요청을 이 구간에서 집계한다.
        for (var hold : scheduleHolds) {
            if (hold.getFromOrder() <= segment.getSegmentOrder() && segment.getSegmentOrder() < hold.getToOrder()) {
                passengerCount += hold.getPassengerCount();
                passengerWeight = passengerWeight.add(hold.getPassengerWeight());
                vehicleCount += hold.getVehicleCount();
                vehicleWeight = vehicleWeight.add(hold.getVehicleWeight());
            }
        }

        // 요청 구간 중 일부라도 겹치는 예약을 하나씩 확인한다.
        for (Reservation reservation : reservations) {

            // 전체 요청 범위와 겹치더라도 지금 계산 중인 구간에 타지 않으면 제외한다.
            // 예: 인천 → 자월을 계산할 때 자월에서 처음 타는 예약은 제외한다.
            if (!occupies(reservation, segment.getSegmentOrder())) {
                continue;
            }

            // 명단 반영 전에도 유효한 변경 요청의 좌석과 중량을 보호한다.
            var draft = ReservationChangeService.activeChange(reservation);
            if (ReservationChangeService.holdsCapacity(reservation, draft, payments, Instant.now())) {
                switch (draft.path("kind").asText()) {
                    // 예약 원본은 아래에서 한 번 세므로 교체 중량은 늘어나는 부분만 선반영한다.
                    case "VEHICLE" -> vehicleWeight = vehicleWeight.add(draft.path("extraWeightKg").decimalValue());
                    case "SCHEDULE", "SCHEDULE_ROUND" -> { /* 새 항차 좌석은 앞에서 별도로 계산한다. */ }
                    default -> {
                        int held = draft.path("input").size();
                        passengerCount += held;
                        passengerWeight = passengerWeight.add(draft.path("unitWeightKg").decimalValue()
                                .multiply(BigDecimal.valueOf(held)));
                    }
                }
            }

            // 이 예약의 DB ID로 여객 목록을 찾는다.
            // 집계할 여객이 없으면 빈 목록으로 처리해 더할 값 없이 넘어간다.
            for (Passenger passenger : passengersByReservation
                    .getOrDefault(reservation.getId(), List.of())) {

                // 이 구간에 탑승하는 여객 한 명과 그 여객의 추정 체중을 더한다.
                passengerCount++;
                passengerWeight = passengerWeight.add(passenger.getEstimatedWeightKg());
            }

            // 이 예약의 DB ID로 차량 목록을 찾는다.
            // 차량 없이 여객만 예약했다면 빈 목록이므로 차량 수와 중량은 늘지 않는다.
            for (ReservationVehicle vehicle : vehiclesByReservation
                    .getOrDefault(reservation.getId(), List.of())) {

                // 이 구간에 함께 실리는 차량 한 대를 센다.
                vehicleCount++;

                // 계근 전에는 예상 중량을, 계근값이 있으면 실측 중량을 사용한다.
                // 같은 차량의 예상값과 실측값을 둘 다 더하지 않는다.
                vehicleWeight = vehicleWeight.add(vehicle.weightForCapacityKg());
            }
        }

        // 나중에 어느 섬 사이에서 한도를 초과했는지 찾을 수 있도록 기항지 ID도 함께 반환한다.
        return new SegmentUsage(
                segment.getId(),
                segment.getSegmentOrder(),
                segment.getDepartureStopId(),
                segment.getArrivalStopId(),
                segment.getStatus(),
                passengerCount,
                vehicleCount,
                passengerWeight,
                vehicleWeight
        );
    }

    // 승선 섬에서 하선 섬까지 지나가는 모든 구간을 찾아 각각의 기존 예약 점유량을 반환한다.
    // boardingStopOrder와 alightingStopOrder는 항구 ID가 아니라 해당 항차에서의 기항 순서다.
    public List<SegmentUsage> getSegmentUsages(
            Long voyageId,
            int boardingStopOrder,
            int alightingStopOrder
    ) {
        return getSegmentUsages(voyageId, boardingStopOrder, alightingStopOrder, null);
    }

    public List<SegmentUsage> getSegmentUsages(Long voyageId, int boardingStopOrder, int alightingStopOrder,
                                              Long replacedVehicleId) {
        // 항차 ID가 없거나, 내리는 기항지가 타는 기항지보다 앞서거나 같으면 잘못된 요청이다.
        if (voyageId == null || voyageId <= 0 || boardingStopOrder < 1
                || boardingStopOrder >= alightingStopOrder) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "항차와 승하선 구간을 확인해 주세요.");
        }

        // 승선 기항지에서 출발하는 구간부터 하선 기항지에 도착하는 구간까지 가져온다.
        // 인천에서 타고 승봉에서 내린다면 '인천 → 자월', '자월 → 승봉'을 조회한다.
        var segments = segmentRepository
                .findByVoyageIdAndSegmentOrderGreaterThanEqualAndSegmentOrderLessThanOrderBySegmentOrderAsc(
                        voyageId, boardingStopOrder, alightingStopOrder
                );

        // 기항 순서가 1번에서 3번까지라면 구간은 2개여야 한다.
        // DB에 중간 구간이 빠졌다면 해당 구간의 사용량을 0으로 간주하지 않고 오류를 반환한다.
        if (segments.size() != alightingStopOrder - boardingStopOrder) {
            throw new ApiException(ErrorCode.HTTP_404);
        }

        // 요청 범위에 겹치는 확정·부분 취소 예약과 아직 만료되지 않은 대기 예약을 가져온다.
        // 이미 만료된 대기 예약을 제외할 수 있도록 저장소에 현재 시각을 전달한다.
        var now = Instant.now();
        var scheduleHolds = reservationRepository.findScheduleHolds(voyageId, boardingStopOrder, alightingStopOrder, now);
        var reservations = reservationRepository.findCapacityHolds(
                voyageId, boardingStopOrder, alightingStopOrder, now
        );

        // 예약이 없더라도 구간 정보는 필요하다.
        // 여객·차량 저장소를 추가 조회하지 않고 각 구간에 사용량 0을 채운다.
        if (reservations.isEmpty()) {
            return segments.stream()
                    .map(segment -> summarize(segment, List.of(), Map.of(), Map.of(), scheduleHolds))
                    .toList();
        }

        // 여객과 차량을 한 번에 조회할 수 있도록 집계 대상 예약들의 DB ID를 모은다.
        var reservationIds = reservations.stream()
                .map(Reservation::getId)
                .toList();

        // 여객을 한 번에 조회한다. 부분 취소된 예약에서는 취소한 여객만 빼고 나머지는 유지한다.
        // 이후 각 예약의 여객을 바로 찾을 수 있도록 DB 예약 ID별로 묶는다.
        var passengersByReservation = passengerRepository.findByReservationIdIn(reservationIds)
                .stream()
                .filter(passenger -> !List.of("CANCELLED", "NO_SHOW", "ALIGHTED").contains(passenger.getStatus()))
                .collect(Collectors.groupingBy(Passenger::getReservationId));

        // 차량도 한 번에 조회한다. 취소된 차량은 공간과 중량을 차지하지 않으므로 제외한다.
        // DB 예약 ID별로 묶어 각 구간에서 해당 예약의 차량만 꺼내 쓴다.
        var vehiclesByReservation = vehicleRepository.findByReservationIdIn(reservationIds)
                .stream()
                .filter(vehicle -> replacedVehicleId == null || !replacedVehicleId.equals(vehicle.getId()))
                .filter(vehicle -> !List.of("CANCELLED", "NO_SHOW", "UNLOADED").contains(vehicle.getStatus()))
                .collect(Collectors.groupingBy(ReservationVehicle::getReservationId));

        // 같은 예약 차량이라도 여러 구간을 이동하면 해당 구간 각각에서 한 번씩 집계한다.
        // 두 구간의 사용량을 서로 더하지 않고 구간별 결과를 따로 반환한다.
        return segments.stream()
                .map(segment -> summarize(
                        segment, reservations, passengersByReservation, vehiclesByReservation, scheduleHolds
                ))
                .toList();
    }
}
