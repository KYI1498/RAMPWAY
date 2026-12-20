package com.project.rampway.vessels.repository;

import com.project.rampway.vessels.entity.VesselDeck;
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

// vessel_decks 영속 데이터에 접근한다.
public interface VesselDeckRepository extends JpaRepository<VesselDeck, Long>, JpaSpecificationExecutor<VesselDeck> {
    // 현재 페이지에 포함된 선박의 갑판을 한 번에 읽는다.
    List<VesselDeck> findByVesselIdIn(java.util.Collection<Long> vesselIds);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from VesselDeck e where e.id = :id")
    Optional<VesselDeck> findByIdForUpdate(@Param("id") Long id);

    List<VesselDeck> findByVesselId(Long vesselId);

    Page<VesselDeck> findByVesselId(Long vesselId, Pageable page);
}
