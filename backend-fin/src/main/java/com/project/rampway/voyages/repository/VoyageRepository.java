package com.project.rampway.voyages.repository;

import com.project.rampway.voyages.entity.Voyage;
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

// voyages 영속 데이터에 접근한다.
public interface VoyageRepository extends JpaRepository<Voyage, Long>, JpaSpecificationExecutor<Voyage> {
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where (cast(:date as LocalDate) is null or v.operationDate = :date)
              and v.voyageNumber not like 'TEST-V74-DAILY-%'
              and (cast(:portId as Long) is null or exists (
                select s.id from VoyageStop s where s.voyageId = v.id
                  and s.portId = :portId and s.stopOrder = (
                    select min(firstStop.stopOrder) from VoyageStop firstStop where firstStop.voyageId = v.id
                  )
              ))
            order by v.operationDate desc, v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> findStatusBoard(java.time.LocalDate date, Long portId,
            org.springframework.data.domain.Pageable pageable);

    // 출발·도착 항구 사이에 허용된 기항 순서가 있는 항차만 조회한다.
    @org.springframework.data.jpa.repository.Query("""
            select v from Voyage v where v.operationDate = :date and v.voyageNumber not like 'TEST-V74-DAILY-%' and exists (
                select b.id from VoyageStop b, VoyageStop a
                where b.voyageId = v.id and a.voyageId = v.id
                  and b.portId = :fromPortId and a.portId = :toPortId
                  and b.stopOrder < a.stopOrder and b.boardingAllowed = true and a.alightingAllowed = true
            ) order by v.scheduledDepartureAt, v.id
            """)
    org.springframework.data.domain.Page<Voyage> searchRoute(java.time.LocalDate date, Long fromPortId, Long toPortId,
            org.springframework.data.domain.Pageable pageable);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Voyage e where e.id = :id")
    Optional<Voyage> findByIdForUpdate(@Param("id") Long id);

    List<Voyage> findByVesselId(Long vesselId);

    Page<Voyage> findByVesselId(Long vesselId, Pageable page);
}
