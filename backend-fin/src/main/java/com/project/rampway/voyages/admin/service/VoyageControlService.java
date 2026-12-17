package com.project.rampway.voyages.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.voyages.repository.*;

import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.time.*;
import java.util.*;

// 기항지 마감 시각과 운항 구간 상태를 변경하고 마감 변경 이력을 보존한다.
@Service
@Transactional(readOnly = true)
public class VoyageControlService {
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final JpaJson json;

    public VoyageControlService(
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VoyageSegmentRepository segments,
            JpaJson json) {
        this.voyages = voyages;
        this.stops = stops;
        this.segments = segments;
        this.json = json;
    }

    // 기항지 마감 시각을 변경하고 기존 deadline_overrides에 전후 이력을 남긴다.
    @Transactional
    public Deadlines changeDeadlines(long actor, long id, DeadlineUpdate input) {
        var initial = stops.findById(id).orElseThrow(this::missing);
        voyages.findByIdForUpdate(initial.getVoyageId()).orElseThrow(this::missing);
        var stop = stops.findByIdForUpdate(id).orElseThrow(this::missing);
        if (stop.getActualDepartureAt() != null
                || Set.of("DEPARTED", "COMPLETED", "CANCELLED").contains(stop.getStatus()))
            throw invalid();
        Instant reservation =
                input.reservationDeadlineAt() == null
                        ? null
                        : input.reservationDeadlineAt().toInstant();
        Instant boarding =
                input.boardingDeadlineAt() == null ? null : input.boardingDeadlineAt().toInstant();
        if (reservation != null && boarding != null && reservation.isAfter(boarding))
            throw invalid();
        if (boarding != null
                && stop.getScheduledDepartureAt() != null
                && boarding.isAfter(stop.getScheduledDepartureAt())) throw invalid();
        if (!Objects.equals(reservation, stop.getReservationDeadlineAt())
                || !Objects.equals(boarding, stop.getBoardingDeadlineAt())) {
            var history =
                    stop.getDeadlineOverrides() == null
                            ? new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                            : (com.fasterxml.jackson.databind.node.ObjectNode)
                                    stop.getDeadlineOverrides().deepCopy();
            history.withArray("history")
                    .addObject()
                    .put("actorId", actor)
                    .put("at", Instant.now().truncatedTo(MICROS).toString());
            stop.setDeadlineOverrides(history);
            stop.setReservationDeadlineAt(reservation);
            stop.setBoardingDeadlineAt(boarding);
        }
        return new Deadlines(id, stop.getVoyageId(), offset(reservation), offset(boarding));
    }

    // 구간 소속과 변경 가능 상태를 확인하고 OPEN·CLOSED·CANCELLED 상태를 일괄 반영한다.
    @Transactional
    public List<JsonNode> replaceSegmentStatuses(
            long actor, long voyage, List<SegmentUpdate> updates) {
        var trip = voyages.findByIdForUpdate(voyage).orElseThrow(this::missing);
        if (!"SCHEDULED".equals(trip.getStatus())) throw invalid();
        var rows = segments.findByVoyageIdOrderBySegmentOrder(voyage);
        var requested = new HashMap<Long, SegmentStatus>();
        for (var input : updates) {
            if (requested.put(input.id(), input.status()) != null) throw invalid();
        }
        if (!requested
                .keySet()
                .equals(
                        rows.stream()
                                .map(s -> s.getId())
                                .collect(java.util.stream.Collectors.toSet()))) throw invalid();
        rows.forEach(s -> s.setStatus(requested.get(s.getId()).name()));
        return rows.stream().map(json::view).toList();
    }

    private OffsetDateTime offset(Instant time) {
        return time == null ? null : time.atOffset(ZoneOffset.UTC);
    }

    private AdminRequestException invalid() {
        return new AdminRequestException(
                HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_CONFIGURATION", "운항 상태와 마감 시각을 확인해 주세요.");
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "VOYAGE_NOT_FOUND", "운항편을 찾을 수 없습니다.");
    }

    public enum SegmentStatus {
        OPEN,
        CLOSED,
        CANCELLED
    }

    public record SegmentUpdate(@NotNull @Positive Long id, @NotNull SegmentStatus status) {}

    public record DeadlineUpdate(
            OffsetDateTime reservationDeadlineAt, OffsetDateTime boardingDeadlineAt) {}

    public record Deadlines(
            long voyageStopId,
            long voyageId,
            OffsetDateTime reservationDeadlineAt,
            OffsetDateTime boardingDeadlineAt) {}
}
