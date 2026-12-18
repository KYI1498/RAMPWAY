package com.project.rampway.notices.controller;

import com.project.rampway.common.ContentLocale;
import com.project.rampway.common.dto.PageResponse;
import org.springframework.web.bind.annotation.RequestHeader;
import com.project.rampway.notices.dto.NoticeDtos;
import com.project.rampway.notices.service.NoticeService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객 화면에서 로그인 없이 공지 목록과 상세를 조회한다.
@RestController
@RequestMapping("/api/notices")
public class NoticeRestController {
    private final NoticeService notices;

    // 공개 범위와 조회수 갱신은 공지 서비스에 위임한다.
    public NoticeRestController(NoticeService notices) {
        this.notices = notices;
    }

    // 상세에서는 현재 조회수를 제공하며 응답이 브라우저나 중간 캐시에 저장되지 않게 한다.
    @GetMapping("/{id}")
    public ResponseEntity<NoticeDtos.NoticeDetail> detail(@PathVariable("id") Long id,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(notices.detail(id, ContentLocale.resolve(locale, languages)));
    }

    // 0부터 시작하는 페이지 번호와 카테고리, 검색어, 검색 범위를 받는다.
    @GetMapping
    public ResponseEntity<PageResponse<NoticeDtos.NoticeItem>> list(
            @RequestParam(name = "page", required = false) Integer page,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "keyword", required = false) String keyword,
            @RequestParam(name = "searchField", defaultValue = "TITLE_CONTENT") NoticeService.SearchField searchField,
            @RequestParam(name = "locale", required = false) String locale,
            @RequestHeader(name = "Accept-Language", required = false) String languages) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(notices.list(page, category, keyword, searchField, ContentLocale.resolve(locale, languages)));
    }
}
