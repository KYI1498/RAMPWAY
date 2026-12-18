package com.project.rampway.operation.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.service.AdminOperationAudit;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 담당 선박의 출항·입항 순서를 검증하고 기항지별 적재 현황을 집계합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class VoyageOperationService {
    private final RampwayMemberRepository members;
    private final JdbcClient jdbc;
    private final AdminOperationAudit audit;

    public VoyageOperationService(RampwayMemberRepository members, JdbcClient jdbc, AdminOperationAudit audit) {
        this.members = members;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public enum Action { START, DEPART, ARRIVE, OPEN_BOARDING, FINISH }

    public VoyageProgress status(long actor, long id) {
        return snapshot(id, assignedVoyage(actor, id, false));
    }

    /** 담당 운항을 잠가 기항지 순서와 미처리 여객·차량을 검사한 뒤 운항 상태를 변경합니다. */
    @Transactional
    public VoyageProgress transition(long actor, long id, long stopId, Action action) {
        String status = assignedVoyage(actor, id, true);
        var stops = stops(id);
        if (stops.size() < 2) {
            throw conflict("Configure at least two voyage stops first.");
        }
        var first = stops.getFirst();
        var last = stops.getLast();
        var current = current(stops);
        var next = next(stops);
        switch (action) {
            case START -> {
                require("SCHEDULED".equals(status) && first.id == stopId && next != null && next.id == stopId,
                        "Start is only allowed at the first scheduled stop.");
                updateStop(stopId, "actual_arrival_at = clock_timestamp(), status = 'BOARDING'");
                updateVoyage(id, "status = 'BOARDING'");
            }
            case DEPART -> {
                require(current != null && current.id == stopId && last.id != stopId,
                        "The ship can only depart from the current non-final stop.");
                requireNoPendingDisembarkation(id, stopId);
                updateStop(stopId, "actual_departure_at = clock_timestamp(), status = 'DEPARTED'");
                updateVoyage(id, "actual_departure_at = coalesce(actual_departure_at, clock_timestamp()), status = 'SAILING'");
            }
            case ARRIVE -> {
                require("SAILING".equals(status) && current == null && next != null && next.id == stopId,
                        "Arrival must follow departure and match the next scheduled stop.");
                updateStop(stopId, "actual_arrival_at = clock_timestamp(), status = 'ARRIVED'");
                updateVoyage(id, "status = 'BOARDING'");
            }
            case OPEN_BOARDING -> {
                require(current != null && current.id == stopId && "ARRIVED".equals(current.status) && current.boardingAllowed,
                        "Boarding can only open at the current stop if boarding is allowed.");
                updateStop(stopId, "status = 'BOARDING'");
            }
            case FINISH -> {
                require(current != null && current.id == last.id && last.id == stopId,
                        "Finish is only allowed at the final stop.");
                requireNoPendingDisembarkation(id, stopId);
                require(!jdbc.sql("select exists(select 1 from reservation_vehicles where voyage_id = :id and status = 'LOADED')")
                        .param("id", id).query(Boolean.class).single(), "A vehicle is still on board.");
                require(!jdbc.sql("""
                        select exists(select 1 from passengers p join reservations r on r.id = p.reservation_id
                            where r.voyage_id = :id and p.status = 'BOARDED')
                        """).param("id", id).query(Boolean.class).single(), "A passenger is still on board.");
                updateStop(stopId, "status = 'COMPLETED'");
                updateVoyage(id, """
                        actual_arrival_at = (select actual_arrival_at from voyage_stops
                            where voyage_id = :id order by stop_order desc limit 1), status = 'COMPLETED'
                        """);
            }
        }
        String after = jdbc.sql("select status from voyages where id = :id").param("id", id).query(String.class).single();
        audit.record(actor, AdminOperationAudit.Target.VOYAGE, id, "VOYAGE_" + action.name(), Map.of("status", status),
                Map.of("status", after, "voyageStopId", stopId));
        return snapshot(id, after);
    }

    private String assignedVoyage(long actor, long id, boolean lock) {
        var account = lock ? members.findByIdForUpdate(actor) : members.findById(actor);
        boolean manager = account
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE && member.getRole() == MemberRole.VESSEL_MANAGER)
                .isPresent();
        if (!manager) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "Vessel manager access required.");
        }
        return jdbc.sql("""
                select v.status from voyages v join vessel_assignments a on a.vessel_id = v.vessel_id
                where v.id = :id and a.member_id = :actor and a.ended_at is null
                """ + (lock ? " for update of v" : "")).param("id", id).param("actor", actor).query(String.class).optional().orElseThrow(() ->
                new AdminRequestException(HttpStatus.NOT_FOUND, "VOYAGE_NOT_FOUND", "Assigned voyage not found."));
    }

    private VoyageProgress snapshot(long voyage, String status) {
        var stops = stops(voyage);
        var load = jdbc.sql("""
                select count(*), coalesce(sum(actual_weight_kg), 0), count(actual_position)
                from reservation_vehicles where voyage_id = :id and status = 'LOADED'
                """).param("id", voyage).query((row, index) ->
                new LoadSummary(row.getLong(1), row.getBigDecimal(2), row.getLong(3))).single();
        var decks = jdbc.sql("""
                select d.id, d.deck_name, d.length_mm::bigint * d.width_mm as deck_area,
                    count(rv.id) as vehicle_count, coalesce(sum(rv.length_mm::bigint * rv.width_mm),0) as occupied_area
                from voyages v join vessel_decks d on d.vessel_id = v.vessel_id
                left join reservation_vehicles rv on rv.voyage_id = v.id and rv.status = 'LOADED'
                    and rv.actual_position ->> 'deckId' = d.id::text
                where v.id = :id group by d.id order by d.deck_level,d.id
                """).param("id", voyage).query((row, index) -> new DeckLoad(row.getLong(1), row.getString(2),
                row.getLong(3), row.getLong(4), row.getLong(5))).list();
        return new VoyageProgress(voyage, status, current(stops), next(stops), load, decks);
    }

    private List<StopProgress> stops(long id) {
        return jdbc.sql("""
                select id, port_id, stop_order, status, boarding_allowed,
                    actual_arrival_at is not null as arrived, actual_departure_at is not null as departed
                from voyage_stops where voyage_id = :id order by stop_order
                """).param("id", id).query((row, index) -> new StopProgress(row.getLong("id"), row.getLong("port_id"),
                row.getInt("stop_order"), row.getString("status"), row.getBoolean("boarding_allowed"),
                row.getBoolean("arrived"), row.getBoolean("departed"))).list();
    }

    private static StopProgress current(List<StopProgress> stops) {
        return stops.stream().filter(stop -> stop.arrived && !stop.departed && !"COMPLETED".equals(stop.status)).findFirst().orElse(null);
    }

    private static StopProgress next(List<StopProgress> stops) {
        return stops.stream().filter(stop -> !stop.arrived && "SCHEDULED".equals(stop.status)).findFirst().orElse(null);
    }

    private void requireNoPendingDisembarkation(long voyage, long stop) {
        require(!jdbc.sql("""
                select exists(select 1 from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                where rv.voyage_id = :voyage and r.alighting_stop_id = :stop and rv.status = 'LOADED')
                """).param("voyage", voyage).param("stop", stop).query(Boolean.class).single(),
                "Complete unloading of the vehicles due at this stop before leaving.");
        require(!jdbc.sql("""
                select exists(select 1 from passengers p join reservations r on r.id = p.reservation_id
                where r.voyage_id = :voyage and r.alighting_stop_id = :stop and p.status = 'BOARDED')
                """).param("voyage", voyage).param("stop", stop).query(Boolean.class).single(),
                "Complete alighting of the passengers due at this stop before leaving.");
    }

    private void updateStop(long id, String changes) {
        jdbc.sql("update voyage_stops set " + changes + ", updated_at = clock_timestamp() where id = :id")
                .param("id", id).update();
    }

    private void updateVoyage(long id, String changes) {
        jdbc.sql("update voyages set " + changes + ", updated_at = clock_timestamp() where id = :id")
                .param("id", id).update();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw conflict(message);
        }
    }

    private static AdminRequestException conflict(String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, "INVALID_VOYAGE_TRANSITION", message);
    }

    public record VoyageProgress(long voyageId, String status, StopProgress currentStop, StopProgress nextStop,
                                 LoadSummary load, List<DeckLoad> decks) {
    }

    public record DeckLoad(long deckId, String deckName, long nominalAreaMm2,
                           long vehicleCount, long occupiedFootprintMm2) {
    }
    public record StopProgress(long id, long portId, int stopOrder, String status, boolean boardingAllowed,
                               boolean arrived, boolean departed) {}
    public record LoadSummary(long vehicleCount, BigDecimal actualWeightKg, long recordedPositionCount) {}
}
