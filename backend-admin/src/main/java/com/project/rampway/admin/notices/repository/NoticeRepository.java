package com.project.rampway.admin.notices.repository;

import com.project.rampway.admin.notices.entity.Notice;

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

// 공지사항 정보를 JPA로 조회·저장하고 변경 처리에 필요한 행 잠금을 제공한다.
public interface NoticeRepository
        extends JpaRepository<Notice, Long>, JpaSpecificationExecutor<Notice> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Notice e where e.id = :id")
    Optional<Notice> findByIdForUpdate(@Param("id") Long id);

    List<Notice> findByVoyageId(Long voyageId);

    Page<Notice> findByVoyageId(Long voyageId, Pageable page);
}
