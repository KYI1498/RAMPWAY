package com.project.rampway.members.repository;

import com.project.rampway.members.entity.AccessAudit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

// 회원·관리자 계정 정보를 JPA로 조회·저장한다.
public interface AccessAuditRepository
        extends JpaRepository<AccessAudit, Long>, JpaSpecificationExecutor<AccessAudit> {
}
