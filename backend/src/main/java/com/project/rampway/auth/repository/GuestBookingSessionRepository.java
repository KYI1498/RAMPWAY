package com.project.rampway.auth.repository;

import com.project.rampway.auth.entity.GuestBookingSession;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

// guest_booking_sessions 영속 데이터에 접근한다.
public interface GuestBookingSessionRepository extends JpaRepository<GuestBookingSession, Long> {
    // 원문 토큰 대신 해시로 세션을 찾는다.
    Optional<GuestBookingSession> findByTokenHash(String tokenHash);

    // 동일 세션 또는 인증번호의 동시 소비를 직렬화한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from GuestBookingSession s where s.id = :id")
    Optional<GuestBookingSession> lockById(Long id);
}
