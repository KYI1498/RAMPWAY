package com.project.rampway.vehicles.repository;

import com.project.rampway.vehicles.entity.Vehicle;
import java.util.Optional;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

// vehicles 영속 데이터에 접근한다.
public interface VehicleRepository extends JpaRepository<Vehicle, Long> {
    // 고객에게 공개 가능한 기관 공용 화이트리스트의 모델만 조회한다.
    @Query(value = """
        select distinct w.vehicle_model_id from vehicles w
        where upper(w.plate_number) = :plate and w.member_id is null
          and w.whitelist_enabled and w.deleted_at is null and w.vehicle_model_id is not null
          and w.whitelist_valid_until >= (current_timestamp at time zone 'Asia/Seoul')::date
          and (coalesce(w.whitelist_organization, '') <> 'RAMPWAY S40 DEMO 20261230' or :allowDemo = true)
        limit 2
        """, nativeQuery = true)
    List<Long> findPublicWhitelistModelIds(@Param("plate") String plate, @Param("allowDemo") boolean allowDemo);

    @Query(value = """
        select w.id from vehicles w join vehicle_models m on m.id = :modelId
        where upper(w.plate_number) = :plate and w.whitelist_enabled and w.deleted_at is null
          and w.whitelist_valid_until >= :operationDate and (w.member_id is null or w.member_id = :memberId)
          and (coalesce(w.whitelist_organization, '') <> 'RAMPWAY S40 DEMO 20261230'
            or (:allowDemo = true and exists (select 1 from voyages v where v.id = :voyageId
              and v.voyage_number = '에스트래픽호-20261230-0750' and v.status_reason = 'STERN_40_DEMO')))
          and (w.vehicle_model_id = m.id or (w.vehicle_model_id is null
            and w.vehicle_type = m.vehicle_type and w.length_mm = m.length_mm
            and w.width_mm = m.width_mm and w.height_mm = m.height_mm))
        """, nativeQuery = true)
    List<Long> findQualifiedWhitelistIds(Long modelId, String plate, java.time.LocalDate operationDate,
            Long memberId, boolean allowDemo, Long voyageId);


    // 본인 소유이며 삭제되지 않은 차량으로 범위를 제한한다.
    @EntityGraph(attributePaths = "vehicleModelIdReference")
    org.springframework.data.domain.Page<Vehicle> findByMemberIdAndDeletedAtIsNullOrderByIsPrimaryDescIdDesc(
            Long memberId, org.springframework.data.domain.Pageable pageable);
    java.util.Optional<Vehicle> findByIdAndMemberIdAndDeletedAtIsNull(Long id, Long memberId);
    java.util.Optional<Vehicle> findFirstByMemberIdAndPlateNumberAndDeletedAtIsNullOrderByIdDesc(Long memberId, String plateNumber);

    // 대표 차량을 교체할 때 기존 대표 차량을 찾는다.
    Optional<Vehicle> findByMemberIdAndIsPrimaryTrueAndDeletedAtIsNull(Long memberId);

    // 현장 접수는 회원 차량 목록과 분리해 활성 화이트리스트 번호를 확인한다.
    java.util.Optional<Vehicle> findByPlateNumberAndWhitelistEnabledIsTrueAndDeletedAtIsNullAndWhitelistValidUntilGreaterThanEqual(
            String plateNumber, java.time.LocalDate operationDate);
    // 입력과 DB 번호판을 동일하게 정규화하고 삭제 차량을 제외한다. 최대 두 건으로 중복도 확인한다.
    @EntityGraph(attributePaths = "vehicleModelIdReference")
    @Query("""
            select v from Vehicle v
            where v.deletedAt is null
              and upper(function('regexp_replace', v.plateNumber, '[[:space:]-]', '', 'g')) = :plate
            order by v.id desc
            """)
    List<Vehicle> findForAdminBooking(@Param("plate") String plate, Pageable pageable);
}
