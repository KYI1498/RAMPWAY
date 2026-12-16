package com.project.rampway.admin.vessels.repository;

import com.project.rampway.admin.vessels.entity.Vessel;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

// 선박 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface VesselRepository
        extends JpaRepository<Vessel, Long>, JpaSpecificationExecutor<Vessel> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Vessel e where e.id = :id")
    Optional<Vessel> findByIdForUpdate(@Param("id") Long id);
}
