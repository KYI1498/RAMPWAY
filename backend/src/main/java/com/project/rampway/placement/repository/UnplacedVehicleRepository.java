package com.project.rampway.placement.repository;

<<<<<<< HEAD
import com.project.rampway.placement.entity.UnplacedVehicle;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

// unplaced_vehicles 영속 데이터에 접근한다.
public interface UnplacedVehicleRepository extends JpaRepository<UnplacedVehicle, UnplacedVehicle.Key>, JpaSpecificationExecutor<UnplacedVehicle> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    List<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId);

    Page<UnplacedVehicle> findByPlacementPlanId(Long placementPlanId, Pageable page);

    List<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId);

    Page<UnplacedVehicle> findByReservationVehicleId(Long reservationVehicleId, Pageable page);

    List<UnplacedVehicle> findByVoyageId(Long voyageId);

    Page<UnplacedVehicle> findByVoyageId(Long voyageId, Pageable page);

    void deleteByPlacementPlanId(Long plan);
=======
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
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
}
