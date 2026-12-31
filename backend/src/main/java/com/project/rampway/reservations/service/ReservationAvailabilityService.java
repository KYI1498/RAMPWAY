package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.reservations.dto.ReservationDtos.LegSelection;
import com.project.rampway.reservations.service.LoadCapacityService.SegmentUsage;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityCheck;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityLimits;
import com.project.rampway.reservations.service.ReservationCapacityService.FailureReason;
import com.project.rampway.reservations.service.ReservationCapacityService.NewLoad;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.service.CustomerVoyageVisibility;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객이 선택한 항차와 기항지를 확인한 뒤 구간별 예약 가능 조건을 검사한다.
@Service
@Transactional(readOnly = true)
public class ReservationAvailabilityService {

    private final VoyageRepository voyageRepository;
    private final VoyageStopRepository stopRepository;
    private final LoadCapacityService loadCapacityService;
    private final ReservationCapacityService capacityService;
    private final CustomerVoyageVisibility visibility;

    // 항차·기항지 정보와 기존 점유량 및 한도 계산 서비스를 주입받는다.
    public ReservationAvailabilityService(
            VoyageRepository voyageRepository,
            VoyageStopRepository stopRepository,
            LoadCapacityService loadCapacityService,
            ReservationCapacityService capacityService,
            CustomerVoyageVisibility visibility
    ) {
        this.voyageRepository = voyageRepository;
        this.stopRepository = stopRepository;
        this.loadCapacityService = loadCapacityService;
        this.capacityService = capacityService;
        this.visibility = visibility;
    }

    // 서버가 확인한 신규 적재량과 선박 한도를 사용해 사전 조회 결과를 계산한다.
    public CapacityCheck check(LegSelection leg, NewLoad newLoad, CapacityLimits limits, BigDecimal otherLoadKg) {
        return inspect(leg, newLoad, limits, otherLoadKg).check();
    }

    // 컨트롤러용 응답에 필요한 기존 점유량을 중복 조회 없이 함께 제공한다.
    public record Inspection(CapacityCheck check, List<SegmentUsage> segments) {}

    // 승하선 구간을 검증하고 해당 구간의 점유량과 수용량 판정을 반환한다.
    public Inspection inspect(LegSelection leg, NewLoad newLoad, CapacityLimits limits, BigDecimal otherLoadKg) {
        return inspect(leg, newLoad, limits, otherLoadKg, null);
    }

    // 고객이 변경하는 차량의 ID는 예약 소유권을 확인한 서비스에서만 전달한다.
    public Inspection inspect(LegSelection leg, NewLoad newLoad, CapacityLimits limits, BigDecimal otherLoadKg,
                              Long replacedVehicleId) {
        return inspect(leg, newLoad, limits, otherLoadKg, replacedVehicleId, false);
    }

    public Inspection inspect(LegSelection leg, NewLoad newLoad, CapacityLimits limits, BigDecimal otherLoadKg,
                              Long replacedVehicleId, boolean onsite) {
        if (leg == null || !positive(leg.voyageId()) || !positive(leg.boardingStopId())
                || !positive(leg.alightingStopId())) {
            throw invalidRoute();
        }

        // 취소됐거나 끝난 항차는 남은 공간이 있더라도 예약 대상으로 판단하지 않는다.
        var voyage = voyageRepository.findById(leg.voyageId())
                .filter(row -> !visibility.isHidden(row))
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404, "요청한 항차를 찾을 수 없습니다."));
        if ("CANCELLED".equals(voyage.getStatus()) || "COMPLETED".equals(voyage.getStatus())) {
            return new Inspection(new CapacityCheck(false, null, FailureReason.VOYAGE_NOT_BOOKABLE), List.of());
        }

        // 항구 ID가 아닌 해당 항차의 승선·하선 기항지 ID를 사용한다.
        VoyageStop boarding = requireStop(leg.voyageId(), leg.boardingStopId());
        VoyageStop alighting = requireStop(leg.voyageId(), leg.alightingStopId());
        if (boarding.getStopOrder() >= alighting.getStopOrder()
                || !Boolean.TRUE.equals(boarding.getBoardingAllowed())
                || !Boolean.TRUE.equals(alighting.getAlightingAllowed())
                || "CANCELLED".equals(boarding.getStatus())
                || "CANCELLED".equals(alighting.getStatus())) {
            throw invalidRoute();
        }

        // 공통 온라인 마감과 더 이른 기항지별 마감을 함께 확인한다.
        Instant now = Instant.now();
        Instant onlineDeadline = voyage.onlineBookingDeadline();
        if ((!onsite && onlineDeadline != null && !now.isBefore(onlineDeadline)) || (onsite ? onsiteBoardingClosed(boarding, now) : boardingClosed(boarding, now))) {
            return new Inspection(new CapacityCheck(false, null, FailureReason.BOARDING_CLOSED), List.of());
        }

        // 승선부터 하선 직전까지의 기존 점유량에 신규 예약을 더해 구간마다 검사한다.
        var segments = replacedVehicleId == null
                ? loadCapacityService.getSegmentUsages(leg.voyageId(), boarding.getStopOrder(), alighting.getStopOrder())
                : loadCapacityService.getSegmentUsages(leg.voyageId(), boarding.getStopOrder(), alighting.getStopOrder(),
                        replacedVehicleId);
        return new Inspection(capacityService.check(segments, newLoad, limits, otherLoadKg), segments);
    }

    private boolean onsiteBoardingClosed(VoyageStop stop, Instant now) {
        return stop.getActualDepartureAt() != null || (stop.getScheduledDepartureAt() != null && !now.isBefore(stop.getScheduledDepartureAt()))
                || (stop.getBoardingDeadlineAt() != null && !now.isBefore(stop.getBoardingDeadlineAt()))
                || java.util.Set.of("DEPARTED", "ARRIVED", "COMPLETED", "CANCELLED").contains(stop.getStatus());
    }

    // 다른 항차의 기항지를 섞어서 예약할 수 없도록 확인한다.
    private VoyageStop requireStop(Long voyageId, Long stopId) {
        return stopRepository.findById(stopId)
                .filter(stop -> Objects.equals(stop.getVoyageId(), voyageId))
                .orElseThrow(this::invalidRoute);
    }

    // 예약 마감이 지나거나 승선할 기항지를 이미 출발하면 예약을 닫는다.
    private boolean boardingClosed(VoyageStop boarding, Instant now) {
        return "DEPARTED".equals(boarding.getStatus()) || "COMPLETED".equals(boarding.getStatus())
                || boarding.getActualDepartureAt() != null
                || (boarding.getReservationDeadlineAt() != null
                        && !now.isBefore(boarding.getReservationDeadlineAt()));
    }

    private boolean positive(Long id) {
        return id != null && id > 0;
    }

    // 잘못된 기항지 조합에 기존 다국어 오류 코드를 사용한다.
    private ApiException invalidRoute() {
        return new ApiException(ErrorCode.INVALID_INPUT, "항차와 승하선 기항지를 확인해 주세요.");
    }
}
