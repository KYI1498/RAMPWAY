package com.project.rampway.admin.voyages.repository;

import com.project.rampway.admin.voyages.entity.VoyageStop;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

// 운항 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VoyageStopRepository
        extends JpaRepository<VoyageStop, Long>, JpaSpecificationExecutor<VoyageStop> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VoyageStop e where e.id = :id")
    Optional<VoyageStop> findByIdForUpdate(@Param("id") Long id);

    List<VoyageStop> findByVoyageId(Long voyageId);

    Page<VoyageStop> findByVoyageId(Long voyageId, Pageable page);

    List<VoyageStop> findByVoyageIdOrderByStopOrder(Long voyageId);
}
