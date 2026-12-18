package com.project.rampway.faqs.controller;

import com.project.rampway.common.ContentLocale;
import com.project.rampway.common.dto.PageResponse;
import org.springframework.web.bind.annotation.RequestHeader;
import com.project.rampway.faqs.dto.FaqDtos;
import com.project.rampway.faqs.service.FaqService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 로그인 없이 고객 FAQ 목록과 상세 조회를 받는다.
@RestController
@RequestMapping("/api/faqs")
public class FaqRestController {
    private final FaqService faqs;

    // FAQ의 공개 조건 확인과 응답 구성은 서비스에 위임한다.
    public FaqRestController(FaqService faqs) {
        this.faqs = faqs;
    }

    // 목록에서 받은 FAQ ID로 질문, 답변, 카테고리를 조회한다.
    @GetMapping("/{id}")
    public ResponseEntity<FaqDtos.FaqDetail> detail(@PathVariable("id") Long id,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(faqs.detail(id, ContentLocale.resolve(locale, languages)));
    }

    // 페이지 번호는 0부터 시작하며, 검색 범위를 생략하면 질문과 답변을 함께 검색한다.
    @GetMapping
    public ResponseEntity<PageResponse<FaqDtos.FaqItem>> list(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "searchField", defaultValue = "TITLE_CONTENT") FaqService.SearchField searchField,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(faqs.list(page, category, keyword, searchField, ContentLocale.resolve(locale, languages)));
    }
}
