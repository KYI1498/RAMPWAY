package com.project.rampway.voyages.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.reservations.service.ReservationAvailabilityQueryService;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.service.VoyageService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객용 운항 검색과 항차 정보를 제공함
@RestController
@RequestMapping("/api/voyages")
public class VoyageRestController {

    private final VoyageService voyageService;
    private final ReservationAvailabilityQueryService availability;

    // Spring이 운항 서비스를 생성자로 주입함
    public VoyageRestController(VoyageService voyageService, ReservationAvailabilityQueryService availability) {
        this.voyageService = voyageService;
        this.availability = availability;
    }

    // 선택한 승선·하선 기항지 사이의 현재 잔여 수용량을 조회한다.
    @GetMapping("/{id}/availability")
    public VoyageDtos.Availability getAvailability(@PathVariable("id") Long id,
                                                  @RequestParam("boardingStopId") Long boardingStopId,
                                                  @RequestParam("alightingStopId") Long alightingStopId) {
        return availability.getRemainingCapacity(id, boardingStopId, alightingStopId);
    }

    // 운항일과 출발, 도착 항구 조건으로 항차를 검색함
    @GetMapping
    public PageResponse<VoyageDtos.Trip> searchVoyages(
            @Valid @ModelAttribute VoyageDtos.Search search,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return voyageService.searchVoyages(search, page);
    }

    // 항차 ID로 선박 정보와 전체 기항 순서가 포함된 상세를 조회함
    @GetMapping("/status")
    public PageResponse<VoyageDtos.StatusRow> statusBoard(
            @RequestParam("date") java.time.LocalDate date,
            @RequestParam(name = "departurePortId", required = false) Long departurePortId,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return voyageService.statusBoard(date, departurePortId, page);
    }

    @GetMapping("/{id}")
    public VoyageDtos.Detail getVoyage(@PathVariable("id") Long id) {
        return voyageService.getVoyage(id);
    }

    // 항차에 속한 기항지를 순서대로 페지이당 10건씩 조회함 (페이징 처리)
    @GetMapping("/{id}/stops")
    public PageResponse<VoyageDtos.Stop> getStops(
            @PathVariable("id") Long id,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return voyageService.getStops(id, page);
    }

    // 항차에 속한 운항 구간을 순서대로 페이지당 10건씩 조회함
    @GetMapping("/{id}/segments")
    public PageResponse<VoyageDtos.Segment> getSegments(
            @PathVariable("id") Long id,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return voyageService.getSegments(id, page);
    }
}
