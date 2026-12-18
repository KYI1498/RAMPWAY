package com.project.rampway.faqs.repository;

import com.project.rampway.faqs.entity.Faq;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

// faqs 영속 데이터에 접근한다.
public interface FaqRepository extends JpaRepository<Faq, Long> {
    // 목록과 같은 공개 조건을 적용해 활성화되고 삭제되지 않은 FAQ만 읽는다.
    Optional<Faq> findByIdAndDeletedAtIsNullAndIsActiveTrue(Long id);

    // 공개 범위를 먼저 적용하고 선택된 제목·본문 영역만 부분 문자열로 검색한다.
    @org.springframework.data.jpa.repository.Query("""
            select b from Faq b where b.deletedAt is null and b.isActive = true
              and (:category is null or b.category = :category)
              and (:keyword is null
                or (:searchTitle = true and locate(lower(:keyword), lower(cast(function('rampway_content_text', b.translations, :locale, 'question', b.question) as string))) > 0)
                or (:searchBody = true and locate(lower(:keyword), lower(cast(function('rampway_content_text', b.translations, :locale, 'answer', b.answer) as string))) > 0))
            order by b.displayOrder asc, b.id asc
            """)
    org.springframework.data.domain.Page<Faq> searchPublished(String locale, String category, String keyword,
            boolean searchTitle, boolean searchBody, org.springframework.data.domain.Pageable pageable);
}
