package com.project.rampway.auth.repository;

import com.project.rampway.auth.entity.GuestEmailChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.UUID;
import java.util.Optional;
import java.util.List;
import java.time.Instant;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// guest_email_challenges 영속 데이터에 접근한다.
public interface GuestEmailChallengeRepository extends JpaRepository<GuestEmailChallenge, UUID> {
    // 이메일별 발송 제한과 직전 인증 요청을 조회한다.
    List<GuestEmailChallenge> findByEmailAndCreatedAtAfterOrderByCreatedAtDesc(String email, Instant since);

    // 회원이 다른 이메일을 입력해도 발송 제한과 재발송 폐기를 적용한다.
    List<GuestEmailChallenge> findByMemberIdAndCreatedAtAfterOrderByCreatedAtDesc(Long memberId, Instant since);

    // 동일 세션 또는 인증번호의 동시 소비를 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from GuestEmailChallenge s where s.id = :id")
    Optional<GuestEmailChallenge> lockById(UUID id);
}
