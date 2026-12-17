package com.project.rampway.ports.repository;

import com.project.rampway.ports.entity.Port;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// ports 영속 데이터에 접근한다.
public interface PortRepository extends JpaRepository<Port, Long>, JpaSpecificationExecutor<Port> {
    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    org.springframework.data.domain.Page<Port> findByStatusOrderByNameAscIdAsc(String status, org.springframework.data.domain.Pageable pageable);

    // 예매 검색의 항구 코드와 공개 항구 목록을 조회한다.
    java.util.Optional<Port> findByPortCodeIgnoreCaseAndStatus(String portCode, String status);
    java.util.List<Port> findByStatusOrderByNameAscIdAsc(String status);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Port e where e.id = :id")
    Optional<Port> findByIdForUpdate(@Param("id") Long id);
}
