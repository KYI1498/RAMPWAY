package com.project.rampway.voyages.restController;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.voyages.service.TimetableService;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TimetableRestController {
    private final TimetableService timetables;

    public TimetableRestController(TimetableService timetables) {
        this.timetables = timetables;
    }

    @GetMapping("/api/voyages/timetables/reference")
    public TimetableService.Reference reference(@RequestParam(name = "page", required = false) Integer page) {
        return timetables.reference(page);
    }

    @GetMapping("/api/voyages/timetables")
    public PageResponse<TimetableService.Detail> list(
            @RequestParam("date") LocalDate date,
            @RequestParam(name = "departurePortId", required = false) Long departurePortId,
            @RequestParam(name = "arrivalPortId", required = false) Long arrivalPortId,
            @RequestParam(name = "page", required = false) Integer page) {
        return timetables.list(date, departurePortId, arrivalPortId, page);
    }
}
