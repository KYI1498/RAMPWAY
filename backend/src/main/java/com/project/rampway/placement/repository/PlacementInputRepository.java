package com.project.rampway.placement.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

/** 담당 기항지, 선박·갑판 구성과 현재 예약 차량의 배치 입력을 조회합니다. */
@Repository
public class PlacementInputRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PlacementInputRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Optional<StopScope> findAssignedStop(long actor, long stop, boolean lockForUpdate) {
        return jdbc.sql("""
                select s.id, s.voyage_id, v.vessel_id, s.stop_order,
                    s.status not in ('DEPARTED','COMPLETED','CANCELLED')
                        and v.status not in ('COMPLETED','CANCELLED') as writable
                from voyage_stops s
                join voyages v on v.id = s.voyage_id join vessel_assignments a on a.vessel_id = v.vessel_id
                where s.id = :stop and a.member_id = :actor and a.ended_at is null
                """ + (lockForUpdate ? " for update of v" : ""))
                .param("stop", stop).param("actor", actor).query((row, index) ->
                new StopScope(row.getLong(1), row.getLong(2), row.getLong(3), row.getInt(4), row.getBoolean(5)))
                .optional();
    }

    public JsonNode findVessel(long vesselId) {
        return jdbc.sql("select to_jsonb(v) from vessels v where id = :id")
                .param("id", vesselId).query((row, index) -> json.readTree(row.getString(1))).single();
    }

    public void lockLayout(long vesselId) {
        jdbc.sql("select id from vessels where id = :vessel for share").param("vessel", vesselId).query(Long.class).single();
        jdbc.sql("select id from vessel_decks where vessel_id = :vessel order by id for share")
                .param("vessel", vesselId).query(Long.class).list();
    }

    public List<JsonNode> findVehicles(long voyageId, int stopOrder) {
        return jdbc.sql("""
                select jsonb_build_object('id',rv.id,'status',rv.status,'lengthMm',rv.length_mm,'widthMm',rv.width_mm,
                    'heightMm',rv.height_mm,'weightKg',coalesce(rv.actual_weight_kg,rv.weight_kg),'actualPosition',rv.actual_position,
                    'actualWeightKg',rv.actual_weight_kg,'yardState',rv.yard_state,
                    'boardingStopOrder',r.boarding_stop_order,'alightingStopOrder',r.alighting_stop_order)
                from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                where rv.voyage_id = :id and r.alighting_stop_order >= :order
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                    and rv.status in ('RESERVED','CHECKED_IN','LOADED') order by rv.id
                """).param("id", voyageId).param("order", stopOrder)
                .query((row, index) -> json.readTree(row.getString(1))).list();
    }

    public List<JsonNode> findActiveDecks(long id) {
        return jdbc.sql("""
                select to_jsonb(d) from vessel_decks d
                where vessel_id = :id and status = 'ACTIVE'
                order by id
                """).param("id", id)
                .query((row, index) -> json.readTree(row.getString(1))).list();
    }

    public record StopScope(long id, long voyage, long vessel, int order, boolean writable) {}
}
