package com.project.rampway.placement.repository;

import com.project.rampway.placement.dto.UnplacedVehicleResponse;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/** 저장된 배치안의 미배치 차량과 사유를 조회합니다. */
@Repository
public class UnplacedVehicleRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public UnplacedVehicleRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public List<UnplacedVehicleResponse> findByPlanId(long planId) {
        return jdbc.sql("""
                select placement_plan_id, reservation_vehicle_id, voyage_id, reason_code, details
                from unplaced_vehicles
                where placement_plan_id = :planId
                order by reservation_vehicle_id
                """).param("planId", planId).query((row, index) -> {
            String details = row.getString("details");
            return new UnplacedVehicleResponse(
                    row.getLong("placement_plan_id"),
                    row.getLong("reservation_vehicle_id"),
                    row.getLong("voyage_id"),
                    row.getString("reason_code"),
                    details == null ? null : json.readTree(details));
        }).list();
    }
}
