package com.project.rampway.reservations.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.reservations.admin.service.FieldReservationQueries;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 현장 예약 화면 전용 읽기 API다.
@AdminEndpoint
@RestController
@RequestMapping("/api/admin/field-reservations")
public class FieldReservationController {
    private final FieldReservationQueries queries;

    public FieldReservationController(FieldReservationQueries queries) {
        this.queries = queries;
    }

    @GetMapping
    public org.springframework.http.ResponseEntity<?> list(@AuthenticationPrincipal SessionPrincipal actor,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate createdDate,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return noStore(queries.list(actor, keyword, status, createdDate, page, size));
    }

    @GetMapping("/{id}")
    public org.springframework.http.ResponseEntity<?> detail(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable @Positive long id) {
        return noStore(queries.detail(actor, id));
    }

    @GetMapping("/onsite")
    public org.springframework.http.ResponseEntity<?> onsite(@AuthenticationPrincipal SessionPrincipal actor,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return noStore(queries.onsite(actor, page, size));
    }
}
