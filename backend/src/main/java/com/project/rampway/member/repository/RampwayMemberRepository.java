package com.project.rampway.member.repository;

import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** 회원 조회와 중복 검사, 동시 변경을 막기 위한 잠금 조회를 제공합니다. */
public interface RampwayMemberRepository extends JpaRepository<RampwayMember, Long> {

    @Query("""
            select m from RampwayMember m
            where (:role is null or m.role = :role)
              and (:status is null or m.status = :status)
              and (lower(m.loginId) like :pattern escape '!' or lower(m.name) like :pattern escape '!'
                   or lower(m.email) like :pattern escape '!')
            """)
    Page<RampwayMember> search(MemberRole role, MemberStatus status, String pattern, Pageable pageable);

    @Query("""
            select m from RampwayMember m where m.role <> com.project.rampway.member.domain.MemberRole.USER
              and (:role is null or m.role = :role)
              and (:status is null or m.status = :status)
              and (lower(m.loginId) like :pattern escape '!' or lower(m.name) like :pattern escape '!'
                  or lower(m.email) like :pattern escape '!')
            """)
    Page<RampwayMember> searchManagers(MemberRole role, MemberStatus status, String pattern, Pageable pageable);

    Optional<RampwayMember> findByLoginIdIgnoreCase(String loginId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from RampwayMember m where m.id = :id")
    Optional<RampwayMember> findByIdForUpdate(@Param("id") Long id);

    boolean existsByLoginIdIgnoreCase(String loginId);

    boolean existsByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<RampwayMember> findAllByEmailIgnoreCase(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RampwayMember> findByPasswordResetTokenHash(String tokenHash);
}
