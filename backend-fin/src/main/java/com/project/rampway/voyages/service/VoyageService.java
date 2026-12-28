package com.project.rampway.voyages.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

// 고객에게 공개할 운항 일정과 기항 구간을 조회
@Service
@Transactional(readOnly = true)
public class VoyageService {

    private static final String ACTIVE_PORT = "ACTIVE";

    private final VoyageRepository voyageRepository;
    private final VoyageStopRepository stopRepository;
    private final VoyageSegmentRepository segmentRepository;
    private final PortRepository portRepository;
    private final AdminScopeService adminScopes;
    private final CustomerVoyageVisibility visibility;

    // 운항, 기항지, 운항 구간, 항구 저장소를 생성자로 주입
    public VoyageService(
            VoyageRepository voyageRepository,
            VoyageStopRepository stopRepository,
            VoyageSegmentRepository segmentRepository,
            PortRepository portRepository,
            AdminScopeService adminScopes,
            CustomerVoyageVisibility visibility
    ) {
        this.voyageRepository = voyageRepository;
        this.stopRepository = stopRepository;
        this.segmentRepository = segmentRepository;
        this.portRepository = portRepository;
        this.adminScopes = adminScopes;
        this.visibility = visibility;
    }

    // 운항 조회
    // 운항일과 출발, 도착 항구로 항차를 검색해 10건씩 반환
    public PageResponse<VoyageDtos.Trip> searchVoyages(
            VoyageDtos.Search search,
            Integer page
    ) {
        if (search.date() == null) {
            throw invalidSearch();
        }

        Port from = resolvePort(
                search.departurePortId(),
                search.from()
        );

        Port to = resolvePort(
                search.arrivalPortId(),
                search.to()
        );

        if (Objects.equals(from.getId(), to.getId())) {
            throw invalidSearch();
        }

        var voyages = voyageRepository.searchVisibleRoute(
                search.date(),
                from.getId(),
                to.getId(),
                visibility.allowEstrDemo(),
                ListPaging.request(page)
        );

        // 현재 페이지에 포함된 항차 ID를 추출함
        var voyageIds = voyages.getContent()
                .stream()
                .map(Voyage::getId)
                .toList();

        // 빈 페이지에서는 기항지를 추가로 조회하지 않음
        if (voyageIds.isEmpty()) {
            return PageResponse.from(
                    voyages.<VoyageDtos.Trip>map(
                            voyage -> toTrip(
                                    voyage,
                                    from,
                                    to,
                                    List.of()
                            )
                    )
            );
        }

        // 현재 페이지의 기항지를 한번에 조회
        var stopsByVoyage = stopRepository
                .findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(voyageIds)
                .stream()
                .collect(
                        Collectors.groupingBy(VoyageStop::getVoyageId)
                );

        return PageResponse.from(
                voyages.map(
                        voyage -> toTrip(
                                voyage,
                                from,
                                to,
                                stopsByVoyage.getOrDefault(
                                        voyage.getId(),
                                        List.of()
                                )
                        )
                )
        );
    }

    // 항차 한건의 선박 정보와 전체 기항 순서를 반환함
    public PageResponse<VoyageDtos.StatusRow> statusBoard(java.time.LocalDate date, Long departurePortId, Integer page) {
        if (departurePortId != null) resolvePort(departurePortId, null);
        var voyages = voyageRepository.findVisibleStatusBoard(date, departurePortId,
                visibility.allowEstrDemo(), ListPaging.request(page));
        if (voyages.isEmpty()) return PageResponse.from(voyages.map(voyage -> statusRow(voyage, List.of())));

        var ids = voyages.stream().map(Voyage::getId).toList();
        var stops = stopRepository.findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(ids).stream()
                .collect(Collectors.groupingBy(VoyageStop::getVoyageId));
        return PageResponse.from(voyages.map(voyage -> statusRow(voyage, stops.getOrDefault(voyage.getId(), List.of()))));
    }

    private VoyageDtos.StatusRow statusRow(Voyage voyage, List<VoyageStop> stops) {
        var route = stops.stream().map(stop -> new VoyageDtos.StatusStop(
                stop.getPortId(), stop.getPortIdReference().getName(), stop.getStopOrder())).toList();
        var from = route.isEmpty() ? null : route.getFirst();
        var to = route.isEmpty() ? null : route.getLast();
        return new VoyageDtos.StatusRow(voyage.getId(), voyage.getVoyageNumber(), voyage.getOperationDate(), voyage.getVesselId(),
                voyage.getVesselIdReference().getName(),
                from == null ? null : from.portId(), from == null ? null : from.portName(), voyage.getScheduledDepartureAt(),
                to == null ? null : to.portId(), to == null ? null : to.portName(), voyage.getScheduledArrivalAt(),
                route, voyage.getStatus(), null);
    }

    public VoyageDtos.Detail getVoyage(Long voyageId) {
        return voyageDetail(requireVoyage(voyageId));
    }

    public VoyageDtos.Detail getAssignedVoyage(long actorId, long voyageId) {
        Voyage voyage = voyageRepository.findById(voyageId).orElseThrow(this::notFound);
        adminScopes.requireVessel(actorId, voyage.getVesselId(), false);
        return voyageDetail(voyage);
    }

