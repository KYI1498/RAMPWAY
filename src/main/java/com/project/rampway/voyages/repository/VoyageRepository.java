package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.Voyage;
import org.springframework.data.jpa.repository.JpaRepository;

// voyages 영속 데이터에 접근한다.
public interface VoyageRepository extends JpaRepository<Voyage, Long> {
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date
              and (:portId is null or exists (
                select s.id from VoyageStop s where s.voyageId = v.id
                  and s.portId = :portId and s.stopOrder = (
                    select min(firstStop.stopOrder) from VoyageStop firstStop where firstStop.voyageId = v.id
                  )
              ))
            order by v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> findStatusBoard(java.time.LocalDate date, Long portId,
            org.springframework.data.domain.Pageable pageable);

    // 출발·도착 항구 사이에 허용된 기항 순서가 있는 항차만 조회한다.
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date and exists (
                select b.id from VoyageStop b, VoyageStop a
                where b.voyageId = v.id and a.voyageId = v.id
                  and b.portId = :fromPortId and a.portId = :toPortId
                  and b.stopOrder < a.stopOrder and b.boardingAllowed = true and a.alightingAllowed = true
            ) order by v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> searchRoute(java.time.LocalDate date, Long fromPortId, Long toPortId,
            org.springframework.data.domain.Pageable pageable);

}
