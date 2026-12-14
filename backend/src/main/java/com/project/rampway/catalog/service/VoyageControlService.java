package com.project.rampway.catalog.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.service.AdminOperationAudit;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** 운항편을 잠근 뒤 마감 변경 이력을 기록하고 구간 판매 상태를 저장합니다. */
@Service
public class VoyageControlService {
    private static final RowMapper<Deadlines> DEADLINES = (row, index) -> new Deadlines(
            row.getLong("id"), row.getLong("voyage_id"),
            row.getObject("reservation_deadline_at", OffsetDateTime.class),
            row.getObject("boarding_deadline_at", OffsetDateTime.class));

    private final JdbcClient jdbc;
    private final AdminCatalogService catalog;
    private final AdminOperationAudit audit;

    public VoyageControlService(JdbcClient jdbc, AdminCatalogService catalog, AdminOperationAudit audit) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.audit = audit;
    }

    @Transactional
    public Deadlines changeDeadlines(long actor, long stop, DeadlineUpdate request) {
        if (request.reservationDeadlineAt() == null && request.boardingDeadlineAt() == null) {
            throw invalid("Provide at least one deadline.");
        }
        long voyage = jdbc.sql("select voyage_id from voyage_stops where id = :id")
                .param("id", stop).query(Long.class).optional().orElseThrow(VoyageControlService::missing);
        lockVoyage(voyage);
        var current = jdbc.sql("select * from voyage_stops where id = :id for update")
                .param("id", stop).query((row, index) -> new StopWindow(DEADLINES.mapRow(row, index),
                        row.getObject("scheduled_departure_at", OffsetDateTime.class),
                        row.getObject("actual_departure_at", OffsetDateTime.class), row.getBoolean("boarding_allowed"),
                        row.getString("status"))).optional().orElseThrow(VoyageControlService::missing);
        if (!current.boardingAllowed || current.departure == null || current.actualDeparture != null
                || !List.of("SCHEDULED", "ARRIVED", "BOARDING").contains(current.status)) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "STOP_DEADLINES_LOCKED",
                    "Deadlines can only change at an eligible stop before departure.");
        }
        var previous = current.deadlines;
        var reservation = request.reservationDeadlineAt() == null
                ? previous.reservationDeadlineAt() : request.reservationDeadlineAt().truncatedTo(ChronoUnit.MICROS);
        var boarding = request.boardingDeadlineAt() == null
                ? previous.boardingDeadlineAt() : request.boardingDeadlineAt().truncatedTo(ChronoUnit.MICROS);
        if ((reservation != null && (reservation.isAfter(current.departure)
                || (boarding != null && reservation.isAfter(boarding))))
                || (boarding != null && boarding.isAfter(current.departure))) {
            throw invalid("The reservation deadline must precede the boarding deadline and scheduled departure.");
        }
        if (sameInstant(reservation, previous.reservationDeadlineAt()) && sameInstant(boarding, previous.boardingDeadlineAt())) {
            return previous;
        }
        var updated = jdbc.sql("""
                update voyage_stops set
                    deadline_overrides = jsonb_set(deadline_overrides, '{history}',
                        coalesce(deadline_overrides -> 'history', '[]'::jsonb) || jsonb_build_array(
                        jsonb_build_object('actorId', cast(:actor as bigint), 'changedAt', clock_timestamp(),
                            'before', jsonb_build_object('reservationDeadlineAt', reservation_deadline_at,
                                                         'boardingDeadlineAt', boarding_deadline_at),
                            'after', jsonb_build_object('reservationDeadlineAt', cast(:reservation as timestamptz),
                                                        'boardingDeadlineAt', cast(:boarding as timestamptz))))),
                    reservation_deadline_at = :reservation, boarding_deadline_at = :boarding,
                    updated_at = clock_timestamp()
                where id = :id returning id, voyage_id, reservation_deadline_at, boarding_deadline_at
                """).param("id", stop).param("actor", actor)
                .param("reservation", reservation, java.sql.Types.TIMESTAMP_WITH_TIMEZONE)
                .param("boarding", boarding, java.sql.Types.TIMESTAMP_WITH_TIMEZONE).query(DEADLINES).single();
        audit.record(actor, AdminOperationAudit.Target.VOYAGE, voyage, "VOYAGE_DEADLINES_CHANGED", previous, updated);
        return updated;
    }

    @Transactional
    public List<JsonNode> replaceSegmentStatuses(long actor, long voyage, List<SegmentUpdate> updates) {
        lockVoyage(voyage);
        var expected = new HashSet<>(jdbc.sql("select id from voyage_segments where voyage_id = :id")
                .param("id", voyage).query(Long.class).list());
        var requested = new HashSet<Long>();
        var before = catalog.segments(voyage);
        for (var update : updates) {
            if (!requested.add(update.id()) || !expected.contains(update.id())) {
                throw invalid("Each configured segment must belong to the voyage and appear once.");
            }
        }
        if (!requested.equals(expected)) {
            throw invalid("Provide every segment of the voyage.");
        }
        for (var update : updates) {
            jdbc.sql("""
                    update voyage_segments set status = :status, updated_at = clock_timestamp()
                    where id = :id and voyage_id = :voyage and status <> :status
                    """).param("id", update.id()).param("voyage", voyage)
                    .param("status", update.status().name()).update();
        }
        var after = catalog.segments(voyage);
        if (!before.equals(after)) {
            audit.record(actor, AdminOperationAudit.Target.VOYAGE, voyage, "VOYAGE_SEGMENTS_CHANGED",
                    Map.of("segments", before), Map.of("segments", after));
        }
        return after;
    }

    private static boolean sameInstant(OffsetDateTime first, OffsetDateTime second) {
        return first == null ? second == null : second != null && first.isEqual(second);
    }

    private void lockVoyage(long id) {
        String status = jdbc.sql("select status from voyages where id = :id for update")
                .param("id", id).query(String.class).optional().orElseThrow(VoyageControlService::missing);
        if ("CANCELLED".equals(status) || "COMPLETED".equals(status)) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "VOYAGE_CLOSED", "The voyage is closed.");
        }
    }

    private static AdminRequestException invalid(String message) {
        return new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_CONFIGURATION", message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Voyage or stop not found.");
    }

    public enum SegmentStatus { OPEN, CLOSED, CANCELLED }
    public record SegmentUpdate(@NotNull @Positive Long id, @NotNull SegmentStatus status) {}
    public record DeadlineUpdate(OffsetDateTime reservationDeadlineAt, OffsetDateTime boardingDeadlineAt) {}
    public record Deadlines(long voyageStopId, long voyageId, OffsetDateTime reservationDeadlineAt,
                            OffsetDateTime boardingDeadlineAt) {}
    private record StopWindow(Deadlines deadlines, OffsetDateTime departure, OffsetDateTime actualDeparture,
                              boolean boardingAllowed, String status) {}
}
