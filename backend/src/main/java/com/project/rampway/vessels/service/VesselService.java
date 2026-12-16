package com.project.rampway.vessels.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.vessels.dto.VesselDtos;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.vessels.repository.VesselRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객에게 공개할 선박 목록과 상세를 조회
@Service
@Transactional(readOnly = true)
public class VesselService {

    // 고객 화면에는 운항에 사용할 수 있는 활성 선박만 공개
    private static final String ACTIVE = "ACTIVE";

    private final VesselRepository vesselRepository;

    // Spring이 선박 저장소를 생성자로 주입함
    public VesselService(VesselRepository vesselRepository) {
        this.vesselRepository = vesselRepository;
    }

    // 선박 엔티티에서 고객 화먄에 필요한 정보만 응답 레코드에 담음
    private VesselDtos.Summary toSummary(Vessel vessel) {
        return new VesselDtos.Summary(
                vessel.getId(),
                vessel.getVesselCode(),
                vessel.getName(),
                vessel.getVesselType(),
                vessel.getOperatorName(),
                vessel.getImageUrl(),
                vessel.getMaxPassengers(),
                vessel.getMaxVehicles(),
                vessel.getStatus()
        );
    }

    // 활성 선박을 이름과 ID 순서로 정렬해 페이지당 10건씩 조회 (페이징처리)
    public PageResponse<VesselDtos.Summary> getVessels(Integer page) {
        var vessels = vesselRepository
                .findByStatusOrderByNameAscIdAsc(ACTIVE, ListPaging.request(page))
                .map(this::toSummary);

        return PageResponse.from(vessels);
    }

    // 활성 선박 한건을 조회하고 공개할 선박을 찾지 못하를 반환
    public VesselDtos.Summary getVessel(Long vesselId) {
        Vessel vessel = vesselRepository.findByIdAndStatus(vesselId, ACTIVE)
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404));

        return toSummary(vessel);
    }
}
