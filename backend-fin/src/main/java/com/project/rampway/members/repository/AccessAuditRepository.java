package com.project.rampway.members.repository;

import com.project.rampway.members.entity.AccessAudit;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

// 회원·관리자 계정 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface AccessAuditRepository
        extends JpaRepository<AccessAudit, Long>, JpaSpecificationExecutor<AccessAudit> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from AccessAudit e where e.id = :id")
    Optional<AccessAudit> findByIdForUpdate(@Param("id") Long id);
}
