package com.project.rampway.faqs.service;

import com.project.rampway.common.ContentLocale;
import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.faqs.dto.FaqDtos;
import com.project.rampway.faqs.repository.FaqRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객에게 공개된 FAQ의 목록과 상세를 반환한다.
@Service
public class FaqService {
    private final FaqRepository faqs;

    // 공개 범위, 검색 조건, 표시 순서는 저장소 쿼리에서 적용한다.
    public FaqService(FaqRepository faqs) {
        this.faqs = faqs;
    }

    // 공개 FAQ만 질문과 답변을 반환하며, 비공개·삭제된 항목은 없는 항목과 같은 404로 처리한다.
    @Transactional(readOnly = true)
    public FaqDtos.FaqDetail detail(Long id, String locale) {
        var faq = faqs.findByIdAndDeletedAtIsNullAndIsActiveTrue(id).orElseThrow(() ->
                new ApiException(ErrorCode.FAQ_NOT_FOUND));
        return new FaqDtos.FaqDetail(faq.getId(), faq.getCategory(), ContentLocale.text(faq.getTranslations(), locale, "question", faq.getQuestion()), ContentLocale.text(faq.getTranslations(), locale, "answer", faq.getAnswer()),
                faq.getDisplayOrder());
    }

    // 제목은 질문, 본문은 답변을 검색하며 DB에서 페이지당 10건을 가져온다.
    @Transactional(readOnly = true)
    public PageResponse<FaqDtos.FaqItem> list(Integer page, String category, String keyword, SearchField field, String locale) {
        boolean searchQuestion = field != SearchField.CONTENT;
        boolean searchAnswer = field != SearchField.TITLE;
        return PageResponse.from(faqs.searchPublished(locale, blankToNull(category), blankToNull(keyword),
                searchQuestion, searchAnswer, ListPaging.request(page))
                .map(faq -> new FaqDtos.FaqItem(faq.getId(), faq.getCategory(), ContentLocale.text(faq.getTranslations(), locale, "question", faq.getQuestion()), faq.getDisplayOrder())));
    }

    // 전체 카테고리나 빈 검색어를 보내면 해당 조건을 적용하지 않는다.
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    // 화면 검색 드롭다운과 동일한 검색 범위다.
    public enum SearchField { TITLE_CONTENT, TITLE, CONTENT }
}
