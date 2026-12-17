package com.project.rampway.faqs.repository;

import com.project.rampway.faqs.entity.Faq;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

// faqs 영속 데이터에 접근한다.
public interface FaqRepository extends JpaRepository<Faq, Long>, JpaSpecificationExecutor<Faq> {
    // 목록과 같은 공개 조건을 적용해 활성화되고 삭제되지 않은 FAQ만 읽는다.
    Optional<Faq> findByIdAndDeletedAtIsNullAndIsActiveTrue(Long id);

    // NULL 검색어의 문자열 타입을 명시해 PostgreSQL lower(bytea) 오류를 방지한다.
    @org.springframework.data.jpa.repository.Query("""
            select b from Faq b where b.deletedAt is null and b.isActive = true
              and (:category is null or b.category = :category)
              and (cast(:keyword as string) is null
                or (:searchTitle = true and locate(lower(cast(:keyword as string)), lower(b.question)) > 0)
                or (:searchBody = true and locate(lower(cast(:keyword as string)), lower(b.answer)) > 0))
            order by b.displayOrder asc, b.id asc
            """)
    org.springframework.data.domain.Page<Faq> searchPublished(String category, String keyword,
                                                              boolean searchTitle, boolean searchBody, org.springframework.data.domain.Pageable pageable);

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Faq e where e.id = :id")
    Optional<Faq> findByIdForUpdate(@Param("id") Long id);
}