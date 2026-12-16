package com.project.rampway.members.repository;

import com.project.rampway.members.entity.AccessAudit;
import org.springframework.data.jpa.repository.JpaRepository;

// access_audits 영속 데이터에 접근한다.
public interface AccessAuditRepository extends JpaRepository<AccessAudit, Long> {
}
