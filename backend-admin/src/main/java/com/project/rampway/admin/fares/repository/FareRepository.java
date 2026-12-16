package com.project.rampway.admin.fares.repository;

import com.project.rampway.admin.fares.entity.Fare;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

// 운임 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface FareRepository extends JpaRepository<Fare, Long>, JpaSpecificationExecutor<Fare> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Fare e where e.id = :id")
    Optional<Fare> findByIdForUpdate(@Param("id") Long id);
}
