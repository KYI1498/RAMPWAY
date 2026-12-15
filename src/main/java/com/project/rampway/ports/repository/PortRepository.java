package com.project.rampway.ports.repository;

import com.project.rampway.ports.entity.Port;
import org.springframework.data.jpa.repository.JpaRepository;

// ports 영속 데이터에 접근한다.
public interface PortRepository extends JpaRepository<Port, Long> {
    // 목록 화면에서는 정렬을 고정하고 요청한 페이지의 행만 조회한다.
    org.springframework.data.domain.Page<Port> findByStatusOrderByNameAscIdAsc(String status, org.springframework.data.domain.Pageable pageable);

    // 예매 검색의 항구 코드와 공개 항구 목록을 조회한다.
    java.util.Optional<Port> findByPortCodeIgnoreCaseAndStatus(String portCode, String status);
    java.util.List<Port> findByStatusOrderByNameAscIdAsc(String status);

}
