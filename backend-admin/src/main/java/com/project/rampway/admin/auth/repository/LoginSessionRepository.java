package com.project.rampway.admin.auth.repository;

import com.project.rampway.admin.auth.entity.LoginSession;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

// 관리자 인증 정보를 JPA로 조회·저장한다.
public interface LoginSessionRepository extends JpaRepository<LoginSession, Long> {
    boolean existsByMemberIdAndTokenHashAndRevokedAtIsNullAndExpiresAtAfter(
            Long memberId, String tokenHash, Instant now);

    @Modifying(flushAutomatically = true)
    @Query(
            "update LoginSession s set s.revokedAt = :now where s.memberId = :member and"
                    + " s.revokedAt is null")
    int revoke(@Param("member") Long member, @Param("now") Instant now);
}
