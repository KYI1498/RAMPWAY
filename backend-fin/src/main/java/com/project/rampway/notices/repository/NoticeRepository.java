package com.project.rampway.notices.repository;

import com.project.rampway.notices.entity.Notice;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import java.util.List;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// notices 영속 데이터에 접근한다.
public interface NoticeRepository extends JpaRepository<Notice, Long>, JpaSpecificationExecutor<Notice> {
    // 공개 조건을 만족할 때만 DB에서 조회수를 1 증가시켜 동시 조회에서도 증가분을 보존한다.
    @Modifying
    @Query("""
            update Notice n set n.viewCount = n.viewCount + 1
            where n.id = :id and n.deletedAt is null and n.status = 'PUBLISHED' and n.publishedAt <= :now
            """)
    int incrementPublishedViewCount(Long id, Instant now);

    // 공개 가능한 공지만 읽고, 화면에 표시할 작성자를 함께 조회한다.
    @EntityGraph(attributePaths = "authorIdReference")
    Optional<Notice> findByIdAndDeletedAtIsNullAndStatusAndPublishedAtLessThanEqual(
            Long id, String status, Instant now);

    // 공개 범위를 먼저 적용한다. NULL 검색어도 PostgreSQL lower(bytea) 오류 없이 문자열로 처리한다.
    @org.springframework.data.jpa.repository.Query("""
            select b from Notice b where b.deletedAt is null and b.status = 'PUBLISHED' and b.publishedAt <= :now
              and (:category is null or b.category = :category)
              and (cast(:keyword as string) is null
                or (:searchTitle = true and locate(lower(cast(:keyword as string)), lower(b.title)) > 0)
                or (:searchBody = true and locate(lower(cast(:keyword as string)), lower(b.content)) > 0))
            order by b.isPinned desc, b.publishedAt desc, b.id desc
            """)
    org.springframework.data.domain.Page<Notice> searchPublished(String category, String keyword,
                                                                 boolean searchTitle, boolean searchBody, java.time.Instant now, org.springframework.data.domain.Pageable pageable);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Notice e where e.id = :id")
    Optional<Notice> findByIdForUpdate(@Param("id") Long id);

    List<Notice> findByVoyageId(Long voyageId);

    Page<Notice> findByVoyageId(Long voyageId, Pageable page);
}