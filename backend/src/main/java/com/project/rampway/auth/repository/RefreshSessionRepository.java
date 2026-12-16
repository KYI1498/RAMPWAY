package com.project.rampway.auth.repository;

import com.project.rampway.auth.entity.RefreshSession;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import java.time.Instant;

// refresh_sessions 영속 데이터에 접근한다.
public interface RefreshSessionRepository extends JpaRepository<RefreshSession, Long> {
    // 비밀번호가 바뀌면 사용 중인 모든 로그인 세션을 즉시 폐기한다.
    @Modifying
    @Query("update RefreshSession s set s.revokedAt = :now where s.memberId = :memberId and s.revokedAt is null")
    void revokeAllForMember(Long memberId, Instant now);

    // 현재 변경 요청을 보낸 세션을 제외하고 다른 로그인 세션을 폐기한다.
    @Modifying
    @Query("update RefreshSession s set s.revokedAt = :now where s.memberId = :memberId and s.id <> :sessionId and s.revokedAt is null")
    void revokeOtherSessions(Long memberId, Long sessionId, Instant now);

    // 원문 토큰 대신 해시로 세션을 찾는다.
    Optional<RefreshSession> findByTokenHash(String tokenHash);

    // 동일 세션 또는 인증번호의 동시 소비를 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from RefreshSession s where s.id = :id")
    Optional<RefreshSession> lockById(Long id);
}
