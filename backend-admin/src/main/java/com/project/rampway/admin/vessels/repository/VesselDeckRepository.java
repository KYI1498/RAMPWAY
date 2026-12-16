package com.project.rampway.admin.vessels.repository;

import com.project.rampway.admin.vessels.entity.VesselDeck;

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

// 선박 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VesselDeckRepository
        extends JpaRepository<VesselDeck, Long>, JpaSpecificationExecutor<VesselDeck> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VesselDeck e where e.id = :id")
    Optional<VesselDeck> findByIdForUpdate(@Param("id") Long id);

    List<VesselDeck> findByVesselId(Long vesselId);

    Page<VesselDeck> findByVesselId(Long vesselId, Pageable page);
}
