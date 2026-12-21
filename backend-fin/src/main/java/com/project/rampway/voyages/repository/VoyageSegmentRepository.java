package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.VoyageSegment;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import jakarta.persistence.LockModeType;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// voyage_segments 영속 데이터에 접근한다.
public interface VoyageSegmentRepository extends JpaRepository<VoyageSegment, Long>, JpaSpecificationExecutor<VoyageSegment> {
    // 예약과 현장 접수는 쓰기 트랜잭션 안에서 겹치는 구간을 같은 순서로 잠근다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select s from VoyageSegment s
            where s.voyageId = :voyageId
              and s.segmentOrder >= :boardingOrder and s.segmentOrder < :alightingOrder
            order by s.segmentOrder asc
            """)
    List<VoyageSegment> lockBookingSegments(Long voyageId, int boardingOrder, int alightingOrder);

    // 특정 기항지 출항 구간의 예약 입력 확정과 화이트리스트 해제를 직렬화한다.
    default Optional<VoyageSegment> lockCurrentStopSegment(Long voyageId, int stopOrder) {
        return lockBookingSegments(voyageId, stopOrder, stopOrder + 1).stream().findFirst();
    }

    // 공개 구간 목록을 운항 순서대로 페이지 단위로 조회한다.
    Page<VoyageSegment> findByVoyageIdOrderBySegmentOrderAsc(Long voyageId, Pageable pageable);

    // 승선과 하선 사이의 구간만 조회한다.
    java.util.List<VoyageSegment> findByVoyageIdAndSegmentOrderGreaterThanEqualAndSegmentOrderLessThanOrderBySegmentOrderAsc(
            Long voyageId, Integer boardingOrder, Integer alightingOrder);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VoyageSegment e where e.id = :id")
    Optional<VoyageSegment> findByIdForUpdate(@Param("id") Long id);

    List<VoyageSegment> findByVoyageId(Long voyageId);

    Page<VoyageSegment> findByVoyageId(Long voyageId, Pageable page);

    List<VoyageSegment> findByVoyageIdOrderBySegmentOrder(Long voyageId);
}
