package com.project.rampway.placement.repository;

import com.project.rampway.placement.entity.PlacementPlan;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// placement_plans 영속 데이터에 접근한다.
public interface PlacementPlanRepository extends JpaRepository<PlacementPlan, Long>, JpaSpecificationExecutor<PlacementPlan> {

    // JSONB 입력 식별값·유효기간·소비 여부를 DB 현재 시각으로 검증하고 같은 판정 행을 잠근다.
    // PostgreSQL JSONB와 행 잠금 계약을 유지하기 위해 JPQL 대신 이 레포지토리의 네이티브 쿼리로 관리한다.
    @Query(value = """
        select p.id from placement_plans p
        where p.execution_mode = 'VIRTUAL' and p.status = 'DRAFT'
          and p.voyage_id = :voyageId and p.voyage_stop_id = :boardingStopId
          and p.input_snapshot->>'previewId' = :previewId
          and p.input_snapshot->>'batchFingerprint' = :fingerprint
          and p.validation_result @> '{"available":true}'::jsonb
          and not jsonb_exists(p.validation_result, 'consumedAt')
          and cast(p.validation_result->>'expiresAt' as timestamptz) > clock_timestamp()
        for update of p
        """, nativeQuery = true)
    List<Long> lockBatchPreview(Long voyageId, Long boardingStopId, String previewId, String fingerprint);

    @Query(value = """
        select p.validation_result->>'allocatedSpacePool'
        from placement_plans p
        where p.execution_mode = 'VIRTUAL' and p.status = 'DRAFT'
          and p.voyage_id = :voyageId and p.voyage_stop_id = :boardingStopId
          and p.input_snapshot->>'previewId' = :previewId
          and p.input_snapshot @> jsonb_build_object(
              'alightingStopId', cast(:alightingStopId as bigint), 'vehicleModelId', cast(:modelId as bigint),
              'lengthMm', cast(:length as integer), 'widthMm', cast(:width as integer), 'heightMm', cast(:height as integer),
              'weightKg', cast(:weight as numeric), 'inputFingerprint', cast(:fingerprint as text))
          and p.input_snapshot->'segmentRevisions' = cast(:revisions as jsonb)
          and p.validation_result @> '{"available":true}'::jsonb
          and not jsonb_exists(p.validation_result, 'consumedAt')
          and cast(p.validation_result->>'expiresAt' as timestamptz) > clock_timestamp()
        for update of p
        """, nativeQuery = true)
    List<String> lockVehiclePreview(Long voyageId, Long boardingStopId, String previewId, Long alightingStopId,
            Long modelId, int length, int width, int height, java.math.BigDecimal weight, String fingerprint, String revisions);

    // 호출 서비스의 트랜잭션에 참여한다. 이후 예약 저장이 실패하면 consumedAt 기록도 함께 롤백된다.
    // 사용 가능한 판정을 조회한 뒤에 호출하며 갱신 건수는 반드시 1이어야 한다.
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query(value = """
        update placement_plans set validation_result = validation_result || jsonb_build_object('consumedAt', clock_timestamp())
        where execution_mode = 'VIRTUAL' and input_snapshot->>'previewId' = :previewId
          and not jsonb_exists(validation_result, 'consumedAt')
        """, nativeQuery = true)
    int consumePreview(String previewId);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementPlan e where e.id = :id")
    Optional<PlacementPlan> findByIdForUpdate(@Param("id") Long id);

    long countByVoyageStopIdAndExecutionModeNot(Long stop, String mode);

    Page<PlacementPlan> findByVoyageStopIdAndExecutionModeNot(Long stop, String mode, Pageable page);

    List<PlacementPlan> findByVoyageStopId(Long voyageStopId);

    Page<PlacementPlan> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlacementPlan> findByVoyageId(Long voyageId);

    Page<PlacementPlan> findByVoyageId(Long voyageId, Pageable page);

    List<PlacementPlan> findByVesselId(Long vesselId);

    Page<PlacementPlan> findByVesselId(Long vesselId, Pageable page);

    List<PlacementPlan> findByVoyageStopIdOrderByVersionDesc(Long stop);
}
