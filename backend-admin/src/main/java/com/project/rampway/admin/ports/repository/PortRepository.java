package com.project.rampway.admin.ports.repository;

import com.project.rampway.admin.ports.entity.Port;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

// 항구 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface PortRepository extends JpaRepository<Port, Long>, JpaSpecificationExecutor<Port> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Port e where e.id = :id")
    Optional<Port> findByIdForUpdate(@Param("id") Long id);
}
