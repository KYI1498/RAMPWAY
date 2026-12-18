package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.VoyageStop;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

// voyage_stops 영속 데이터에 접근한다.
public interface VoyageStopRepository extends JpaRepository<VoyageStop, Long> {
    // 검색 결과의 기항지를 항차별로 한 번에 읽는다.
    List<VoyageStop> findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(Collection<Long> voyageIds);

    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    @EntityGraph(attributePaths = "portIdReference")
    org.springframework.data.domain.Page<VoyageStop> findByVoyageIdOrderByStopOrderAsc(Long voyageId, org.springframework.data.domain.Pageable pageable);

    // 항차별 기항지의 원래 순서를 유지한다.
    @EntityGraph(attributePaths = "portIdReference")
    java.util.List<VoyageStop> findByVoyageIdOrderByStopOrderAsc(Long voyageId);

}
