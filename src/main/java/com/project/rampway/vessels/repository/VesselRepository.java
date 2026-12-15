package com.project.rampway.vessels.repository;

import com.project.rampway.vessels.entity.Vessel;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

// vessels 영속 데이터에 접근한다.
public interface VesselRepository extends JpaRepository<Vessel, Long> {
    // 공개 선박 목록을 이름과 ID 순으로 정렬하여 페이지 단위로 조회한다.
    Page<Vessel> findByStatusOrderByNameAscIdAsc(String status, Pageable pageable);

    // 공개 상태인 선박만 상세 조회 대상으로 반환한다.
    Optional<Vessel> findByIdAndStatus(Long id, String status);
}
