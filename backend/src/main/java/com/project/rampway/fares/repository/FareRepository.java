package com.project.rampway.fares.repository;

import com.project.rampway.fares.entity.Fare;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

// fares 영속 데이터에 접근한다.
public interface FareRepository extends JpaRepository<Fare, Long> {
    // 선박 식별자는 기존 API에서 받고, 적용할 금액은 활성 구간 공통 운임에서 읽는다.
    @org.springframework.data.jpa.repository.Query("""
            select f from Fare f
            where f.status = 'ACTIVE'
              and exists (select 1 from Vessel v where v.id = :vesselId)
              and (:departure is null or f.departurePortId = :departure)
              and (:arrival is null or f.arrivalPortId = :arrival)
              and (:fareType is null or f.fareType = :fareType)
            order by f.departurePortId, f.arrivalPortId, f.fareType, f.category, f.id
            """)
    Page<Fare> findCommonFares(Long vesselId, Long departure, Long arrival, String fareType, Pageable pageable);

    // 공개 운임을 노선·운임 유형·분류 순서로 페이지 단위로 조회한다.
    Page<Fare> findByStatusOrderByDeparturePortIdAscArrivalPortIdAscFareTypeAscCategoryAscIdAsc(
            String status, Pageable pageable);

    // 공개 상태인 운임만 상세 조회 대상으로 반환한다.
    Optional<Fare> findByIdAndStatus(Long id, String status);

    // 한 편의 방향에 맞는 활성 여객·차량 운임을 한 번에 조회한다.
    List<Fare> findByDeparturePortIdAndArrivalPortIdAndStatus(Long departurePortId, Long arrivalPortId, String status);
}
