package com.project.rampway.ports.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.ports.dto.PortDtos;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.ports.repository.PortRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

//고객에게 공개할 항구 목록과 상세를 조회
@Service
@Transactional(readOnly = true)
public class PortService {

    private static final String ACTIVE = "ACTIVE";

    private final PortRepository portRepository;

    // 항구 저장소를 생성자로 주입받음
    public PortService(PortRepository portRepository) {
        this.portRepository = portRepository;
    }

    // 공개 응답에 필요한 정보만 골라 DTO에 담기
    private PortDtos.Summary toSummary(Port port) {
        return new PortDtos.Summary(
                port.getId(),
                port.getPortCode(),
                port.getName(),
                port.getLatitude(),
                port.getLongitude(),
                port.getStatus()
        );
    }

    // 활성 항구를 이름과 ID 순서로 정렬해 한 페이지에 10건씩 조회
    public PageResponse<PortDtos.Summary> getPorts(Integer page) {
        var ports = portRepository.findByStatusOrderByNameAscIdAsc(ACTIVE, ListPaging.request(page))
                .map(this::toSummary);

        return PageResponse.from(ports);
    }

    // 활성 항구 한건을 조회하고, 고객에게 공개할 수 없으면 404로 처리
    public PortDtos.Summary getPort(Long portId) {
        Port port = portRepository.findById(portId)
                .filter(candidate -> ACTIVE.equals(candidate.getStatus()))
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404));

        return toSummary(port);
    }
}
