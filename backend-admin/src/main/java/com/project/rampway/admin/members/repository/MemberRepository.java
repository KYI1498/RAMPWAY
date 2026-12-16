package com.project.rampway.admin.members.repository;

import com.project.rampway.admin.members.entity.Member;
import com.project.rampway.admin.security.Role;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

// 회원·관리자 계정 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface MemberRepository
        extends JpaRepository<Member, Long>, JpaSpecificationExecutor<Member> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Member e where e.id = :id")
    Optional<Member> findByIdForUpdate(@Param("id") Long id);

    Optional<Member> findByLoginIdIgnoreCase(String loginId);

    boolean existsByLoginIdIgnoreCase(String loginId);

    boolean existsByEmailIgnoreCase(String email);

    List<Member> findByRoleAndStatus(Role role, String status);

    long countByStatus(String status);

    @Query(
            """
select m from Member m where (:role is null or m.role = :role)
  and (:status is null or m.status = :status)
  and (lower(m.loginId) like :pattern escape '!' or lower(m.name) like :pattern escape '!'
    or lower(m.email) like :pattern escape '!')
""")
    Page<Member> search(Role role, String status, String pattern, Pageable page);
}
