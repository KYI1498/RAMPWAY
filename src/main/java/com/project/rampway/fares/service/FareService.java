package com.project.rampway.fares.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.fares.dto.FareDtos;
import com.project.rampway.fares.entity.Fare;
import com.project.rampway.fares.repository.FareRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객에게 공개할 활성 운임의 목록과 상세를 조회
@Service
@Transactional(readOnly = true)
public class FareService {

    private static final String ACTIVE = "ACTIVE";

    private final FareRepository fareRepository;

    // 운임 저장소를 생성자로 주입받음
    public FareService(FareRepository fareRepository) {
        this.fareRepository = fareRepository;
    }

    // 운임 엔티티에서 고객에게 공개할 정보만 응답 레코드에 담음
    private FareDtos.Fare toFare(Fare fare) {
        return new FareDtos.Fare(
                fare.getId(),
                fare.getDeparturePortId(),
                fare.getArrivalPortId(),
                fare.getFareType(),
                fare.getCategory(),
                fare.getAmount(),
                fare.getStatus()
        );
    }

    // 활성 운임을 노선·유형·분류·ID 순으로 정렬해 10건씩 조회 (페이징 처리)
    public PageResponse<FareDtos.Fare> getFares(Integer page) {
        var fares = fareRepository
                .findByStatusOrderByDeparturePortIdAscArrivalPortIdAscFareTypeAscCategoryAscIdAsc(
                        ACTIVE, ListPaging.request(page)
                )
                .map(this::toFare);

        return PageResponse.from(fares);
    }

    // 활성 운임 한 건을 조회하고 공개할 운임이 없으면 404로 반환
    public PageResponse<FareDtos.VesselFare> getVesselFares(Long vesselId, Long departure, Long arrival,
            String fareType, java.time.LocalDate date, Integer page) {
        if (fareType != null && !java.util.Set.of("PASSENGER", "VEHICLE").contains(fareType)) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "운임 유형을 확인해 주세요.");
        }
        var effectiveDate = date == null ? java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")) : date;
        return PageResponse.from(fareRepository.findVesselFares(vesselId, departure, arrival, fareType,
                effectiveDate, ListPaging.request(page)).map(fare -> new FareDtos.VesselFare(fare.getId(),
                fare.getVesselId(), fare.getDeparturePortId(), fare.getArrivalPortId(), fare.getFareType(),
                fare.getCategory(), fare.getAmount(), "KRW", fare.getEffectiveFrom(), fare.getEffectiveTo())));
    }

    public FareDtos.Fare getFare(Long fareId) {
        Fare fare = fareRepository.findByIdAndStatus(fareId, ACTIVE)
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404));

        return toFare(fare);
    }
}
