package com.project.rampway.resources.repository;

import com.project.rampway.resources.entity.ResourcePost;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

// resources 영속 데이터에 접근한다.
public interface ResourcePostRepository extends JpaRepository<ResourcePost, Long>, JpaSpecificationExecutor<ResourcePost> {
    // 공개 자료의 조회수를 DB에서 원자적으로 증가시켜 동시 조회의 증가분을 보존한다.
    @Modifying
    @Query("""
            update ResourcePost r set r.viewCount = r.viewCount + 1
            where r.id = :id and r.deletedAt is null and r.status = 'PUBLISHED' and r.publishedAt <= :now
            """)
    int incrementPublishedViewCount(Long id, Instant now);

    // 자료실 화면에는 해당 자료의 모든 첨부 다운로드를 합산해 표시한다.
    @Modifying
    @Query("""
            update ResourcePost r set r.downloadCount = r.downloadCount + 1
            where r.id = :id and r.deletedAt is null and r.status = 'PUBLISHED' and r.publishedAt <= :now
            """)
    int incrementPublishedDownloadCount(Long id, Instant now);

    // 목록과 같은 공개 조건으로 상세와 작성자를 함께 조회한다.
    @EntityGraph(attributePaths = "authorIdReference")
    Optional<ResourcePost> findByIdAndDeletedAtIsNullAndStatusAndPublishedAtLessThanEqual(
            Long id, String status, Instant now);

    // NULL 검색어의 문자열 타입을 명시해 PostgreSQL lower(bytea) 오류를 방지한다.
    @org.springframework.data.jpa.repository.Query("""
            select b from ResourcePost b where b.deletedAt is null and b.status = 'PUBLISHED' and b.publishedAt <= :now
              and (:category is null or b.category = :category)
              and (cast(:keyword as string) is null
                or (:searchTitle = true and locate(lower(cast(:keyword as string)), lower(b.title)) > 0)
                or (:searchBody = true and locate(lower(cast(:keyword as string)), lower(b.content)) > 0))
            order by b.publishedAt desc, b.id desc
            """)
    org.springframework.data.domain.Page<ResourcePost> searchPublished(String category, String keyword,
                                                                       boolean searchTitle, boolean searchBody, java.time.Instant now, org.springframework.data.domain.Pageable pageable);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ResourcePost e where e.id = :id")
    Optional<ResourcePost> findByIdForUpdate(@Param("id") Long id);
}