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
    default Page<Voyage> findStatusBoard(java.time.LocalDate date, Long portId, Pageable pageable) {
        org.springframework.data.jpa.domain.Specification<Voyage> filters=(v,q,cb)-> {
            var conditions=new java.util.ArrayList<jakarta.persistence.criteria.Predicate>();
            conditions.add(cb.notLike(v.get("voyageNumber"),"TEST-V74-DAILY-%"));
            if(date!=null) conditions.add(cb.equal(v.get("operationDate"),date));
            if(portId!=null) {
                var departing=q.subquery(Long.class);
                var stop=departing.from(com.project.rampway.voyages.entity.VoyageStop.class);
                var first=departing.subquery(Integer.class);
                var other=first.from(com.project.rampway.voyages.entity.VoyageStop.class);
                first.select(cb.min(other.<Integer>get("stopOrder"))).where(cb.equal(other.get("voyageId"),v.get("id")));
                departing.select(stop.get("id")).where(cb.equal(stop.get("voyageId"),v.get("id")),
                        cb.equal(stop.get("portId"),portId),cb.equal(stop.get("stopOrder"),first));
                conditions.add(cb.exists(departing));
            }
            return cb.and(conditions.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        var order=org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Order.desc("operationDate"),
                org.springframework.data.domain.Sort.Order.asc("scheduledDepartureAt"),org.springframework.data.domain.Sort.Order.asc("id"));
        return findAll(filters,org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(),pageable.getPageSize(),order));
    }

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