    private VoyageDtos.Detail voyageDetail(Voyage voyage) {
        var voyageId = voyage.getId();
        var vessel = voyage.getVesselIdReference();

        var stops = stopRepository
                .findByVoyageIdOrderByStopOrderAsc(voyageId)
                .stream()
                .map(this::toStop)
                .toList();

        return new VoyageDtos.Detail(
                voyage.getId(),
                voyage.getVesselId(),
                vessel.getName(),
                voyage.getVoyageNumber(),
                voyage.getOperationDate(),
                voyage.getStatus(),
                voyage.getScheduledDepartureAt(),
                voyage.getScheduledArrivalAt(),
                vessel.getMaxPassengers(),
                vessel.getMaxVehicles(),
                stops
        );
    }

    // 별도 기항지 목록은 기항 순서대로 10건씩 조회함
    public PageResponse<VoyageDtos.Stop> getStops(
            Long voyageId,
            Integer page
    ) {
        requireVoyage(voyageId);

        return PageResponse.from(
                stopRepository
                        .findByVoyageIdOrderByStopOrderAsc(
                                voyageId,
                                ListPaging.request(page)
                        )
                        .map(this::toStop)
        );
    }

    // 별도 구간 목록은 항차에 속한 구간만 순서대로 10건씩 조회
    public PageResponse<VoyageDtos.Segment> getSegments(
            Long voyageId,
            Integer page
    ) {
        requireVoyage(voyageId);

        return PageResponse.from(
                segmentRepository
                        .findByVoyageIdOrderBySegmentOrderAsc(
                                voyageId,
                                ListPaging.request(page)
                        )
                        .map(
                                segment -> new VoyageDtos.Segment(
                                        segment.getId(),
                                        segment.getDepartureStopId(),
                                        segment.getArrivalStopId(),
                                        segment.getSegmentOrder(),
                                        segment.getStatus()
                                )
                        )
        );
    }

    // 데이터 조회 및 검증
    // 항구 ID 또는 코드로 활성 항구를 조회함
    private Port resolvePort(Long id, String code) {

        // 항구 ID와 코드가 모두 없는 경우
        if (id == null && (code == null || code.isBlank())) {
            throw invalidSearch();
        }

        // 항구 ID가 없는 경우 코드로 조회함
        if (id == null) {
            Port port = portRepository
                    .findByPortCodeIgnoreCaseAndStatus(
                            code.strip(),
                            ACTIVE_PORT
                    )
                    .orElseThrow(this::notFound);
            return port;
        }

        // 항구 ID로 활성 창구를 조회
        Port port = portRepository.findById(id)
                .filter(
                        candidate -> ACTIVE_PORT.equals(
                                candidate.getStatus()
                        )
                )
                .orElseThrow(this::notFound);

        // ID와 코드를 함께 보내면 같은 항구를 가리켜야 함
        if (code != null
        && !code.isBlank()
        && !port.getPortCode().equalsIgnoreCase(code.strip())) {
            throw invalidSearch();
        }

        return port;
    }

    // 존재하지 않는 항차의 기항지나 구간을 조회하지 않도록 확인
    private Voyage requireVoyage(Long voyageId) {
        return voyageRepository.findById(voyageId)
                .filter(voyage -> !visibility.isHidden(voyage))
                .orElseThrow(this::notFound);
    }

    // DTO 변환
    // 기항지 엔티티를 고객에게 공개할 응답 레코드로 변환
    private VoyageDtos.Stop toStop(VoyageStop stop) {
        return new VoyageDtos.Stop(
                stop.getId(),
                stop.getPortId(),
                stop.getPortIdReference().getName(),
                stop.getStopOrder(),
                stop.getScheduledArrivalAt(),
                stop.getScheduledDepartureAt(),
                Boolean.TRUE.equals(stop.getBoardingAllowed()),
                Boolean.TRUE.equals(stop.getAlightingAllowed()),
                stop.getReservationDeadlineAt(),
                stop.getStatus()
        );
    }

    // 첫 승선 가능 지점과 이후의 첫 하선 가능 지점을 선택함
    private VoyageDtos.Trip toTrip(
            Voyage voyage,
            Port from,
            Port to,
            List<VoyageStop> stops
    ) {
        VoyageStop boarding = null;

        for (VoyageStop stop : stops) {

            // 승선 지점 이후 하선 가능한 도착 항구를 확인함
            if (boarding != null
                    && Objects.equals(stop.getPortId(), to.getId())
                    && Boolean.TRUE.equals(stop.getAlightingAllowed())) {

                return new VoyageDtos.Trip(
                        voyage.getId(),
                        voyage.getVesselId(),
                        voyage.getVesselIdReference().getName(),
                        from.getPortCode(),
                        to.getPortCode(),
                        voyage.getOperationDate(),
                        boarding.getScheduledDepartureAt(),
                        stop.getScheduledArrivalAt(),
                        from.getId(),
                        to.getId(),
                        boarding.getId(),
                        stop.getId(),
                        voyage.getStatus()
                );
            }

            // 첫 번째 승선 가능 출발 항구를 확인함
            if (boarding == null
                    && Objects.equals(stop.getPortId(), from.getId())
                    && Boolean.TRUE.equals(stop.getBoardingAllowed())) {

                boarding = stop;
            }
        }

        // 검색 이후 기항 정보가 변경된 경우 재조회할 수 있게 응답함
        throw new ApiException(ErrorCode.CONFLICT, "운항 정보가 변경되었습니다.");
    }

    // 예외 처리
    // 기존 다국어 오류 코드를 사용함
    private ApiException invalidSearch() {
        return new ApiException(ErrorCode.INVALID_INPUT, "운항 검색 조건을 확인해 주세요.");
    }

    // 조회할 항구나 항차가 없으면 공통 404로 처리
    private ApiException notFound() {
        return new ApiException(ErrorCode.HTTP_404);
    }
}
