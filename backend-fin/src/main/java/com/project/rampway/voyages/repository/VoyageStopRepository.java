package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

// voyage_stops 영속 데이터에 접근한다.
public interface VoyageStopRepository extends JpaRepository<VoyageStop, Long>, JpaSpecificationExecutor<VoyageStop> {
    // 검색 결과의 기항지를 항차별로 한 번에 읽는다.
    @EntityGraph(attributePaths = "portIdReference")
    List<VoyageStop> findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(Collection<Long> voyageIds);

    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    @EntityGraph(attributePaths = "portIdReference")
    org.springframework.data.domain.Page<VoyageStop> findByVoyageIdOrderByStopOrderAsc(Long voyageId, org.springframework.data.domain.Pageable pageable);

    // 항차별 기항지의 원래 순서를 유지한다.
    @EntityGraph(attributePaths = "portIdReference")
    java.util.List<VoyageStop> findByVoyageIdOrderByStopOrderAsc(Long voyageId);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VoyageStop e where e.id = :id")
    Optional<VoyageStop> findByIdForUpdate(@Param("id") Long id);

    List<VoyageStop> findByVoyageId(Long voyageId);

    Page<VoyageStop> findByVoyageId(Long voyageId, Pageable page);

    List<VoyageStop> findByVoyageIdOrderByStopOrder(Long voyageId);
}
