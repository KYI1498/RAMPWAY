package com.project.rampway.faqs.service;

import com.project.rampway.faqs.entity.Faq;
import com.project.rampway.faqs.repository.FaqRepository;
import com.project.rampway.common.exception.ApiException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// FAQ 검색 조건과 페이지의 크기가 저장소에 올바르게 전달되는지 확인한다.
class FaqServiceTest {
    private final FaqRepository repository = mock(FaqRepository.class);
    private final FaqService service = new FaqService(repository);

    // 공개 FAQ 상세는 질문과 답변, 카테고리를 그대로 반환한다.
    @Test
    void returnsPublishedFaqDetail() {
        var faq = new Faq(1L, "GENERAL", "어디에서 탑승하나요?", "터미널에서 탑승합니다.", 3);
        when(repository.findByIdAndDeletedAtIsNullAndIsActiveTrue(7L)).thenReturn(Optional.of(faq));

        var detail = service.detail(7L, "ko");

        assertEquals("GENERAL", detail.category());
        assertEquals(faq.getQuestion(), detail.question());
        assertEquals(faq.getAnswer(), detail.answer());
    }

    // 공개 조건을 만족하는 행이 없으면 상세를 노출하지 않는다.
    @Test
    void returnsNotFoundWhenFaqIsNotPublic() {
        when(repository.findByIdAndDeletedAtIsNullAndIsActiveTrue(7L)).thenReturn(Optional.empty());

        var error = assertThrows(ApiException.class, () -> service.detail(7L, "ko"));

        assertEquals(404, error.getStatus().value());
        assertEquals("FAQ_NOT_FOUND", error.getCode());
    }

    // 카테고리를 지정한 본문 검색은 답변만 검색하고 요청한 페이지를 10건 단위로 조회한다.
    @Test
    void filtersByCategoryAndSearchesOnlyAnswers() {
        var page = PageRequest.of(1, 10);
        var faq = new Faq(1L, "GENERAL", "어디에서 탑승하나요?", "터미널에서 탑승합니다.", 3);
        when(repository.searchPublished("ko", "GENERAL", "터미널", false, true, page))
                .thenReturn(new PageImpl<>(List.of(faq), page, 11));

        var result = service.list(1, " GENERAL ", " 터미널 ", FaqService.SearchField.CONTENT, "ko");

        assertEquals(1, result.page());
        assertEquals(10, result.size());
        assertEquals(11L, result.totalElements());
        assertEquals(faq.getQuestion(), result.content().getFirst().question());
    }

    // 비어 있는 검색 조건은 해제하고 페이지 번호를 생략하면 첫 페이지를 조회한다.
    @Test
    void defaultsToFirstPageWithoutBlankFilters() {
        var page = PageRequest.of(0, 10);
        when(repository.searchPublished("ko", null, null, true, true, page)).thenReturn(Page.empty(page));

        var result = service.list(null, "", " ", FaqService.SearchField.TITLE_CONTENT, "ko");

        assertEquals(0, result.page());
        assertEquals(10, result.size());
        assertEquals(List.of(), result.content());
    }
}
